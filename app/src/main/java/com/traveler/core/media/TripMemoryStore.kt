package com.traveler.core.media

import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import androidx.room.withTransaction
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.database.entity.MemoryCommit
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

@Serializable
data class TripMemorySnapshot(
    val version: Int = 1,
    val inputKey: String,
    val photos: Map<String, SavedPhotoFeatures>,
    val selections: Map<String, List<PhotoStoryMoment>>
)

@Serializable
data class SavedPhotoFeatures(val sourceKey: String, val features: PhotoVisualFeatures?,
    // Non-reversible digest of a trusted generation or of the decoded input. An old
    // URI/time pair alone never authorizes reuse during an explicit refresh.
    val imageKey: String? = null, val inferenceKey: String? = null)

/** Durable journey data, deliberately outside cacheDir. A normal open never queries MediaStore. */
class TripMemoryStore(
    private val directory: File,
    private val preferences: () -> Map<String, Int> = { emptyMap() },
    private val analyze: suspend (List<MediaItem>, Boolean, (Int, Int) -> Unit) -> List<MediaItem>
) {
    companion object {
        // Bounded stripes keep unrelated diaries readable during a large analysis.
        private val writers = Array(64) { Mutex() }
        private fun writer(id:String) = writers[Math.floorMod(id.hashCode(),writers.size)]
        internal fun sourceKey(p: MediaItem) = TripMediaFiles.hash(
            "v3|${p.contentUriString}|${p.timestampEpochMs}|${p.mimeType}|${p.location?.latitude}|${p.location?.longitude}|${p.locationConfidence}"
        )
        internal fun canRank(saved: SavedPhotoFeatures?, p: MediaItem) =
            saved?.features != null && saved.sourceKey == sourceKey(p)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .fastDigestHex()
    private fun file(id: String) = File(directory, hash(id) + ".json")
    internal var normalSession: PhotoVisualAnalyzer? = null

    private fun readSnapshot(target: File) = runCatching {
        json.decodeFromString<TripMemorySnapshot>(target.readText())
    }.getOrNull()?.takeIf { it.version in 1..2 }

    internal fun snapshot(id: String) = readSnapshot(file(id))

    /** Reconnecting changes the resolved bytes, not the original gallery URI stored in Room.
     * Invalidate before publishing the file. If interrupted, the next open can only do extra work.
     * A mismatched entry forces analysis even if a UI caller retained old visualFeatures. */
    internal suspend fun reconnect(id: String, mediaId: String, verify: suspend () -> Unit,
                                   install: () -> Unit) = writer(id).withLock {
        val target = file(id)
        val previous = if (target.exists()) checkNotNull(readSnapshot(target)) {
            "저장된 사진 분석 기록을 읽을 수 없습니다. 다시 시도하세요."
        } else null
        val temp = previous?.let { File.createTempFile("reconnect-", ".tmp", directory) }
        try {
            if (previous != null && temp != null) {
                val changed = previous.copy(inputKey = "", selections = emptyMap(),
                    photos = previous.photos + (mediaId to SavedPhotoFeatures("", null)))
                temp.writeText(json.encodeToString(changed))
            }
            verify()
            currentCoroutineContext().ensureActive()
            if (temp != null) Files.move(temp.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            try {
                install()
            } finally {
                PhotoHistory.clear(directory, id)
                com.traveler.feature.home.LibraryIndex.changed(id)
            }
        } finally { temp?.delete() }
    }

    internal suspend fun publish(id: String, value: TripMemorySnapshot, db: TravelerDatabase,
                                 transaction: suspend (() -> Unit) -> Unit) = writer(id).withLock {
        directory.mkdirs()
        val temp = File.createTempFile("rebuild-", ".tmp", directory)
        try {
            temp.writeText(json.encodeToString(value))
            // Open Room first so a previous process's journal has been recovered.
            db.openHelper.writableDatabase
            val journal = MemoryRecovery(directory, hash(id))
            currentCoroutineContext().ensureActive()
            withContext(kotlinx.coroutines.NonCancellable) {
                journal.stage()
                try {
                    db.withTransaction {
                        var swapped = false
                        transaction {
                            Files.move(temp.toPath(),file(id).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
                            swapped = true
                        }
                        check(swapped)
                        db.tripDao().commitMemory(MemoryCommit(journal.key,journal.token))
                    }
                } catch (e: Throwable) {
                    journal.finish(false)
                    throw e
                }
                journal.finish(true)
                com.traveler.feature.home.LibraryIndex.changed(id)
            }
        } finally { temp.delete() }
    }

    internal fun withCachedFeatures(trip: Trip): Trip {
        val saved = readSnapshot(file(trip.id)) ?: return trip
        return trip.withMemoryPhotos(trip.allMedia().associate { photo ->
            val cached = saved.photos[photo.id]
            photo.id to if (cached?.features != null && cached.sourceKey == sourceKey(photo))
                photo.copy(visualFeatures = cached.features) else photo
        })
    }

    /** A cancelled job may predate a later successful in-place rebuild. Never restart AI here. */
    internal fun currentSelection(trip: Trip): Trip? {
        val saved = snapshot(trip.id)?.takeIf { it.version == 2 } ?: return null
        val photos = trip.allMedia().sortedBy { it.id }
        val input = selectionInput(trip,photos,trip.memoryRenderModel(),preferences().toSortedMap())
        if (saved.inputKey != hash(json.encodeToString(input))) return null
        return trip.withMemoryPhotos(photos.associate { it.id to it.copy(visualFeatures=saved.photos[it.id]?.features) })
            .copy(memorySnapshot=saved)
    }

    private fun selectionInput(trip:Trip, originals:List<MediaItem>, inputModel:TravelMapRenderModel,
                                taste:Map<String,Int>): List<String> {
        // Saved metadata detects additions, removal, overrides, and changed route/visit membership.
        // Image edits in the phone gallery are intentionally picked up only by explicit refresh.
        val input = buildList {
            add("world-story-12b")
            if (trip.routeEdits != RouteEdits()) add(json.encodeToString(trip.routeEdits))
            if (taste.isNotEmpty()) add(taste.toString())
            add(trip.startDateIso); add(trip.endDateIso)
            inputModel.visits.sortedBy { it.id }.forEach { v ->
                add(listOf(v.id,v.startTimestampEpochMs,v.endTimestampEpochMs,v.location.latitude,v.location.longitude,v.placeName,v.isUserOverride).toString())
            }
            inputModel.segments.sortedBy { it.id }.forEach { m ->
                add(listOf(m.id,m.startTimestampEpochMs,m.endTimestampEpochMs,m.startPoint.latitude,m.startPoint.longitude,
                    m.endPoint.latitude,m.endPoint.longitude,m.distanceMeters,m.effectiveMode,m.startTimezoneId,m.geometryProvenance).toString())
                add(hash(json.encodeToString(m.rawPoints)))
                add(hash(json.encodeToString(m.simplifiedPoints)))
            }
            originals.forEach { p -> add(json.encodeToString(p.copy(visualFeatures=null,captureEvidence=MediaCaptureEvidence.UNKNOWN,
                location=p.location?.let { com.traveler.core.common.geo.GeoPoint(it.latitude,it.longitude) }))) }
        }
        return input
    }

    suspend fun prepare(trip: Trip, refresh: Boolean = false, progress: (Int, Int) -> Unit = { _, _ -> }): Trip =
        preparePass(trip,refresh,normalSession,false,progress)

    internal suspend fun preparePass(trip: Trip, refresh: Boolean, session: PhotoVisualAnalyzer?,
        rankingOnly:Boolean=false, progress:(Int,Int)->Unit={_,_->}):Trip =
        withContext(Dispatchers.IO) { writer(trip.id).withLock {
            // Include photos waiting for a date in the feature cache, never in the film timeline.
            val originals = trip.allMedia().sortedBy { it.id }
            val taste = preferences().toSortedMap()
            val input = selectionInput(trip,originals,trip.memoryRenderModel(),taste)
            val key = hash(json.encodeToString(input))
            val target = file(trip.id)
            val priorSnapshot = readSnapshot(target)
            // Same full input on upgrade means the location/route did not change. Migrate
            // the old URI-only key without reopening a single file.
            val saved = if (priorSnapshot != null && priorSnapshot.inputKey != key &&
                originals.firstOrNull()?.let { p ->
                    priorSnapshot.photos[p.id]?.sourceKey == hash("${p.contentUriString}|${p.timestampEpochMs}|${p.mimeType}")
                } == true &&
                priorSnapshot.inputKey == hash(json.encodeToString(input.toMutableList().apply { set(0, "world-story-45") }))) {
                val byId = originals.associateBy { it.id }
                priorSnapshot.copy(photos = priorSnapshot.photos.mapValues { (id, old) ->
                    byId[id]?.let { old.copy(sourceKey=sourceKey(it)) } ?: old
                })
            } else priorSnapshot
            if (!refresh && saved?.version == 2 && saved.inputKey == key) {
                return@withLock trip.withMemoryPhotos(originals.associate { p ->
                    p.id to p.copy(visualFeatures = saved.photos[p.id]?.features)
                }).copy(memorySnapshot = saved)
            }
            session?.previous = saved?.photos.orEmpty()
            if (rankingOnly) {
                require(originals.filterNot { it.isVideo }.all { p ->
                    canRank(saved?.photos?.get(p.id),p)
                }) { "분석 기록이 없는 사진이 있습니다. 일반 재분석을 먼저 실행하세요." }
            }
            val needed = if (rankingOnly) emptyList() else originals.filter { p -> refresh || saved?.version == 1 ||
                (saved?.photos?.get(p.id)?.sourceKey != sourceKey(p) && (p.visualFeatures == null || saved?.photos?.containsKey(p.id) == true)) }
            val updated = if (needed.isEmpty()) emptyMap() else analyze(needed, refresh, progress).associateBy { it.id }
            val features = originals.associate { p ->
                val src=sourceKey(p)
                val prior=saved?.photos?.get(p.id)?.takeIf { it.sourceKey==src }
                val next=updated[p.id]?.visualFeatures
                p.id to when {
                    next != null -> SavedPhotoFeatures(src,next,session?.imageKeys?.get(p.id),session?.inferenceKeys?.get(p.id))
                    prior != null -> prior
                    else -> SavedPhotoFeatures(src,p.visualFeatures)
                }
            }
            val prepared = trip.withMemoryPhotos(originals.associate { p -> p.id to p.copy(visualFeatures = features[p.id]?.features) }).copy(memorySnapshot = null)
            val model = prepared.displayRoute().memoryRenderModel()
            val (visits, segments) = TravelStoryTimeline.canonicalParents(model)
            val selections = PhotoStoryEngine.selectProfiles(visits, segments, model.photos, StoryDurationProfile.entries, taste)
            val snapshot = TripMemorySnapshot(version = 2, inputKey = key, photos = features, selections = selections)
            currentCoroutineContext().ensureActive()
            if (snapshot == saved) return@withLock prepared.copy(memorySnapshot=saved)
            directory.mkdirs()
            val temp = File.createTempFile("memories-", ".tmp", directory)
            try {
                temp.writeText(json.encodeToString(snapshot))
                currentCoroutineContext().ensureActive()
                if (refresh && saved != null && saved != snapshot) PhotoHistory.save(directory,trip.id,saved,snapshot)
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally { temp.delete() }
            com.traveler.feature.home.LibraryIndex.changed(trip.id)
            prepared.copy(memorySnapshot = snapshot)
        } }

    suspend fun delete(tripId: String) = withContext(Dispatchers.IO) { writer(tripId).withLock { TimelineRepair.clear(directory,tripId); PhotoHistory.clear(directory,tripId); File(directory, hash(tripId)+".pending").delete(); file(tripId).delete() } }
}

fun Trip.memoryPhotos(): List<MediaItem> = days.flatMap { day -> day.items.flatMap { item -> when (item) {
    is TripDayItem.VisitItem -> item.photos
    is TripDayItem.MovementItem -> item.photos
    is TripDayItem.ContextualPhotosItem -> item.photos
    is TripDayItem.UnassignedPhotosItem -> item.photos
} } }.distinctBy { it.id }

private fun Trip.withMemoryPhotos(photos: Map<String, MediaItem>) = copy(
    uncertainDateMedia = uncertainDateMedia.map { photos[it.id] ?: it },
    days = days.map { day ->
    day.copy(unassignedPhotos = day.unassignedPhotos.map { photos[it.id] ?: it }, items = day.items.map { item ->
        fun mapped(items: List<MediaItem>) = items.map { photos[it.id] ?: it }
            .sortedWith(compareBy<MediaItem> { it.timestampEpochMs ?: Long.MAX_VALUE }.thenBy { it.id })
        when (item) {
            is TripDayItem.VisitItem -> item.copy(photos = mapped(item.photos))
            is TripDayItem.MovementItem -> item.copy(photos = mapped(item.photos))
            is TripDayItem.ContextualPhotosItem -> item.copy(photos = mapped(item.photos))
            is TripDayItem.UnassignedPhotosItem -> item.copy(photos = mapped(item.photos))
        }
    })
})

fun Trip.memoryRenderModel(): TravelMapRenderModel = renderInventory(memoryPhotos())

/** Single assembly path. Diary and film supply separate, explicit photo eligibility sets. */
internal fun Trip.renderInventory(media: List<MediaItem>): TravelMapRenderModel {
    val items = days.flatMap { it.items }
    return TravelMapRenderModel(
        items.mapNotNull { when(it) { is TripDayItem.VisitItem -> it.visit; is TripDayItem.ContextualPhotosItem -> it.parentVisit; else -> null } }.distinctBy { it.id },
        items.mapNotNull { when(it) { is TripDayItem.MovementItem -> it.segment; is TripDayItem.ContextualPhotosItem -> it.parentSegment; else -> null } }.distinctBy { it.id },
        media, photoSelections = memorySnapshot?.selections
    )
}
