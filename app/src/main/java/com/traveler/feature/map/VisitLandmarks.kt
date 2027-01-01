package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils.interpolate
import com.traveler.core.media.Sight
import com.traveler.core.media.WorldPlaces
import com.traveler.core.model.Visit
import com.traveler.feature.map.environment.ChartStore

/** Display-only context for anonymous stops. Never changes diary records or tags a passing vehicle. */
internal object VisitLandmarks {
    private val translations = mapOf(
        "Liberty Island" to "리버티섬",
        "Ellis Island" to "엘리스섬",
        "Statue of Liberty" to "자유의 여신상"
    )

    fun prepare(context: android.content.Context, visits: List<Visit>) =
        resolve(visits, ChartStore.coastLookup(context))

    fun resolve(visits: List<Visit>, water: (GeoPoint) -> Boolean?): Map<String,String> = buildMap {
        for (visit in visits) {
            if (visit.hasAutomaticPlaceLabel || visit.isUserOverride || visit.placeName == "Private place" || visit.publicCaption() != null ||
                visit.durationMillis < 120_000 || visit.confidence < .45f) continue
            val nearby = WorldPlaces.nearby(visit.location, 260.0)
            if (nearby.isEmpty()) continue
            val name = choose(visit.location, nearby, water) ?: continue
            put(visit.id, name)
        }
    }

    fun choose(point: GeoPoint, nearby: List<Sight>, water: (GeoPoint) -> Boolean?): String? {
        if (water(point) != false) return null
        fun connected(site: Sight): Boolean = (1..6).all {
            water(interpolate(point, site.point, it / 6.0)) == false
        }
        val islands = nearby.filter { it.kind == "island" && it.distance <= 260 && it.salience >= 6 && connected(it) }
        if (islands.size > 1) return null
        islands.singleOrNull()?.let { return translations[it.name] ?: it.name }
        val landmarks = nearby.filter { it.salience >= 10 && it.distance <= 70 && it.kind != "island" }
            .sortedBy { it.distance }
        val first = landmarks.firstOrNull() ?: return null
        if (landmarks.drop(1).any { it.name != first.name && it.distance - first.distance < 25 }) return null
        if (!connected(first)) return null
        return (translations[first.name] ?: first.name) + " 인근"
    }
}
