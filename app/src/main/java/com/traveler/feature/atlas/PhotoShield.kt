package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.model.*

/** Keep uncertain photos out of the initial selection when they are linked to a private stop.
 * Match either the visit or the GPS evidence, including revisits on another day. */
internal class PhotoShield(trip: Trip) {
    private val places = (trip.sourceDays ?: trip.days).flatMap { day -> day.items.mapNotNull {
        when (it) {
            is TripDayItem.VisitItem -> it.visit
            is TripDayItem.ContextualPhotosItem -> it.parentVisit
            else -> null
        }
    } }.associate { it.id to it }
    private val originalVisits = trip.sourceDays.orEmpty().asSequence().flatMap { day ->
        day.items.asSequence().flatMap { item ->
            when(item) {
                is TripDayItem.VisitItem -> item.photos.asSequence().map { it.id to item.visit.id }
                is TripDayItem.ContextualPhotosItem -> item.photos.asSequence().map { it.id to item.parentVisit?.id }
                else -> emptySequence()
            }
        }
    }.toMap()
    private val privateStops = places.values.filter { stop ->
        val text = stop.placeName.orEmpty().trim()
        com.traveler.feature.video.ExportPrivacy.sensitive(text) || stop.placeId?.lowercase() in setOf("home","work","inferred_home","inferred_work")
    }.map { it.location }.distinct()

    fun hidden(visit:Visit):Boolean = privateStops.any { GeodesicUtils.distanceMeters(it,visit.location)<=500 }

    fun hidden(photo: MediaItem): Boolean {
        if (privateStops.isEmpty()) return false
        val stop = places[photo.matchedVisitId]?.location
        val original = places[originalVisits[photo.id]]?.location
        return privateStops.any { center ->
            (original != null && GeodesicUtils.distanceMeters(center,original) <= 500) ||
            (stop != null && GeodesicUtils.distanceMeters(center, stop) <= 500) ||
                (photo.location?.let { GeodesicUtils.distanceMeters(center,it) <= 500 } == true)
        }
    }
}
