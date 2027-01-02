package com.traveler.feature.map.renderer

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.MediaItem
import com.traveler.core.model.MovementSegment
import com.traveler.core.model.Visit

data class TravelMapRenderModel(
    val visits: List<Visit>,
    val segments: List<MovementSegment>,
    val photos: List<MediaItem> = emptyList(),
    val focusedLocation: GeoPoint? = null,
    val photoSelections: Map<String, List<com.traveler.core.media.PhotoStoryMoment>>? = null,
    val filmDurations: Map<String, Int> = emptyMap(),
    val hasExplicitCut: Boolean = false
) {
    internal val playbackSegments by lazy {
        com.traveler.core.timeline.PlaybackBoundaries.recover(visits, segments)
    }

    internal val distanceRestored: Boolean by lazy {
        playbackSegments !== segments && segments.indices.any {
            playbackSegments[it].distanceMeters != segments[it].distanceMeters
        }
    }

    // Rendering cache, never part of trip identity or persisted data.
    internal val preparationNote = kotlinx.coroutines.flow.MutableStateFlow("")
    @Volatile internal var regionalNames: com.traveler.feature.map.RegionalNames? = null
}
