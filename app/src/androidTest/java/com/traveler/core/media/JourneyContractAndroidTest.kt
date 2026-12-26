package com.traveler.core.media

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.classifier.RuleBasedTransportClassifier
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.terrain.TripArchive
import com.traveler.core.model.*
import com.traveler.core.timeline.GoogleTimelineJsonParser
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.domain.usecase.CreateTripUseCase
import com.traveler.feature.video.TravelVideoExporter
import com.traveler.feature.video.VideoResolution
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.PlaybackOverlayContent
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Same independent fixture in both apps. No network, user files or device timezone required. */
@RunWith(AndroidJUnit4::class)
class JourneyContractAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(context))
    private val output = File(context.getExternalFilesDir(null), "journey-contract").apply { mkdirs() }
    private val first = "2026-07-04"
    private val next = "2026-07-05"
    private fun uri(file: File) = Uri.parse(TripMediaFiles.uri(context, file))
    private fun leg(start: String, end: String, lat: Double, to: Double, lng: Double) = """
        {"startTime":"${start}Z","endTime":"${end}Z",
        "activity":{"start":{"lat":$lat,"lng":$lng},"end":{"lat":$to,"lng":$lng},
        "activityType":"WALKING","probability":0.98},
        "timelinePath":[{"point":"geo:${(lat + to) / 2},$lng","durationMinutesOffsetFromStartTime":10}]}
    """.trimIndent()

    @Test fun importReopenAndRestore() = runBlocking {
        val outbound = leg("${first}T14:44:00", "${first}T15:04:00", 37.55, 37.57, 126.98)
        val back = leg("${first}T15:10:00", "${first}T15:30:00", 37.57, 37.55, 126.98)
        val south = leg("${next}T03:00:00", "${next}T03:20:00", 35.15, 35.17, 129.06)
        val json = """{"semanticSegments":[$outbound,$outbound,$back,$south]}"""
        File(output, "input.json").writeText(json)
        val dir = File(fixtureDir(context), "journey-contract-${UUID.randomUUID()}").apply { mkdirs() }
        val created = mutableListOf<String>()
        try {
            val candidates = listOf("23:49:00", "00:01:00", "00:20:00", "12:10:00").mapIndexed { i, time ->
                val file = File(dir, "camera-$i.jpg")
                val bmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(0xff224466.toInt() + i * 0x402310)
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                bmp.recycle()
                val date = if (i == 0) first else next
                val point = listOf(37.555, 37.567, 37.56, 35.16)[i]
                RawMediaCandidate("camera-$i", uri(file).toString(), file.name, "image/jpeg",
                    "${date.replace('-', ':')} $time", "+09:00", Instant.parse("${date}T$time+09:00").toEpochMilli(),
                    null, GeoPoint(point, if (i == 3) 129.06 else 126.98), "Asia/Seoul")
            }
            val scanner = object : MediaRepository {
                override suspend fun queryMediaCandidatesForDateRange(startTimestampEpochMs: Long,
                    endTimestampEpochMs: Long) = candidates
            }
            val trip = CreateTripUseCase(GoogleTimelineJsonParser(), scanner, RuleBasedTransportClassifier(), repo,
                analyzePhotos = PhotoVisualAnalyzer(context)::analyze).execute(json.byteInputStream(),
                LocalDate.parse(first), LocalDate.parse(next), "Journey contract")
            created.add(trip.id)
            verify(trip, "import")
            val cover = trip.allMedia().single { it.fileName == "camera-1.jpg" }.id
            repo.editBook(trip.id) { BookEdits("Two cities", cover, mapOf(next to ChapterEdit("After midnight", "KST", listOf(cover)))) }
            val reopened = requireNotNull(repo.getTripById(trip.id))
            verify(reopened, "reopened")
            assertEquals(4, TripMediaFiles.keep(context, reopened).saved)
            candidates.forEach { assertTrue(File(dir, it.fileName).delete()) }
            val zip = File(dir, "trip.zip")
            PortableTripArchive.export(context, TripMediaFiles.resolve(context, reopened), uri(zip))
            zip.copyTo(File(output, "trip.zip"), overwrite = true)
            TripMediaFiles.delete(context, trip.id)
            val restored = TripArchive.restore(context, uri(zip))
            created.add(restored)
            assertNotEquals(trip.id, restored)
            val copy = requireNotNull(repo.getTripById(restored))
            verify(copy, "restored")
            if (InstrumentationRegistry.getArguments().getString("captureVideo") == "yes") {
                val model = model(copy)
                val file = requireNotNull(TravelVideoExporter.exportVideo(context, copy, model,
                    StoryDurationProfile.STANDARD, includeMusic = true, resolution = VideoResolution.HD))
                try { file.copyTo(File(output, "journey.mp4"), overwrite = true) } finally { file.delete() }
            }
        } finally {
            created.forEach { repo.deleteTrip(it); TripMediaFiles.delete(context, it) }
            dir.deleteRecursively()
        }
    }

    @Test fun restoreOtherEditionWhenSupplied() = runBlocking {
        val fixture = InstrumentationRegistry.getArguments().getString("otherEdition")
        org.junit.Assume.assumeTrue(fixture == "other.zip")
        val source = File(fixtureDir(context), "contract-${UUID.randomUUID()}.zip")
        try {
            File(output, requireNotNull(fixture)).copyTo(source)
            val restored = TripArchive.restore(context, uri(source))
            try { verify(requireNotNull(repo.getTripById(restored)), "cross") }
            finally { repo.deleteTrip(restored); TripMediaFiles.delete(context, restored) }
        } finally { source.delete() }
    }

    private fun model(trip: Trip) = TravelMapRenderModel(emptyList(),
        trip.days.flatMap { it.items }.filterIsInstance<TripDayItem.MovementItem>().map { it.segment },
        trip.allMedia().sortedBy { it.fileName })

    private fun verify(trip: Trip, stage: String) {
        val model = model(trip)
        val legs = model.segments
        val photos = model.photos
        val story = TravelStoryTimeline.build(model, StoryDurationProfile.STANDARD)
        val video = TravelVideoExporter.buildExportTimeline(trip, model, StoryDurationProfile.STANDARD)
        val frames = (0..1000).map { story.evaluate(it / 1000f) }
        // Compare random-access playback with export after accounting for its opening card.
        for (i in 1 until 1000) {
            val at = story.totalStoryDurationSeconds * (i / 1000f)
            val other = video.evaluateAtStoryTime(requireNotNull(video.titleCard).durationSeconds + at)
            assertEquals("Frame $i", frames[i].currentTraveledDistanceMeters, other.currentTraveledDistanceMeters, 0.1)
            assertEquals(frames[i].isRecordingGap, other.isRecordingGap)
            assertEquals(frames[i].activePhoto?.fileName, other.activePhoto?.fileName)
            assertEquals(frames[i].currentDayIndex, other.currentDayIndex)
        }
        val links = photos.map { photo -> legs.indexOfFirst { it.id == photo.matchedSegmentId } }
        File(output, "$stage.tsv").printWriter().use { out ->
            out.println("sample\ttimeMs\tlat\tlng\tmeters\tday\tphoto\tgap\tspeed\tcameraLat\tlabel")
            frames.forEachIndexed { i, f -> out.println("$i\t${f.storyTimeMs}\t${f.currentPosition.latitude}\t${f.currentPosition.longitude}\t${f.currentTraveledDistanceMeters}\t${f.currentDayIndex}\t${f.activePhoto?.fileName.orEmpty()}\t${f.isRecordingGap}\t${f.currentSpeedKmh}\t${f.cameraCenter.latitude}\t${PlaybackOverlayContent.day(f, story, first)}") }
        }
        File(output, "$stage.txt").writeText("storySeconds=${story.totalStoryDurationSeconds}\nvideoSeconds=${video.totalStoryDurationSeconds}\nmeters=${trip.totalDistanceMeters}\nlegs=${legs.map { it.distanceMeters }}\ndays=${trip.days.map { it.dateIso }}\nphotos=${photos.map { it.assignedDayIso }}\nlinks=$links\n")
        assertEquals(listOf(first, next), trip.days.map { it.dateIso })
        // Adjacent walking segments can be stored as one episode. Check the actual turn and return.
        val points = legs.flatMap { it.simplifiedPoints }.map { it.latitude }
        val turn = points.indexOf(37.57)
        assertTrue("Lost round trip: $points", points.first() == 37.55 && turn > 0 &&
            points.lastIndexOf(37.55) > turn && points.last() == 35.17)
        assertTrue(frames.any { it.currentPosition.latitude > 37.5698 })
        assertTrue(frames.any { it.isRecordingGap && it.cameraCenter.latitude in 35.18..37.54 })
        val midnight = Instant.parse("2026-07-04T15:00:00Z").toEpochMilli()
        frames.forEach { frame ->
            val day = if (frame.storyTimeMs < midnight) 1 else 2
            assertEquals("Day index at ${frame.storyTimeMs}", day, frame.currentDayIndex)
            assertEquals("Day $day", PlaybackOverlayContent.day(frame, story, first))
            if (frame.isRecordingGap) {
                assertEquals(0.0, frame.currentSpeedKmh, 0.0)
                assertEquals(37.55, frame.currentPosition.latitude, 0.00001)
                assertEquals("No route recorded", PlaybackOverlayContent.mode(frame))
            }
        }
        // Three 0.02-degree meridian arcs, no interpolated Seoul–Busan transfer.
        val expected = Math.toRadians(0.06) * 6371000.0
        assertEquals(expected, trip.totalDistanceMeters, 15.0)
        assertEquals(4, trip.totalMediaCount)
        assertEquals(listOf(first, next, next, next), photos.map { it.assignedDayIso })
        assertTrue("Photos must match the recorded legs: $links",
            links == listOf(0, 0, 0, 1) || links == listOf(0, 0, 1, 2))
        photos.forEachIndexed { i, photo ->
            val leg = legs[links[i]]
            assertTrue(requireNotNull(photo.timestampEpochMs) in leg.startTimestampEpochMs..leg.endTimestampEpochMs)
        }
        assertEquals(expected, frames.last().currentTraveledDistanceMeters, 15.0)
        assertTrue("Playback reversed", frames.zipWithNext().all { (a, b) ->
            a.storyTimeMs <= b.storyTimeMs && a.currentTraveledDistanceMeters <= b.currentTraveledDistanceMeters + 0.01 })
        assertTrue("Invented transfer", frames.none { it.currentPosition.latitude in 35.18..37.54 })
        if (stage != "import") {
            assertEquals("Two cities", trip.bookEdits.title)
            assertEquals(photos[1].id, trip.bookEdits.coverId)
            assertEquals(ChapterEdit("After midnight", "KST", listOf(photos[1].id)), trip.bookEdits.chapters[next])
        }
        photos.forEach { p ->
            val bmp = requireNotNull(MediaBitmapDecoder.decode(context, p, 100, 100))
            bmp.recycle()
        }
    }
}
