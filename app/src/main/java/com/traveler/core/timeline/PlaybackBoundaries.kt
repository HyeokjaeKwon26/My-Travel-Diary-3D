package com.traveler.core.timeline

import com.traveler.core.common.geo.DouglasPeucker
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.model.*

/** A Timeline activity can start at a fix copied from much later in the same drive.
 * Recover the display track only. The archive, edits, IDs, timestamps and original odometer stay intact. */
internal object PlaybackBoundaries {
    fun recover(visits: List<Visit>, legs: List<MovementSegment>): List<MovementSegment> {
        if (visits.isEmpty() || legs.isEmpty()) return legs
        val arrivals = visits.groupBy { it.startTimestampEpochMs }
        val departures = visits.groupBy { it.endTimestampEpochMs }
        var changed: MutableList<MovementSegment>? = null
        for ((i, leg) in legs.withIndex()) {
            if (leg.isUserOverride || leg.userOverrideMode != null || leg.isRecordingGap ||
                leg.effectiveMode !in roadModes || leg.rawPoints.size < 5) continue
            val a = departures[leg.startTimestampEpochMs]?.singleOrNull()
            val b = arrivals[leg.endTimestampEpochMs]?.singleOrNull()
            val first = repair(leg.rawPoints, leg.startPoint, a, leg.startTimestampEpochMs, 1)
            val last = repair(leg.rawPoints.asReversed(), leg.endPoint, b, leg.endTimestampEpochMs, -1)
            if (first == null && last == null) continue
            if (leg.rawPoints.any { it.source == LocationSource.MANUAL_USER }) continue
            val pts = leg.rawPoints.toMutableList()
            if (first != null) pts[0] = pts.first().copy(coordinate = first)
            if (last != null) pts[pts.lastIndex] = pts.last().copy(coordinate = last)
            val line = MotionGuard.filter(pts, leg.effectiveMode).map { it.coordinate }
            if (changed == null) changed = legs.toMutableList()
            val recovered = leg.copy(startPoint = first ?: leg.startPoint, endPoint = last ?: leg.endPoint,
                rawPoints = pts, simplifiedPoints = DouglasPeucker.simplify(line, 20.0))
            val distance = displayDistance(leg, recovered, first != null, last != null)
            changed[i] = if (distance == leg.distanceMeters) recovered else recovered.copy(distanceMeters = distance)
        }
        return changed ?: legs
    }

    // The segment distance may already include the missing prefix. Accept a new
    // odometer only when dense independent GPS fixes explain BOTH the missing
    // arc and the remaining recorded length. A double repair is ambiguous.
    private fun displayDistance(leg: MovementSegment, recovered: MovementSegment,
                                first: Boolean, last: Boolean): Double {
        val recorded = leg.distanceMeters
        if (first == last || !recorded.isFinite() || recorded <= 0.0 ||
            (leg.geometryProvenance != GeometryProvenance.OBSERVED &&
                leg.geometryProvenance != GeometryProvenance.SIMPLIFIED_OBSERVED)) return recorded
        val points = if (first) recovered.rawPoints else recovered.rawPoints.asReversed()
        val anchor = if (first) leg.startPoint else leg.endPoint
        val direction = if (first) 1 else -1
        var previous = points.first()
        var length = 0.0
        var missing = 0.0
        var matched = false
        var fixes = 0
        var after = 0
        for (i in 1..points.lastIndex) {
            val fix = points[i]
            val sensor = fix.source == LocationSource.DEVICE_SENSOR &&
                (fix.coordinate.accuracyMeters ?: Float.MAX_VALUE) in 0f..35f
            if (!sensor && i != points.lastIndex) continue
            val dt = (fix.timestampEpochMs - previous.timestampEpochMs) * direction
            val step = distanceMeters(previous.coordinate, fix.coordinate)
            if (dt !in 0L..90_000L || !step.isFinite() || step > 100.0 + dt * .065 ||
                (dt == 0L && step > 1.0)) return recorded
            previous = fix
            length += step
            if (!sensor) continue
            fixes++
            if (matched) after++
            if (fixes >= 4 && (fix.timestampEpochMs - points.first().timestampEpochMs)*direction >= 120_000L &&
                distanceMeters(fix.coordinate, anchor) <= 25.0) {
                if (matched && length - missing > 100.0) return recorded // loop, ambiguous cut
                if (!matched) missing = length
                matched = true
            }
        }
        if (!matched || after < 3 || missing < 1500.0 ||
            kotlin.math.abs(length - missing - recorded) > maxOf(75.0, minOf(350.0, recorded * .002))) return recorded
        val drawn = com.traveler.core.common.geo.GeodesicUtils.pathDistanceMeters(
            com.traveler.core.terrain.SharedRouteGeometry.path(recovered))
        if (!drawn.isFinite() || kotlin.math.abs(drawn - length) > maxOf(50.0, minOf(350.0, length * .003)) ||
            drawn - recorded < missing * .9) return recorded
        return drawn
    }

    private val roadModes = setOf(TransportMode.CAR, TransportMode.BUS)

    private fun repair(points: List<LocationPoint>, anchor: GeoPoint, visit: Visit?,
                       time: Long, direction: Int): GeoPoint? {
        if (visit == null || visit.isUserOverride || visit.placeName == "Private place" ||
            visit.confidence < .75f || distanceMeters(visit.location, anchor) < 1500.0) return null
        val edge = points.first()
        if (edge.timestampEpochMs != time || edge.source != LocationSource.TIMELINE_JSON ||
            distanceMeters(edge.coordinate, anchor) > 15.0) return null
        // Require independent, precise and consecutive fixes near the visit and a
        // later match to the suspect anchor. Never "straighten" a legitimate loop.
        var count = 0
        var previous = visit.location
        var elapsed = 0L
        for (p in points) {
            if (p.source != LocationSource.DEVICE_SENSOR ||
                (p.coordinate.accuracyMeters ?: Float.MAX_VALUE) !in 0f..35f) continue
            val dt = (p.timestampEpochMs - time) * direction
            if (count >= 3) {
                if (dt >= 120_000L && distanceMeters(p.coordinate, anchor) <= 25.0) return visit.location
                continue
            }
            val step = dt - elapsed
            if (step !in 1L..90_000L || distanceMeters(previous, p.coordinate) > 100 + step * .065) return null
            if (count == 0 && (distanceMeters(anchor, p.coordinate) < 250 + dt * .085 ||
                        distanceMeters(visit.location, p.coordinate) > 1500)) return null
            if (distanceMeters(anchor, p.coordinate) < 300) return null
            count++
            previous = p.coordinate
            elapsed = dt
        }
        return null
    }
}
