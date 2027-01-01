package com.traveler.core.media

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.TripEntity
import com.traveler.core.database.entity.UserOverrideEntity
import com.traveler.core.database.entity.VisitEntity
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.home.LibraryIndex
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

object MediaLibraryEditor {
    private val edits = Mutex()
    internal const val MAX_BATCH = 500

    private suspend fun TravelerDatabase.editable(c: Context, id: String, day: String?): TripEntity {
        val trip = tripDao().getTripById(id)
        check(trip != null && id !in TripTrash.ids(c)) { "여행을 찾을 수 없습니다. 서재를 다시 열어 주세요." }
        if (day != null) {
            val date = runCatching { LocalDate.parse(day) }.getOrNull()
            require(date != null && date in LocalDate.parse(trip.startDateIso)..LocalDate.parse(trip.endDateIso)) {
                "여행 기간 안의 날짜를 선택하세요."
            }
        }
        return trip
    }

    private suspend fun TravelerDatabase.validateDay(id: String, visit: VisitEntity?, date: String?) {
        if (visit == null) return
        val trip = checkNotNull(tripDao().getTripById(id))
        val expected = DiaryReviewRules.visitDay(visit.startTimestampEpochMs, visit.timezoneId, trip.startDateIso, trip.endDateIso)
        require(date == expected) { "방문일 $expected 과 사진 날짜가 다릅니다. 날짜 또는 장소를 다시 선택하세요." }
    }

    private suspend fun TravelerDatabase.target(tripId: String, visitId: String?): VisitEntity? =
        visitId?.let { checkNotNull(visitDao().visit(tripId, it)) { "이 여행의 방문지를 다시 선택하세요." } }

    private fun changed(c: Context, id: String) {
        // The inventory fingerprint includes time, placement, manual choices and clip settings.
        // Keep per-photo features. prepare() will re-rank and analyse just the changed input keys.
        PhotoHistory.clear(File(c.filesDir, "trip_memories"), id)
        LibraryIndex.changed(id)
    }

    suspend fun add(c: Context, tripId: String, sources: List<Uri>, day: String?, visitId: String?,
                    progress: (Int, Int) -> Unit) = withContext(Dispatchers.IO) {
        require(sources.size in 1..MAX_BATCH) { "한 번에 최대 500개를 추가할 수 있습니다." }
        edits.withLock {
            val db = TravelerDatabase.getDatabase(c)
            val repo = TripRepositoryImpl(db)
            val date = day?.takeUnless { it.isBlank() }
            val where = visitId?.takeUnless { it.isBlank() }
            val selected = sources.distinct().associateBy { "$tripId:added:${TripMediaFiles.hash(it.toString())}" }
            val head = db.editable(c, tripId, date)
            val visit = db.target(tripId, where)
            db.validateDay(tripId, visit, date)
            val saved = db.tripMediaDao().existingKeys(tripId, selected.keys.toList()).toHashSet()
            val count = selected.size - saved.size
            if (count > 0) check(db.tripMediaDao().countForTrip(tripId) + count <= TripMediaFiles.MAX_MEDIA) {
                "한 여행의 사진·동영상 개수 한도를 넘었습니다."
            }
            val additions = mutableListOf<MediaItem>()
            val files = MediaAddition(c, tripId)
            try {
                selected.entries.forEachIndexed { index, (id, uri) ->
                    currentCoroutineContext().ensureActive()
                    if (id !in saved) {
                        val mime = c.contentResolver.getType(uri) ?: error("파일 형식을 확인할 수 없습니다.")
                        require(mime.startsWith("image/") || mime.startsWith("video/")) { "사진과 동영상만 추가할 수 있습니다." }
                        val item = MediaItem(id, uri.toString(), MediaMigration.displayName(c, uri) ?: "added-media", mime, null,
                            location = visit?.let { GeoPoint(it.latitude, it.longitude) },
                            matchedVisitId = where, isUserLocationOverride = visit != null,
                            assignedDayIso = date,
                            dayAssignmentConfidence = if (date == null) DayAssignmentConfidence.UNKNOWN else DayAssignmentConfidence.EXACT,
                            dayAssignmentProvenance = date?.let { "USER_SELECTED" })
                        additions += files.stage(item, uri)
                    }
                    progress(index + 1, selected.size)
                }
                if (additions.isNotEmpty()) {
                    val rows = additions.map { repo.mapMediaItemToEntity(tripId, it) }
                    files.commit(db) {
                        val now = db.editable(c, tripId, date)
                        val current = db.target(tripId, where)
                        check(now.createdAtEpochMs == head.createdAtEpochMs &&
                            current?.latitude == visit?.latitude && current?.longitude == visit?.longitude) {
                            "여행 정보가 달라졌습니다. 파일을 다시 선택해 주세요."
                        }
                        check(db.tripMediaDao().countForTrip(tripId) + rows.size <= TripMediaFiles.MAX_MEDIA) {
                            "한 여행의 사진·동영상 개수 한도를 넘었습니다."
                        }
                        db.tripMediaDao().append(rows)
                        db.tripDao().refreshCount(tripId)
                        db.tripDao().recordChange(tripId, "사진·동영상 ${rows.size}개 추가")
                    }
                    changed(c, tripId)
                }
            } finally {
                files.cleanUnpublished()
            }
        }
    }

    suspend fun setClip(c: Context, tripId: String, mediaId: String, clip: VideoClip) = withContext(Dispatchers.IO) {
        clip.validate()
        val db = TravelerDatabase.getDatabase(c)
        db.withTransaction {
            db.editable(c, tripId, null)
            val media = db.tripMediaDao().media(tripId, mediaId)
            require(media != null && media.mimeType.startsWith("video/")) { "동영상을 다시 선택하세요." }
            db.userOverrideDao().insertOverride(UserOverrideEntity(
                id = "VIDEO_CLIP:$tripId:$mediaId", targetType = "VIDEO_CLIP",
                targetSourceId = "$tripId:$mediaId", overrideValue = Json.encodeToString(clip)))
            if (clip.enabled) {
                check(TripRepositoryImpl(db).writeRepresentative(tripId, mediaId, true))
            }
            db.tripDao().recordChange(tripId, "동영상 구간·소리 변경")
        }
        changed(c, tripId)
    }

    suspend fun place(c: Context, tripId: String, mediaId: String, day: String?, visitId: String?) =
        placeSelected(c, tripId, listOf(mediaId), day, visitId, allowManual = true)

    /** All selected photos must still be editable. A manual change to any one aborts the entire move. */
    suspend fun placeMany(c: Context, tripId: String, mediaIds: Set<String>, day: String, visitId: String) =
        placeSelected(c, tripId, mediaIds.toList(), day, visitId, allowManual = false)

    private suspend fun placeSelected(c: Context, tripId: String, ids: List<String>, day: String?,
                                      visitId: String?, allowManual: Boolean) = withContext(Dispatchers.IO) {
        require(ids.size in 1..MAX_BATCH) { "사진을 1장부터 500장까지 선택하세요." }
        val db = TravelerDatabase.getDatabase(c)
        db.withTransaction {
            db.editable(c, tripId, day)
            val visit = db.target(tripId, visitId)
            db.validateDay(tripId, visit, day)
            val confidence = if (day == null) DayAssignmentConfidence.UNKNOWN else DayAssignmentConfidence.EXACT
            val updated = db.tripMediaDao().place(tripId, ids, day, confidence.name,
                visitId, visit?.latitude, visit?.longitude, allowManual)
            check(updated == ids.size) { "직접 편집했거나 사라진 사진이 있어 변경하지 않았습니다. 사진을 다시 선택하세요." }
            db.tripDao().recordChange(tripId, "사진 ${updated}개 날짜·장소 변경")
        }
        changed(c, tripId)
    }
}
