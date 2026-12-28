package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.allMedia
import com.traveler.core.model.*

/** Stricter than the manual "photos only" workflow. The editor can only see eligible frames. */
internal class PublicAreas(private val trip: Trip, excluded: Set<String> = emptySet(), private val radius: Int = 500) {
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
    fun route():PublicRoute {
        val paths=trip.days.asSequence().flatMap { it.items.asSequence() }.mapNotNull {
            val leg=(it as? TripDayItem.MovementItem)?.segment ?: return@mapNotNull null
            if (leg.isRecordingGap) null else leg.simplifiedPoints.ifEmpty { listOf(leg.startPoint,leg.endPoint) }
        }
        return PublicRoute.build(paths,centers,radius)
    }
    private fun near(point: GeoPoint): Boolean = centers.isEmpty() || centers.any {
        val d = GeodesicUtils.distanceMeters(it, point)
        !d.isFinite() || d <= radius
    }
    enum class Exclusion(val label: String) {
        VIDEO("동영상"), PRIVATE("집·직장 주변"), UNCERTAIN("촬영 위치 불확실"),
        AREA("출발·도착지 또는 제외한 장소 주변"), UNKNOWN_STOP("확인할 수 없는 방문지")
    }

    fun blocked(p: MediaItem) = exclusion(p) != null

    fun exclusion(p: MediaItem): Exclusion? {
        if (p.isVideo) return Exclusion.VIDEO
        if (shield.hidden(p)) return Exclusion.PRIVATE
        val point = p.location ?: return Exclusion.UNCERTAIN
        if (p.locationConfidence != LocationConfidenceLevel.GPS_EXACT || p.isUserLocationOverride ||
            point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0) return Exclusion.UNCERTAIN
        if (near(point)) return Exclusion.AREA
        val parent = p.matchedVisitId ?: return null
        val stop = byId[parent] ?: return Exclusion.UNKNOWN_STOP
        return if (near(stop.location)) Exclusion.AREA else null
    }
}
