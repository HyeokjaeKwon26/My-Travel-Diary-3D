package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.*

object PhotoLocationMatcher {
    private class ContextIndex(val visits: List<Visit>, val legs: List<MovementSegment>) {
        private val stops = com.traveler.engine.TimeWindows(
            LongArray(visits.size) { visits[it].startTimestampEpochMs },
            LongArray(visits.size) { visits[it].endTimestampEpochMs })
        private val moves = com.traveler.engine.TimeWindows(
            LongArray(legs.size) { legs[it].startTimestampEpochMs },
            LongArray(legs.size) { legs[it].endTimestampEpochMs })
        fun visits(left: Long, right: Long = left) = stops.intersect(left, right).map { visits[it] }
        fun segments(time: Long) = moves.intersect(time, time).map { legs[it] }
    }

    private fun timeOnly(p: MediaItem) = p.copy(location = null,
        locationConfidence = LocationConfidenceLevel.TIME_ONLY, confidenceScore = .1f,
        matchedVisitId = null, matchedSegmentId = null)


    private const val MAX_VISIT_PROXIMITY_METERS = 1500.0 // 1.5 km

    /**
     * Matches a collection of MediaItems to Visits and MovementSegments from Timeline data.
     * Uses binary search for interval matching and windowed spatial search.
     */
    fun matchPhotos(
        photos: List<MediaItem>,
        visits: List<Visit>,
        segments: List<MovementSegment>,
        rawPoints: List<LocationPoint> = emptyList()
    ): List<MediaItem> {
        val sortedVisits = visits.sortedBy { it.startTimestampEpochMs }
        val sortedSegments = segments.filterNot { it.isRecordingGap }.sortedBy { it.startTimestampEpochMs }
        val sortedRawPoints = rawPoints.sortedBy { it.timestampEpochMs }

        val paths = java.util.IdentityHashMap<MovementSegment, RouteMatchIndex>()
        val index = ContextIndex(sortedVisits, sortedSegments)
        return photos.map { photo ->
            matchSinglePhoto(photo, index, sortedRawPoints, paths)
        }
    }

    private fun matchSinglePhoto(
        photo: MediaItem,
        context: ContextIndex,
        sortedRawPoints: List<LocationPoint>,
        paths: java.util.IdentityHashMap<MovementSegment, RouteMatchIndex>
    ): MediaItem {
        // If user manually overrode location, preserve user's choice
        if (photo.isUserLocationOverride) {
            return photo
        }

        // P0-03: If timestamp is unresolved, preserve exact EXIF GPS and GPS_EXACT confidence
        val photoTime = photo.timestampEpochMs
        if (photoTime == null) {
            return if (photo.location != null && photo.locationConfidence == LocationConfidenceLevel.GPS_EXACT) {
                photo.copy(
                    confidenceScore = 0.98f,
                    matchedVisitId = null,
                    matchedSegmentId = null
                )
            } else {
                photo.copy(
                    location = null,
                    locationConfidence = LocationConfidenceLevel.UNKNOWN,
                    confidenceScore = 0.0f,
                    matchedVisitId = null,
                    matchedSegmentId = null
                )
            }
        }

        val stops = context.visits(photoTime)
        val legs = context.segments(photoTime)
        val point = photo.location
        if (point != null && photo.locationConfidence == LocationConfidenceLevel.GPS_EXACT) {
            fun exact(stop: String? = null, leg: String? = null) = photo.copy(
                confidenceScore = .98f, matchedVisitId = stop, matchedSegmentId = leg)
            fun nearby(visits: List<Visit>, limit: Double) = visits.mapNotNull { visit ->
                val distance = GeodesicUtils.distanceMeters(point, visit.location)
                if (distance <= limit) visit to distance else null
            }.sortedBy { it.second }
            fun choose(options: List<Pair<Visit, Double>>): MediaItem {
                val first = options.first()
                // GPS stays precise even when two nearby venues are indistinguishable.
                if (options.size > 1 && options[1].second - first.second < 25.0) return exact()
                return exact(stop = first.first.id)
            }
            val candidates = nearby(stops, MAX_VISIT_PROXIMITY_METERS)
            if (candidates.isNotEmpty() && (legs.isEmpty() || candidates.first().second <= 175.0))
                return choose(candidates)
            val compatible = legs.filter { leg ->
                val path = paths.getOrPut(leg) { RouteMatchIndex(leg) }
                path.near(point, if (leg.effectiveMode == TransportMode.AIRPLANE) 50000.0 else 3000.0)
            }
            if (compatible.isNotEmpty()) return exact(leg = compatible.singleOrNull()?.id)
            if (candidates.isNotEmpty()) return choose(candidates)
            val adjacent = nearby(context.visits(photoTime - 7200000L, photoTime + 7200000L), 300.0)
            return if (adjacent.isEmpty()) exact() else choose(adjacent)
        }

        // Without GPS, conflicting intervals are insufficient evidence of presence.
        if (photo.dayAssignmentConfidence == DayAssignmentConfidence.AMBIGUOUS ||
            photo.captureEvidence == MediaCaptureEvidence.SCREENSHOT ||
            photo.captureEvidence == MediaCaptureEvidence.DOWNLOADED_OR_EXTERNAL ||
            photo.timestampConfidence == TimestampConfidence.FILETIME_INFERRED ||
            stops.size > 1 || legs.size > 1) return timeOnly(photo)
        val activeVisit = stops.singleOrNull()
        if (activeVisit != null) {
            return photo.copy(
                location = activeVisit.location,
                locationConfidence = LocationConfidenceLevel.VISIT_INFERRED,
                confidenceScore = 0.92f,
                matchedSegmentId = null,
                matchedVisitId = activeVisit.id
            )
        }

        // Case 3: Match with MovementSegment via O(log S) interval search
        val activeSegment = legs.singleOrNull()
        if (activeSegment != null) {
            val interpolatedLocation = paths.getOrPut(activeSegment) { RouteMatchIndex(activeSegment) }.at(photoTime)
            val isFlight = activeSegment.effectiveMode == TransportMode.AIRPLANE
            val confidence = when {
                isFlight -> 0.70f
                activeSegment.durationMillis < 30 * 60_000L -> 0.85f
                else -> 0.60f
            }

            return photo.copy(
                location = interpolatedLocation,
                locationConfidence = LocationConfidenceLevel.TIMELINE_INTERPOLATED,
                confidenceScore = confidence,
                matchedVisitId = null,
                matchedSegmentId = activeSegment.id
            )
        }

        // Case 4: Binary search nearest raw timeline point within 30 minutes O(log P)
        if (sortedRawPoints.isNotEmpty()) {
            val idx = sortedRawPoints.binarySearchBy(photoTime) { it.timestampEpochMs }
            val insertionPoint = if (idx >= 0) idx else -(idx + 1)

            val candidateIndices = listOf(insertionPoint - 1, insertionPoint, insertionPoint + 1)
                .filter { it in sortedRawPoints.indices }

            val nearest = candidateIndices.map { sortedRawPoints[it] }
                .minByOrNull { kotlin.math.abs(it.timestampEpochMs - photoTime) }

            if (nearest != null) {
                val diffMinutes = kotlin.math.abs(nearest.timestampEpochMs - photoTime) / 60_000L
                if (kotlin.math.abs(nearest.timestampEpochMs - photoTime) <= 1_800_000L) {
                    val conf = (1.0f - (diffMinutes / 40.0f)).coerceIn(0.4f, 0.75f)
                    return photo.copy(
                        location = nearest.coordinate,
                        locationConfidence = LocationConfidenceLevel.TIMELINE_INTERPOLATED,
                        matchedVisitId = null,
                        matchedSegmentId = null,
                        confidenceScore = conf
                    )
                }
            }
        }

        return timeOnly(photo)
    }
}
