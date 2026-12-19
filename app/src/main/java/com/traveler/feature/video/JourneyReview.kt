package com.traveler.feature.video

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.*
import com.traveler.core.model.GeometryProvenance
import com.traveler.feature.map.story.StoryEpisode
import kotlin.math.abs

internal enum class ReviewKind(val title:String) {
    GAP("사진이 뜸한 구간"), REPEAT("비슷한 사진"), POSITION("사진 위치 확인"),
    NAME("방문지 이름 없음"), ROUTE("경로 추정"), PRIVATE("공개 전 확인")
}

internal data class ReviewFinding(val kind: ReviewKind, val time: Float, val detail: String,
    val photo: PhotoStoryMoment? = null, val suggestion: PhotoStoryMoment? = null)

/** Suggestions never change saved data. Compare candidates only within the same canonical parent. */
internal fun FilmPlan.review(candidates: List<PhotoStoryMoment>): List<ReviewFinding> {
    val chosen = photos.mapTo(hashSetOf()) { it.mediaId }
    val unused = candidates.filterNot { it.mediaId in chosen || it.photo.isVideo }
        .groupBy { it.parentType to it.parentId }
    val scheduled = photos.groupBy { it.parentEpisodeIndex }
    val report = mutableListOf<ReviewFinding>()
    var start = timeline.titleCard?.durationSeconds ?: 0f
    val previous = ArrayDeque<PhotoStoryMoment>()
    for ((index,ep) in timeline.episodes.withIndex()) {
        val mid = start + ep.durationStorySeconds / 2
        val shots = scheduled[index].orEmpty().sortedBy { it.displayStartStorySeconds }
        val key = when(ep) {
            is StoryEpisode.VisitEpisode -> "VISIT" to ep.visit.id
            is StoryEpisode.MovementEpisode -> "MOVEMENT" to ep.segment.id
        }
        val available = unused[key].orEmpty()
        fun suggest(from: Double, to: Double, avoid: PhotoStoryMoment? = null): PhotoStoryMoment? =
            available.asSequence().filter { c ->
                val pos = c.routeFraction ?: .5
                pos in from..to && (avoid==null || !RepresentativeMediaSelector.visuallyDuplicate(avoid.photo,c.photo))
            }.maxWithOrNull(compareBy<PhotoStoryMoment> {
                (it.photo.visualFeatures?.qualityScore ?: 0) - 360 * abs((it.routeFraction ?: .5)-(from+to)/2)
            }.thenBy { it.mediaId })
        when(ep) {
            is StoryEpisode.VisitEpisode -> {
                val stop=ep.visit
                val name=stop.placeName
                if (ExportPrivacy.label(stop)=="Private place") {
                    report += ReviewFinding(ReviewKind.PRIVATE,mid,"경로와 사진에 위치가 드러날 수 있습니다.")
                } else if (name.isNullOrBlank() || name=="Stop") {
                    report += ReviewFinding(ReviewKind.NAME,mid,"일기에서 장소 이름을 확인하세요.")
                }
                if (shots.isEmpty() && available.isNotEmpty())
                    report += ReviewFinding(ReviewKind.GAP,mid,"방문지에 넣을 수 있는 사진 "+available.size+"장",suggestion=suggest(0.0,1.0))
                for (shot in shots) {
                    val gps = shot.photo.location ?: continue
                    if (!shot.photo.isUserLocationOverride && GeodesicUtils.distanceMeters(gps,stop.location)>2000)
                        report += ReviewFinding(ReviewKind.POSITION,shot.displayStartStorySeconds,"촬영 위치가 방문지에서 2km 넘게 떨어져 있습니다.",shot)
                }
            }
            is StoryEpisode.MovementEpisode -> {
                val leg=ep.segment
                if (leg.isRecordingGap || leg.geometryProvenance in setOf(GeometryProvenance.ESTIMATED_GEODESIC,
                        GeometryProvenance.ENDPOINT_INTERPOLATED,GeometryProvenance.CONTINUITY_ESTIMATE) ||
                        leg.geometryProvenance==GeometryProvenance.UNKNOWN && leg.simplifiedPoints.size<3 && leg.rawPoints.size<3)
                    report += ReviewFinding(ReviewKind.ROUTE,mid,if (leg.isRecordingGap) "위치 기록이 없는 연결 구간입니다." else "실제 이동 경로와 다를 수 있습니다.")
                if (!leg.isRecordingGap) {
                    val marks=listOf(0.0)+shots.mapNotNull { it.routeFraction }.sorted()+1.0
                    val (from,to)=marks.zipWithNext().maxBy { it.second-it.first }
                    val gap=to-from
                    val km=gap*leg.distanceMeters/1000
                    if ((shots.isEmpty() && (km>=8 || leg.durationMillis>=900000)) ||
                        (gap>=.45 && km>=25 && shots.all { it.routeFraction!=null })) {
                        report += ReviewFinding(ReviewKind.GAP,start+ep.durationStorySeconds*((from+to)*.5).toFloat(),
                            "이동 거리의 "+(from*100).toInt()+"–"+(to*100).toInt()+"% 구간 · 약 "+km.toInt()+"km",
                            suggestion=suggest(from,to))
                    }
                }
            }
        }
        for (shot in shots) {
            if (shot.photo.isVideo) continue
            val same = previous.lastOrNull { RepresentativeMediaSelector.visuallyDuplicate(shot.photo,it.photo) }
            if (same!=null) report += ReviewFinding(ReviewKind.REPEAT,
                (shot.displayStartStorySeconds+shot.displayEndStorySeconds)*.5f,
                if(shot.photo.isRepresentative) "직접 고른 사진입니다. 자동 교체하지 않습니다." else "최근 세 장 중 비슷한 사진이 있습니다.",
                shot,if (shot.photo.isRepresentative) null else suggest(0.0,1.0,same))
            if (previous.size>=3) previous.removeFirst()
            previous.addLast(shot)
        }
        start += ep.durationStorySeconds
    }
    return report.sortedBy { it.time }
}

/** No automatic writes. The editor retains undo history and publishes only with its Save action. */
internal fun ReviewFinding.change(selection: FilmEdit): FilmEdit? {
    val next = suggestion ?: return null
    if (next.mediaId in selection.ids) return null
    if (kind == ReviewKind.GAP) return selection.replace(null,next.mediaId)
    val current = photo ?: return null
    if (kind!=ReviewKind.REPEAT || current.photo.isRepresentative || current.mediaId !in selection.ids ||
        current.parentType!=next.parentType || current.parentId!=next.parentId) return null
    return selection.replace(current.mediaId,next.mediaId)
}

/** Only fill automatic pages. Protect every explicit spread (including an intentional empty page),
 * cover, manually starred picture, text, and user ordering. */
internal fun com.traveler.core.model.BookEdits.withFilmPages(
    trip: com.traveler.core.model.Trip, ids: List<String>
): com.traveler.core.model.BookEdits {
    val rank = ids.withIndex().associate { it.value to it.index }
    val pages = chapters.toMutableMap()
    for (day in trip.days) {
        val page = pages[day.dateIso] ?: com.traveler.core.model.ChapterEdit()
        if (page.photoIds != null) continue
        val photos = day.items.flatMap { item -> when (item) {
            is com.traveler.core.model.TripDayItem.VisitItem -> item.photos
            is com.traveler.core.model.TripDayItem.MovementItem -> item.photos
            is com.traveler.core.model.TripDayItem.ContextualPhotosItem -> item.photos
            is com.traveler.core.model.TripDayItem.UnassignedPhotosItem -> item.photos
        } } + day.unassignedPhotos
        val chosen = photos.filter { !it.isVideo && it.id in rank }.distinctBy { it.id }
            .sortedBy { rank.getValue(it.id) }
        if (chosen.isEmpty()) continue
        val pinned = photos.filter { it.isRepresentative }.distinctBy { it.id }
        if (pinned.size>=3) continue
        val spread = (pinned+chosen).distinctBy { it.id }.take(3)
        pages[day.dateIso]=page.copy(photoIds=spread.map { it.id })
    }
    return copy(chapters=pages)
}
