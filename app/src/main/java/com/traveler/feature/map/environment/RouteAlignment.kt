package com.traveler.feature.map.environment

import com.traveler.core.common.geo.*
import com.traveler.core.model.*
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.feature.map.environment.GeoDetail.Key
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.environment.NetworkPath.Point
import com.traveler.feature.map.environment.NetworkPath.Link
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

/** A local display correction, never a rewrite of GPS, duration, media or stored distance.
 * Keep the fix sequence and endpoints. A missing or ambiguous corridor stays observed. */
internal object RouteAlignment {
    private val driving=setOf("motorway","trunk","primary","secondary","tertiary","minor","residential","unclassified","living_street","service","busway")
    private val walking=setOf("path","pedestrian","track","living_street")
    internal fun compatible(mode:TransportMode,kind:String)=when(mode) {
        TransportMode.CAR -> kind in driving && kind!="busway"
        TransportMode.BUS -> kind in driving
        TransportMode.TRAIN -> kind=="rail" || kind=="light_rail"
        TransportMode.SUBWAY -> kind=="transit" || kind=="subway" || kind=="rail"
        TransportMode.WALK,TransportMode.RUN -> kind in walking
        TransportMode.BICYCLE -> kind=="cycleway" || kind in walking || kind=="minor" || kind=="residential"
        TransportMode.FERRY -> kind=="ferry"
        else -> false
    }

    internal data class Edge(val kind:String,val x:Double,val y:Double,val u:Double,val v:Double,val grade:String="",val direction:Int=0)
    private class Grid {
        private val cells=HashMap<Int,MutableList<Edge>>()
        private var remaining=48000
        fun add(kind:String,x:Double,y:Double,u:Double,v:Double,grade:String,direction:Int) {
            val edge=Edge(kind,x,y,u,v,grade,direction)
            for(i in max(0,floor(min(x,u)*32-.48).toInt())..min(31,floor(max(x,u)*32+.48).toInt()))
                for(j in max(0,floor(min(y,v)*32-.48).toInt())..min(31,floor(max(y,v)*32+.48).toInt())) {
                    require(--remaining>=0)
                    cells.getOrPut(j*32+i) { mutableListOf() }.add(edge)
                }
        }
        fun near(x:Double,y:Double,u:Double,v:Double,margin:Double,mode:TransportMode):Set<Edge>? {
            val nearby=linkedSetOf<Edge>()
            fun cell(p:Double)=floor(p*32).toInt().coerceIn(0,31)
            for(i in cell(min(x,u)-margin)..cell(max(x,u)+margin))
                for(j in cell(min(y,v)-margin)..cell(max(y,v)+margin))
                    for(e in cells[j*32+i].orEmpty()) {
                        if(compatible(mode,e.kind))nearby.add(e)
                        if(nearby.size>2400)return null
                    }
            return nearby
        }
        fun at(x:Double,y:Double)=cells[floor(y*32).toInt()*32+floor(x*32).toInt()].orEmpty()
    }

    internal fun project(mode:TransportMode,x:Double,y:Double,bx:Double,by:Double,ax:Double,ay:Double,
                         metres:Double,edges:List<Edge>):Pair<Double,Double>? {
        val before=hypot(bx,by)
        val after=hypot(ax,ay)
        val limit=when(mode) {
            TransportMode.WALK,TransportMode.RUN,TransportMode.BICYCLE -> 6.0
            TransportMode.FERRY -> 15.0
            else -> 10.0
        }
        if(before*metres !in 6.0..250.0 || after*metres !in 6.0..250.0 ||
            (bx*ax+by*ay)<.91*before*after || edges.size>1200) return null
        var best=Double.POSITIVE_INFINITY
        var sx=0.0;var sy=0.0
        var second=Double.POSITIVE_INFINITY
        for(e in edges) {
            if(!compatible(mode,e.kind))continue
            val dx=e.u-e.x;val dy=e.v-e.y
            val len=hypot(dx,dy)
            if(mode!=TransportMode.WALK && mode!=TransportMode.RUN && e.direction*(bx*dx+by*dy)<0)continue
            if(len*metres<2.0 || abs(bx*dx+by*dy)<.95*before*len ||
               abs(ax*dx+ay*dy)<.95*after*len) continue
            val fraction=((x-e.x)*dx+(y-e.y)*dy)/(len*len)
            if(fraction !in .0..1.0)continue
            val px=e.x+dx*fraction;val py=e.y+dy*fraction
            val d=hypot(px-x,py-y)*metres
            if(d>limit+4)continue
            val separate=hypot(px-sx,py-sy)*metres>1.0
            if(d<best) {
                if(separate)second=best
                best=d;sx=px;sy=py
            } else if(separate)second=min(second,d)
        }
        if(best !in 1.0..limit || second-best<3.0 || best>.24*min(before,after)*metres)return null
        return sx to sy
    }

    suspend fun apply(model:TravelMapRenderModel,root:File, pinnedKeys:Set<String>?=null):TravelMapRenderModel = withContext(Dispatchers.IO) {
        if(!root.isDirectory) return@withContext model
        val cache=linkedMapOf<Key,Grid>()
        val absent=Grid()
        val available=pinnedKeys ?: root.list()?.toHashSet() ?: return@withContext model
        if(available.none { it.startsWith("13-") })return@withContext model
        var reads=0
        var budget=40000
        fun load(k:Key):Grid {
            if(k.name !in available)return absent
            cache[k]?.let { return it }
            val file=File(root,k.name)
            val result=try {
                Grid().also { grid ->
                    if(file.length() in 1L..GeoDetail.LIMIT.toLong() && reads++<192)
                        VectorInk.network(file.readBytes(),grid::add)
                }
            } catch (_:Exception) { Grid() }
            if(cache.size>=4)cache.remove(cache.keys.first())
            cache[k]=result
            return result
        }
        var pairs=6000
        var vertices=32000
        // Work in a shared local Mercator plane. For border crossings join only
        // exact shared vertices, never a pair of close-looking clipped ends.
        fun bend(a:GeoPoint,b:GeoPoint,mode:TransportMode):List<GeoPoint> {
            val spec=TravelCorridor.forMode(mode) ?: return emptyList()
            if(pairs<=0 || vertices<=0 || abs(a.latitude)>75 || abs(b.latitude)>75 ||
                (a.accuracyMeters ?: 12f)>40f || (b.accuracyMeters ?: 12f)>40f)return emptyList()
            val key=RoutePack.key(a,13)
            val dest=RoutePack.key(b,13)
            val scale=40075016.686*cos(Math.toRadians(a.latitude))/8192
            val start=WebMercator.project(a)
            val end=WebMercator.project(b)
            val x=start.x*8192-key.x;val y=start.y*8192-key.y
            val u=x+Math.IEEEremainder(end.x-start.x,1.0)*8192
            val v=end.y*8192-key.y
            val chord=hypot(x-u,y-v)*scale
            if(chord !in 12.0..spec.span)return emptyList()
            pairs--
            val links=linkedSetOf<Link>()
            val margin=(min(.42*chord,spec.extra)+spec.snap)/scale
            for(k in if(key==dest)listOf(key) else listOf(key,dest)) {
                val dx=Math.IEEEremainder((k.x-key.x).toDouble(),8192.0)
                val dy=k.y-key.y
                val edges=load(k).near(x-dx,y-dy,u-dx,v-dy,margin,mode)
                if(edges.isNullOrEmpty())return emptyList()
                for(e in edges) {
                    links.add(Link(Point((e.x+dx)*scale,(e.y+dy)*scale),
                        Point((e.u+dx)*scale,(e.v+dy)*scale),e.kind,e.grade,e.direction))
                }
            }
            val p=Point(x*scale,y*scale)
            val q=Point(u*scale,v*scale)
            val nodes=NetworkPath.connect(mode,p,q,links.toList()) ?: return emptyList()
            if(nodes.size<=2 || nodes.size>vertices)return emptyList()
            val inner=nodes.subList(1,nodes.lastIndex).filter {
                it.distance(p)>nodes.first().distance(p)+1 && it.distance(q)>nodes.last().distance(q)+1
            }
            if(inner.none { abs((it.x-p.x)*(q.y-p.y)-(it.y-p.y)*(q.x-p.x))>chord*1.5 })return emptyList()
            vertices-=inner.size
            return inner.map {
                WebMercator.unproject(WorldPoint((key.x+it.x/scale)/8192,(key.y+it.y/scale)/8192))
            }
        }
        var changed=false
        val corrected=model.playbackSegments.map { leg ->
            ensureActive()
            val mode=leg.effectiveMode
            if(budget<=0 || leg.isUserOverride || leg.userOverrideMode!=null || leg.isRecordingGap ||
                mode==TransportMode.UNKNOWN || mode==TransportMode.AIRPLANE ||
                leg.geometryProvenance !in setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED) ||
                leg.rawPoints.any { it.source==LocationSource.MANUAL_USER } ||
                max(leg.rawPoints.size,leg.simplifiedPoints.size)<2) return@map leg
            val path=SharedRouteGeometry.path(leg)
            var copy:MutableList<GeoPoint>?=null
            for(i in 1 until path.lastIndex) {
                if(--budget<0)break
                if(i%128==0)ensureActive()
                val p=path[i]
                if(abs(p.latitude)>75 || (p.accuracyMeters ?: 12f)>40f)continue
                val key=RoutePack.key(p,13)
                val pos=WebMercator.project(p)
                val x=pos.x*8192-key.x;val y=pos.y*8192-key.y
                if(x !in .018..0.982 || y !in .018..0.982) continue
                val edges=load(key).at(x,y)
                if(edges.isEmpty())continue
                val prev=WebMercator.project(path[i-1]);val next=WebMercator.project(path[i+1])
                val scale=40075016.686*cos(Math.toRadians(p.latitude))/8192
                val hit=project(mode,x,y,(pos.x-prev.x)*8192,(pos.y-prev.y)*8192,
                    (next.x-pos.x)*8192,(next.y-pos.y)*8192,scale,edges) ?: continue
                val point=WebMercator.unproject(WorldPoint((key.x+hit.first)/8192,(key.y+hit.second)/8192))
                if(copy==null)copy=path.toMutableList()
                copy[i]=p.copy(latitude=point.latitude,longitude=point.longitude)
            }
            val observed=copy ?: path
            var expanded:MutableList<GeoPoint>?=null
            for(i in 1 until observed.size) {
                if(i%64==0)ensureActive()
                val extra=bend(observed[i-1],observed[i],mode)
                if(extra.isNotEmpty()) {
                    if(expanded==null)expanded=observed.subList(0,i).toMutableList()
                    expanded.addAll(extra)
                }
                expanded?.add(observed[i])
                if(pairs<=0 || vertices<=0) {
                    expanded?.addAll(observed.subList(i+1,observed.size))
                    break
                }
            }
            if(expanded!=null)copy=expanded
            if(copy==null)leg else {
                changed=true
                leg.copy(simplifiedPoints=copy)
            }
        }
        if(changed)model.copy(segments=corrected) else model
    }
}
