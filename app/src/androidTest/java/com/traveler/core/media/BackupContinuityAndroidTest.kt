package com.traveler.core.media

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.terrain.TripArchive
import com.traveler.core.model.BookEdits
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.home.restoreTask
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BackupContinuityAndroidTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(c))
    private fun uri(file: File): Uri = Uri.parse(TripMediaFiles.uri(c, file))
    private fun id() = UUID.randomUUID().toString()

    /** Hand-written archives, independent of today's exporter. No app-specific content grants for the ZIP. */
    @Test fun legacyRecordsFromBothEditionsAndPortableV2() = runBlocking {
        val file = File(fixtureDir(c), "legacy-${id()}.backup")
        val target = uri(file)
        val trip = """
            {"id":"legacy","title":"2020 trip","startDateIso":"2020-05-01","endDateIso":"2020-05-02",
             "totalDistanceMeters":500.0,"totalMediaCount":1,"createdAtEpochMs":1590000000000,
             "bookEdits":{"coverId":"p","tripSubtitle":"My edits",
              "chapters":{"undated":{"note":"Keep this","photoIds":["p"]}}},
             "uncertainDateMedia":[{"id":"p","contentUriString":"content://legacy/0","fileName":"p.jpg",
             "mimeType":"image/jpeg","timestampEpochMs":null,"isRepresentative":true}]}
        """.trimIndent()
        val draft = """{"STANDARD":{"ids":["p"],"holds":{"p":3}}}"""
        for (format in listOf("MyTravelDiary","MyTravelDiary3D","MyTravelDiaryMedia")) {
            val slot = id()
            val zip = format == "MyTravelDiaryMedia"
            val payload = "original".toByteArray()
            try {
                if (zip) {
                    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(payload).fastDigestHex()
                    val manifest = """
                        {"format":"MyTravelDiaryMedia","version":2,"trip":$trip,
                         "media":[{"id":"p","path":"media/0.bin","bytes":${payload.size},"sha256":"$hash"}],
                         "movieDrafts":$draft}
                    """.trimIndent()
                    java.util.zip.ZipOutputStream(file.outputStream()).use { out ->
                        out.putNextEntry(java.util.zip.ZipEntry("media/0.bin"))
                        out.write(payload)
                        out.closeEntry()
                        out.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                        out.write(manifest.toByteArray())
                        out.closeEntry()
                    }
                } else file.writeText("""{"format":"$format","version":1,"trip":$trip,"movieDrafts":$draft}""")
                val preview = BackupCatalog.preview(c,target,emptyList())
                check(preview.containsMedia == zip && preview.movieDrafts == 1 && preview.photos == 1)
                check(TripArchive.restoreChecked(c,target,slot,preview.digest) == slot)
                val loaded = checkNotNull(repo.getTripById(slot))
                val photo = loaded.allMedia().single()
                check(photo.isRepresentative && photo.id == "$slot:p")
                check(loaded.bookEdits.coverId == photo.id && loaded.bookEdits.tripSubtitle == "My edits")
                val chapter = loaded.bookEdits.chapters.getValue("undated")
                check(chapter.note == "Keep this" && chapter.photoIds == listOf(photo.id))
                val cut = com.traveler.feature.video.FilmDrafts(c,slot).snapshot().getValue("STANDARD")
                check(cut.ids == listOf(photo.id) && cut.holds[photo.id] == 3)
                if (zip) {
                    val input = checkNotNull(c.contentResolver.openInputStream(Uri.parse(photo.contentUriString)))
                    check(input.use { it.readBytes() }.contentEquals(payload))
                } else check(photo.contentUriString == "content://legacy/0")
            } finally {
                repo.deleteTrip(slot)
                TripMediaFiles.delete(c,slot)
                com.traveler.feature.video.FilmDrafts(c,slot).clear()
                file.delete()
            }
        }
    }

    @Test fun replacementWithAnotherValidArchiveAfterPreviewIsRejected() = runBlocking {
        val original = id()
        val archive = File(fixtureDir(c), "$original.travel")
        val source = Trip(original,"First", "2026-01-01", "2026-01-01", 0.0)
        val target = uri(archive)
        try {
            for (zip in listOf(false, true)) {
                val reserved = id()
                suspend fun export(trip: Trip) {
                    if (zip) PortableTripArchive.export(c,trip,target) else TripArchive.export(c,trip,target)
                }
                export(source)
                val approved = BackupCatalog.preview(c,target,emptyList())
                export(source.copy(title = "Other"))
                check(BackupCatalog.preview(c,target,emptyList()).digest != approved.digest)
                val attempt = runCatching { TripArchive.restoreChecked(c,target,reserved,approved.digest) }
                check(attempt.isFailure)
                check(repo.getTripById(reserved) == null)
                check(!TripMediaFiles.directory(c,reserved).exists())
                check(!File(TripMediaFiles.root(c),"restore-$reserved").exists())
            }
        } finally {
            BackupCatalog.forget(c,original)
            archive.delete()
        }
        Unit
    }

    @Test fun fiveReceiptsAndRecoveryAfterInterruptedPublish() = runBlocking {
        val original = id()
        val slot = id()
        val folder = File(fixtureDir(c), "copies-$original").apply { check(mkdir()) }
        val sourceFile = File(folder, "original.jpg")
        val bytes = ByteArray(256 * 1024 + 113) { (it * 17).toByte() }
        sourceFile.writeBytes(bytes)
        val item = MediaItem("rep", uri(sourceFile).toString(), "original.jpg", "image/jpeg", null, isRepresentative = true)
        val source = Trip(original,"Home", "2026-02-01", "2026-02-02", 0.0,
            uncertainDateMedia = listOf(item), totalMediaCount = 1,
            bookEdits = BookEdits(coverId = item.id, tripSubtitle = "A saved caption"))
        repo.saveTrip(source)
        try {
            val docs = (1..6).map { i ->
                File(folder, "v$i.zip").also {
                    PortableTripArchive.export(c,source.copy(title = "V$i"),uri(it))
                }
            }
            val versions = BackupCatalog.history(c,original)
            check(versions.size == 5 && versions.map { it.uri } == docs.drop(1).reversed().map { uri(it).toString() })
            check(docs.first().exists())
            val receipt = versions.last()
            val task = receipt.restoreTask()
            check(task.kind == "RESTORE" && task.uris == listOf(receipt.uri))
            check(task.options[receipt.uri] == receipt.digest)
            check(sourceFile.delete())
            receipt.verify(c)
            val target = Uri.parse(receipt.uri)
            val reserved = TripMediaFiles.directory(c,slot)
            // A foreign directory must survive. A staged directory with an ownership marker can be retried.
            check(reserved.mkdir())
            val unrelated = File(reserved,"other").apply { writeText("before") }
            check(runCatching { TripArchive.restoreChecked(c,target,slot,receipt.digest) }.isFailure)
            check(unrelated.readText() == "before")
            check(unrelated.delete() && reserved.delete())
            val interrupted = RestoreFiles(c,slot)
            val stage = interrupted.prepare()
            File(stage, "partial").writeText("pending")
            interrupted.publish(stage)
            check(TripArchive.restoreChecked(c,target,slot,receipt.digest) == slot)
            val restored = checkNotNull(repo.getTripById(slot))
            check(restored.title == "V2" && restored.bookEdits.tripSubtitle == "A saved caption")
            val photo = restored.allMedia().single()
            check(photo.isRepresentative && photo.id == "$slot:rep" && restored.bookEdits.coverId == photo.id)
            check(!File(reserved,"partial").exists() && !File(reserved,".restore-owner").exists())
            val stream = checkNotNull(c.contentResolver.openInputStream(Uri.parse(photo.contentUriString)))
            check(stream.use { it.readBytes() }.contentEquals(bytes))
            check(TripArchive.restoreChecked(c,target,slot,receipt.digest) == slot)
            check(repo.getTripById(original)?.title == "Home")
            BackupCatalog.forget(c,original)
            check(BackupCatalog.history(c,original).isEmpty() && docs.all { it.exists() })
        } finally {
            BackupCatalog.forget(c,original)
            repo.deleteTrip(slot)
            repo.deleteTrip(original)
            TripMediaFiles.delete(c,slot)
            folder.deleteRecursively()
        }
        Unit
    }
}
