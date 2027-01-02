package com.traveler.feature.map

import com.traveler.core.model.MediaItem
import com.traveler.core.model.TransportMode
import com.traveler.core.model.Visit
import com.traveler.feature.map.renderer.PlaybackOverlayContent
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.story.TravelStoryTimeline

/** Equality intentionally excludes camera, heading, sub-day time and continuous progress. */
internal data class PlaybackHeader(
    val cue: PlaceCue?,
    val region: String?,
    val country: String?,
    val calendar: PlaybackOverlayContent.CalendarDay,
    val distance: String,
    val currentVisit: Visit?,
    val activePhoto: MediaItem?,
    val currentTransportMode: TransportMode,
    val isRecordingGap: Boolean,
    val isTitleCardActive: Boolean,
    val isEndCardActive: Boolean
)

internal fun playbackHeader(
    frame: TravelPlaybackState, timeline: TravelStoryTimeline,
    resolver: PlaceResolver?, atlas: JourneyPlaces?, broad: Boolean, short: Boolean, speed: Float = 0f
): PlaybackHeader {
    // Check the actual position at every tick. Crossing a border, seeking or
    // receiving a newly loaded atlas must immediately update the visible text.
    val cue = resolver?.takeIf { it.chapters.timeline === timeline }?.displayCue(frame, speed)
    val region = cue?.headline ?: frame.currentVisit?.publicCaption() ?: atlas?.label(frame)
    val country = when (cue?.evidence) {
        PlaceEvidence.PRIVATE, PlaceEvidence.ESTIMATE, PlaceEvidence.GAP -> null
        else -> if (resolver?.chapters?.timeline === timeline) resolver.country(frame) else atlas?.country(frame)
    }
    val compact = short && frame.activePhoto != null
    val showDistance = !compact && (cue == null || (broad && cue.evidence != PlaceEvidence.PRIVATE))
    return PlaybackHeader(
        cue, region, country, PlaybackOverlayContent.calendar(frame, timeline),
        if (showDistance) PlaybackOverlayContent.distance(frame) else "",
        frame.currentVisit, frame.activePhoto, frame.currentTransportMode,
        frame.isRecordingGap, frame.isTitleCardActive, frame.isEndCardActive
    )
}
