package com.traveler.core.media

import android.content.Context
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.MemoryCommit
import com.traveler.core.tasks.TravelTasks
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.video.FilmDrafts
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

/** The delete decision and its token commit together. Never sweep arbitrary folders. */
internal object TripPurge {
    private const val PREFIX = "purge:"
    internal fun owns(stored:String?, token:String, restored:Boolean) =
        stored == token && token.isNotBlank() && !restored

    suspend fun remove(context:Context, id:String) = withContext(NonCancellable + Dispatchers.IO) {
        val c = context.applicationContext
        val db = TravelerDatabase.getDatabase(c)
        val token = UUID.randomUUID().toString()
        TripMediaFiles.lock.withLock {
            db.withTransaction {
                check(id in TripTrash.ids(c) && db.tripDao().getTripById(id) != null &&
                    TravelTasks.state.value.none { it.active && id in it.trips }) { "여행이나 작업 상태가 변경됐습니다." }
                TripRepositoryImpl(db).deleteTrip(id)
                db.tripDao().commitMemory(MemoryCommit(PREFIX+id, token))
            }
            db.withTransaction { finish(c,db.openHelper.writableDatabase,id,token) }
        }
    }

    // Caller owns the SQLite writer. A restore that won the race invalidates our ticket.
    private fun finish(c:Context, db:SupportSQLiteDatabase, id:String, token:String) {
        val key = PREFIX+id
        val stored = db.query("SELECT token FROM memory_commits WHERE journey=?",arrayOf(key))
            .use { if (it.moveToFirst()) it.getString(0) else null }
        val restored = db.query("SELECT 1 FROM trips WHERE id=?",arrayOf(id)).use { it.moveToFirst() }
        if (owns(stored,token,restored)) {
            val dir = TripMediaFiles.directory(c,id)
            check(!dir.exists() || dir.deleteRecursively()) { "보관본 정리를 다음 실행에서 이어갑니다." }
            val hash = TripMediaFiles.hash(id)
            for (suffix in listOf(".undo",".pending",".json",".route.gz")) {
                val file = File(File(c.filesDir,"trip_memories"),hash+suffix)
                check(!file.exists() || file.delete()) { "사진 분석 기록 정리를 다음 실행에서 이어갑니다." }
            }
            db.execSQL("DELETE FROM memory_commits WHERE journey=?", arrayOf("$hash.route"))
            PhotoTaste.forget(c,id)
            FilmDrafts(c,id).clear()
            BackupCatalog.forget(c,id)
            TripTrash.restore(c,id)
        }
        db.execSQL("DELETE FROM memory_commits WHERE journey=? AND token=?",arrayOf(key,token))
    }

    fun recover(c:Context,db:SupportSQLiteDatabase) {
        val pending = db.query("SELECT journey,token FROM memory_commits WHERE journey LIKE 'purge:%'").use {
            buildList { while(it.moveToNext()) add(it.getString(0).removePrefix(PREFIX) to it.getString(1)) }
        }
        for ((id,token) in pending) {
            db.beginTransaction()
            try {
                finish(c,db,id,token)
                db.setTransactionSuccessful()
            } catch (_: Exception) {
                // Retain the ticket for retry. A failed cleanup must not prevent opening the library.
                android.util.Log.w("TripPurge","Pending storage cleanup")
            } finally { db.endTransaction() }
        }
    }
}
