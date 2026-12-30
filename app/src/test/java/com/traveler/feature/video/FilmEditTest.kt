package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Assert.*
import org.junit.Test

class FilmEditTest {
    private val time = 1723810000000L
    private val a = GeoPoint(42.36, -71.08)
    private val b = GeoPoint(42.48, -71.22)
    private val visit = Visit("A", "Home", location = a, startTimestampEpochMs = time, endTimestampEpochMs = time + 300000)
    private val leg = MovementSegment("road", startTimestampEpochMs = time + 300000, endTimestampEpochMs = time + 900000,
        startPoint = a, endPoint = b, distanceMeters = 18000.0, durationMillis = 600000,
        transport = TransportPrediction(TransportMode.CAR, .96f, "Car"))
    private val p = MediaItem("one", "content://1", "first.jpg", "image/jpeg", time + 10000,
        TimestampConfidence.EXIF_EXACT, matchedVisitId = "A")
    private val q = p.copy(id = "two", timestampEpochMs = time + 11000)
    private val moving = p.copy(id = "road-shot", matchedVisitId = null, matchedSegmentId = "road", timestampEpochMs = time + 550000)
    private val trip = Trip("one", "Home", "2024-08-16","2024-08-16",18000.0, totalMediaCount = 3)
    private val model = TravelMapRenderModel(listOf(visit), listOf(leg), listOf(p, q, moving))
    private val profile = StoryDurationProfile.STANDARD

    @Test fun alternativesDoNotPromoteScreenshotsOrUnassignedPictures() {
        val extra = listOf(p.copy(id = "s", fileName = "Screenshot_1.png"),
            p.copy(id = "lost", matchedVisitId = null), p.copy(id = "early", timestampEpochMs = time - 50000000))
        val pool = movieCandidates(model.copy(photos = model.photos + extra))
        assertEquals(listOf("one","two","road-shot"), pool.map { it.mediaId })
        assertTrue(pool.none { it.photo.isRepresentative })
        assertNotNull(pool.last().routeFraction)
    }

    @Test fun manualPicksSupersedeCachedAutomaticChoicesWithoutMutatingSource() {
        val cached = model.copy(visits = listOf(visit.copy(placeName = "Museum")), photoSelections = mapOf(profile.name to movieCandidates(model).take(1)))
        val edit = FilmEdit(listOf(moving.id, q.id), mapOf(moving.id to 5, q.id to 4))
        val plan = planFilm(trip, cached, profile, true, FilmEdit.decode(edit.encode()))
        assertEquals(listOf(q.id, moving.id), plan.photos.map { it.mediaId })
        assertEquals(4f, plan.photos.first().durationStorySeconds, .01f)
        assertEquals(5f, plan.photos.last().durationStorySeconds, .01f)
        assertEquals("Home", trip.title)
        assertNotEquals("Home", plan.trip.title)
        assertEquals("Museum", cached.visits.single().placeName)
        assertEquals("Museum", plan.model.visits.single().placeName)
        assertEquals(listOf(p.id), cached.photoSelections!!.getValue(profile.name).map { it.mediaId })
        assertTrue(plan.scenes().zipWithNext().all { (a, b) -> a.seconds < b.seconds })
        for (scene in plan.scenes()) scene.moment?.let {
            assertEquals(it.mediaId, plan.timeline.evaluateAtStoryTime(scene.seconds).activePhoto?.id)
        }
    }

    @Test fun movementHoldChangesStoryDurationButNeverMovesTheCar() {
        val edit = FilmEdit(listOf(moving.id))
        val short = planFilm(trip, model, profile, false, edit.hold(moving.id, 1))
        val long = planFilm(trip, model, profile, false, edit.hold(moving.id, 6))
        assertEquals(5f, long.seconds - short.seconds, .01f)
        val hold = long.photos.single()
        val start = long.timeline.evaluateAtStoryTime(hold.displayStartStorySeconds + .1f)
        val end = long.timeline.evaluateAtStoryTime(hold.displayEndStorySeconds - .1f)
        assertEquals(start.currentPosition, end.currentPosition)
    }

    @Test fun protectedSelectionCannotSilentlyBecomeADifferentFilm() {
        val edit = FilmEdit(listOf(p.id, moving.id))
        val conflict = runCatching { planFilm(trip, model, profile, true, edit) }.exceptionOrNull()
        assertTrue(conflict is IllegalStateException && conflict.message!!.contains("보호 구간"))
        val mixed = FilmEdit(listOf(p.id, "park", moving.id), mapOf("park" to 5, p.id to 4))
        assertEquals(FilmEdit(listOf("park"), mapOf("park" to 5)), (conflict as ProtectedSelection).remaining(mixed))
        assertEquals(3, mixed.ids.size)
        val empty = runCatching { planFilm(trip, model, profile, true, FilmEdit(emptyList())) }.exceptionOrNull()
        assertTrue(empty is IllegalArgumentException && empty.message!!.contains("표시할 경로"))
        assertEquals(edit.ids.toSet(), planFilm(trip, model, profile, false, edit).photos.map { it.mediaId }.toSet())
        assertEquals("Home", model.visits.single().placeName)
    }

    @Test fun emptySelectionMeansMapOnlyAndMissingMediaCannotSilentlyChangeTheCut() {
        val model = this.model.copy(visits = listOf(visit.copy(placeName = "Museum")))
        val plan = planFilm(trip, model, profile, true, FilmEdit(emptyList()))
        assertTrue(plan.photos.isEmpty())
        assertTrue(plan.scenes().any { it.key.startsWith("map-") })
        assertEquals("opening", plan.scenes().first().key)
        assertEquals("closing", plan.scenes().last().key)
        assertTrue(runCatching { model.applyEdit(profile, FilmEdit(listOf("gone"))) }.isFailure)
    }

    @Test fun longMapGapsHaveOrderedSeekPointsAndNoImplicitPhoto() {
        val plan = planFilm(trip, model.copy(segments = listOf(leg.copy(distanceMeters = 700000.0))),
            StoryDurationProfile.STANDARD, false, FilmEdit(emptyList()))
        val maps = plan.scenes().filter { it.distanceKm != null }
        assertTrue(plan.model.hasExplicitCut)
        assertFalse(model.hasExplicitCut)
        assertTrue(maps.isNotEmpty())
        assertTrue(maps.zipWithNext().all { (a, b) -> b.seconds > a.seconds && b.seconds - a.seconds <= 9.01f })
        assertTrue(maps.all { plan.timeline.evaluateAtStoryTime(it.seconds).activePhoto == null })
    }

    @Test fun replaceTransfersHoldAndRemovalErasesIt() {
        val first = FilmEdit(listOf(p.id),mapOf(p.id to 4))
        assertEquals(mapOf(q.id to 4), first.replace(p.id, q.id).holds)
        assertEquals(FilmEdit(emptyList()), first.replace(p.id, null))
        assertTrue(runCatching { first.hold(p.id, -5) }.isFailure)
        assertTrue(runCatching { first.hold(p.id, 30) }.isFailure)
    }

    @Test fun unequalHoldsFitTheirParentWithoutOverlapping() {
        val plan = planFilm(trip, model, profile, false, FilmEdit(listOf(p.id, q.id), mapOf(p.id to 6, q.id to 1)))
        val first = plan.photos.first()
        val last = plan.photos.last()
        assertTrue(first.displayEndStorySeconds <= last.displayStartStorySeconds)
        assertTrue(last.displayEndStorySeconds <= last.parentEpisodeStoryEnd + .01f)
        assertEquals(6f, first.durationStorySeconds, .01f)
        assertEquals(1f, last.durationStorySeconds, .01f)
    }
}
