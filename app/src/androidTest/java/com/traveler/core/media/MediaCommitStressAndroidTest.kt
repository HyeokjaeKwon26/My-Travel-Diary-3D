package com.traveler.core.media

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaCommitStressAndroidTest {
    /** Reproducible write interleavings, including deletion, ID re-use, cancellation and retry. */
    @Test fun interleave() = runBlocking(Dispatchers.IO) {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val rounds = InstrumentationRegistry.getArguments().getString("storageStress")?.toIntOrNull()?.coerceIn(1, 5000) ?: 10
        val db = TravelerDatabase.getDatabase(c)
        val repo = TripRepositoryImpl(db)
        val date = "2026-01-01"
        val seed = UUID.randomUUID().toString()
        val files = List(4) { i -> File(fixtureDir(c), "$seed-$i.jpg").apply { writeText("source-$i-$seed") } }
        val inputs = files.map { Uri.parse(TripMediaFiles.uri(c, it)) }
        val cases = IntArray(10)
        try {
            repeat(rounds) { i ->
                val id = "$seed-$i"
                val kind = i % 10
                val photos = List(2 + i / 10 % 3) { inputs[(it + i / 30) % 4] }
                val at = 1 + i / 30 % photos.size
                val original = MediaItem("$id-old", inputs[0].toString(), "old.jpg", "image/jpeg", null)
                val first = Trip(id, "Original", date, date, 0.0, uncertainDateMedia = listOf(original),
                    totalMediaCount = 1, createdAtEpochMs = 100L)
                try {
                    repo.saveTrip(first)
                    val result = runCatching {
                        MediaLibraryEditor.add(c, id, photos + photos.first(), date, null) { step, _ ->
                            if (step == at) runBlocking {
                                repo.renameTrip(id, "Edit $i", "Book $i", false)
                                when (kind) {
                                    0 -> repo.deleteTrip(id)
                                    1 -> TripTrash.move(c, id)
                                    2 -> throw IOException("Simulated interrupted read")
                                    3 -> throw CancellationException("cancel")
                                    4 -> {
                                        repo.deleteTrip(id)
                                        repo.saveTrip(first.copy(title = "Replacement", createdAtEpochMs = 200L))
                                    }
                                    5 -> repo.setRepresentativeMedia(id, original.id, true)
                                    6 -> MediaLibraryEditor.place(c, id, original.id, date, null)
                                    7 -> repo.renameTrip(id, "Later $i", "Book $i", false)
                                    8 -> repo.editBook(id) { it.copy(tripSubtitle = "Later $i") }
                                    else -> Unit
                                }
                            }
                        }
                    }
                    check(result.isFailure == (kind < 5)) { "case $i $result" }
                    val saved = repo.getTripById(id)
                    when (kind) {
                        0 -> check(saved == null && db.tripMediaDao().countForTrip(id) == 0)
                        4 -> check(saved?.title == "Replacement" && saved.allMedia().size == 1)
                        else -> {
                            checkNotNull(saved)
                            check(saved.title == (if (kind == 7) "Later $i" else "Edit $i"))
                            check(saved.bookEdits.tripSubtitle == (if (kind == 8) "Later $i" else "Book $i"))
                            if (kind < 5) check(saved.allMedia().size == 1)
                            if (kind == 1) TripTrash.restore(c, id)
                            MediaLibraryEditor.add(c, id, photos, date, null) { _, _ -> }
                            val end = checkNotNull(repo.getTripById(id))
                            check(end.title == saved.title && end.bookEdits == saved.bookEdits)
                            check(end.totalMediaCount == 1 + photos.size && end.allMedia().size == end.totalMediaCount)
                            val kept = end.allMedia().single { it.id == original.id }
                            check(kept.isRepresentative == (kind == 5))
                            check(kept.isUserLocationOverride == (kind == 6))
                            photos.forEach { uri ->
                                val item = end.allMedia().single { it.id == "$id:added:${TripMediaFiles.hash(uri.toString())}" }
                                check(File(TripMediaFiles.directory(c, id), TripMediaFiles.name(item)).readText() ==
                                    files[inputs.indexOf(uri)].readText())
                            }
                        }
                    }
                    cases[kind]++
                } finally {
                    if (kind == 1) TripTrash.restore(c, id)
                    repo.deleteTrip(id)
                    TripMediaFiles.delete(c, id)
                    if (kind == 5) db.userOverrideDao().deleteOverride("MEDIA_REPRESENTATIVE", original.id)
                }
                if ((i+1) % 100 == 0) Log.i("Storage12", "${c.packageName} schedules=${i+1}")
            }
            val line = "${c.packageName} schedules=$rounds passed=${cases.sum()} cases=${cases.joinToString()}"
            Log.i("Storage12", line)
            File(c.cacheDir, "storage12.txt").appendText("$line\n")
        } finally { files.forEach { it.delete() } }
    }
}
