package com.traveler.feature.map.story

import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.story.StoryEpisode.MovementEpisode
import com.traveler.feature.map.story.StoryEpisode.VisitEpisode

/** Keep every chapter. Only roll through an automatic intermediate stop when
 * both measured legs meet it. Never absorb a gap, a manual edit or a photo. */
internal object RollingVisits {
    private val modes = setOf(TransportMode.CAR, TransportMode.BUS, TransportMode.BICYCLE,
        TransportMode.WALK, TransportMode.RUN, TransportMode.TRAIN, TransportMode.SUBWAY)

    fun plan(episodes: MutableList<StoryEpisode>, shown: Set<String>) {
        for (i in 1 until episodes.lastIndex) {
            val stop = episodes[i] as? VisitEpisode ?: continue
            val v = stop.visit
            if (v.id in shown || v.isUserOverride || v.placeName == "Private place") continue
            val a = episodes[i-1] as? MovementEpisode ?: continue
            val b = episodes[i+1] as? MovementEpisode ?: continue
            if (a.segment.effectiveMode !in modes || a.segment.effectiveMode != b.segment.effectiveMode ||
                a.segment.isRecordingGap || b.segment.isRecordingGap || a.segment.isUserOverride ||
                b.segment.isUserOverride || a.totalDistanceMeters < 20 || b.totalDistanceMeters < 20) continue
            if (a.endTimestampEpochMs != v.startTimestampEpochMs ||
                b.startTimestampEpochMs != v.endTimestampEpochMs) continue
            val limit = (minOf(a.totalDistanceMeters,b.totalDistanceMeters)*.015).coerceIn(12.0,250.0)
            if (distanceMeters(v.location,a.pathPoints.last()) > limit ||
                distanceMeters(v.location,b.pathPoints.first()) > limit ||
                distanceMeters(a.pathPoints.last(),b.pathPoints.first()) > limit) continue
            val priorSpeed = a.totalDistanceMeters / a.durationStorySeconds
            val nextSpeed = b.totalDistanceMeters / b.durationStorySeconds
            val speed = minOf(priorSpeed,nextSpeed)
            episodes[i-1] = a.copy(exitSlope = speed / priorSpeed)
            episodes[i] = stop.copy(passThrough = true, durationStorySeconds = 0f)
            episodes[i+1] = b.copy(entrySlope = speed / nextSpeed)
        }
    }
}
