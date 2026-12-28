package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import kotlin.math.*

/** Only disjoint visible strokes leave the filter. Never interpolate across a cut. */
internal class PublicRoute private constructor(val lines:List<Stroke>,val metres:Double,val omitted:Int) {
    data class Stroke(val x:Double,val y:Double,val endX:Double,val endY:Double)
    companion object {
        private fun valid(p:GeoPoint)=p.latitude in -90.0..90.0 && p.longitude in -180.0..180.0
        // Bound the actual straight line on the equirectangular card. Split only
        // uncertain portions. Never admit a numerically ambiguous boundary.
        internal fun clear(a:GeoPoint,b:GeoPoint,center:GeoPoint,radius:Int):Boolean {
            if (!valid(a) || !valid(b) || !valid(center) || radius<=0) return false
            val dx=Math.IEEEremainder(b.longitude-a.longitude,360.0)
            val dy=b.latitude-a.latitude
            val length=hypot(dx,dy)*112000.0
            fun outside(t:Double,half:Double,depth:Int):Boolean {
                val p=GeoPoint(a.latitude+dy*t,Math.IEEEremainder(a.longitude+dx*t,360.0))
                val d=GeodesicUtils.distanceMeters(p,center)
                if (!d.isFinite() || d<=radius) return false
                if (d>radius+length*half+1) return true
                if (depth==0 || half*length<1) return false
                return outside(t-half/2,half/2,depth-1) && outside(t+half/2,half/2,depth-1)
            }
            return abs(dx)<180 && outside(.5,.5,20)
        }
        fun build(paths:Sequence<List<GeoPoint>>,centers:List<GeoPoint>,radius:Int):PublicRoute {
            val lines=ArrayList<Stroke>()
            var distance=0.0
            var hidden=0
            var origin:GeoPoint?=null
            if (centers.isEmpty() || !centers.all(::valid)) return PublicRoute(emptyList(),0.0,0)
            for (path in paths) for (i in 1 until path.size) {
                val a=path[i-1]; val b=path[i]
                if (centers.any { !clear(a,b,it,radius) }) { hidden++; continue }
                val length=GeodesicUtils.distanceMeters(a,b)
                if (!length.isFinite() || length<.01) continue
                val start=origin ?: a.also { origin=it }
                val ratio=cos(Math.toRadians(start.latitude)).coerceAtLeast(.1)
                val x=Math.IEEEremainder(a.longitude-start.longitude,360.0)
                lines+=Stroke(x*ratio,-a.latitude,(x+Math.IEEEremainder(b.longitude-a.longitude,360.0))*ratio,-b.latitude)
                distance+=length
            }
            return PublicRoute(lines,distance,hidden)
        }
    }
}
