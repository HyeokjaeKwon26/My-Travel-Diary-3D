package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.*

/** Keep uncertain photos out of the initial selection when they are linked to a private stop.
 * Match either the visit or the GPS evidence, including revisits on another day. */
internal class PhotoShield(trip: Trip) {
    private val places = trip.days.flatMap { day -> day.items.mapNotNull {
        when (it) {
            is TripDayItem.VisitItem -> it.visit
            is TripDayItem.ContextualPhotosItem -> it.parentVisit
            else -> null
        }
    } }.associate { it.id to it }
    private val privateStops = places.values.filter { stop ->
        val text = stop.placeName.orEmpty().trim()
        sensitive.containsMatchIn(text) || stop.placeId?.lowercase() in setOf("home","work","inferred_home","inferred_work")
    }.map { it.location }.distinct()

    fun hidden(visit:Visit):Boolean = privateStops.any { GeodesicUtils.distanceMeters(it,visit.location)<=500 }

    fun hidden(photo: MediaItem): Boolean {
        if (privateStops.isEmpty()) return false
        val stop = places[photo.matchedVisitId]?.location
        return privateStops.any { center ->
            (stop != null && GeodesicUtils.distanceMeters(center, stop) <= 500) ||
                (photo.location?.let { GeodesicUtils.distanceMeters(center,it) <= 500 } == true)
        }
    }

    private companion object {
        val sensitive = Regex("""(?i)\b(home|work|inferred_home|inferred_work|office)\b|(^|\s)(우리\s*집|집|자택|직장|회사|사무실)(\s|[·(]|$)""")
    }
}
