package com.traveler.feature.video

import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.Trip
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Assert.assertEquals
import org.junit.Test

class FilmTitlesTest {
    private val trip = Trip("trip", "빛과 바람", "2026-12-31", "2026-12-31", 1250.0, totalMediaCount = 1)
    private fun timeline(input: Trip) = TravelVideoExporter.buildExportTimeline(
        input, TravelMapRenderModel(emptyList(), emptyList()), StoryDurationProfile.STANDARD
    )

    @Test fun sameDayUsesOneDateAndSingularCounts() {
        val story = timeline(trip)
        val start = requireNotNull(story.titleCard)
        val end = requireNotNull(story.endCard)
        assertEquals(trip.title, start.title)
        assertEquals(trip.title, end.title)
        assertEquals("2026-12-31", start.dateRangeStr)
        assertEquals("1 Day", end.totalDaysStr)
        assertEquals("1 Memory", end.memoriesCountStr)
        assertEquals(2f, start.durationSeconds, 0f)
        assertEquals(2.5f, end.durationSeconds, 0f)
    }

    @Test fun calendarRangeAndRecordedDistanceSurviveYearBoundary() {
        val story = timeline(trip.copy(endDateIso = "2027-01-02", totalMediaCount = 0, totalDistanceMeters = 242500.0))
        val end = requireNotNull(story.endCard)
        assertEquals("2026-12-31 — 2027-01-02", story.titleCard?.dateRangeStr)
        assertEquals("3 Days", end.totalDaysStr)
        assertEquals("242.5 km", end.totalDistanceStr)
        assertEquals("0 Memories", end.memoriesCountStr)
    }
}
