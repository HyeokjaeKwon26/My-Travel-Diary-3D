package com.traveler.core.media

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** An isolated SAF tree in the test process. Nothing here is registered in either app's manifest. */
private class TestArchiveTree(private val folder: File) : DocumentsProvider() {
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
    private fun file(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9._-]+")) && id != "." && id != "..")
        return File(folder, id)
    }
    private fun rows(items: List<File>, projection: Array<out String>?): Cursor {
        val names = projection ?: columns
        return MatrixCursor(names).apply {
            for (item in items) addRow(names.map { field ->
                when(field) {
                    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME -> item.name
                    Document.COLUMN_SIZE -> item.length()
                    Document.COLUMN_MIME_TYPE -> "application/octet-stream"
                    else -> null
                }
            }.toTypedArray())
        }
    }
    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?) = rows(emptyList(),projection)
    override fun queryDocument(documentId: String, projection: Array<out String>?) = rows(listOf(file(documentId)),projection)
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?) =
        rows(folder.listFiles().orEmpty().toList(),projection)
    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        parentDocumentId == "root" && file(documentId).exists()
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        check(file(displayName).createNewFile())
        return displayName
    }
    override fun deleteDocument(documentId: String) { check(file(documentId).delete()) }
    var denyZipRead = false
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (denyZipRead && mode == "r" && documentId.endsWith(".zip")) throw SecurityException("read denied")
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }
}

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SplitContinuityAndroidTest {
    @Test fun splitRoundTripMissingCorruptAndRetry() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val restoreId = UUID.randomUUID().toString()
        val folder = File(base.cacheDir, "tree-$id").apply { check(mkdir()) }
        val auth = base.packageName + ".qa" + id
        val provider = TestArchiveTree(folder)
        provider.attachInfo(base, ProviderInfo().apply {
            authority = auth
            exported = true
            grantUriPermissions = true
            readPermission = "android.permission.MANAGE_DOCUMENTS"
            writePermission = readPermission
        })
        val resolver = ContentResolver.wrap(provider)
        val context = object : ContextWrapper(base) {
            override fun getContentResolver(): ContentResolver = resolver
        }
        val tree = DocumentsContract.buildTreeDocumentUri(auth, "root")
        val repo = TripRepositoryImpl(TravelerDatabase.getDatabase(base))
        try {
            val source = File(folder, "proof.mp4")
            RandomAccessFile(source, "rw").use {
                it.seek(32L * 1024 * 1024 + 30)
                it.write(73)
            }
            val media = MediaItem("film", DocumentsContract.buildDocumentUri(auth, source.name).toString(),
                source.name, "video/mp4", null, isRepresentative = true)
            val trip = Trip(id, "Across chunks", "2026-02-03", "2026-02-03", 0.0,
                uncertainDateMedia = listOf(media), totalMediaCount = 1)
            val archive = FolderArchive(context, tree)
            val name = archive.write(trip) { _, _ -> }
            fun chunks() = folder.listFiles().orEmpty().filter { it.extension == "part" }
            check(chunks().size == 2)
            check(!BackupCatalog.needsCopy(context, trip))
            check(archive.list().single().size == source.length())
            val end = chunks().single { it.length() == 31L }
            val saved = end.readBytes()
            end.writeBytes(ByteArray(saved.size))
            check(BackupCatalog.inspect(context,trip) == BackupCheck.DESTINATION)
            check(runCatching { archive.restore(name, restoreId) { _, _ -> } }.isFailure)
            check(repo.getTripById(restoreId) == null)
            check(end.delete())
            check(BackupCatalog.inspect(context,trip) == BackupCheck.DESTINATION)
            check(archive.write(trip) { _, _ -> } == name)
            check(chunks().size == 2 && end.readBytes().contentEquals(saved))
            val stopped = runCatching {
                archive.restore(name, restoreId) { _, _ -> throw CancellationException("interrupted") }
            }
            check(stopped.exceptionOrNull() is CancellationException)
            check(repo.getTripById(restoreId) == null)
            check(!TripMediaFiles.directory(base, restoreId).exists())
            check(source.delete())
            check(archive.restore(name, restoreId) { _, _ -> } == restoreId)
            val restored = checkNotNull(repo.getTripById(restoreId)).allMedia().single()
            check(restored.isRepresentative && restored.id == "$restoreId:film")
            val stored = File(TripMediaFiles.directory(base,restoreId),TripMediaFiles.name(restored))
            check(stored.length() == 32L * 1024 * 1024 + 31)
            RandomAccessFile(stored,"r").use {
                it.seek(it.length() - 1)
                check(it.read() == 73)
            }
            check(archive.restore(name, restoreId) { _, _ -> } == restoreId)

            // Provider accepts the write but revokes access before verification.
            provider.denyZipRead = true
            val blocked = Trip("$id-blocked","Proof","2026-02-03","2026-02-03",0.0)
            val writeOnly = runCatching { BackupCatalog.exportToFolder(context,blocked,tree) { _,_ -> } }
            check(writeOnly.isFailure)
            check(folder.listFiles().orEmpty().single { it.extension == "zip" }.length() > 0L)
            check(BackupCatalog.needsCopy(context,blocked))
        } finally {
            BackupCatalog.forget(context,id)
            BackupCatalog.forget(context,"$id-blocked")
            repo.deleteTrip(restoreId)
            TripMediaFiles.delete(base, restoreId)
            folder.deleteRecursively()
        }
    }
}
