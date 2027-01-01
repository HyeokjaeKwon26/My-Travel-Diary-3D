package com.traveler.core.timeline

import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.model.*
import kotlin.math.abs

/** A fix is evidence for a leg only inside its own time interval. Never infer a stop from radio noise. */
internal class TimelineSignals(points: List<LocationPoint>, private val radio: Set<String>) {
    private val sorted = points.sortedBy { it.timestampEpochMs }
    data class Result(val points: List<LocationPoint>, val corrected: Boolean = false)

    private fun lower(t: Long): Int {
        var a = 0
        var b = sorted.size
        while (a < b) {
            val m = (a + b) ushr 1
            if (sorted[m].timestampEpochMs < t) a = m + 1 else b = m
        }
        return a
    }

    fun refine(input: List<LocationPoint>, start: Long, end: Long, mode: TransportMode): Result {
        val result=merge(input,start,end,mode)
        if(mode==TransportMode.AIRPLANE)return result
        val clean=MotionGuard.filter(result.points,mode)
        return if(clean.size==result.points.size)result else Result(clean,true)
    }

    private fun merge(input:List<LocationPoint>,start:Long,end:Long,mode:TransportMode):Result {
        if (end <= start || sorted.isEmpty() || mode == TransportMode.AIRPLANE) return Result(input)
        val samples = sorted.subList(lower(start), lower(end))
        val gps = samples.filter { it.timestampEpochMs > start && it.source == LocationSource.DEVICE_SENSOR &&
            (it.coordinate.accuracyMeters ?: Float.MAX_VALUE) in 0f..35f }
            .sortedWith(compareBy<LocationPoint> { it.timestampEpochMs }.thenBy { it.coordinate.accuracyMeters })
            .distinctBy { it.timestampEpochMs }
        if (gps.size < 2) return Result(input)
        val left = input.firstOrNull { it.timestampEpochMs == start }
        val right = input.lastOrNull { it.timestampEpochMs == end }
        val speed = when (mode) {
            TransportMode.FERRY -> 24.0
            TransportMode.WALK, TransportMode.RUN, TransportMode.BICYCLE -> 14.0
            TransportMode.CAR, TransportMode.BUS -> 65.0
            else -> 115.0
        }
        fun distance(a: LocationPoint, b: LocationPoint) = distanceMeters(a.coordinate,b.coordinate)
        fun possible(a: LocationPoint,b: LocationPoint) =
            distance(a,b) <= 90.0 + speed * abs(b.timestampEpochMs - a.timestampEpochMs) / 1000.0
        // A single GPS fix can itself be bad. Reject isolated jumps before evaluating weaker fixes.
        val anchors = listOfNotNull(left) + gps + listOfNotNull(right)
        val good = anchors.filterIndexed { i, p ->
            i == 0 || i == anchors.lastIndex || possible(anchors[i-1],p) || possible(p,anchors[i+1]) ||
                !possible(anchors[i-1],anchors[i+1])
        }
        if (good.count { it.source == LocationSource.DEVICE_SENSOR } < 2) return Result(input)
        val weak = samples.filter { it.id in radio }
        var corrected = false
        val retained = input.filter { point ->
            val t = point.timestampEpochMs
            if (t <= start || t >= end) return@filter true
            val index = good.binarySearchBy(t) { it.timestampEpochMs }
            val next = if (index >= 0) index else -index - 1
            val before = good.getOrNull(next - 1)
            val after = good.getOrNull(next)
            val nearest = listOfNotNull(before,after).minByOrNull { abs(it.timestampEpochMs-t) }
            // The summary often rounds the same GPS observation to a whole minute.
            if (nearest != null && abs(nearest.timestampEpochMs-t) <= 65000 && distance(point,nearest) < 15.0)
                return@filter false
            if (before == null || after == null || !possible(before,after)) return@filter true
            val excess = distance(before,point) + distance(point,after) - distance(before,after)
            val jump = !possible(before,point) || !possible(point,after)
            val fromRadio = excess > 900.0 && weak.any {
                abs(it.timestampEpochMs-t) <= 65000 && distance(point,it) <= 30.0
            }
            val unsupported = excess > 900.0 && (jump || fromRadio && excess > 2500.0 &&
                after.timestampEpochMs - before.timestampEpochMs <= 420000 &&
                distance(before,after) < excess * .3)
            if (unsupported) corrected = true
            !unsupported
        }
        // Keep semantic observations where no reliable GPS corroboration is available.
        val merged = (retained + good.filter { it.source == LocationSource.DEVICE_SENSOR })
            .sortedBy { it.timestampEpochMs }.distinctBy { it.timestampEpochMs }
        return Result(merged, corrected)
    }
}
