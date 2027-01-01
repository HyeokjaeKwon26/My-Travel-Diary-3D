package com.traveler.feature.map.environment

import com.traveler.core.common.geo.*
import com.traveler.core.model.*
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.feature.map.environment.GeoDetail.Key
import com.traveler.feature.map.renderer.TravelMapRenderModel
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

/** A local display correction, never a rewrite of GPS, duration, media or stored distance.
 * No routing between fixes. Require a straight observed run, a compatible transport
 * class, a close and unique projection, and a plausible direction on both sides. */
internal object RouteAlignment {
    private val driving=setOf("motorway","trunk","primary","secondary","tertiary","minor","residential","unclassified","living_street","service","busway")
    private val walking=setOf("path","pedestrian","track","living_street")
    internal fun compatible(mode:TransportMode,kind:String)=when(mode) {
        TransportMode.CAR,TransportMode.BUS -> kind in driving
        TransportMode.TRAIN,TransportMode.SUBWAY -> kind=="rail" || kind=="transit"
        TransportMode.WALK,TransportMode.RUN -> kind in walking
        TransportMode.BICYCLE -> kind in walking || kind=="minor" || kind=="residential"
        TransportMode.FERRY -> kind=="ferry"
        else -> false
    }

    internal data class Edge(val kind:String,val x:Double,val y:Double,val u:Double,val v:Double)
    private class Grid {
        private val cells=HashMap<Int,MutableList<Edge>>()
        private var remaining=48000
        fun add(kind:String,x:Double,y:Double,u:Double,v:Double) {
            val edge=Edge(kind,x,y,u,v)
            for(i in max(0,floor(min(x,u)*32-.48).toInt())..min(31,floor(max(x,u)*32+.48).toInt()))
                for(j in max(0,floor(min(y,v)*32-.48).toInt())..min(31,floor(max(y,v)*32+.48).toInt())) {
                    require(--remaining>=0)
                    cells.getOrPut(j*32+i) { mutableListOf() }.add(edge)
                }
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
        var reads=0
        var budget=40000
        fun load(k:Key):Grid {
            cache[k]?.let { return it }
            val file=File(root,k.name)
            val result=try {
                Grid().also { grid ->
                    if((pinnedKeys==null || k.name in pinnedKeys) && file.length() in 1L..GeoDetail.LIMIT.toLong() && reads++<24)
                        VectorInk.lines(file.readBytes(),grid::add)
                }
            } catch (_:Exception) { Grid() }
            if(cache.size>=4)cache.remove(cache.keys.first())
            cache[k]=result
            return result
        }
        var changed=false
        val corrected=model.segments.map { leg ->
            ensureActive()
            val mode=leg.effectiveMode
            if(budget<=0 || leg.isUserOverride || leg.userOverrideMode!=null || leg.isRecordingGap ||
                mode==TransportMode.UNKNOWN || mode==TransportMode.AIRPLANE ||
                leg.geometryProvenance !in setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED) ||
                leg.rawPoints.any { it.source==LocationSource.MANUAL_USER } ||
                max(leg.rawPoints.size,leg.simplifiedPoints.size)<3) return@map leg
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
            if(copy==null)leg else {
                changed=true
                leg.copy(simplifiedPoints=copy)
            }
        }
        if(changed)model.copy(segments=corrected) else model
    }
}
