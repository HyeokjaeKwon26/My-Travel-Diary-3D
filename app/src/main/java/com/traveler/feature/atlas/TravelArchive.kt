package com.traveler.feature.atlas

import com.traveler.core.model.displayRoute

import android.content.Context
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.domain.repository.TripRepository
import com.traveler.feature.trip.PhotoBook
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.*

@kotlinx.serialization.Serializable
internal data class Plate(val trip: String, val day: String, val photo: MediaItem, val rank: Int, val sensitive: Boolean = false, val preference:Int = 0) {
    val key = trip + "/" + photo.id
}

@kotlinx.serialization.Serializable
internal data class AtlasDay(
    val trip: String, val title: String, val date: String, val heading: String,
    val pins: List<GeoPoint>, val paths: List<List<GeoPoint>>, val meters: Double,
    val visits: Int, val media: Int, val frames: List<Plate>, val estimated: Boolean, val prints:List<VisitPrint> = emptyList()
) {
    val year = date.takeIf { it.length == 10 }?.take(4)
    val anchor = pins.firstOrNull() ?: paths.firstOrNull()?.firstOrNull()
}

internal data class Memory(val day: AtlasDay, val reason: String)
internal data class TravelArchive(val days: List<AtlasDay>, val failed: Int = 0) {
    val years = days.mapNotNull { it.year }.distinct().sortedDescending()
    val trips = days.groupBy { it.trip }
    val dates = days.filter { it.year != null }.distinctBy { it.date }.size
    val meters = days.sumOf { it.meters }
    val visits = days.sumOf { it.visits }
    val media = days.sumOf { it.media }
    val frames = days.flatMap { it.frames }
    val start = days.firstOrNull { it.anchor != null }?.anchor
    fun year(value: String?) = if (value == null) this else TravelArchive(days.filter { it.year == value }, failed)

    fun memories(today: LocalDate, rotation:Int=0): List<Memory> {
        val available = days.mapNotNull { day ->
            val date = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: return@mapNotNull null
            val safe=day.frames.filterNot { it.sensitive }
            if (date >= today || safe.isEmpty()) return@mapNotNull null
            val anniversary = date.withYear(today.year)
            val near = (-1..1).minOf { abs(ChronoUnit.DAYS.between(today, anniversary.plusYears(it.toLong()))) }
            val years = today.year - date.year
            val personal=safe.filter { it.preference>0 }
            val choices=personal.ifEmpty { safe.filter { it.preference>=0 }.ifEmpty { safe } }
            val selected=choices[Math.floorMod(today.toEpochDay().toInt()+rotation,choices.size)]
            val topic=PhotoTaste.categories[selected.photo.visualFeatures?.category]
            val label = when {
                near == 0L -> "${years}년 전 오늘"
                near <= 14 && years > 0 -> "그해 이맘때"
                selected.photo.isRepresentative -> "직접 고른 한 장"
                selected.preference>0 && topic!=null -> "좋아하는 $topic 장면"
                selected.photo.matchedSegmentId!=null -> "길 위에서 만난 장면"
                day.meters > 100000 -> "멀리 떠난 날"
                else -> "다시 펼쳐 보는 하루"
            }
            val score = (if (years > 0) (15 - near).coerceAtLeast(0) * 120 else 0) +
                selected.rank.coerceIn(0, 600) + selected.preference +
                Math.floorMod((today.toString()+day.trip+day.date+"/"+rotation).hashCode(), 150)
            Memory(day.copy(frames=listOf(selected)+(safe-selected)), label) to score
        }.sortedByDescending { it.second }.map { it.first }
        return (available.distinctBy { it.day.trip } + available).distinctBy { it.day.trip to it.day.date }.take(6)
    }

    // Balance months first, then trips and days. The final cut is always chronological.
    fun highlights(limit: Int = 24): List<Plate> {
        val eligible = frames.filterNot { it.sensitive }
        val ranked = eligible.sortedByDescending { it.rank }
        val choices = linkedMapOf<String, Plate>()
        for (pass in listOf(ranked.distinctBy { it.day.take(7) }, ranked.distinctBy { it.trip },
            ranked.distinctBy { it.trip to it.day }, ranked)) {
            for (p in pass) {
                if (choices.size >= limit) break
                val f = p.photo.visualFeatures
                if (f != null && choices.values.any { it.photo.visualFeatures?.similar(f) == true }) continue
                choices[p.key] = p
            }
        }
        return choices.values.sortedWith(compareBy({ it.day }, { it.photo.timestampEpochMs }))
    }

    companion object {
        private fun route(segment: MovementSegment): List<GeoPoint> {
            val points = segment.simplifiedPoints.ifEmpty {
                if (segment.rawPoints.isEmpty()) emptyList() else segment.rawPoints.map { it.coordinate }
            }
            if (points.size >= 2) return if (points.size <= 96) points else
                List(96) { points[(points.lastIndex * it.toLong() / 95).toInt()] }
            val n = (segment.distanceMeters / 180000).toInt().coerceIn(1, 100)
            return List(n+1) { i -> runCatching {
                GeodesicUtils.interpolate(segment.startPoint, segment.endPoint, i.toDouble()/n)
            }.getOrDefault(if (i < n/2) segment.startPoint else segment.endPoint) }
        }

        fun index(source: Trip, taste: Map<String,Int>, resolve: (MediaItem) -> MediaItem = { it }): List<AtlasDay> {
            val trip = source.displayRoute()
            val byDate = trip.days.associateBy { it.dateIso }
            val shield = PhotoShield(trip)
            return PhotoBook.from(trip).chapters.map { chapter ->
                val day = byDate[chapter.key]
                val items = day?.items.orEmpty()
                val stops = items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit.location }
                val legs = items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment }.filterNot { it.isRecordingGap }
                val images = chapter.media.asSequence().filterNot { it.isVideo }.map { photo ->
                    val rank = RepresentativeMediaSelector.scorePhoto(photo) + (photo.visualFeatures?.category?.let(taste::get) ?: 0) +
                        (if (photo.id == trip.bookEdits.coverId) 480 else 0)
                    Plate(trip.id, chapter.key, photo, rank, shield.hidden(photo),taste[photo.visualFeatures?.category] ?: 0)
                }.sortedWith(compareBy<Plate> { it.sensitive }.thenByDescending { it.rank }).take(4).map { it.copy(photo = resolve(it.photo)) }.toList()
                val prints=items.filterIsInstance<TripDayItem.VisitItem>().mapNotNull { item ->
                    val v=item.visit
                    val label=v.placeName?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    if(shield.hidden(v)) return@mapNotNull null
                    val shot=item.photos.filterNot { it.isVideo || shield.hidden(it) }
                        .maxByOrNull { RepresentativeMediaSelector.scorePhoto(it)+(taste[it.visualFeatures?.category] ?: 0) }
                        ?: return@mapNotNull null
                    VisitPrint(v.location,label,v.placeId?.takeIf { it.isNotBlank() },
                        Plate(trip.id,chapter.key,resolve(shot),RepresentativeMediaSelector.scorePhoto(shot)))
                }
                AtlasDay(trip.id, trip.title, chapter.key, chapter.heading, stops.ifEmpty {
                    chapter.media.filter { it.locationConfidence == LocationConfidenceLevel.GPS_EXACT }.mapNotNull { it.location }.take(10)
                }, legs.map(::route), chapter.distanceMeters ?: 0.0, stops.size, chapter.media.size, images,
                    legs.any { it.geometryProvenance == GeometryProvenance.ESTIMATED_GEODESIC },prints)
            }
        }

        suspend fun load(context: Context, repo: TripRepository, rows: List<Trip>, progress: (Int) -> Unit) =
            withContext(Dispatchers.IO) {
                val result = mutableListOf<AtlasDay>()
                val taste = PhotoTaste.read(context)
                var missing = 0
                for ((i, row) in rows.withIndex()) {
                    ensureActive()
                    try {
                        result += com.traveler.feature.home.LibraryIndex.atlas(context,row,taste) {
                            val trip = requireNotNull(repo.getTripById(row.id))
                            index(tripMemoryStore(context, trip.id).withCachedFeatures(trip), taste) {
                                TripMediaFiles.resolveMedia(context, trip.id, it)
                            }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { missing++ }
                    progress(i+1)
                }
                TravelArchive(result.sortedByDescending { day -> day.date.takeIf { day.year != null } }, missing)
            }
    }
}

internal data class EarthView(val globe: Boolean, val lon: Double, val lat: Double, val zoom: Double = 1.0) {
    private val phi = Math.toRadians(lat)
    val cp = cos(phi)
    val sp = sin(phi)
    fun move(dx: Double, dy: Double, scale: Double): EarthView {
        val next = (zoom * scale).coerceIn(1.0,16.0)
        val limit = if (globe) 90.0 else 90.0 - 90.0/next
        return copy(lon=wrap(lon-dx/zoom),lat=(lat+dy/zoom).coerceIn(-limit,limit),zoom=next)
    }
    /** Plane and orthographic sphere share this projection for strokes and picking. */
    fun project(p: GeoPoint): Pair<Double, Double>? {
        val delta = wrap(p.longitude - lon)
        if (!globe) return delta / 180 * zoom to (lat - p.latitude) / 90 * zoom
        val lambda = Math.toRadians(delta)
        val theta = Math.toRadians(p.latitude)
        val horizontal = cos(theta) * cos(lambda)
        if (sp * sin(theta) + cp * horizontal < -1e-8) return null
        return cos(theta) * sin(lambda) * zoom to (sp * horizontal - cp * sin(theta)) * zoom
    }
    companion object { fun wrap(d: Double) = ((d + 180) % 360 + 360) % 360 - 180 }
}
