package com.traveler.core.media

import com.traveler.core.common.geo.*
import com.traveler.core.model.*
import java.text.Normalizer

private fun subjectKey(value:String) = Normalizer.normalize(value.lowercase(),Normalizer.Form.NFD)
    .filter { it.isLetterOrDigit() }
internal fun Sight.matches(subject:String):Boolean {
    val target=subjectKey(subject)
    return target.isNotEmpty() && (subjectKey(name)==target || subjectKey(alias)==target)
}

internal enum class SceneRole(val title:String, val key:String) {
    VIEW("이곳의 풍경","view"), PEOPLE("함께한 순간","people"), EXPERIENCE("먹고 즐긴 것","experience"),
    DETAIL("그날의 기록","detail"), ROAD("가는 길","road")
}

internal data class Scene(val role:SceneRole, val subject:String? = null, val corroborated:Boolean = false,
                          val nearby:String? = null, val matchingTags:Boolean = false) {
    val bonus: Int get() = when {
        corroborated -> 180
        matchingTags -> 55
        else -> 0
    }
}

internal data class PlaceFrame(val photo:MediaItem, val scene: Scene)

internal class PlaceStories {
    private val scenery=setOf("scenery","places")
    private val cues=mapOf(
        "falls" to setOf("water","waterfall","river","rapids"),
        "shore" to setOf("beach","sea","ocean","coast","sand"),
        "peak" to setOf("mountain","mountain range","glacier","volcano","snow"),
        "nature" to setOf("canyon","cliff","cave","mountain","rock"),
        "park" to setOf("garden","park","forest","plant"),
        "lake" to setOf("lake","water","pond"),
        "island" to setOf("sea","island","coast"),
        "bridge" to setOf("bridge","suspension bridge"),
        "tower" to setOf("tower","skyscraper"),
        "heritage" to setOf("temple","palace","castle","monument","ruins","shrine","church","architecture"),
        "gallery" to setOf("museum","stadium","gallery")
    )
    private val local=object : LinkedHashMap<GeoPoint,List<Sight>>(32,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<GeoPoint,List<Sight>>) = size > 64
    }

    fun scene(photo:MediaItem, stop:GeoPoint?=null, road:Boolean=false):Scene {
        val f=photo.visualFeatures
        val subject=f?.subjectCandidate?.takeIf { it.isNotBlank() && f.subjectScore >= .80f && f.category != "food" }
        val role=when {
            road -> SceneRole.ROAD
            f?.category=="people" || (f?.faceCount ?: 0)>0 -> SceneRole.PEOPLE
            f?.category in setOf("food","activity") -> SceneRole.EXPERIENCE
            f?.category in scenery || subject != null -> SceneRole.VIEW
            else -> SceneRole.DETAIL
        }
        if(f == null || f.category=="food" || photo.isVideo) return Scene(role)
        val point=photo.location?.takeIf { photo.locationConfidence==LocationConfidenceLevel.GPS_EXACT } ?: stop
            ?: return Scene(role, subject)
        val sights=if (subject == null) local.getOrPut(point) { WorldPlaces.nearby(point,1000.0) }
                   else WorldPlaces.nearby(point,6000.0)
        val best=if(subject == null) null else {
            sights.firstOrNull { it.matches(subject) }
                ?: if (f.geographicHint && photo.locationConfidence==LocationConfidenceLevel.GPS_EXACT)
                    WorldPlaces.buildings(point,180.0).firstOrNull { it.matches(subject) } else null
        }
        // A prediction is never used as a new GPS fix or visit name.
        if (best!=null) return Scene(role,subject,true,best.name)
        val match=sights.firstOrNull { it.distance<=1000 && cues[it.kind]?.any(f.labels::contains)==true }
        if (match!=null) return Scene(role,subject,nearby=match.name,matchingTags=true)
        val legacy=OfflineCityResolver.resolveNearestLandmark(point,1.0)?.takeIf { it.type!=LandmarkType.CITY }
        val legacyType=when {
            legacy?.name?.contains("Falls")==true -> "falls"
            legacy?.name?.contains("Canyon")==true -> "nature"
            else -> null
        }
        return Scene(role,subject,nearby=legacy?.name,matchingTags=cues[legacyType]?.any(f.labels::contains)==true)
    }

    fun frames(item:TripDayItem.VisitItem, approach:List<MediaItem> = emptyList()):List<PlaceFrame> {
        val candidates=item.photos.filterNot { it.isVideo }.map { PlaceFrame(it,scene(it,item.visit.location)) } +
            approach.filterNot { it.isVideo }.map { PlaceFrame(it,Scene(SceneRole.ROAD)) }
        val selected=mutableListOf<PlaceFrame>()
        for (role in SceneRole.entries) {
            val next=candidates.asSequence().filter { c -> c.scene.role==role &&
                selected.none { it.photo.id==c.photo.id || RepresentativeMediaSelector.visuallyDuplicate(it.photo,c.photo) } }
                .maxByOrNull { RepresentativeMediaSelector.scorePhoto(it.photo)+it.scene.bonus }
            if(next!=null) selected.add(next)
        }
        return selected
    }
}
