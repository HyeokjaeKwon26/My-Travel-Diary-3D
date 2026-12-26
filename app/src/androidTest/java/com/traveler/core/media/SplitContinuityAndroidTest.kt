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
        if (id == "root") return folder
        require(id.split('/').all { it.matches(Regex("[A-Za-z0-9._-]+")) && it != "." && it != ".." })
        return File(folder,id)
    }
    private fun rows(items: List<File>, projection: Array<out String>?): Cursor {
        val names = projection ?: columns
        return MatrixCursor(names).apply {
            for (item in items) addRow(names.map { field ->
                when(field) {
                    Document.COLUMN_DOCUMENT_ID -> item.relativeTo(folder).invariantSeparatorsPath
                    Document.COLUMN_DISPLAY_NAME -> item.name
                    Document.COLUMN_SIZE -> item.length()
                    Document.COLUMN_MIME_TYPE -> if (item.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
                    else -> null
                }
            }.toTypedArray())
        }
    }
    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?) = rows(emptyList(),projection)
    override fun queryDocument(documentId: String, projection: Array<out String>?) = rows(listOf(file(documentId)),projection)
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?) =
        rows(file(parentDocumentId).listFiles().orEmpty().toList(),projection)
    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        file(documentId).exists() && file(documentId).toPath().startsWith(file(parentDocumentId).toPath())
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val id = if (parentDocumentId == "root") displayName else "$parentDocumentId/$displayName"
        check(if (mimeType == Document.MIME_TYPE_DIR) file(id).mkdir() else file(id).createNewFile())
        return id
    }
    override fun deleteDocument(documentId: String) { check(file(documentId).delete()) }
    var denyOriginal = false
    var denyManifest = false
    var denyZipRead = false
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (denyOriginal && documentId == "source.jpg") throw SecurityException("read denied")
        if (denyManifest && documentId.endsWith(".json") && mode == "r") throw SecurityException("read denied")
        if (denyZipRead && mode == "r" && documentId.endsWith(".zip")) throw SecurityException("read denied")
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    }
}

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SplitContinuityAndroidTest {
    @Test fun automaticBackupsSkipUnchangedAuditAndKeepLastGoodCopy() = runBlocking {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val folder = File(base.cacheDir,"auto-$id").apply { check(mkdir()) }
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
        val tree = DocumentsContract.buildTreeDocumentUri(auth,"root")
        val source = File(folder,"source.jpg").apply { writeText("original proof") }
        val photo = MediaItem("first",DocumentsContract.buildDocumentUri(auth,source.name).toString(),
            source.name,"image/jpeg",null,isRepresentative=true)
        val original = Trip(id,"Original","2026-01-01","2026-01-01",0.0,
            uncertainDateMedia=listOf(photo), totalMediaCount=1)
        try {
            val job = AutomaticBackup.request(base,false,true,id)
            check(job.isPeriodic && job.isPersisted && job.isRequireCharging && job.isRequireStorageNotLow)
            check(job.networkType == android.app.job.JobInfo.NETWORK_TYPE_UNMETERED)
            val root = AutomaticBackup.folder(context,tree)
            val expectedName = if (base.packageName.contains(".threed.")) "MyTravelDiary-3D" else "MyTravelDiary-2D"
            check(DocumentsContract.getDocumentId(root) == expectedName)
            check(root == AutomaticBackup.folder(context,tree))
            val archive = FolderArchive(context,root)
            val now = System.currentTimeMillis()
            suspend fun save(t: Trip, elapsedDays: Int = 0, stop: Boolean = false): AutomaticBackup.Outcome =
                AutomaticBackup.copy(context,root,archive.manifestNames(),t,now + elapsedDays * AutomaticBackup.DAY,{ t }) {
                    _, _ -> if (stop) throw CancellationException("stop")
                }
            check(save(original) == AutomaticBackup.Outcome.COPIED)
            check(archive.list().single().title.contains("Original"))
            val saved = BackupCatalog.history(context,id).single()
            check(saved.manifest != null && saved.uri == root.toString())
            check(folder.listFiles().orEmpty().none { it.extension == "part" })
            // If an unchanged scan tries to read the original this must fail.
            provider.denyOriginal = true
            check(save(original,1) == AutomaticBackup.Outcome.UNCHANGED)
            check(runCatching { save(original,8) }.isFailure)
            provider.denyOriginal = false
            check(save(original,8) == AutomaticBackup.Outcome.VERIFIED)
            source.writeText("different bytes")
            check(save(original,16) == AutomaticBackup.Outcome.COPIED)
            val edited = original.copy(title="Edited")
            check(runCatching { save(edited,17,true) }.exceptionOrNull() is CancellationException)
            check(archive.list().size == 2)
            provider.denyManifest = true
            check(runCatching { save(edited,17) }.isFailure)
            check(BackupCatalog.history(context,id).size == 2)
            provider.denyManifest = false
            saved.verify(context)
            check(save(edited,17) == AutomaticBackup.Outcome.COPIED)
            check(archive.list().size == 3)
            check(File(folder,expectedName).listFiles().orEmpty().count { it.extension == "part" } == 2)
            check(BackupCatalog.inspect(context,edited) == BackupCheck.CURRENT)
            check(runCatching {
                AutomaticBackup.copy(context,root,archive.manifestNames(),original,now,{ edited }) { _, _ -> }
            }.isFailure)
            check(BackupCatalog.inspect(context,edited) == BackupCheck.CURRENT)
            saved.verify(context)

            // A damaged existing part never gets overwritten or removed.
            val damaged = File(folder,expectedName).listFiles().orEmpty().single {
                it.extension == "part" && it.readText() == "different bytes"
            }
            damaged.writeText("broken")
            check(runCatching { save(edited,25) }.exceptionOrNull() is DamagedStoredPart)
            val fresh = AutomaticBackup.folder(context,tree,fresh=true)
            check(fresh != root)
            check(AutomaticBackup.copy(context,fresh,emptySet(),edited,now,{edited}) { _, _ -> } == AutomaticBackup.Outcome.COPIED)
            check(damaged.readText() == "broken")
            check(BackupCatalog.inspect(context,edited) == BackupCheck.CURRENT)
            saved.verify(context)
        } finally {
            BackupCatalog.forget(context,id)
            folder.deleteRecursively()
        }
    }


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
