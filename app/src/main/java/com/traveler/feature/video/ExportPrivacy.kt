package com.traveler.feature.video

import com.traveler.core.model.Visit
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import kotlin.math.*
import com.traveler.feature.map.renderer.TravelMapRenderModel

/** A protected export never rewrites the user's draft behind their back. */
internal class ProtectedSelection(val excluded: Set<String>) :
    IllegalStateException("선택한 사진 중 ${excluded.size}장이 보호 구간에 있습니다. 장면 편집에서 제외할 사진을 확인하세요.") {
    fun remaining(edit: FilmEdit) = FilmEdit(
        edit.ids.filterNot { it in excluded }, edit.holds.filterKeys { it !in excluded }
    )
}

/** Shared policy for redacting labels and cutting private locations from a film. */
object ExportPrivacy {
    private val personal = Regex("""(?i)\b(?:home|work|office|inferred_home|inferred_work)\b|자택|우리\s*집|본가|직장|사무실|회사|(?:^|[\s(])집(?:$|[\s)앞근주·])|(?:부모님|친구|엄마|아빠|할머니|할아버지)\s*집""")
    private val address = Regex("""(?i)\b\d+[a-z]?\s+.{0,100}\b(?:street|st|road|rd|avenue|ave|drive|dr|lane|ln|court|ct|boulevard|blvd|way|place|pl|terrace|highway|hwy)\b|[가-힣]+(?:로|길|동|리|가|읍|면)\s*\d+|\d+\s*(?:번지|동|호|층|丁目|番地)|\b(?:apt|unit|suite)\.?\s*#?\d|[-+]?\d{1,3}\.\d{4,}\s*[, ]\s*[-+]?\d{1,3}\.\d{4,}""")
    private val numberedPlace = Regex("""(?i)^(?:pier|terminal|gate|platform|route|station)\s*\d+[a-z]?$|^[\p{L}\d ·.()-]+(?:공원|공항|터미널|빌딩|경기장|박물관|미술관|전망대|역|호선|출구|대교|해수욕장)$""")
    fun sensitive(value: String) = personal.containsMatchIn(value) || address.containsMatchIn(value)
    fun label(value: String): String {
        val name = value.trim()
        return if (sensitive(name) || (name.any(Char::isDigit) && !numberedPlace.matches(name))) "Private place" else value
    }
    fun label(visit: Visit): String = if (visit.placeId?.lowercase() in setOf("home","work","inferred_home","inferred_work"))
        "Private place" else label(visit.placeName ?: "Stop")
    fun title(value: String): String = if (sensitive(value)) "My Travel Story" else value
    fun generalize(model: TravelMapRenderModel) = model.copy(visits = model.visits.map {
        it.copy(placeName = label(it), placeAddress = null)
    })
    /** Build an export-only cut. Omit whole legs instead of inventing a safe-looking
     * straight line across a private place. The original trip and edit stay intact. */
    internal fun shared(model:TravelMapRenderModel):TravelMapRenderModel {
        val hiddenStops=model.visits.filter { label(it)=="Private place" }
        if(hiddenStops.isEmpty()) return generalize(model)
        val centers=hiddenStops.map{it.location}.distinct()
        fun near(p:GeoPoint) = centers.any { GeodesicUtils.distanceMeters(p,it)<=500.0 }
        fun crosses(a:GeoPoint,b:GeoPoint):Boolean = centers.any { c ->
            val scale=cos(Math.toRadians(c.latitude))
            val x=Math.IEEEremainder(a.longitude-c.longitude,360.0)*scale
            val y=a.latitude-c.latitude
            val dx=Math.IEEEremainder(b.longitude-a.longitude,360.0)*scale
            val dy=b.latitude-a.latitude
            val t=(-(x*dx+y*dy)/max(1e-12,dx*dx+dy*dy)).coerceIn(0.0,1.0)
            hypot(x+t*dx,y+t*dy)*110000<=500.0
        }
        val stops=model.visits.filter{ near(it.location) }
        val blockedVisits=stops.mapTo(hashSetOf()){it.id}
        val removed=model.segments.filter { seg ->
            var prior=seg.startPoint
            fun hit(next:GeoPoint):Boolean {
                val hidden=crosses(prior,next)
                prior=next
                return hidden
            }
            near(seg.startPoint) || near(seg.endPoint) ||
                seg.simplifiedPoints.any(::hit) || hit(seg.endPoint) ||
                seg.rawPoints.any { near(it.coordinate) } ||
                hiddenStops.any { stop -> seg.startTimestampEpochMs==stop.endTimestampEpochMs || seg.endTimestampEpochMs==stop.startTimestampEpochMs }
        }
        val blockedLegs=removed.mapTo(hashSetOf()){it.id}
        val intervals=stops.map{it.startTimestampEpochMs..it.endTimestampEpochMs}+
            removed.map{it.startTimestampEpochMs..it.endTimestampEpochMs}
        fun allowed(item:com.traveler.core.model.MediaItem):Boolean =
            item.matchedVisitId !in blockedVisits && item.matchedSegmentId !in blockedLegs &&
            item.location?.let(::near)!=true && item.timestampEpochMs?.let{time->intervals.any{time in it}}!=true
        val selected=model.photoSelections?.mapValues { (_,list) ->
            list.filter { allowed(it.photo) && !near(it.playbackAnchorLocation) &&
                it.parentId !in blockedVisits && it.parentId !in blockedLegs }
        }
        if (model.hasExplicitCut) {
            val excluded = model.photoSelections.orEmpty().values.flatten().mapTo(hashSetOf()) { it.mediaId }
            selected.orEmpty().values.flatten().forEach { excluded.remove(it.mediaId) }
            if (excluded.isNotEmpty()) throw ProtectedSelection(excluded)
        }
        val safe=model.copy(visits=model.visits.filterNot{it.id in blockedVisits}.map{it.copy(placeAddress=null)},
            segments=model.segments.filterNot{it.id in blockedLegs},photos=model.photos.filter(::allowed),
            photoSelections=selected,focusedLocation=null,omittedPlaces=true)
        require(safe.visits.isNotEmpty() || safe.segments.isNotEmpty()) {
            "보호 구간을 제외하면 표시할 경로가 없습니다. 위치 없는 사진 상영본을 이용하세요."
        }
        return safe
    }

}
