package com.traveler.core.media

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class BackupReceiptTest {
    @get:Rule val dir = TemporaryFolder()
    private val c: Context get() = ApplicationProvider.getApplicationContext()
    private val resolver: ShadowContentResolver get() = Shadow.extract(c.contentResolver)

    private fun bind(file: File): Uri {
        val uri = Uri.parse("content://fixture/${file.name}")
        resolver.registerInputStreamSupplier(uri) { file.inputStream() }
        resolver.registerOutputStreamSupplier(uri) { file.outputStream() }
        return uri
    }

    private fun trip(): Trip {
        val photo = dir.newFile("original.jpg").also { it.writeBytes(byteArrayOf(5, 8, 13)) }
        return Trip("receipt", "Original", "2026-01-01", "2026-01-02", 0.0,
            uncertainDateMedia = listOf(MediaItem("a", bind(photo).toString(), photo.name, "image/jpeg", null)),
            totalMediaCount = 1)
    }

    @Test fun missingReplacedAndRevokedCopiesNeverPass() = runBlocking {
        val trip = trip()
        val file = dir.newFile("trip.zip")
        val uri = bind(file)
        PortableTripArchive.export(c, trip, uri)
        check(!BackupCatalog.needsCopy(c, trip))
        val saved = file.readBytes()
        val replaced = saved.copyOf()
        replaced[replaced.lastIndex] = (replaced.last() + 1).toByte()
        file.writeBytes(replaced)
        check(BackupCatalog.needsCopy(c, trip))
        file.writeBytes(saved)
        check(!BackupCatalog.needsCopy(c, trip))
        check(file.delete())
        check(BackupCatalog.needsCopy(c, trip))
        file.writeBytes(saved)
        resolver.registerInputStreamSupplier(uri) { throw SecurityException("permission withdrawn") }
        check(BackupCatalog.needsCopy(c, trip))
        resolver.registerInputStreamSupplier(uri) { throw CancellationException("cancel") }
        check(runCatching { BackupCatalog.needsCopy(c, trip) }.exceptionOrNull() is CancellationException)
    }

    @Test fun legacyReceiptWithoutProviderReferenceRequiresRecheck() = runBlocking {
        val trip = trip()
        PortableTripArchive.export(c, trip, bind(dir.newFile("archive.zip")))
        val prefs = c.getSharedPreferences("backup_catalog", Context.MODE_PRIVATE)
        check(prefs.edit().remove("locations:${trip.id}").commit())
        check(BackupCatalog.needsCopy(c, trip))
    }

    @Test fun splitMetadataAcceptsThirtyTwoGiBAndChecksAllChunkCounts() {
        val hash = "a".repeat(64)
        val gib = 1024L * 1024 * 1024
        val source = trip()
        val image = source.uncertainDateMedia.single()
        fun fixture(bytes: Long, n: Int): PartsBook {
            val file = PackedMedia(image.id, "media/0.bin", bytes, hash)
            return PartsBook(manifest = PortableManifest(trip = source, media = listOf(file)),
                pieces = mapOf(image.id to List(n) { hash }))
        }
        fixture(2 * gib + 1, 65).validateForRestore()
        fixture(32 * gib, 1024).validateForRestore()
        check(runCatching { fixture(32 * gib + 1, 1025).validateForRestore() }.isFailure)
        check(runCatching { fixture(32 * gib, 1023).validateForRestore() }.isFailure)
        check(runCatching { fixture(Long.MAX_VALUE, 1).validateForRestore() }.isFailure)
    }

    @Test fun interruptedExportDoesNotReplaceGoodReceipt() = runBlocking {
        val trip = trip()
        val old = dir.newFile("good.zip")
        PortableTripArchive.export(c, trip, bind(old))
        val bytes = old.readBytes()
        val failed = runCatching {
            PortableTripArchive.export(c, trip.copy(title = "New"), bind(dir.newFile("other.zip"))) { _, _ ->
                throw CancellationException("interrupted")
            }
        }
        check(failed.exceptionOrNull() is CancellationException)
        check(!BackupCatalog.needsCopy(c, trip))
        check(old.readBytes().contentEquals(bytes))
        check(BackupCatalog.needsCopy(c, trip.copy(title = "New")))
    }
}
