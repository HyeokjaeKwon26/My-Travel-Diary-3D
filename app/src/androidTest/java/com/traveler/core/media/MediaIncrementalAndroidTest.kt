package com.traveler.core.media

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaIncrementalAndroidTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = TravelerDatabase.getDatabase(c)
    private val repo = TripRepositoryImpl(db)
    private val date = "2026-01-01"
    private val run = UUID.randomUUID().toString()
    private fun log(text: String) {
        Log.i("Storage12", "${c.packageName} $text")
        File(c.cacheDir, "storage12.txt").appendText("$run $text\n")
    }

    private fun photos(side: Int, count: Int, action: suspend (List<File>, List<Uri>) -> Unit) =
        runBlocking(Dispatchers.IO) {
            val sample = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val files = (1..count).map { File(fixtureDir(c), "$run-$it.jpg") }
            try {
                files.forEachIndexed { index, file ->
                    val rand = Random(2242L + index)
                    val pixels = IntArray(side * side) { rand.nextInt() or 0xff000000.toInt() }
                    sample.setPixels(pixels, 0, side, 0, 0, side, side)
                    file.outputStream().use { check(sample.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                }
                action(files, files.map { Uri.parse(TripMediaFiles.uri(c, it)) })
            } finally {
                sample.recycle()
                files.forEach { it.delete() }
            }
        }

    private suspend fun diary(uri: Uri, count: Int, block: suspend (String) -> Unit) {
        val id = UUID.randomUUID().toString()
        val old = List(count) { MediaItem("$id-old-$it", uri.toString(), "$it.jpg", "image/jpeg", null) }
        try {
            repo.saveTrip(Trip(id, "Initial", date, "2026-01-02", 0.0, uncertainDateMedia = old, totalMediaCount = count))
            block(id)
        } finally {
            repo.deleteTrip(id)
            tripMemoryStore(c, id).delete(id)
            TripMediaFiles.delete(c, id)
            db.userOverrideDao().deleteOverride("MEDIA_REPRESENTATIVE", "$id-old-0")
        }
    }

    @Test fun thirtyNewFilesAreTheOnlyWritesAndOnlyNewInferenceInputs() = photos(32, 30) { _, uris ->
        diary(uris.first(), 1000) { id ->
            val analyzed = mutableListOf<String>()
            val directory = File(c.filesDir, "trip_memories")
            // Count the exact work passed to the analyzer, independent of optional model packs.
            val store = TripMemoryStore(directory) { items, _, _ ->
                items.map { p ->
                    analyzed.add(p.id)
                    p.copy(visualFeatures = PhotoVisualFeatures(p.id.hashCode().toLong(), 500f, .5f, listOf(.5f)))
                }
            }
            val initial = store.prepare(repo.getTripById(id)!!).memorySnapshot!!
            check(analyzed.size == 1000 && initial.photos.size == 1000)
            analyzed.clear()
            // A changed selection algorithm must not invalidate version 2 image features.
            File(directory, TripMediaFiles.hash(id) + ".json").writeText(
                Json.encodeToString(initial.copy(inputKey = "previous-release-ranking")))
            val sql = db.openHelper.writableDatabase
            val trace = "review_" + run.replace("-", "")
            try {
                db.withTransaction {
                    sql.execSQL("CREATE TEMP TABLE $trace(ins INTEGER, del INTEGER)")
                    sql.execSQL("INSERT INTO $trace VALUES (0,0)")
                    sql.execSQL("CREATE TEMP TRIGGER ${trace}_i AFTER INSERT ON main.trip_media WHEN NEW.tripId='$id' BEGIN UPDATE $trace SET ins=ins+1; END")
                    sql.execSQL("CREATE TEMP TRIGGER ${trace}_d AFTER DELETE ON main.trip_media WHEN OLD.tripId='$id' BEGIN UPDATE $trace SET del=del+1; END")
                }
                MediaLibraryEditor.add(c, id, uris, date, null) { _, _ -> }
                MediaLibraryEditor.add(c, id, uris, date, null) { _, _ -> }
                db.withTransaction {
                    sql.query("SELECT ins,del FROM $trace").use { cursor ->
                        check(cursor.moveToFirst())
                        val ins = cursor.getInt(0)
                        val del = cursor.getInt(1)
                        check(ins == 30 && del == 0) { "insert=$ins delete=$del" }
                        log("initial=1000 added=30 retry=30 inserted=$ins deleted=$del")
                    }
                }
            } finally {
                db.withTransaction {
                    sql.execSQL("DROP TRIGGER IF EXISTS ${trace}_i")
                    sql.execSQL("DROP TRIGGER IF EXISTS ${trace}_d")
                    sql.execSQL("DROP TABLE IF EXISTS $trace")
                }
            }
            val next = store.prepare(repo.getTripById(id)!!).memorySnapshot!!
            check(next.photos.size == 1030 && initial.photos.all { (key, value) -> next.photos[key] == value })
            check(analyzed.size == 30 && analyzed.all { it.startsWith("$id:added:") })
            analyzed.clear()
            repo.setRepresentativeMedia(id, "$id-old-0", true)
            MediaLibraryEditor.place(c, id, "$id-old-1", date, null)
            store.prepare(repo.getTripById(id)!!)
            store.preparePass(repo.getTripById(id)!!, true, null, rankingOnly = true)
            check(analyzed.isEmpty())
            log("retainedFeatures=1000 newlyAnalyzed=30 rerankInputs=0")
        }
    }

    @Test fun reconnectReanalyzesOnlyOnePhotoAndRetainsItsOriginalGalleryUri() = photos(128, 2) { _, uris ->
        diary(uris.first(), 2) { id ->
            val seen = mutableListOf<String>()
            val store = TripMemoryStore(File(c.filesDir, "trip_memories")) { items, _, _ ->
                items.map { p ->
                    seen.add(p.id)
                    p.copy(visualFeatures = PhotoVisualFeatures(seen.size.toLong(), 500f, .5f, listOf(.5f)))
                }
            }
            val trip = store.prepare(repo.getTripById(id)!!)
            val prior = checkNotNull(trip.memorySnapshot)
            val item = trip.allMedia().first()
            val other = trip.allMedia().last()
            seen.clear()
            MediaMigration.connect(c, trip, item, uris.last())
            val invalid = checkNotNull(store.snapshot(id))
            check(invalid.inputKey != prior.inputKey && invalid.selections.isEmpty())
            check(!TripMemoryStore.canRank(invalid.photos[item.id],item))
            check(invalid.photos[other.id] == prior.photos[other.id])
            check(repo.getTripById(id)!!.allMedia().single { it.id == item.id }.contentUriString == uris.first().toString())
            val fresh = checkNotNull(store.prepare(trip).memorySnapshot)
            check(seen == listOf(item.id) && TripMemoryStore.canRank(fresh.photos[item.id], item))
            check(runCatching { MediaMigration.connect(c, trip, item, uris.first()) }.isFailure)
            check(store.snapshot(id) == fresh)
        }
    }

    @Test fun realPhotoAnalysisRetainsExistingFeaturesWhenAddingOnePhoto() = photos(128, 3) { _, uris ->
        diary(uris.first(), 0) { id ->
            MediaLibraryEditor.add(c, id, uris.take(2), date, null) { _, _ -> }
            val store = tripMemoryStore(c, id)
            val first = store.prepare(repo.getTripById(id)!!).memorySnapshot!!
            check(first.photos.size == 2 && first.photos.values.all { it.features != null })
            MediaLibraryEditor.add(c, id, uris.takeLast(1), date, null) { _, _ -> }
            check(store.snapshot(id) == first)
            val work = mutableSetOf<Int>()
            val next = store.prepare(repo.getTripById(id)!!) { _, total -> work.add(total) }.memorySnapshot!!
            check(work == setOf(1) && next.photos.size == 3 && next.photos.values.all { it.features != null })
            check(first.photos.all { (key, value) -> next.photos[key] == value })
            log("realAnalyzer old=2 added=1 requested=$work preserved=2")
        }
    }

    @Test fun timeAppendWithoutTriggersAndVerifyAllCopiedFiles() = photos(1200, 30) { files, uris ->
        val rounds = InstrumentationRegistry.getArguments().getString("storageBenchmark")?.toIntOrNull()?.coerceIn(1, 16) ?: 2
        val times = mutableListOf<Double>()
        for (iteration in 0..rounds) diary(uris.first(), 1000) { id ->
            val start = SystemClock.elapsedRealtimeNanos()
            MediaLibraryEditor.add(c, id, uris, date, null) { index, _ ->
                if (iteration == 0 && index == 1) runBlocking { repo.renameTrip(id, "Edited", "Subtitle", false) }
            }
            val elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1e6
            if (iteration > 0) times.add(elapsed)
            val trip = checkNotNull(repo.getTripById(id))
            val rows = trip.allMedia().associateBy { it.id }
            check(trip.title == (if (iteration == 0) "Edited" else "Initial"))
            check(trip.totalMediaCount == 1030 && rows.size == 1030)
            repeat(1000) { check(rows.getValue("$id-old-$it").fileName == "$it.jpg") }
            uris.forEachIndexed { i, uri ->
                val item = rows.getValue("$id:added:${TripMediaFiles.hash(uri.toString())}")
                check(item.assignedDayIso == date)
                c.contentResolver.openInputStream(Uri.parse(item.contentUriString))!!.use {
                    check(it.readBytes().contentEquals(files[i].readBytes()))
                }
            }
            log("side=1200 bytes=${files.sumOf { it.length() }} run=$iteration ms=$elapsed count=1030 verified=30")
        }
        times.sort()
        log("rounds=$rounds medianMs=${(times[(rounds-1)/2]+times[rounds/2])/2}")
    }
}
