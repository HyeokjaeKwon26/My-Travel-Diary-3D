package com.traveler.core.model

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils.distanceMeters
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Display only. A merge always names an earlier original visit on the same diary day. */
@Serializable
data class RouteEdits(
    val hidden: Set<String> = emptySet(),
    val merged: Map<String,String> = emptyMap(),
    val smooth: Boolean = false,
    val from: String? = null,
    val to: String? = null
) {
    fun validDates(start:String, end:String) = runCatching {
        val a = LocalDate.parse(from ?: start)
        val b = LocalDate.parse(to ?: end)
        a.year in 1..9999 && b.year in 1..9999 && !b.isBefore(a)
    }.getOrDefault(false)

    fun remap(days:List<TripDay>,map:(String)->String):RouteEdits {
        val known=days.asSequence().flatMap { it.items.asSequence() }.mapNotNull {
            when (it) {
                is TripDayItem.VisitItem -> it.visit.id
                is TripDayItem.ContextualPhotosItem -> it.parentVisit?.id
                else -> null
            }
        }.toHashSet()
        val targets=days.flatMap { targets(it).entries }.filter { it.key!=it.value }
        return copy(hidden=hidden.filter(known::contains).mapTo(linkedSetOf(),map),
            merged=targets.associate { map(it.key) to map(it.value) })
    }

    internal fun targets(day:TripDay): Map<String,String> {
        val result = mutableMapOf<String,String>()
        for (item in day.items.filterIsInstance<TripDayItem.VisitItem>()) {
            val id = item.visit.id
            if (id !in hidden) result[id] = merged[id]?.let(result::get) ?: id
        }
        return result
    }
}

/** Exclude isolated spikes only when both neighbouring fixes agree. Keep both endpoints. */
internal fun <T> cleanSpikes(points:List<T>, point:(T)->GeoPoint): List<T> {
    if (points.size < 3) return points
    return points.filterIndexed { i, item ->
        if (i==0 || i==points.lastIndex) true else {
            val a = point(points[i-1])
            val c = point(points[i+1])
            val gap = distanceMeters(a,c)
            gap > 250 || minOf(distanceMeters(a,point(item)),distanceMeters(point(item),c)) < maxOf(1200.0, gap*10)
        }
    }
}

internal fun MovementSegment.displayPath(): MovementSegment {
    val raw = cleanSpikes(rawPoints) { it.coordinate }
    val line = cleanSpikes(simplifiedPoints) { it }
    if (raw.size==rawPoints.size && line.size==simplifiedPoints.size) return this
    val path = if (raw.size >= 2 && raw.size < rawPoints.size) raw.map { it.coordinate } else line
    val length = (listOf(startPoint)+path+endPoint).zipWithNext { a,b -> distanceMeters(a,b) }.sum()
    return copy(rawPoints=raw,simplifiedPoints=line,distanceMeters=minOf(length,distanceMeters))
}

/** Projection is idempotent. Never persist this result as the recorded itinerary. */
fun Trip.displayRoute():Trip {
    val edits = routeEdits
    if (edits == RouteEdits()) return this
    val targets = days.flatMap { edits.targets(it).entries }.associate { it.key to it.value }
    fun MediaItem.attach():MediaItem {
        val id = matchedVisitId ?: return this
        return when {
            id in edits.hidden -> copy(matchedVisitId=null)
            id in targets && targets[id] != id -> copy(matchedVisitId=targets[id])
            else -> this
        }
    }
    val legs = mutableMapOf<String,MovementSegment>()
    fun leg(m:MovementSegment) = if (!edits.smooth) m else legs.getOrPut(m.id) { m.displayPath() }
    var removed = 0.0
    val projected = days.map { day ->
        val all = day.items.filterIsInstance<TripDayItem.VisitItem>()
        val groups = all.groupBy { targets[it.visit.id] }
        val parents = all.associate { it.visit.id to it.visit }
        var delta = 0.0
        val items = day.items.mapNotNull { item ->
            when(item) {
                is TripDayItem.VisitItem -> {
                    val id = item.visit.id
                    when {
                        id in edits.hidden -> item.photos.takeIf { it.isNotEmpty() }?.let {
                            TripDayItem.UnassignedPhotosItem(it.map { p -> p.attach() },item.timestampEpochMs)
                        }
                        targets[id] != id -> null
                        else -> {
                            val group = groups.getValue(id)
                            val end = group.maxOf { it.visit.endTimestampEpochMs }
                            item.copy(visit=item.visit.copy(endTimestampEpochMs=end),
                                photos=group.flatMap { it.photos }.map { it.attach() }.distinctBy { it.id })
                        }
                    }
                }
                is TripDayItem.MovementItem -> {
                    val display = leg(item.segment)
                    delta += item.segment.distanceMeters-display.distanceMeters
                    item.copy(segment=display,photos=item.photos.map { it.attach() })
                }
                is TripDayItem.ContextualPhotosItem -> {
                    val id = item.parentVisit?.id
                    val photos = item.photos.map { it.attach() }
                    if (id in edits.hidden) TripDayItem.UnassignedPhotosItem(photos,item.timestampEpochMs)
                    else {
                        val visit = targets[id]?.let(parents::get) ?: item.parentVisit
                        item.copy(parentVisit=visit,parentSegment=item.parentSegment?.let(::leg),
                            contextLabel=if (visit?.id != id) visit?.placeName ?: "방문지" else item.contextLabel,
                            photos=photos)
                    }
                }
                is TripDayItem.UnassignedPhotosItem -> item.copy(photos=item.photos.map { it.attach() })
            }
        }
        removed+=delta
        day.copy(items=items,totalDistanceMeters=(day.totalDistanceMeters-delta).coerceAtLeast(0.0))
    }
    val dates = edits.validDates(startDateIso,endDateIso)
    return copy(days=projected,sourceDays=days,routeEdits=RouteEdits(),
        startDateIso=if (dates) edits.from ?: startDateIso else startDateIso,
        endDateIso=if (dates) edits.to ?: endDateIso else endDateIso,
        totalDistanceMeters=(totalDistanceMeters-removed).coerceAtLeast(0.0))
}
