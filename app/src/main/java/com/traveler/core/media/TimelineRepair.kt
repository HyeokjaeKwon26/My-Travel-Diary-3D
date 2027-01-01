package com.traveler.core.media

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.traveler.core.classifier.RuleBasedTransportClassifier
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.MovementSegmentEntity
import com.traveler.core.model.*
import com.traveler.core.tasks.TravelTasks
import com.traveler.core.timeline.GoogleTimelineJsonParser
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.domain.usecase.CreateTripUseCase
import com.traveler.feature.map.environment.ChartStore
import com.traveler.feature.home.LibraryIndex
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import com.traveler.core.database.entity.MemoryCommit
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import kotlin.math.abs

internal data class RoutePreview(val before:Double,val after:Double,val changes:List<String>,
    val kept:Int,val media:Int,val undo:Boolean,val apply:suspend ()->Unit)

internal object TimelineRepair {
    private val json=Json { ignoreUnknownKeys=true }
    private fun hash(s:String)=MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString(""){"%02x".format(it)}
    private fun file(dir:File,id:String)=File(dir,TripMediaFiles.hash(id)+".route.gz")
    fun clear(dir:File,id:String) { file(dir,id).delete() }
    fun hasUndo(c:Context,id:String)=file(File(c.filesDir,"trip_memories"),id).isFile

    @Serializable private data class Backup(val id:String,val created:Long,val distance:Double,
        val old:List<MovementSegmentEntity>,val applied:String)
    private fun stamp(rows:List<MovementSegmentEntity>)=hash(json.encodeToString(rows.sortedBy { it.sourceId }))

    /** Only replace whole observed intervals in the same trip. ID and chronology are
     * stable, including when the new parser separates a ferry from a walk. */
    internal fun replacements(old:List<MovementSegmentEntity>,fresh:List<MovementSegment>,
                              links:Map<String,List<Long?>>):Map<String,List<MovementSegmentEntity>> {
        val grouped=fresh.sortedBy { it.startTimestampEpochMs }.groupBy { it.startTimestampEpochMs }
        val used=old.mapTo(hashSetOf()){it.sourceId}
        val result=linkedMapOf<String,List<MovementSegmentEntity>>()
        for(row in old) {
            if(row.isUserOverride || row.userOverrideTransportMode!=null ||
                row.rawPointsJson.contains("MANUAL_USER") || row.polylineJson.contains("MANUAL_USER") ||
                row.sourceId.startsWith("bridge_")) continue
            val parts=mutableListOf<MovementSegment>()
            var time=row.startTimestampEpochMs
            while(time<row.endTimestampEpochMs && parts.size<8) {
                val part=grouped[time]?.singleOrNull() ?: break
                if(part.endTimestampEpochMs<=time || part.endTimestampEpochMs>row.endTimestampEpochMs ||
                    part.isRecordingGap || part.isUserOverride || part.userOverrideMode!=null ||
                    part.geometryProvenance !in setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED))break
                parts+=part
                time=part.endTimestampEpochMs
            }
            if(parts.isEmpty() || time!=row.endTimestampEpochMs)continue
            if(distanceMeters(parts.first().startPoint,GeoPoint(row.startLat,row.startLng))>550 ||
                distanceMeters(parts.last().endPoint,GeoPoint(row.endLat,row.endLng))>550)continue
            val attached=links[row.sourceId].orEmpty()
            // Never reparent an existing photo to a different leg on a split.
            val main=if(parts.size==1 || attached.isEmpty()) 0 else parts.indexOfFirst { leg ->
                attached.all { it!=null && it in leg.startTimestampEpochMs..leg.endTimestampEpochMs }
            }
            if(main<0)continue
            val next=parts.mapIndexed { n,p ->
                val key=if(n==main)row.sourceId else "split_"+hash(row.sourceId+"-"+p.startTimestampEpochMs).take(24)
                row.copy(sourceId=key,startTimestampEpochMs=p.startTimestampEpochMs,endTimestampEpochMs=p.endTimestampEpochMs,
                    startLat=p.startPoint.latitude,startLng=p.startPoint.longitude,endLat=p.endPoint.latitude,endLng=p.endPoint.longitude,
                    startAltitudeMeters=p.startPoint.altitudeMeters,endAltitudeMeters=p.endPoint.altitudeMeters,
                    startTimezoneId=p.startTimezoneId ?: row.startTimezoneId,endTimezoneId=p.endTimezoneId ?: row.endTimezoneId,
                    distanceMeters=p.distanceMeters,durationMillis=p.durationMillis,
                    predictedTransportMode=p.transport.mode.name,predictedConfidence=p.transport.confidence,predictedReason=p.transport.reason,
                    geometryProvenance=p.geometryProvenance.name,
                    polylineJson=if(p.simplifiedPoints.isEmpty()) "" else json.encodeToString(p.simplifiedPoints),
                    rawPointsJson=if(p.rawPoints.isEmpty()) "" else json.encodeToString(p.rawPoints))
            }
            if(next.any { it.sourceId!=row.sourceId && it.sourceId in used })continue
            if(next.any { it.rawPointsJson.toByteArray().size+it.polylineJson.toByteArray().size>1500000 })continue
            if(next.size==1 && row==next.first())continue
            result[row.sourceId]=next
            next.forEach { used+=it.sourceId }
        }
        return result
    }

    suspend fun preview(c:Context,id:String,uri:Uri?):RoutePreview=withContext(Dispatchers.IO) {
        val db=TravelerDatabase.getDatabase(c)
        val dao=db.tripDao()
        val legs=db.movementSegmentDao()
        fun available()=check(id !in TripTrash.ids(c) && TravelTasks.state.value.none { it.active && id in it.trips }) {
            "다른 여행 작업이 끝난 뒤 다시 시도하세요."
        }
        available()
        suspend fun revision()=Triple(checkNotNull(dao.getTripById(id)),legs.getSegmentsForTrip(id),db.tripMediaDao().getMediaForTrip(id))
        val before=db.withTransaction { revision() }
        val (trip,old,photos)=before
        val dir=File(c.filesDir,"trip_memories")
        val target=file(dir,id)
        val next:List<MovementSegmentEntity>
        val distance:Double
        val changes=mutableListOf<String>()
        var kept=0
        if(uri==null) {
            val saved=GZIPInputStream(target.inputStream()).bufferedReader().use { json.decodeFromString<Backup>(it.readText()) }
            check(saved.id==id && saved.created==trip.createdAtEpochMs && saved.applied==stamp(old) &&
                saved.old.all { it.tripId==id }) { "수정된 경로가 있어 이전 분석으로 돌아갈 수 없습니다." }
            next=saved.old
            val restored=next.mapTo(hashSetOf()){it.sourceId}
            check(photos.none { it.matchedSegmentId!=null && it.matchedSegmentId !in restored }) {
                "새 구간에 연결된 사진이 있어 복원할 수 없습니다."
            }
            distance=saved.distance
            changes+="분석 전 이동 구간 ${next.size}개를 복원합니다."
        } else {
            val scanner=object:MediaRepository {
                override suspend fun queryMediaCandidatesForDateRange(startTimestampEpochMs:Long,endTimestampEpochMs:Long)=emptyList<RawMediaCandidate>()
            }
            val importer=CreateTripUseCase(GoogleTimelineJsonParser(ChartStore.coastLookup(c)),scanner,
                RuleBasedTransportClassifier(),TripRepositoryImpl(db))
            val fresh=checkNotNull(c.contentResolver.openInputStream(uri)).use {
                importer.previewRoute(it,LocalDate.parse(trip.startDateIso),LocalDate.parse(trip.endDateIso))
            }.memoryRenderModel().segments
            val links=photos.filter { it.matchedSegmentId!=null }.groupBy({it.matchedSegmentId!!},{it.timestampEpochMs})
            val patch=replacements(old,fresh,links)
            check(patch.isNotEmpty()) { "바꿀 수 있는 구간이 없습니다. 같은 여행의 원본 JSON인지 확인하세요. 이미 최신이거나 직접 수정한 구간은 유지됩니다." }
            kept=old.size-patch.size
            next=old.flatMap { patch[it.sourceId] ?: listOf(it) }
            distance=(trip.totalDistanceMeters + next.sumOf { it.distanceMeters }-old.sumOf { it.distanceMeters }).coerceAtLeast(0.0)
            old.forEachIndexed { i,row ->
                val parts=patch[row.sourceId] ?: return@forEachIndexed
                val d=parts.sumOf { it.distanceMeters }
                changes+="${i+1}번째 이동 · ${row.distanceMeters.toInt()} → ${d.toInt()} m · "+parts.joinToString(" + "){ it.predictedTransportMode }
            }
        }
        check(distance.isFinite() && next.distinctBy { it.sourceId }.size==next.size)
        val save:suspend ()->Unit={
            withContext(Dispatchers.IO) {
                available()
                val tmp=if(uri!=null) {
                    dir.mkdirs()
                    File.createTempFile("repair",".part",dir)
                } else null
                try {
                    if(tmp!=null)GZIPOutputStream(tmp.outputStream()).bufferedWriter().use {
                        it.write(json.encodeToString(Backup(id,trip.createdAtEpochMs,trip.totalDistanceMeters,old,stamp(next))))
                    }
                    TripMediaFiles.lock.withLock {
                        currentCoroutineContext().ensureActive()
                        withContext(NonCancellable) {
                            val journal = MemoryRecovery(dir, TripMediaFiles.hash(id) + ".route")
                            journal.stage()
                            try {
                                db.withTransaction {
                                    available()
                                    check(before == revision()) { "여행이 변경됐습니다. 다시 비교하세요." }
                                    legs.deleteSegmentsForTrip(id)
                                    legs.insertSegments(next)
                                    check(dao.updateDistance(id, distance) == 1)
                                    dao.recordChange(id, if (tmp != null) "타임라인 경로 다시 분석" else "이전 경로 복원")
                                    if (tmp != null) Files.move(tmp.toPath(), target.toPath(),
                                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                                    else Files.deleteIfExists(target.toPath())
                                    dao.commitMemory(MemoryCommit(journal.key, journal.token))
                                }
                            } catch (failure: Throwable) {
                                journal.finish(false)
                                throw failure
                            }
                            journal.finish(true)
                        }
                    }
                    LibraryIndex.changed(id)
                } finally { tmp?.delete() }
                Unit
            }
        }
        RoutePreview(trip.totalDistanceMeters,distance,changes,kept,photos.size,uri==null,save)
    }
}
