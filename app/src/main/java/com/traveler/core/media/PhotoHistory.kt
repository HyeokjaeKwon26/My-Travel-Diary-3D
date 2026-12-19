package com.traveler.core.media

import android.content.Context
import androidx.room.withTransaction
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.TripMediaEntity
import com.traveler.core.tasks.TravelTasks
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json

/** Exactly one revision. Never rewrite the journey, diary, route or the original files. */
@Serializable internal data class PhotoRevision(
    val before: TripMemorySnapshot?, val afterKey: String, val afterRows: String?,
    val rows: List<TripMediaEntity> = emptyList()
)
internal object PhotoHistory {
    private val json = Json { ignoreUnknownKeys=true }
    private fun path(directory:File,id:String) = File(directory,TripMediaFiles.hash(id)+".undo")
    fun clear(directory:File,id:String) { path(directory,id).delete() }
    fun available(c:Context,id:String) = path(File(c.filesDir,"trip_memories"),id).isFile
    fun rowKey(rows:List<TripMediaEntity>) = TripMediaFiles.hash(json.encodeToString(rows.sortedBy { it.mediaKey }))
    fun snapshotKey(s:TripMemorySnapshot) = TripMediaFiles.hash(json.encodeToString(s))
    fun save(directory:File,id:String,old:TripMemorySnapshot?,after:TripMemorySnapshot,
             rows:List<TripMediaEntity>?=null,newRows:List<TripMediaEntity>?=null) {
        if (old==null && rows==null) return
        val rev=PhotoRevision(old,snapshotKey(after),newRows?.let(::rowKey),rows.orEmpty())
        val tmp=File.createTempFile("undo-", ".tmp",directory)
        try {
            tmp.writeText(json.encodeToString(rev))
            Files.move(tmp.toPath(),path(directory,id).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
        } finally { tmp.delete() }
    }
    suspend fun undo(c:Context,id:String) = withContext(Dispatchers.IO) {
        val file=path(File(c.filesDir,"trip_memories"),id)
        val rev=json.decodeFromString<PhotoRevision>(file.readText())
        val store=tripMemoryStore(c,id)
        val db=TravelerDatabase.getDatabase(c)
        // A journey without a snapshot is rebuilt lazily the next time it opens.
        val restored=rev.before ?: TripMemorySnapshot(1,"",emptyMap(),emptyMap())
        store.publish(id,restored,db) { publish ->
            val current=store.snapshot(id)
            check(current!=null && snapshotKey(current)==rev.afterKey) { "사진 추천이 달라져 이전 기록으로 덮어쓰지 않았습니다." }
            db.withTransaction {
                check(id !in TripTrash.ids(c) && db.tripDao().getTripById(id)!=null &&
                    TravelTasks.state.value.none { it.active && id in it.trips }) { "여행의 다른 작업을 마친 뒤 다시 시도하세요." }
                if (rev.afterRows != null) {
                    val dao=db.tripMediaDao()
                    check(rowKey(dao.getMediaForTrip(id))==rev.afterRows && rev.rows.all { it.tripId==id }) {
                        "사진을 직접 수정해 이전 상태를 복원할 수 없습니다. 편집 내용은 그대로 남습니다."
                    }
                    dao.deleteMediaForTrip(id)
                    dao.insertMediaItems(rev.rows)
                    db.tripDao().refreshCount(id)
                }
                db.tripDao().recordChange(id,"사진 추천·배치 되돌리기")
                publish()
            }
            file.delete()
        }
    }
}
