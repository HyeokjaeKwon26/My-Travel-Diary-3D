package com.traveler.core.media

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaEditIntegrityAndroidTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = TravelerDatabase.getDatabase(c)
    private val repo = TripRepositoryImpl(db)
    private val id = UUID.randomUUID().toString()
    private val day = "2026-01-01"
    private val date = 1767225600000L
    private val stop = Visit("stop-$id", location = GeoPoint(40.0, -72.0),
        startTimestampEpochMs = date, endTimestampEpochMs = date + 10000, timezoneId = "UTC")

    private fun source(n: Int) = File(fixtureDir(c), "$id-$n.jpg")
    private fun save(n: Int, color: Int = n): Uri {
        val b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            b.eraseColor(0xff000000.toInt() or color)
            source(n).outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        } finally { b.recycle() }
        return Uri.parse(TripMediaFiles.uri(c, source(n)))
    }

    private fun exercise(body: suspend (List<Uri>) -> Unit) = runBlocking(Dispatchers.IO) {
        val uris = (1..3).map { save(it) }
        val inputs = listOf("a", "b", "clip").map { key ->
            MediaItem("$id-$key", uris[0].toString(), "$key.jpg",
                if (key == "clip") "video/mp4" else "image/jpeg", date + 50, TimestampConfidence.EXIF_EXACT,
                location = GeoPoint(40.01, -72.01), locationConfidence = LocationConfidenceLevel.GPS_EXACT,
                matchedVisitId = stop.id, assignedDayIso = day)
        }
        try {
            repo.saveTrip(Trip(id, "Initial", day, "2026-01-02", 0.0,
                days = listOf(TripDay(1, day, "UTC", listOf(TripDayItem.VisitItem(stop, inputs)))),
                totalMediaCount = inputs.size))
            body(uris)
        } finally {
            TripTrash.restore(c, id)
            repo.deleteTrip(id)
            TripMediaFiles.delete(c, id)
            tripMemoryStore(c, id).delete(id)
            (1..3).forEach { source(it).delete() }
            for (key in listOf("$id-a", "$id-b", "$id-clip")) {
                db.userOverrideDao().deleteOverride("MEDIA_REPRESENTATIVE", key)
                db.userOverrideDao().deleteOverride("VIDEO_CLIP", "$id:$key")
            }
        }
    }

    @Test fun appendCannotUndoTitleBookRepresentativeClipOrLocation() = exercise { uris ->
        val clip = VideoClip(durationMs = 1450L)
        MediaLibraryEditor.add(c, id, uris + uris[0], day, null) { i, total ->
            check(total == 3)
            if (i == 1) runBlocking {
                repo.renameTrip(id, "Edited", "Subtitle", false)
                check(repo.getTripById(id)?.title == "Edited")
                repo.setRepresentativeMedia(id, "$id-a", true)
                MediaLibraryEditor.place(c, id, "$id-b", "2026-01-02", null)
                MediaLibraryEditor.setClip(c, id, "$id-clip", clip)
            }
        }
        MediaLibraryEditor.add(c, id, uris, day, null) { _, _ -> }
        val result = checkNotNull(repo.getTripById(id))
        check(result.title == "Edited" && result.bookEdits.tripSubtitle == "Subtitle")
        val all = result.allMedia().associateBy { it.id }
        check(all.size == 6 && result.totalMediaCount == 6)
        check(all.getValue("$id-a").isRepresentative)
        check(all.getValue("$id-b").assignedDayIso == "2026-01-02")
        check(all.getValue("$id-clip").let { it.videoClip == clip && it.isRepresentative })
    }

    @Test fun deletionInProgressDoesNotResurrectTheDiary() = exercise { uris ->
        val result = runCatching {
            MediaLibraryEditor.add(c, id, uris, day, null) { i, _ ->
                if (i == 2) runBlocking { repo.deleteTrip(id) }
            }
        }
        check(result.isFailure && repo.getTripById(id) == null)
        check(db.tripMediaDao().countForTrip(id) == 0)
        check(TripMediaFiles.directory(c, id).listFiles().isNullOrEmpty())
    }

    @Test fun cancelledAndPartlyUnreadableAddsStayInvisibleAndRetryReadsNewBytes() = exercise { uris ->
        val before = db.tripMediaDao().getMediaForTrip(id)
        val missing = Uri.parse(TripMediaFiles.uri(c, source(4)))
        check(runCatching { MediaLibraryEditor.add(c, id, uris + missing, day, null) { _, _ -> } }.isFailure)
        coroutineScope {
            val work = launch {
                val child = currentCoroutineContext()
                MediaLibraryEditor.add(c, id, uris, day, null) { i, _ -> if (i == 3) child.cancel() }
            }
            work.join()
            check(work.isCancelled)
        }
        check(db.tripMediaDao().getMediaForTrip(id) == before)
        check(TripMediaFiles.directory(c, id).listFiles().isNullOrEmpty())
        save(1, 0xff00ff)
        MediaLibraryEditor.add(c, id, uris, day, null) { _, _ -> }
        val added = db.tripMediaDao().media(id, "$id:added:${TripMediaFiles.hash(uris.first().toString())}")!!
        val bytes = c.contentResolver.openInputStream(Uri.parse(added.contentUriString))!!.use { it.readBytes() }
        check(source(1).readBytes().contentEquals(bytes))
    }

    @Test fun interruptedMoveIsRecoveredIdempotentlyOnEitherSideOfCommit() = exercise { uris ->
        MediaLibraryEditor.add(c, id, listOf(uris.first()), day, null) { _, _ -> }
        val staged = File(c.filesDir, MediaAddition.STAGE).apply { mkdirs() }
        val key = "$id:added:${TripMediaFiles.hash(uris.first().toString())}"
        val row = db.tripMediaDao().media(id, key)!!
        val kept = File(TripMediaFiles.directory(c, id), Uri.parse(row.contentUriString).lastPathSegment!!)
        val missing = "$id:added:${TripMediaFiles.hash(uris.last().toString())}"
        val abandoned = File(kept.parentFile, "${TripMediaFiles.hash(missing)}.jpg")
        source(3).copyTo(abandoned)
        val partial = File(staged, "$id.part").also { it.writeText("partial") }
        File(staged, MediaAddition.MARKER).writeText(Json.encodeToString(
            MediaAddition.Journal(id, mapOf(key to kept.name, missing to abandoned.name))))
        repeat(2) { MediaAddition.recover(c, db.openHelper.writableDatabase) }
        check(kept.readBytes().contentEquals(source(1).readBytes()))
        check(!abandoned.exists() && !partial.exists())
    }

    @Test fun manualPhotosBlockTheWholeMoveAndOriginalGpsSurvivesCorrections() = exercise {
        val keys = setOf("$id-a", "$id-b")
        repo.setRepresentativeMedia(id, "$id-b", true)
        val old = db.tripMediaDao().media(id, "$id-a")!!
        check(runCatching { MediaLibraryEditor.placeMany(c, id, keys, day, stop.id) }.isFailure)
        check(db.tripMediaDao().media(id, "$id-a") == old)
        repo.setRepresentativeMedia(id, "$id-b", false)
        check(runCatching { MediaLibraryEditor.placeMany(c, id, keys, day, "other-trip") }.isFailure)
        check(runCatching { MediaLibraryEditor.placeMany(c, id, keys, "2026-01-03", stop.id) }.isFailure)
        MediaLibraryEditor.placeMany(c, id, keys, day, stop.id)
        check(runCatching { MediaLibraryEditor.placeMany(c, id, keys, day, stop.id) }.isFailure)
        val placed = db.tripMediaDao().media(id, "$id-a")!!
        check(placed.isUserLocationOverride && placed.dayAssignmentProvenance == "USER_SELECTED")
        check(placed.latitude == old.latitude && placed.longitude == old.longitude &&
            placed.locationConfidence == "GPS_EXACT" && placed.timestampEpochMs == old.timestampEpochMs)
    }
}
