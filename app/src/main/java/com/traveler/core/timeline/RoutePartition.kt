package com.traveler.core.timeline

import com.traveler.core.common.geo.*
import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.model.*
import kotlin.math.*

/** Partition once at a segment, never replay a vertex from the other side of a stop. */
internal object RoutePartition {
    fun split(path:List<GeoPoint>, stop:GeoPoint, timeFraction:Double): Pair<List<GeoPoint>,List<GeoPoint>> {
        if (path.isEmpty()) return listOf(stop) to listOf(stop)
        if (path.size < 3) return listOf(path.first(),stop) to listOf(stop,path.last())
        val distances=DoubleArray(path.size)
        for (i in 1..path.lastIndex) distances[i]=distances[i-1]+distanceMeters(path[i-1],path[i])
        val target = timeFraction.coerceIn(0.0,1.0)*distances.last()
        val scale = cos(Math.toRadians(stop.latitude))
        var best = Double.POSITIVE_INFINITY
        var bestTimeGap = Double.POSITIVE_INFINITY
        var edge = 0
        var closest = Double.POSITIVE_INFINITY
        for(i in 0 until path.lastIndex) {
            val a=path[i]
            val b=path[i+1]
            val x=Math.IEEEremainder(a.longitude-stop.longitude,360.0)*scale
            val y=a.latitude-stop.latitude
            val dx=Math.IEEEremainder(b.longitude-a.longitude,360.0)*scale
            val dy=b.latitude-a.latitude
            val u=(-(x*dx+y*dy)/max(1e-18,dx*dx+dy*dy)).coerceIn(0.0,1.0)
            val gap=hypot(x+u*dx,y+u*dy)*111195.0
            val along=distances[i]+u*(distances[i+1]-distances[i])
            // Repeated passes through the same stop are distinguished by chronology.
            val score=gap + min(75.0,abs(target-along)*.015)
            // The bounded penalty can tie on long loops. Preserve traversal order
            // without allowing chronology to override a better spatial match.
            val timeGap = abs(target - along)
            if (score < best - 1e-6 || (abs(score - best) <= 1e-6 && timeGap < bestTimeGap)) {
                best = score
                bestTimeGap = timeGap
                edge = i
                closest = gap
            }
        }
        if (closest>3000) edge=(distances.indexOfFirst{it>=target}-1).coerceIn(0,path.lastIndex-1)
        val before=path.take(edge+1).toMutableList()
        val after=path.drop(edge+1).toMutableList()
        if (distanceMeters(before.last(),stop)>1 || before.size==1) before.add(stop) else before[before.lastIndex]=stop
        if (distanceMeters(after.first(),stop)>1 || after.size==1) after.add(0,stop) else after[0]=stop
        return before to after
    }

    /** A stale activity endpoint can point back to a previous fix even after reaching the next leg. */
    fun boundary(end:GeoPoint, next:GeoPoint?, observed:List<LocationPoint>, time:Long):GeoPoint {
        if (next==null || distanceMeters(end,next) !in 40.0..500.0) return end
        val last=observed.lastOrNull { it.timestampEpochMs<=time } ?: return end
        if(time-last.timestampEpochMs>30000 || distanceMeters(last.coordinate,next)>15) return end
        return if(observed.any { it.timestampEpochMs < last.timestampEpochMs && distanceMeters(it.coordinate,end)<15 }) next else end
    }
}
