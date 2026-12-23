package com.traveler.feature.trip

import com.traveler.core.common.geo.OfflineCityResolver
import com.traveler.feature.video.ExportPrivacy
import com.traveler.feature.atlas.PhotoShield
import com.traveler.core.media.RepresentativeMediaSelector
import com.traveler.core.model.MediaItem
import com.traveler.core.model.ChapterEdit
import com.traveler.core.model.Trip
import com.traveler.core.model.resolvedSubtitle
import com.traveler.core.model.displayRoute
import com.traveler.core.model.TripDayItem
import com.traveler.core.model.Visit
import java.util.Locale

@kotlinx.serialization.Serializable
internal data class BookChapter(
    val key: String,
    val dayNumber: Int?,
    val diaryRow: Int,
    val places: List<String>,
    val visits: Int,
    val distanceMeters: Double?,
    val media: List<MediaItem>,
    val spread: List<MediaItem>,
    val edit: ChapterEdit = ChapterEdit(),
    val exportPlaces: List<String> = places.filter { ExportPrivacy.label(it) != "Private place" }
) {
    val dateLabel get() = if (dayNumber == null) "날짜 미확인" else key
    val heading get() = edit.title.ifBlank { places.firstOrNull() ?: dayNumber?.let { "여행 ${it}일째" } ?: "날짜 미확인" }
    val stats get() = buildList {
        distanceMeters?.takeIf { it > 0 }?.let { add(String.format(Locale.KOREA, "%,.1f km", it / 1000)) }
        if (visits > 0) add("방문 ${visits}회")
        val videos = media.count { it.isVideo }
        if (media.size > videos) add("사진 ${media.size - videos}장")
        if (videos > 0) add("동영상 ${videos}개")
    }.joinToString("  ·  ")

    fun matches(query: String): Boolean = query.trim().split(Regex("\\s+")).all { word ->
        dateLabel.contains(word, true) || heading.contains(word, true) ||
            edit.note.contains(word, true) || places.any { it.contains(word, true) } || media.any { it.fileName.contains(word, true) }
    }
}

internal class PhotoBook(val trip: Trip, val chapters: List<BookChapter>) {
    val title = trip.bookEdits.title.ifBlank { trip.title }
    val subtitle = trip.resolvedSubtitle()
    val cover = coverFor(chapters)

    fun coverFor(selection: List<BookChapter>, selectedOnly:Boolean = false): MediaItem? {
        val explicit = trip.bookEdits.coverId
        if (explicit != null) (if (selectedOnly) selection else chapters).forEach { chapter -> chapter.media.firstOrNull { it.id == explicit }?.let { return it } }
        return selection.mapNotNull { it.spread.firstOrNull() }.maxByOrNull(RepresentativeMediaSelector::scorePhoto)
    }

    companion object {
        fun from(source: Trip): PhotoBook {
            val trip = source.displayRoute()
            val seen = hashSetOf<String>()
            val names = mutableMapOf<String, String?>()
            val shield = PhotoShield(trip)
            val chapters = buildList {
                // One trip header, followed by each day header and its diary rows.
                var row = 1
                for (day in trip.days) {
                    val media = ArrayList<MediaItem>()
                    val visits = linkedMapOf<String, Visit>()
                    for (item in day.items) {
                        media += when (item) {
                            is TripDayItem.VisitItem -> { visits[item.visit.id] = item.visit; item.photos }
                            is TripDayItem.MovementItem -> item.photos
                            is TripDayItem.ContextualPhotosItem -> {
                                item.parentVisit?.let { visits[it.id] = it }
                                item.photos
                            }
                            is TripDayItem.UnassignedPhotosItem -> item.photos
                        }
                    }
                    media += day.unassignedPhotos
                    val unique = media.filter { seen.add(it.id) }
                    val edit = trip.bookEdits.chapters[day.dateIso] ?: ChapterEdit()
                    if (day.items.isNotEmpty() || unique.isNotEmpty() || day.totalDistanceMeters > 0 || edit != ChapterEdit()) {
                        val places = visits.values.mapNotNull { visit ->
                            if (visit.id !in names) {
                                val label = OfflineCityResolver.getEffectivePlaceName(visit.placeName,
                                    visit.isUserOverride, visit.location, visit.placeAddress)
                                names[visit.id] = when {
                                    !label.shouldShowOnMap -> null
                                    label.isCityFallback -> label.displayName.removePrefix("Near ") + " 인근"
                                    else -> label.displayName
                                }
                            }
                            names[visit.id]
                        }.distinct()
                        add(BookChapter(day.dateIso, day.dayIndex, row, places, visits.size,
                            day.totalDistanceMeters, unique, spread(unique, edit), edit,
                            visits.values.filter { !shield.hidden(it) && (it.placeName.isNullOrBlank() || BookRoute.publishable(it)) && ExportPrivacy.label(it) != "Private place" }
                                .mapNotNull { names[it.id] }.distinct().filter { ExportPrivacy.label(it) != "Private place" }))
                    }
                    row += 1 + day.items.size
                }
                val undated = trip.uncertainDateMedia.filter { seen.add(it.id) }
                val edit = trip.bookEdits.chapters["undated"] ?: ChapterEdit()
                if (undated.isNotEmpty() || edit != ChapterEdit()) add(BookChapter("undated", null, row, emptyList(), 0,
                    null, undated, spread(undated, edit), edit))
            }
            return PhotoBook(trip, chapters)
        }

        private fun spread(media: List<MediaItem>, edit: ChapterEdit): List<MediaItem> =
            edit.photoIds?.mapNotNull { id -> media.firstOrNull { it.id == id } } ?: automaticSpread(media)

        // Three editorial slots. Honor stars first, then vary the stop and avoid near-identical frames.
        internal fun automaticSpread(media: List<MediaItem>): List<MediaItem> {
            val ranked = media.sortedWith(compareByDescending<MediaItem>(RepresentativeMediaSelector::scorePhoto)
                .thenBy { it.timestampEpochMs ?: Long.MAX_VALUE }.thenBy { it.id })
            val chosen = mutableListOf<MediaItem>()
            fun anchor(m: MediaItem) = m.matchedVisitId?.let { "v:$it" } ?: m.matchedSegmentId?.let { "s:$it" }
            for (m in ranked) {
                if (m.isRepresentative && chosen.size < 3) chosen += m
            }
            for (pass in 0..2) {
                for (m in ranked) {
                    if (chosen.size == 3) return chosen
                    if (chosen.any { it.id == m.id || RepresentativeMediaSelector.visuallyDuplicate(it, m) }) continue
                    if (pass == 0 && chosen.any { anchor(it) == anchor(m) }) continue
                    if (pass == 1 && chosen.any { it.visualFeatures?.category == m.visualFeatures?.category }) continue
                    chosen += m
                }
            }
            return chosen
        }
    }
}
