package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.allMedia
import com.traveler.core.model.*

/** Stricter than the manual "photos only" workflow. The editor can only see eligible frames. */
internal class PublicAreas(trip: Trip, excluded: Set<String> = emptySet(), private val radius: Int = 500) {
    private val stops = trip.days.flatMap { it.items }.mapNotNull {
        when (it) {
            is TripDayItem.VisitItem -> it.visit
            is TripDayItem.ContextualPhotosItem -> it.parentVisit
            else -> null
        }
    }.distinctBy { it.id }.sortedBy { it.startTimestampEpochMs }
    private val byId = stops.associateBy { it.id }
    private val shield = PhotoShield(trip)
    val choices = stops.filterNot { shield.hidden(it) }
    private val bounds = trip.days.flatMap { it.items }.sortedBy { it.timestampEpochMs }.flatMap {
        when (it) {
            is TripDayItem.MovementItem -> listOf(it.segment.startPoint, it.segment.endPoint)
            is TripDayItem.VisitItem -> listOf(it.visit.location)
            else -> emptyList()
        }
    }.ifEmpty { trip.allMedia().sortedBy { it.timestampEpochMs }.mapNotNull { it.location } }
    private val centers = (listOfNotNull(bounds.firstOrNull(), bounds.lastOrNull()) +
        stops.filter { it.id in excluded || shield.hidden(it) }.map { it.location }).distinct()
    private fun near(point: GeoPoint): Boolean = centers.isEmpty() || centers.any {
        val d = GeodesicUtils.distanceMeters(it, point)
        !d.isFinite() || d <= radius
    }
    fun blocked(p: MediaItem): Boolean {
        if (p.isVideo || shield.hidden(p)) return true
        val point = p.location ?: return true
        if (p.locationConfidence != LocationConfidenceLevel.GPS_EXACT || near(point)) return true
        val parent = p.matchedVisitId ?: return false
        return byId[parent]?.let { near(it.location) } ?: true
    }
}
