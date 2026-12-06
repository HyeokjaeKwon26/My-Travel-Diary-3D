package com.traveler.core.model

import com.traveler.core.common.geo.GeoPoint
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TripNamingTest {
    private val stop = Visit("a", "Boston", location = GeoPoint(42.36, -71.06),
        startTimestampEpochMs = 0, endTimestampEpochMs = 500)
    private val photo = MediaItem("p", "content://test/p", "test.jpg", "image/jpeg", 600L)
    private val drive = MovementSegment("drive", 500, 600, stop.location, stop.location,
        distanceMeters = 7500.0, durationMillis = 100, transport = TransportPrediction(TransportMode.CAR, 1f, "test"))
    private val trip = Trip("t", "직접 쓴 제목", "2026-07-31", "2026-08-02", 7500.0,
        days = listOf(TripDay(1, "2026-07-31", items = listOf(
            TripDayItem.VisitItem(stop.copy(id = "b", placeName = "New York", startTimestampEpochMs = 600,
                endTimestampEpochMs = 700), listOf(photo)),
            TripDayItem.MovementItem(drive), TripDayItem.VisitItem(stop),
            TripDayItem.MovementItem(drive.copy(id = "bridge_a", distanceMeters = 999999.0,
                userOverrideMode = TransportMode.AIRPLANE, geometryProvenance = GeometryProvenance.CONTINUITY_ESTIMATE))
        ))))
    @Test fun factsUseChronologyStayPhotosAndRealMovement() {
        val facts = TripNaming.from(trip)
        val ko = facts.suggestions(false, 0).map { it.title }
        assertEquals("보스턴에서 뉴욕까지", ko[0])
        assertEquals("보스턴의 여름", ko[1])
        assertTrue(ko[2].contains("보스턴"))
        assertTrue(ko[3].contains("뉴욕"))
        assertTrue(ko[4].contains("로드 트립"))
        assertTrue(ko[5].contains("3일"))
        assertTrue(facts.suggestions(true, 1)[4].title.contains("7.5 km"))
        assertEquals("Boston to New York", facts.suggestions(true, 0)[0].title)
        assertEquals("직접 쓴 제목", trip.title)
        assertFalse(trip.resolvedSubtitle(includePlaces = false).contains("보스턴"))
        assertEquals("", trip.copy(bookEdits = BookEdits(tripSubtitle = "비공개")).resolvedSubtitle(false))
    }
    @Test fun batchesStayDistinctAndDeterministic() {
        for (source in listOf(trip, trip.copy(days = emptyList()))) for (english in listOf(true, false)) {
            val facts = TripNaming.from(source)
            assertEquals(18, (0..2).flatMap { facts.suggestions(english, it) }.map { it.title }.distinct().size)
            assertEquals(facts.suggestions(english, 0), facts.suggestions(english, 3))
        }
    }
    @Test fun privateLabelsAndStaleCitiesCannotBecomeSuggestions() {
        val source = trip.copy(cities = listOf("New York"), days = listOf(TripDay(1, "2026-07-31",
            items = listOf("INFERRED_HOME", "Work", "집", "123 Secret Street").mapIndexed { i, name ->
                TripDayItem.VisitItem(stop.copy(id = "$i", placeName = name,
                    location = if (i == 3) GeoPoint(0.0, 0.0) else stop.location))
            })))
        val all = TripNaming.from(source).suggestions(true, 0).toString() + source.resolvedSubtitle()
        for (name in listOf("Boston", "New York", "보스턴", "뉴욕", "집", "Secret", "HOME", "Work"))
            assertFalse(name, name in all)
    }
    @Test fun fallbackIsUsefulForNoRegionOneDayAndBrokenDates() {
        val plain = trip.copy(days = emptyList(), endDateIso = trip.startDateIso)
        assertTrue(plain.resolvedSubtitle().contains("하루"))
        assertTrue(TripNaming.from(plain).subtitle("", true).contains("1 day"))
        assertTrue(plain.copy(startDateIso = "?").resolvedSubtitle().isNotBlank())
        assertEquals("제주에서 보낸 엽서", TripNaming.from(plain.copy(cities = listOf("제주도"))).suggestions(false, 0)[0].title)
    }
    @Test fun seasonRespectsSouthernHemisphere() {
        val sydney = trip.copy(days = listOf(TripDay(1, "2026-07-31", items = listOf(
            TripDayItem.VisitItem(stop.copy(placeName = "Sydney", location = GeoPoint(-33.87, 151.2)))))))
        assertEquals("Winter in Sydney", TripNaming.from(sydney).suggestions(true, 0)[1].title)
    }
    @Test fun archiveRoundTripRespectsManualHiddenAndLegacyAutomatic() {
        assertNull(Json.decodeFromString<BookEdits>("{}").tripSubtitle)
        for (text in listOf(null, "", "우리의 첫 여름")) {
            val source = trip.copy(bookEdits = BookEdits(title = "표지", tripSubtitle = text, subtitleEnglish = true))
            val result = Json.decodeFromString<Trip>(Json.encodeToString(source))
            assertEquals(source.bookEdits, result.bookEdits)
            assertEquals(text ?: "Boston → New York  ·  3 days  ·  Road Trip", result.resolvedSubtitle())
            assertEquals(text, result.bookEdits.remapIds { "new:$it" }.tripSubtitle)
        }
    }
}
