package com.traveler.core.timeline

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.DouglasPeucker
import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.common.geo.GeodesicUtils.interpolate
import com.traveler.core.common.geo.GeodesicUtils.pathDistanceMeters
import com.traveler.core.model.*

/** Recover a return sailing misclassified as one long walk. A bridge alone is not evidence. */
internal object WaterCrossings {
    fun resolve(legs:List<MovementSegment>, water:(GeoPoint)->Boolean?):List<MovementSegment> {
        if (legs.none { it.effectiveMode == TransportMode.FERRY }) return legs
        return legs.flatMapIndexed { i,leg ->
            val inbound=legs.getOrNull(i-1)
            if (inbound?.effectiveMode != TransportMode.FERRY || leg.effectiveMode !in setOf(TransportMode.WALK,TransportMode.UNKNOWN) ||
                leg.isUserOverride || leg.userOverrideMode!=null || leg.transport.isUserOverride ||
                leg.startTimestampEpochMs-inbound.endTimestampEpochMs !in 0..21600000L ||
                distanceMeters(inbound.endPoint,leg.startPoint)>500 || leg.distanceMeters<600.0) listOf(leg)
            else split(leg,water)
        }
    }

    private fun split(leg:MovementSegment,water:(GeoPoint)->Boolean?):List<MovementSegment> {
        val points=leg.rawPoints.sortedBy { it.timestampEpochMs }.distinctBy { it.timestampEpochMs }
        if (points.size<4) return listOf(leg)
        var wetMetres=0.0
        var sailing=0.0
        var wetFixes=0
        var end=-1
        for (i in 1..points.lastIndex) {
            val a=points[i-1];val b=points[i]
            val d=distanceMeters(a.coordinate,b.coordinate)
            if(d<4.0) continue
            val secs=(b.timestampEpochMs-a.timestampEpochMs)/1000.0
            if (secs<=0 || secs>480 || d/ secs>23 || d>4500) break
            val count=kotlin.math.ceil(d/70).toInt().coerceIn(2,64)
            var wet=0
            for (j in 0 until count) {
                val p=interpolate(a.coordinate,b.coordinate,(j+.5)/count)
                if(water(p)==true) wet++
            }
            if(wet*2<count) {
                if(wetMetres>0.0 || i>2 || d>200) break
                continue
            }
            val span=d*wet/count
            wetMetres+=span
            if (d/secs>=3.0) sailing+=span
            if(water(b.coordinate)==true) wetFixes++
            end=i
        }
        if(end<2 || wetMetres<650 || wetFixes<2 || sailing<450) return listOf(leg)
        // At a quay a short final sample often straddles the shoreline. Never
        // start walking at the last fix out in the harbour when a landing is recorded.
        if (end < points.lastIndex && water(points[end].coordinate) == true) {
            val landing = points[end+1]
            if (water(landing.coordinate) != false ||
                distanceMeters(points[end].coordinate,landing.coordinate) > 260 ||
                landing.timestampEpochMs - points[end].timestampEpochMs > 240000) return listOf(leg)
            end++
        }
        fun piece(part:List<LocationPoint>,mode:TransportMode,id:String):MovementSegment {
            val line=part.map { it.coordinate }
            val t0=part.first().timestampEpochMs
            val t1=part.last().timestampEpochMs
            return leg.copy(id=id,startTimestampEpochMs=t0,endTimestampEpochMs=t1,
                startPoint=line.first(),endPoint=line.last(),durationMillis=t1-t0,rawPoints=part,
                distanceMeters=pathDistanceMeters(line),simplifiedPoints=DouglasPeucker.simplify(line,12.0),
                transport=TransportPrediction(mode,.84f,if(mode==TransportMode.FERRY) "항구와 수상 이동 기록" else "하선 이후 이동 기록"))
        }
        if(end==points.lastIndex) return listOf(piece(points,TransportMode.FERRY,leg.id))
        return listOf(piece(points.take(end+1),TransportMode.FERRY,leg.id),
            piece(points.drop(end),leg.effectiveMode,leg.id+"_land"))
    }
}
