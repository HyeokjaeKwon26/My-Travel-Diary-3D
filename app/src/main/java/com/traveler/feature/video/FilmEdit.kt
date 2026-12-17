package com.traveler.feature.video

import android.content.Context
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Exact, export-only choices. An empty list deliberately produces a map-only film. */
@Serializable
internal data class FilmEdit(val ids: List<String>, val holds: Map<String, Int> = emptyMap()) {
    init {
        require(ids.size == ids.toSet().size && holds.values.all { it in 1..6 })
        require(ids.toHashSet().containsAll(holds.keys))
    }

    fun replace(old: String?, next: String?): FilmEdit {
        if (old == next) return this
        val selected = ids.filterNot { it == old }.toMutableList()
        if (next != null && next !in selected) selected += next
        val seconds = holds.toMutableMap()
        val duration = old?.let { seconds.remove(it) }
        if (duration != null && next != null) seconds[next] = duration
        return FilmEdit(selected, seconds)
    }

    fun hold(id: String, seconds: Int?) =
        copy(holds = if (seconds == null) holds - id else holds + (id to seconds))

    fun encode(): String = Json.encodeToString(this)

    companion object {
        fun decode(text: String) = Json.decodeFromString<FilmEdit>(text)
    }
}

internal class FilmDrafts(context: Context, private val id: String) {
    private val prefs = context.applicationContext.getSharedPreferences("movie_cuts_v1", 0)
    private fun key(profile: StoryDurationProfile) = profile.name + "/" + id
    fun load(profile: StoryDurationProfile) = prefs.getString(key(profile), null)
        ?.let { runCatching { FilmEdit.decode(it) }.getOrNull() }
    fun clear() {
        val editor = prefs.edit()
        StoryDurationProfile.entries.forEach { editor.remove(key(it)) }
        editor.apply()
    }
    /** Drafts carry media IDs and timing only. Never archive a URI or a second media copy. */
    fun snapshot() = StoryDurationProfile.entries.mapNotNull { profile ->
        load(profile)?.let { profile.name to it }
    }.toMap()

    /** Stage all profiles before the new journey is published. No pre-existing trip is overwritten. */
    suspend fun restoreWith(drafts: Map<String, FilmEdit>, commit: suspend () -> Unit) {
        val mapped = remapDrafts(drafts, id)
        if (mapped.isEmpty()) { commit(); return }
        val editor = prefs.edit()
        for ((name, edit) in mapped) editor.putString(key(StoryDurationProfile.valueOf(name)), edit.encode())
        try {
            check(editor.commit()) { "영상 편집 내용을 저장하지 못했습니다." }
            commit()
        } catch (failure: Throwable) {
            clear()
            throw failure
        }
    }
    fun save(profile: StoryDurationProfile, edit: FilmEdit?) {
        prefs.edit().putString(key(profile), edit?.encode()).apply()
    }
}

internal fun remapDrafts(drafts: Map<String, FilmEdit>, newTripId: String): Map<String, FilmEdit> {
    require(drafts.keys.all { key -> StoryDurationProfile.entries.any { it.name == key } })
    return drafts.mapValues { (_, edit) ->
        require(edit.ids.size <= TripMediaFiles.MAX_MEDIA && edit.ids.all { it.isNotEmpty() && it.length <= 4096 })
        FilmEdit(edit.ids.map { "$newTripId:$it" }, edit.holds.mapKeys { "$newTripId:${it.key}" })
    }
}

/** Worker and editor must use the same media inventory, including user-assigned pictures. */
internal fun movieModel(trip: Trip): TravelMapRenderModel {
    val items = trip.days.flatMap { it.items }
    return TravelMapRenderModel(
        items.mapNotNull { when (it) {
            is TripDayItem.VisitItem -> it.visit
            is TripDayItem.ContextualPhotosItem -> it.parentVisit
            else -> null
        } }.distinctBy { it.id },
        items.mapNotNull { when (it) {
            is TripDayItem.MovementItem -> it.segment
            is TripDayItem.ContextualPhotosItem -> it.parentSegment
            else -> null
        } }.distinctBy { it.id },
        trip.allMedia(), photoSelections = trip.memorySnapshot?.selections
    )
}

/** Use the same eligible clusters and split route parents as the curator. Alternatives
 * stay available without bypassing the screenshot or timestamp checks. */
internal fun movieCandidates(model: TravelMapRenderModel): List<PhotoStoryMoment> {
    if (model.photos.isEmpty()) return emptyList()
    val (visits, segments) = TravelStoryTimeline.canonicalParents(model)
    val legs = segments.associateBy { it.id }
    val anchors = PhotoStoryEngine.buildStoryAnchors(visits, segments, model.photos)
    val order = compareBy<PhotoStoryMoment>({ it.effectiveStoryTimestampEpochMs }, { it.mediaId })
    return anchors.flatMap { anchor ->
        val moments = anchor.clusters.flatMap { cluster ->
            cluster.photoCandidates.map { photo ->
                val (eligibility, time) = PhotoStoryEngine.evaluateEligibility(photo,
                    anchor.startTimestampEpochMs, anchor.endTimestampEpochMs)
                PhotoStoryMoment(photo.id, photo, photo.timestampEpochMs, time, anchor.parentType,
                    anchor.parentId, anchor.spatialAnchor, photo.location, cluster.clusterId, 1, eligibility)
            }
        }.sortedWith(order)
        val segment = if (anchor.parentType == "MOVEMENT") legs[anchor.parentId] else null
        if (segment == null || moments.isEmpty()) moments else RoutePhotoPosition(segment).locate(moments)
    }.distinctBy { it.mediaId }.sortedWith(order)
}

internal fun TravelMapRenderModel.applyEdit(
    profile: StoryDurationProfile, edit: FilmEdit, candidates: List<PhotoStoryMoment> = movieCandidates(this)
): TravelMapRenderModel {
    val ids = edit.ids.toHashSet()
    val moments = candidates.filter { it.mediaId in ids }
    require(moments.size == ids.size) { "선택했던 사진의 시간이나 장소가 바뀌었습니다. 장면 편집에서 다시 확인하세요." }
    return copy(photoSelections = mapOf(profile.name to moments), filmDurations = edit.holds, hasExplicitCut = true)
}

internal data class FilmPlan(val trip: Trip, val model: TravelMapRenderModel, val timeline: TravelStoryTimeline, val aerial: Boolean = false) {
    val seconds get() = timeline.totalStoryDurationSeconds
    val photos get() = timeline.photoMoments
    val selection get() = FilmEdit(photos.map { it.mediaId }, model.filmDurations)
}

internal fun planFilm(
    trip: Trip, model: TravelMapRenderModel, profile: StoryDurationProfile, privacy: Boolean,
    edit: FilmEdit?, candidates: List<PhotoStoryMoment>? = null, followMusic: Boolean = false
): FilmPlan {
    val raw = if (edit == null) model else model.applyEdit(profile, edit, candidates ?: movieCandidates(model))
    val safe = if (privacy) ExportPrivacy.generalize(raw) else raw
    val cover = TravelVideoExporter.titleForExport(trip, privacy)
    val timeline = TravelVideoExporter.buildExportTimeline(cover, safe, profile, followMusic)
    if (edit != null) require(timeline.photoMoments.map { it.mediaId }.toSet() == edit.ids.toSet()) {
        "경로에 배치할 수 없는 사진이 있습니다. 자동 선택으로 복원하거나 사진을 다시 골라 주세요."
    }
    return FilmPlan(cover, safe, timeline)
}

internal data class FilmScene(
    val key: String, val name: String, val seconds: Float, val moment: PhotoStoryMoment? = null,
    val mode: TransportMode? = null, val distanceKm: Int? = null
)

internal fun FilmPlan.scenes(): List<FilmScene> {
    val opening = timeline.titleCard?.durationSeconds ?: 0f
    val closing = seconds - (timeline.endCard?.durationSeconds ?: 0f)
    val places = model.visits.associateBy { it.id }
    val tiles = ArrayList<FilmScene>()
    if (opening > 0f) tiles += FilmScene("opening", "오프닝", opening * .72f)
    var cursor = opening
    fun mapUntil(end: Float) {
        val span = end - cursor
        if (span < 1.1f) return
        // Long stretches without a photo still need useful seek targets. Bound work on long trips.
        val count = kotlin.math.ceil(span / 9f).toInt().coerceIn(1, 36)
        repeat(count) { i ->
            val at = cursor + span * ((i + .5f) / count)
            val state = timeline.evaluateAtStoryTime(at)
            val mode = state.currentSegment?.effectiveMode
            val km = kotlin.math.round(state.currentTraveledDistanceMeters / 1000).toInt()
            val label = state.currentVisit?.placeName ?: when (mode) {
                TransportMode.AIRPLANE -> "비행"
                TransportMode.CAR -> "자동차"
                TransportMode.FERRY -> "배"
                TransportMode.TRAIN -> "기차"
                TransportMode.SUBWAY -> "지하철"
                TransportMode.BICYCLE -> "자전거"
                TransportMode.WALK -> "도보"
                TransportMode.RUN -> "달리기"
                TransportMode.BUS -> "버스"
                else -> "이동 경로"
            }
            tiles += FilmScene("map-" + tiles.size, "${state.currentDayIndex}일차 · $label", at,
                mode = mode, distanceKm = km)
        }
    }
    for (moment in photos.sortedBy { it.displayStartStorySeconds }) {
        mapUntil(moment.displayStartStorySeconds)
        val label = places[moment.parentId]?.placeName?.takeIf { it.isNotBlank() }
            ?: if (moment.parentType == "MOVEMENT") "이동 중" else "방문지"
        tiles += FilmScene("photo-" + moment.mediaId, label,
            (moment.displayStartStorySeconds + moment.displayEndStorySeconds) / 2, moment)
        cursor = moment.displayEndStorySeconds
    }
    mapUntil(closing)
    if (closing < seconds) tiles += FilmScene("closing", "엔딩", (closing + seconds) / 2)
    return tiles
}
