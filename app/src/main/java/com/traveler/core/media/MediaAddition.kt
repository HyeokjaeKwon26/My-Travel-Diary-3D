package com.traveler.core.media

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.MediaItem
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One writer in MediaLibraryEditor owns this staging area. Never expose a partially copied
 * file, trust an unregistered copy from an earlier attempt, or wait on a provider inside Room.
 * The database is opened before staging. Its onOpen callback reconciles an interrupted batch.
 */
internal class MediaAddition(private val context: Context, private val tripId: String) {
    @Serializable
    internal data class Journal(val tripId: String, val names: Map<String, String>)

    private val pending = File(context.filesDir, STAGE)
    private val target = TripMediaFiles.directory(context, tripId)
    private val marker = File(pending, MARKER)
    private val names = linkedMapOf<String, String>()
    private var bytes = 0L

    suspend fun stage(item: MediaItem, uri: Uri): MediaItem {
        check(!marker.exists()) { "이전 작업 정리가 필요합니다. 앱을 다시 열어 주세요." }
        check(pending.isDirectory || pending.mkdirs())
        val name = TripMediaFiles.name(item)
        val temp = File(pending, "$name.part")
        names[item.id] = name
        val size = (context.contentResolver.openInputStream(uri) ?: error("선택한 파일을 읽을 수 없습니다.")).use { src ->
            temp.outputStream().use { dst ->
                TripMediaFiles.copy(src, dst, minOf(TripMediaFiles.LOCAL_FILE_BYTES, TripMediaFiles.LOCAL_TOTAL_BYTES - bytes), pending)
            }
        }
        require(size > 0L) { "빈 파일을 추가할 수 없습니다." }
        bytes += size
        return item.copy(contentUriString = TripMediaFiles.uri(context, File(target, name)))
    }

    suspend fun commit(db: TravelerDatabase, insert: suspend () -> Unit) = TripMediaFiles.lock.withLock {
        val active = currentCoroutineContext()
        val oldBytes = target.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".pending") }.sumOf { it.length() }
        check(bytes <= TripMediaFiles.LOCAL_TOTAL_BYTES - oldBytes) { "보관 용량 한도를 넘었습니다. 사진과 동영상 용량을 확인하세요." }
        val journal = Journal(tripId, names)
        val writer = File(pending, "$MARKER.part")
        writer.outputStream().use {
            it.write(Json.encodeToString(journal).toByteArray())
            it.fd.sync()
        }
        active.ensureActive()
        withContext(NonCancellable) {
            try {
                db.withTransaction {
                    active.ensureActive()
                    insert() // ABORT on duplicate keys, before touching any destination.
                    check(target.isDirectory || target.mkdirs())
                    move(writer, marker)
                    for (name in names.values) {
                        active.ensureActive()
                        move(File(pending, "$name.part"), File(target, name))
                    }
                    active.ensureActive()
                }
                marker.delete()
            } catch (error: Throwable) {
                // Query the commit outcome instead of assuming the transaction rolled back.
                if (marker.isFile) recover(context, db.openHelper.writableDatabase)
                throw error
            }
        }
    }

    fun cleanUnpublished() {
        names.values.forEach { File(pending, "$it.part").delete() }
        File(pending, "$MARKER.part").delete()
    }

    companion object {
        internal const val STAGE = "media_additions"
        internal const val MARKER = "publishing.json"
        private fun move(from: File, to: File) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }

        fun recover(context: Context, db: SupportSQLiteDatabase) {
            val dir = File(context.filesDir, STAGE)
            if (!dir.isDirectory) return
            val marker = File(dir, MARKER)
            if (marker.isFile) {
                // A malformed marker cannot authorize deletion or prevent opening the diary.
                val journal = runCatching { Json.decodeFromString<Journal>(marker.readText()) }.getOrNull() ?: return
                val target = TripMediaFiles.directory(context, journal.tripId)
                val prefix = "${journal.tripId}:added:"
                val valid = Regex("[0-9a-f]{64}")
                val extension = Regex("[a-zA-Z0-9]{1,10}")
                for ((key, name) in journal.names) {
                    if (!key.startsWith(prefix) || !valid.matches(key.removePrefix(prefix)) ||
                        !name.startsWith(TripMediaFiles.hash(key) + ".") || !extension.matches(name.substringAfter('.'))) continue
                    val committed = db.query("SELECT 1 FROM trip_media WHERE tripId=? AND mediaKey=?",
                        arrayOf(journal.tripId, key)).use { it.moveToFirst() }
                    if (!committed) File(target, name).delete()
                }
                marker.delete()
            }
            dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".part") }.forEach { it.delete() }
        }
    }
}
