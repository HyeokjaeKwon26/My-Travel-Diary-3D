package com.traveler.core.timeline

import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.model.*

/** A bend or a reversal is not an error. Only a short isolated excursion with
 * two implausible speeds and a credible bypass can be suppressed. */
internal object MotionGuard {
    fun filter(points:List<LocationPoint>,mode:TransportMode):List<LocationPoint> {
        if(points.size<3 || points.any { it.source==LocationSource.MANUAL_USER })return points
        val speed=when(mode) {
            TransportMode.WALK, TransportMode.RUN -> 15.0
            TransportMode.BICYCLE -> 32.0
            TransportMode.FERRY -> 40.0
            TransportMode.CAR,TransportMode.BUS -> 85.0
            TransportMode.AIRPLANE -> 400.0
            else -> 125.0
        }
        val floor=when(mode) {
            TransportMode.AIRPLANE,TransportMode.UNKNOWN -> 1000.0
            TransportMode.WALK,TransportMode.RUN -> 90.0
            else -> 185.0
        }
        fun error(p:LocationPoint)=(p.coordinate.accuracyMeters ?: 20f).coerceAtLeast(5f)
        val suspect=BooleanArray(points.size)
        for(i in 1 until points.lastIndex) {
            val a=points[i-1];val p=points[i];val b=points[i+1]
            val t=(p.timestampEpochMs-a.timestampEpochMs)/1000.0
            val u=(b.timestampEpochMs-p.timestampEpochMs)/1000.0
            if(t !in .001..90.0 || u !in .001..90.0)continue
            val left=distanceMeters(a.coordinate,p.coordinate)
            if(left<=maxOf(floor,t*speed+error(a)+error(p)))continue
            val right=distanceMeters(p.coordinate,b.coordinate)
            if(right<=maxOf(floor,u*speed+error(b)+error(p)))continue
            val bypass=distanceMeters(a.coordinate,b.coordinate)
            suspect[i]=bypass<=minOf(.45*minOf(left,right),speed*(t+u)+error(a)+error(b),500.0)
        }
        // An alternating series has no unique outlier.
        return if(suspect.none { it })points else points.filterIndexed { i,_ ->
            !suspect[i] || suspect[i-1] || suspect[i+1]
        }
    }
}
