package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.MovementSegment
import com.traveler.core.terrain.SharedRouteGeometry

/** Per match pass. Drawing and assignment share rejection rules, original GPS is never mutated. */
internal class RouteMatchIndex(private val leg: MovementSegment) {
    private val fixes = SharedRouteGeometry.fixes(leg)
    // Preserve bends in real fixes even when a low-zoom display path has fewer vertices.
    private val points = if (fixes.size > 2) fixes.map { it.coordinate }
        else SharedRouteGeometry.path(leg, fixes)
    private val index = com.traveler.engine.PathIndex(points, SphericalMetric)
    fun near(photo: GeoPoint, limit: Double) = index.near(photo, limit)

    fun at(time: Long): GeoPoint {
        if (fixes.size >= 2) {
            val i = fixes.binarySearchBy(time) { it.timestampEpochMs }
            if (i >= 0) return fixes[i].coordinate
            val b = -i-1
            if (b in 1 until fixes.size) {
                val left = fixes[b-1]
                val right = fixes[b]
                return GeodesicUtils.interpolate(left.coordinate, right.coordinate,
                    (time-left.timestampEpochMs).toDouble() / (right.timestampEpochMs-left.timestampEpochMs))
            }
        }
        val fraction = ((time-leg.startTimestampEpochMs).toDouble() /
            (leg.endTimestampEpochMs-leg.startTimestampEpochMs).coerceAtLeast(1)).coerceIn(0.0,1.0)
        return index.atFraction(fraction)
    }

    private object SphericalMetric : com.traveler.engine.PathIndex.Metric<GeoPoint> {
        override fun distance(a: GeoPoint, b: GeoPoint) = GeodesicUtils.distanceMeters(a, b)
        override fun edge(query: GeoPoint, a: GeoPoint, b: GeoPoint) =
            GeodesicUtils.distancePointToSegmentMeters(query, a, b)
        override fun interpolate(a: GeoPoint, b: GeoPoint, fraction: Double) =
            GeodesicUtils.interpolate(a, b, fraction)
    }
}
