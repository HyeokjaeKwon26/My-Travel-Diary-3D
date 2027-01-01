package com.traveler.feature.map

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.WorldPlaces
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import java.nio.ByteBuffer
import kotlin.math.*

/** Fixed-width records indexed by degree. Shared bytes, no bitmap decoding, geocoder or network. */
internal class PlaceAtlas(private val data:ByteArray) {
    data class Sign(val point:GeoPoint,val name:String,val kind:Int,val heading:Int=0)
    private val names:Array<String>
    private val offsets:IntArray
    init {
        val b=ByteBuffer.wrap(data)
        check(b.int==0x504c4331)
        names=Array(b.short.toInt() and 65535){
            val n=b.short.toInt() and 65535
            String(data,b.position(),n,Charsets.UTF_8).also { b.position(b.position()+n) }
        }
        val base=b.position()+64801*4
        offsets=IntArray(64801){base+b.int}
        check(offsets.last()==data.size)
    }

    fun query(p:GeoPoint,dy:Double,dx:Double):List<Sign> = query(p,dy,dx,true)

    fun query(p:GeoPoint,dy:Double,dx:Double,includeRoads:Boolean):List<Sign> {
        val b=ByteBuffer.wrap(data)
        val result=ArrayList<Sign>()
        val west=floor(p.longitude-dx).toInt()
        for(y in max(-90,floor(p.latitude-dy).toInt())..min(89,floor(p.latitude+dy).toInt()))
            for(x in west..min(west+359,floor(p.longitude+dx).toInt())) {
                val cell=(y+90)*360+Math.floorMod(x+180,360)
                var at=offsets[cell]
                val end=offsets[cell+1]
                // Longitude-sorted records. Avoid scanning a city on a narrow view.
                val left=((p.longitude-dx-x)*65536).toInt().coerceAtLeast(0)
                var hi=end
                while(at<hi) {
                    val mid=at+((hi-at)/16)*8
                    if((b.getShort(mid).toInt() and 65535)<left) at=mid+8 else hi=mid
                }
                while(at<end) {
                    val lon=x+(b.getShort(at).toInt() and 65535)/65536.0
                    if(lon>p.longitude+dx) break
                    val lat=y+(b.getShort(at+2).toInt() and 65535)/65536.0
                    if(abs(lat-p.latitude)<=dy && (includeRoads || b[at+6].toInt()!=ROAD)) {
                        val pos=GeoPoint(lat,if(lon>180) lon-360 else if(lon< -180) lon+360 else lon)
                        result+=Sign(pos,names[b.getShort(at+4).toInt() and 65535],b[at+6].toInt(),b[at+7].toInt() and 255)
                    }
                    at+=8
                }
            }
        return result
    }

    /** Only corroborate observed, neighbouring road fixes. A single crossing, a flight,
     * interpolated endpoints or an ambiguous parallel road cannot name a leg. */
    fun road(segment:MovementSegment,time:Long):String? {
        val fixes=segment.rawPoints
        if(fixes.size<3 || segment.effectiveMode !in roadModes ||
            segment.geometryProvenance !in observed || segment.isRecordingGap) return null
        val found=fixes.binarySearchBy(time){it.timestampEpochMs}
        val i=(if(found<0) -found-1 else found).coerceIn(1,fixes.lastIndex-1)
        val a=fixes[i-1];val b=fixes[i];val c=fixes[i+1]
        if(time !in a.timestampEpochMs..c.timestampEpochMs ||
            a.timestampEpochMs>=b.timestampEpochMs || b.timestampEpochMs>=c.timestampEpochMs ||
            c.timestampEpochMs-a.timestampEpochMs>120000L) return null
        val scale=cos(Math.toRadians(b.coordinate.latitude)).coerceAtLeast(.04)
        fun dx(u:GeoPoint,v:GeoPoint)=Math.IEEEremainder(u.longitude-v.longitude,360.0)*scale*111195
        fun dy(u:GeoPoint,v:GeoPoint)=(u.latitude-v.latitude)*111195
        val length=hypot(dx(c.coordinate,a.coordinate),dy(c.coordinate,a.coordinate))
        if(length !in 80.0..1500.0) return null
        val direction=Math.toDegrees(atan2(dx(c.coordinate,a.coordinate),dy(c.coordinate,a.coordinate)))
        val signs=query(b.coordinate,.021,.021/scale).filter { it.kind==ROAD }
        var road:String?=null
        for(fix in listOf(a,b,c)) {
            if((fix.coordinate.accuracyMeters ?: 0f)>60f) return null
            var hit:String?=null
            for(s in signs) {
                val x=dx(fix.coordinate,s.point);val y=dy(fix.coordinate,s.point)
                val angle=Math.toRadians(s.heading.toDouble())
                if(abs(x*cos(angle)-y*sin(angle))>60 || x*sin(angle)+y*cos(angle) !in -65.0..1065.0) continue
                if(hit!=null && hit!=s.name) return null
                if(abs(Math.IEEEremainder(direction-s.heading,180.0))<20) hit=s.name
            }
            if(hit==null || road!=null && hit!=road) return null
            road=hit
        }
        return road
    }
    companion object {
        const val LAKE=0
        const val RIVER=1
        const val ROAD=2
        const val LANDMARK=3
        private val roadModes=setOf(TransportMode.CAR,TransportMode.BUS,TransportMode.BICYCLE)
        private val observed=setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED)
        @Volatile private var shared:PlaceAtlas?=null
        fun load(context:Context):PlaceAtlas = shared ?: synchronized(this) {
            shared ?: PlaceAtlas(context.assets.open("places/context.bin").use { it.readBytes() }).also { shared=it }
        }
    }
}

/** Prepare public waypoints once per route, outside the frame loop. Keep private
 * coordinates out of the shared index, and cap gazetteer work for long journeys. */
internal class RegionalNames(val atlas:PlaceAtlas,val sites:List<PlaceAtlas.Sign>, val stops:Map<String,String> = emptyMap()) {
    companion object {
        fun prepare(context:Context,model:TravelMapRenderModel):RegionalNames {
            val atlas=PlaceAtlas.load(context)
            val anchors=LinkedHashMap<Pair<Int,Int>,GeoPoint>()
            fun add(p:GeoPoint) {
                if(anchors.size<72 && abs(p.latitude)<88)
                    anchors.putIfAbsent((p.latitude*20).roundToInt() to (p.longitude*20).roundToInt(),p)
            }
            fun <T> sample(list:List<T>,limit:Int,action:(T)->Unit) {
                val n=min(limit,list.size)
                repeat(n){ action(list[(it.toLong()*list.lastIndex/max(1,n-1)).toInt()]) }
            }
            sample(model.visits,40){ if(it.placeName!="Private place") add(it.location) }
            sample(model.segments,24){ seg ->
                if(!seg.isRecordingGap && seg.effectiveMode!=TransportMode.AIRPLANE)
                    sample(seg.simplifiedPoints,4,::add)
            }
            val sights=anchors.values.flatMap { point ->
                WorldPlaces.nearby(point,4500.0).asSequence().filter { it.salience>=6 }
                    .sortedByDescending { it.salience }.take(4).map {
                        PlaceAtlas.Sign(it.point,it.name,PlaceAtlas.LANDMARK)
                    }.toList()
            }.distinct()
            return RegionalNames(atlas,sights,VisitLandmarks.prepare(context,model.visits))
        }
    }
}

/** The padded query is quantised by zoom and centre; the same camera returns the
 * same candidates after seeking. Limit alternates per feature and per visible class. */
internal class SignWindow {
    private class Ranked(val sign: PlaceAtlas.Sign, val distance: Double)
    // A display hint only. Keep the original distance-ordered result intact for every caller.
    var lakeAnchor: PlaceAtlas.Sign? = null
        private set

    private fun dominantLake(ranked: List<Ranked>, radius: Double): PlaceAtlas.Sign? {
        val counts = HashMap<String, Int>()
        var largest = 7
        var name: String? = null
        for (candidate in ranked) {
            val sign = candidate.sign
            if (sign.kind != PlaceAtlas.LAKE) continue
            val n = (counts[sign.name] ?: 0) + 1
            counts[sign.name] = n
            if (n > largest) {
                largest = n
                name = sign.name
            }
        }
        if (name == null) return null
        // Skip the first shoreline samples, keeping the label close to the camera.
        var remaining = min(14,largest/4)
        var result: PlaceAtlas.Sign? = null
        for (candidate in ranked) {
            if (candidate.distance > radius*.85) break
            val sign = candidate.sign
            if (sign.kind == PlaceAtlas.LAKE && sign.name == name) {
                result = sign
                if (remaining-- == 0) break
            }
        }
        return result
    }

    private var source:RegionalNames?=null
    private var last:Triple<Int,Int,Int>?=null
    private var choices=emptyList<PlaceAtlas.Sign>()
    fun around(names:RegionalNames, center:GeoPoint, lat:Double, lon:Double):List<PlaceAtlas.Sign> {
        val span=max(lat,lon)
        if(span>1.7 || span<=0) {
            last=null
            lakeAnchor=null
            return emptyList()
        }
        val level=ceil(log2(span.coerceAtLeast(.02))).toInt()
        val step=2.0.pow(level)*.25
        val cell=Triple(level,(center.latitude/step).roundToInt(),(center.longitude/step).roundToInt())
        if(source===names && cell==last) return choices
        val focus=GeoPoint((cell.second*step).coerceIn(-90.0,90.0),(cell.third*step).coerceIn(-180.0,180.0))
        val radius=step*4.6
        val dxScale=cos(Math.toRadians(focus.latitude)).coerceAtLeast(.03)
        fun distance(s:PlaceAtlas.Sign)=abs(s.point.latitude-focus.latitude)+
            abs(Math.IEEEremainder(s.point.longitude-focus.longitude,360.0))*dxScale
        // Sort stably as before, but calculate the wrapped geographic distance
        // only once per anchor. A road may contribute many nearby anchors.
        val points = names.atlas.query(focus, radius, radius, includeRoads = level <= -2)
        val ranked = ArrayList<Ranked>(points.size)
        for (sign in points) ranked.add(Ranked(sign, distance(sign)))
        if (level <= -1) for (site in names.sites) {
            val d = distance(site)
            if (d < radius) ranked.add(Ranked(site, d))
        }
        ranked.sortWith { a, b -> a.distance.compareTo(b.distance) }
        // A large lake can extend far past the camera. Prefer one real interior sample
        // of the best represented lake before small shoreline features use both slots.
        // This runs once per cached cell. Never label an inferred centroid as water.
        lakeAnchor = if (level >= -2) dominantLake(ranked, radius) else null
        val selected = HashMap<String, Int>()
        choices = buildList {
            for (candidate in ranked) {
                val sign = candidate.sign
                val count = selected[sign.name] ?: 0
                if (count >= 4) continue
                add(sign)
                selected[sign.name] = count + 1
                if (size == 60) break
            }
        }
        source=names; last=cell
        return choices
    }
}

/** Try both sides and both vertical positions. A candidate must still pass the
 * exact same clipping, HUD, vehicle, route and photo checks. */
internal inline fun alternateLabel(x:Float,y:Float,w:Float,h:Float,u:Float,
    free:(Float,Float,Float,Float)->Boolean):Boolean {
    val mid=y-h*.5f
    val left=x-w+7*u
    val centered=x-w*.5f
    val above=y-h-4*u
    val below=y+4*u
    return free(left,mid,left+w,mid+h) || free(centered,above,centered+w,above+h) ||
        free(centered,below,centered+w,below+h)
}

/** Keep the actual car clear. Shift text only, never invent a new dot for a town. */
internal inline fun besideVehicle(car: android.graphics.RectF, x:Float, y:Float, w:Float, h:Float, u:Float,
    free:(Float,Float,Float,Float)->Boolean):Boolean {
    val left=x-w*.5f
    val top=y-h*.5f
    val above=car.top-5*u
    val below=car.bottom+5*u
    val east=car.right+6*u
    val west=car.left-6*u
    return (y-car.top <= 36*u && free(left,above-h,left+w,above)) ||
        (car.bottom-y <= 36*u && free(left,below,left+w,below+h)) ||
        (car.right-x <= 36*u && free(east,top,east+w,top+h)) ||
        (x-car.left <= 36*u && free(west-w,top,west,top+h))
}
