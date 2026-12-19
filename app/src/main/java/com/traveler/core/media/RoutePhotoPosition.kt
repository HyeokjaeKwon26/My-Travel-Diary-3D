package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.terrain.SharedRouteGeometry
import com.traveler.core.model.*
import kotlin.math.*

/** Distances use the same horizontal path as the moving marker. Never edit the recorded GPS. */
internal class RoutePhotoPosition(private val segment: MovementSegment) {
    private val path = SharedRouteGeometry.path(segment)
    private fun lengths(points: List<GeoPoint>) = DoubleArray(points.size).also { result ->
        for (i in 1 until points.size)
            result[i] = result[i-1] + GeodesicUtils.distanceMeters(points[i-1], points[i])
    }
    private val meters = lengths(path)
    private val total = meters.lastOrNull() ?: 0.0
    private val fixes = SharedRouteGeometry.fixes(segment).asSequence()
        .filter { it.timestampEpochMs in segment.startTimestampEpochMs..segment.endTimestampEpochMs }
        .sortedBy { it.timestampEpochMs }.distinctBy { it.timestampEpochMs }.toMutableList().apply {
            if (isNotEmpty()) {
                if (first().timestampEpochMs > segment.startTimestampEpochMs)
                    add(0, LocationPoint("start", segment.startTimestampEpochMs, segment.startPoint))
                if (last().timestampEpochMs < segment.endTimestampEpochMs)
                    add(LocationPoint("end", segment.endTimestampEpochMs, segment.endPoint))
            }
        }
    private val observed = lengths(fixes.map { it.coordinate })

    private fun estimate(time: Long): Double {
        val distance = observed.lastOrNull() ?: 0.0
        if (distance > 0 && distance.isFinite() && (total <= 0 || distance < total * 2)) {
            val i = fixes.binarySearchBy(time) { it.timestampEpochMs }
            if (i >= 0) return observed[i] / distance
            val right = (-i - 1).coerceIn(1, fixes.lastIndex)
            val a = fixes[right-1].timestampEpochMs
            val mix = (time-a).toDouble() / (fixes[right].timestampEpochMs-a)
            return ((observed[right-1] + mix * (observed[right]-observed[right-1])) / distance).coerceIn(0.0, 1.0)
        }
        return ((time-segment.startTimestampEpochMs).toDouble() /
            max(1L, segment.endTimestampEpochMs-segment.startTimestampEpochMs)).coerceIn(0.0,1.0)
    }

    private fun wrap(angle: Double) = (angle + 540.0) % 360.0 - 180.0

    private fun snap(point: GeoPoint, expected: Double): Double? {
        if (total <= 0.0) return null
        val scale = cos(Math.toRadians(point.latitude))
        var best = Double.POSITIVE_INFINITY
        var answer: Double? = null
        for (i in 1 until path.size) {
            val a = path[i-1]
            val b = path[i]
            val dx = wrap(b.longitude-a.longitude) * scale
            val dy = b.latitude-a.latitude
            val x = wrap(point.longitude-a.longitude) * scale
            val y = point.latitude-a.latitude
            val norm = dx*dx + dy*dy
            if (norm < 1e-18) continue
            val t = ((x*dx + y*dy)/norm).coerceIn(0.0,1.0)
            val offset = hypot(x-t*dx, y-t*dy) * 111195.0
            if (offset > min(1500.0, max(80.0, total*.05))) continue
            val fraction = (meters[i-1] + t * (meters[i]-meters[i-1])) / total
            // The same road can be traversed twice. Time breaks spatial ties.
            val cost = offset + 35 * abs(fraction-expected)
            if (cost < best) {
                answer = fraction.coerceIn(0.0,1.0)
                best = cost
            }
        }
        return answer
    }

    fun locate(ordered: List<PhotoStoryMoment>): List<PhotoStoryMoment> {
        val clock = ordered.map { estimate(it.effectiveStoryTimestampEpochMs) }
        val gps = ordered.mapIndexed { i, moment ->
            moment.photoCoordinate?.takeIf { moment.photo.locationConfidence == LocationConfidenceLevel.GPS_EXACT }
                ?.let { snap(it, clock[i]) }
        }
        // Discard contradictory fixes, then interpolate missing positions between trusted neighbours.
        val valid = gps.indices.filter { gps[it] != null }
        val conflicts = valid.zipWithNext().filter { (a,b) -> gps[a]!! > gps[b]!! + .015 }
            .flatMap { listOf(it.first,it.second) }.toSet()
        val anchors = valid.filterNot { it in conflicts }
        var next = 0
        var previous = 0.0
        return ordered.mapIndexed { i, moment ->
            val left = anchors.getOrNull(next-1)
            val right = anchors.getOrNull(next)
            val start = left?.let { gps[it]!! } ?: 0.0
            val end = right?.let { gps[it]!! } ?: 1.0
            val a = left?.let { clock[it] } ?: 0.0
            val b = right?.let { clock[it] } ?: 1.0
            val exact = i == right
            val fraction = if (exact) {
                next++
                end
            } else start + (end-start) * ((clock[i]-a)/max(1e-12,b-a)).coerceIn(0.0,1.0)
            previous = max(previous, fraction).coerceIn(0.0,1.0)
            val target = previous * total
            val idx = meters.binarySearch(target)
            val at = when {
                path.isEmpty() -> segment.startPoint
                idx >= 0 -> path[idx]
                path.size < 2 -> path.first()
                else -> {
                    val j = (-idx-1).coerceIn(1,path.lastIndex)
                    GeodesicUtils.interpolate(path[j-1], path[j],
                        ((target-meters[j-1])/max(1e-9,meters[j]-meters[j-1])).coerceIn(0.0,1.0))
                }
            }
            moment.copy(routeFraction=previous, playbackAnchorLocation=at,
                reasons=listOf(if (exact) "gps" else "estimated"))
        }
    }
}
