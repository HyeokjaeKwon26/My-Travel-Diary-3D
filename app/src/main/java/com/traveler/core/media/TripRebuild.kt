package com.traveler.core.media

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.core.tasks.TravelTasks
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.time.*

internal data class PhotoDiff(val id: String, val uri: String, val title: String, val before: String, val after: String)
internal class RebuildPreview(
    val original: Trip, val proposed: Trip, val duplicates: Int, val partial: Boolean,
    val changes: List<PhotoDiff>, val previous: Map<String,List<PhotoStoryMoment>>,
    private val commit: suspend (Set<String>) -> Unit
) {
    suspend fun applyConfirmed(accepted: Set<String> = changes.mapTo(mutableSetOf()) { it.id }) {
        if (changes.any { it.id in accepted }) commit(accepted)
    }
}

internal object TripRebuild {
    private fun MediaItem.locked() = isVideo || isUserLocationOverride || isRepresentative ||
        dayAssignmentProvenance in setOf("USER_SELECTED","USER_DATE") || id.contains(":added:")

    private fun zone(id: String?) = id?.let { runCatching { ZoneId.of(it) }.getOrNull() }

    internal fun place(trip: Trip, photos: List<MediaItem>): Trip {
        val model = trip.memoryRenderModel()
        val auto = photos.filterNot { it.locked() || it.timestampEpochMs == null }
        val matched = PhotoLocationMatcher.matchPhotos(auto.map { p ->
            val exact = p.locationConfidence == LocationConfidenceLevel.GPS_EXACT
            p.copy(matchedVisitId=null, matchedSegmentId=null,
                location=if (exact) p.location else null,
                locationConfidence=if (exact) p.locationConfidence else LocationConfidenceLevel.UNKNOWN)
        }, model.visits,model.segments).associateBy { it.id }
        val rows = photos.map { old ->
            val adjusted = matched[old.id] ?: return@map old
            val zone = zone(old.captureTimezoneId)
                ?: zone(model.visits.firstOrNull { it.id == adjusted.matchedVisitId }?.timezoneId)
                ?: zone(model.segments.firstOrNull { it.id == adjusted.matchedSegmentId }?.startTimezoneId)
            val day = zone?.let { Instant.ofEpochMilli(old.timestampEpochMs!!).atZone(it).toLocalDate().toString() }
                ?.takeIf { it in trip.startDateIso..trip.endDateIso } ?: old.assignedDayIso
            if (day==null) old else adjusted.copy(assignedDayIso=day,
                dayAssignmentConfidence=if (day==old.assignedDayIso) old.dayAssignmentConfidence else DayAssignmentConfidence.CONTEXTUAL,
                dayAssignmentProvenance=if (day==old.assignedDayIso) old.dayAssignmentProvenance else "REBUILD")
        }
        val dated = rows.filter { it.assignedDayIso != null }
        val days = TripRepositoryImpl.reconstructDays(model.visits,model.segments,dated,trip.startDateIso,trip.endDateIso)
        val next = trip.copy(days=days,uncertainDateMedia=rows.filter { it.assignedDayIso == null },
            totalMediaCount=rows.size,memorySnapshot=null)
        val byId=next.allMedia().associateBy { it.id }
        check(byId.size==rows.size && rows.all { it.id in byId && (!it.locked() || byId[it.id]==it) }) {
            "기존 사진 배치를 안전하게 유지할 수 없어 중단했습니다."
        }
        return next
    }

    private suspend fun digest(c: Context, item: MediaItem): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val input = c.contentResolver.openInputStream(Uri.parse(item.contentUriString))
            ?: error("사진을 읽을 수 없습니다.")
        val buffer = ByteArray(64*1024)
        input.use {
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = it.read(buffer)
                if (n < 0) break
                sha.update(buffer,0,n)
            }
        }
        return android.util.Base64.encodeToString(sha.digest(),android.util.Base64.NO_WRAP)
    }

    private fun access(c: Context) = MediaAccessCapabilities.checkCapabilities(c).images.also {
        check(it != MediaAccessCapabilities.AccessLevel.DENIED) { "갤러리 사진 접근을 허용해 주세요." }
    }

    suspend fun preview(c: Context, id: String, progress: (String)->Unit,
                        scanner: MediaRepository = AndroidMediaStoreScanner(c,strictPhotosOnly=true)): RebuildPreview =
        withContext(Dispatchers.IO) {
            val grants=access(c)
            val db=TravelerDatabase.getDatabase(c)
            val repo=TripRepositoryImpl(db)
            suspend fun revision() = listOf(db.tripDao().getTripById(id),db.visitDao().getVisitsForTrip(id),
                db.movementSegmentDao().getSegmentsForTrip(id),db.tripMediaDao().getMediaForTrip(id))
            fun available() {
                check(id !in TripTrash.ids(c) && TravelTasks.state.value.none { it.active && id in it.trips }) {
                    "이 여행의 다른 작업을 마친 뒤 다시 시도하세요."
                }
            }
            available()
            val base=db.withTransaction { revision() }
            val trip=repo.getTripById(id) ?: error("여행을 찾을 수 없습니다.")
            val model=trip.memoryRenderModel()
            val start=LocalDate.parse(trip.startDateIso)
            val end=LocalDate.parse(trip.endDateIso)
            val lower=start.atStartOfDay().toInstant(ZoneOffset.MAX).toEpochMilli()
            val upper=end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.MIN).toEpochMilli()-1
            val zones=(trip.days.map { it.timezoneId } + model.visits.map { it.timezoneId } +
                model.segments.flatMap { listOf(it.startTimezoneId,it.endTimezoneId) }).mapNotNull(::zone).distinct()
                .ifEmpty { listOf(ZoneId.systemDefault()) }
            progress("여행 기간의 사진 확인 중")
            val candidates=scanner.queryMediaCandidatesForDateRange(lower,upper)
            val originals=trip.allMedia()
            val known=originals.associateBy { it.contentUriString }
            val refreshed=mutableMapOf<String,MediaItem>()
            val added=mutableListOf<MediaItem>()
            val ids=originals.mapTo(hashSetOf()) { it.id }
            val hashes=mutableSetOf<String>()
            val newHashes=mutableMapOf<String,String>()
            var duplicates=0
            var indexed=false
            for ((i,p) in candidates.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (!p.mimeType.startsWith("image/")) continue
                if (i%10==0) progress("중복과 촬영 위치 확인 중 · ${i+1}/${candidates.size}")
                val resolved=PhotoTimestampResolver.resolve(p,zones,model.visits,model.segments,lower,upper)
                val stamp=resolved.timestampEpochMs ?: continue
                if (stamp !in lower..upper || resolved.confidence==TimestampConfidence.FILETIME_INFERRED) continue
                val pointInTime=Instant.ofEpochMilli(stamp)
                val tz=zone(resolved.resolvedZoneId) ?: zone(p.directGpsZoneId)
                    ?: zone(model.visits.firstOrNull { stamp in it.startTimestampEpochMs..it.endTimestampEpochMs }?.timezoneId)
                    ?: zone(model.segments.firstOrNull { stamp in it.startTimestampEpochMs..it.endTimestampEpochMs }?.startTimezoneId)
                    ?: zones.first()
                val day=pointInTime.atZone(tz).toLocalDate()
                if (day !in start..end) continue
                val existing=known[p.contentUriString]
                if (existing!=null) {
                    if (!existing.locked()) refreshed[existing.id]=existing.copy(timestampEpochMs=stamp,
                        timestampConfidence=resolved.confidence, captureTimezoneId=tz.id,
                        location=p.directGps ?: existing.location,
                        locationConfidence=if (p.directGps!=null) LocationConfidenceLevel.GPS_EXACT else existing.locationConfidence)
                    continue
                }
                val item=MediaItem(p.id,p.contentUriString,p.fileName,p.mimeType,stamp,resolved.confidence,tz.id,
                    p.directGps,if (p.directGps!=null) LocationConfidenceLevel.GPS_EXACT else LocationConfidenceLevel.UNKNOWN,
                    assignedDayIso=day.toString(),dayAssignmentConfidence=DayAssignmentConfidence.CONTEXTUAL,
                    dayAssignmentProvenance="REBUILD",captureEvidence=p.effectiveEvidence)
                if (!indexed) {
                    for (original in originals) if (!original.isVideo)
                        hashes.add(digest(c,TripMediaFiles.resolveMedia(c,id,original)))
                    indexed=true
                }
                val hash=digest(c,item)
                if (!hashes.add(hash)) { duplicates++;continue }
                newHashes[item.contentUriString]=hash
                val key=if (ids.add(item.id)) item.id else "rebuilt-"+TripMediaFiles.hash(item.contentUriString)
                added.add(item.copy(id=key))
            }
            val next=place(trip,originals.map { refreshed[it.id] ?: it } + added)
            val staging=java.nio.file.Files.createTempDirectory(c.cacheDir.toPath(),"rebuild-").toFile()
            val ready=try {
                val plan=next.landmarkPlan()
                for (region in plan.values.distinct()) region.install(c) {
                    progress("${region.title} 모델 준비 · ${(it*100).toInt()}%")
                }
                val analyzer=PhotoVisualAnalyzer(c,useCache=false)
                val engine=TripMemoryStore(staging,{ PhotoTaste.read(c) }) { items,_,_ ->
                    val input=items.filterNot { it.isVideo }.map { TripMediaFiles.resolveMedia(c,id,it).copy(visualFeatures=null) }
                    analyzer.analyzePlanned(input,plan) { n,total ->
                        progress("사진 분석 중 · $n/$total")
                    }.also { results ->
                        check(results.size==input.size && results.all { it.visualFeatures!=null }) {
                            "읽지 못한 사진이 있습니다. 원본과 권한을 확인해 주세요."
                        }
                    }
                }
                engine.preparePass(next,true,analyzer)
            } finally {
                staging.listFiles()?.forEach { it.delete() }
                staging.delete()
            }
            val old=originals.associateBy { it.id }
            val stops=model.visits.associate { it.id to it.placeName }
            fun label(item: MediaItem) = (item.assignedDayIso ?: "날짜 미상") + " · " +
                (stops[item.matchedVisitId] ?: if (item.matchedSegmentId!=null) "이동 구간" else "미분류")
            val changed=next.allMedia().filter { old[it.id]!=it }
            val changes=changed.map { photo ->
                val earlier = old[photo.id]
                val before = earlier?.let(::label) ?: "새 사진"
                val after = label(photo)
                val reason = if (before != after || earlier == null) "" else when {
                    earlier.timestampEpochMs != photo.timestampEpochMs -> " · 촬영 시각 수정"
                    earlier.matchedSegmentId != photo.matchedSegmentId -> " · 이동 구간 변경"
                    earlier.matchedVisitId != photo.matchedVisitId -> " · 방문지 변경"
                    else -> " · 사진 정보 갱신"
                }
                PhotoDiff(photo.id, TripMediaFiles.resolveMedia(c,id,photo).contentUriString, photo.fileName, before, after + reason)
            }
            val store=tripMemoryStore(c,id)
            val previousSnapshot=store.snapshot(id)
            val previous=previousSnapshot?.selections.orEmpty()
            RebuildPreview(trip,ready,duplicates,grants==MediaAccessCapabilities.AccessLevel.PARTIAL,changes,previous) { accepted ->
                withContext(Dispatchers.IO) {
                    available()
                    check(access(c)==grants) { "사진 권한이 달라졌습니다. 다시 확인해 주세요." }
                    val selected = changed.filter { it.id in accepted }
                    val approved = if (selected.size == changed.size) ready else {
                        val remaining = next.allMedia().mapNotNull { if (it.id in accepted) it else old[it.id] }
                        val dated=remaining.filter { it.assignedDayIso!=null }
                        val revised=trip.copy(days=TripRepositoryImpl.reconstructDays(model.visits,model.segments,dated,
                            trip.startDateIso,trip.endDateIso),uncertainDateMedia=remaining.filter { it.assignedDayIso==null },
                            totalMediaCount=remaining.size,memorySnapshot=null)
                        check(revised.allMedia().map { it.id }.toSet()==remaining.map { it.id }.toSet())
                        val files=java.nio.file.Files.createTempDirectory(c.cacheDir.toPath(),"subset-").toFile()
                        try {
                            val features = checkNotNull(ready.memorySnapshot).photos
                            val plan = revised.landmarkPlan()
                            val subset = PhotoVisualAnalyzer(c)
                            val engine = TripMemoryStore(files,{PhotoTaste.read(c)}) { items,_,_ ->
                                val photos = items.filterNot { it.isVideo }
                                val missing = photos.filter { item ->
                                    val prepared = features[item.id]
                                    !TripMemoryStore.canRank(prepared,item) ||
                                        prepared?.inferenceKey != sightKey(plan[item.id],item)
                                }
                                val rechecked = if (missing.isEmpty()) emptyMap() else {
                                    missing.mapNotNull { plan[it.id] }.distinct().forEach { region ->
                                        region.install(c) { fraction -> progress("${region.title} · ${(fraction*100).toInt()}%") }
                                    }
                                    subset.previous = features
                                    subset.analyzePlanned(missing.map { TripMediaFiles.resolveMedia(c,id,it) },plan) { done,total ->
                                        progress("선택한 위치 확인 · $done/$total")
                                    }.associateBy { it.id }
                                }
                                photos.map { item ->
                                    if (item.id in rechecked) {
                                        val new = rechecked.getValue(item.id)
                                        checkNotNull(new.visualFeatures) { "사진을 확인하지 못했습니다. 다시 시도하세요." }
                                        new
                                    } else {
                                        val kept = features.getValue(item.id)
                                        kept.imageKey?.let { subset.imageKeys[item.id] = it }
                                        kept.inferenceKey?.let { subset.inferenceKeys[item.id] = it }
                                        item.copy(visualFeatures=kept.features)
                                    }
                                }
                            }
                            engine.preparePass(revised,true,subset)
                        } finally { files.listFiles()?.forEach { it.delete() };files.delete() }
                    }
                    for (photo in added.filter { it.id in accepted }) {
                        currentCoroutineContext().ensureActive()
                        check(digest(c,photo) == newHashes[photo.contentUriString]) {
                            "미리보기 이후 사진이 바뀌었습니다. 변경안을 다시 만들어 주세요."
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    store.publish(id,checkNotNull(approved.memorySnapshot),db) { publish ->
                        check(store.snapshot(id)==previousSnapshot) {
                            "추천 사진이 바뀌었습니다. 변경안을 다시 만들어 주세요."
                        }
                        db.withTransaction {
                            available()
                            check(base == revision()) { "여행 내용이 바뀌었습니다. 다시 확인해 주세요." }
                            // Only upsert changed media rows. No travel, diary, edit, clip or route is removed.
                            val priorRows=db.tripMediaDao().getMediaForTrip(id)
                            db.tripMediaDao().insertMediaItems(selected.map { repo.mapMediaItemToEntity(id,it) })
                            db.tripDao().refreshCount(id)
                        db.tripDao().recordChange(id, "여행 재구성 · ${selected.size}개 변경")
                            PhotoHistory.save(java.io.File(c.filesDir,"trip_memories"),id,previousSnapshot,
                                checkNotNull(approved.memorySnapshot),priorRows,db.tripMediaDao().getMediaForTrip(id))
                            publish()
                        }
                    }
                }
            }
        }
}
