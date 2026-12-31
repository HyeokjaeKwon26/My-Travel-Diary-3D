package com.traveler.feature.map.renderer

import com.traveler.feature.map.story.TravelStoryTimeline
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Shared by interactive playback and video; never depends on the phone's timezone. */
object PlaybackOverlayContent {
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.US)

    private fun episode(state: TravelPlaybackState, timeline: TravelStoryTimeline) =
        timeline.episodes.getOrNull(state.episodeIndex)
            ?: if (state.isEndCardActive) timeline.episodes.lastOrNull() else timeline.episodes.firstOrNull()

    // Compare local calendar days before formatting. UTC without a known zone
    // carries a visible suffix, even when the local date itself is unchanged.
    internal data class CalendarDay(val local: LocalDate?, val unknownZone: Boolean) {
        fun date(): String {
            val formatted = local?.format(dateFormat) ?: return "Date unavailable"
            return if (unknownZone) "$formatted UTC" else formatted
        }

        fun day(start: LocalDate?): String {
            if (local == null || start == null) return ""
            return "Day ${(ChronoUnit.DAYS.between(start, local) + 1).coerceAtLeast(1)}"
        }
    }

    internal fun calendar(state: TravelPlaybackState, timeline: TravelStoryTimeline): CalendarDay {
        val active = episode(state, timeline) ?: return CalendarDay(null, true)
        val zone = timeline.zoneAt(active, state.storyTimeMs)
        val local = Instant.ofEpochMilli(state.storyTimeMs).atZone(zone ?: ZoneOffset.UTC).toLocalDate()
        return CalendarDay(local, zone == null)
    }

    internal fun start(timeline: TravelStoryTimeline, tripStartDateIso: String?) =
        tripStartDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: timeline.firstDate

    fun date(state: TravelPlaybackState, timeline: TravelStoryTimeline): String =
        calendar(state, timeline).date()

    fun day(state: TravelPlaybackState, timeline: TravelStoryTimeline, tripStartDateIso: String?): String =
        calendar(state, timeline).day(start(timeline, tripStartDateIso))

    fun mode(state: TravelPlaybackState): String = when {
        state.isTitleCardActive || state.isEndCardActive -> "Journey"
        state.isRecordingGap -> "No route recorded"
        state.currentVisit != null -> "Stop"
        else -> state.currentTransportMode.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    fun distance(state: TravelPlaybackState): String {
        fun km(meters: Double): String {
            val km = meters / 1000.0
            return String.format(Locale.US, if (km >= 100) "%,.0f" else "%,.1f", km)
        }
        return "${km(state.currentTraveledDistanceMeters)} / ${km(state.totalTripDistanceMeters)} km"
    }

    // Units are dp on the live canvas and short-edge-normalized points in the film.
    fun printSize(aspect: Float, width: Float, safeHeight: Float): PhotoSize =
        fitPhoto(aspect, 1f, (width * .94f - 6f).coerceAtLeast(0f), (safeHeight - 6f).coerceAtLeast(0f))

    data class PhotoSize(val width: Float, val height: Float)

    /** Contain, never crop. Dimensions must describe the upright, EXIF-corrected image. */
    fun fitPhoto(width: Float, height: Float, maxWidth: Float, maxHeight: Float): PhotoSize {
        require(width > 0 && height > 0 && maxWidth >= 0 && maxHeight >= 0)
        val scale = minOf(maxWidth / width, maxHeight / height)
        return PhotoSize(width * scale, height * scale)
    }
}
