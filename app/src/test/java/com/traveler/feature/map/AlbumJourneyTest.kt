package com.traveler.feature.map

import androidx.compose.ui.geometry.Offset
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.home.filterAlbums
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.*
import com.traveler.feature.trip.PhotoBook
import org.junit.Assert.*
import org.junit.Test

class AlbumJourneyTest {
    private val start = 1735657200000L
    private val boston = Visit("b", "Boston", location = GeoPoint(42.35, -71.08),
        startTimestampEpochMs = start, endTimestampEpochMs = start + 3600000)
    private val falls = Visit("n", "Niagara", location = GeoPoint(43.09, -79.08),
        startTimestampEpochMs = start + 86400000, endTimestampEpochMs = start + 91000000)
    private val photo = MediaItem("p", "content://media/1", "falls.jpg", "image/jpeg", start + 86500000)
    private val trip = Trip("trip", "Winter", "2024-12-31", "2025-01-01", 700000.0,
        countries = listOf("US", "CA"), days = listOf(
            TripDay(1, "2024-12-31", items = listOf(TripDayItem.VisitItem(boston), TripDayItem.UnassignedPhotosItem())),
            TripDay(2, "2025-01-01", items = listOf(TripDayItem.VisitItem(falls, listOf(photo))))))

    @Test fun crossingNewYearMatchesBothYearsButOnlyDepartureMonth() {
        assertEquals(listOf(trip), filterAlbums(listOf(trip), "2025", "CA", 12))
        assertEquals(listOf(trip), filterAlbums(listOf(trip), "2024", "US", null))
        assertTrue(filterAlbums(listOf(trip), "2024", "KR", null).isEmpty())
        assertTrue(filterAlbums(listOf(trip), null, null, 1).isEmpty())
    }

    @Test fun unassignedMediaPreservesPhotoBookIndicesWithoutMakingAPin() {
        val stops = diaryStops(trip)
        assertEquals(listOf(2, 5), stops.map { it.row })
        assertEquals(PhotoBook.from(trip).chapters.map { it.diaryRow }, stops.map { it.dayRow })
        assertEquals(photo, stops.last().photo)
        assertEquals(falls.location, stops.last().point)
    }

    @Test fun nearbyPlacesShareOneTargetAndKeepSelectedRecordFirst() {
        val markers = diaryStops(trip).map { ProjectedStop(it, Offset(.5f, .5f)) }
        assertEquals("Niagara", clusterPins(markers, null, 360f, 260f).single().members.first().stop.title)
        val selected = clusterPins(markers, 2, 360f, 260f).single()
        assertEquals(listOf(2, 5), selected.members.map { it.stop.row })
        assertTrue(clusterPins(markers, null, 70f, 85f).isEmpty())
        val apart = markers.mapIndexed { i, marker -> marker.copy(center = Offset(i.toFloat(), .5f)) }
        assertEquals(2, clusterPins(apart, null, 360f, 260f).size)
    }

    @Test fun playbackUsesCompiledStoryTimeAndFallsBackToVisitTime() {
        val timeline = TravelStoryTimeline.build(TravelMapRenderModel(listOf(boston, falls), emptyList()),
            StoryDurationProfile.STANDARD, titleCard = StoryTitleCard("Winter", "2024"))
        val stops = diaryStops(trip)
        val early = timeline.progressFor(stops.first().episode, start)
        val late = timeline.progressFor(stops.last().episode, falls.startTimestampEpochMs)
        assertTrue(early > 0f && late > early && late < 1f)
        assertEquals(late, timeline.progressFor("missing", falls.startTimestampEpochMs + 1000), .00001f)
    }
}
