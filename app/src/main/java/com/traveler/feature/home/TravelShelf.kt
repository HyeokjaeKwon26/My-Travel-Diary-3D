package com.traveler.feature.home

import android.content.Context
import com.traveler.core.media.suggestionIdentity
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.media.tripMemoryStore
import com.traveler.core.model.Trip
import com.traveler.domain.repository.TripRepository
import com.traveler.feature.trip.BookChapter
import com.traveler.feature.trip.PhotoBook
import com.traveler.feature.trip.PhotoExhibition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

internal enum class ShelfFilter(val label: String) {
    ALL("전체"), WRITING("쓴 글"), STAR("대표 사진"), VIDEO("동영상"), UNDATED("날짜 미확인")
}

internal fun String.normalizeSearch() = normalized(this)

private fun normalized(value: String) =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

@kotlinx.serialization.Serializable
internal data class ShelfDay(
    val tripId: String,
    val tripTitle: String,
    val chapter: BookChapter,
    val stats: String,
    val mediaCount: Int,
    val starred: Boolean,
    val video: Boolean,
    private val searchText: String,
    val southern:Boolean = false
) {
    val id = "$tripId|${chapter.key}"
    val year = chapter.key.takeIf { chapter.dayNumber != null }?.substringBefore('-')
    @kotlinx.serialization.Transient val date = if (year==null) null else runCatching { java.time.LocalDate.parse(chapter.key) }.getOrNull()
    internal fun containsTerm(term:String) = term in searchText
    internal fun hasTitle(word:String):Boolean {
        // The index starts with trip and book titles. A fallback place heading
        // is searchable as a place, but was never an authored chapter title.
        val title=normalized(tripTitle)
        if (word in title || word in normalized(chapter.edit.title)) return true
        val start=title.length+1
        if (!searchText.startsWith(title+"\n")) return false
        val end=searchText.indexOf('\n',start).let { if(it<0) searchText.length else it }
        return searchText.indexOf(word,start).let { it>=start && it+word.length<=end }
    }
    val written = chapter.edit.note.isNotBlank() || chapter.edit.title.isNotBlank()

    fun matches(words: List<String>, selectedYear: String?, filter: ShelfFilter): Boolean {
        if (selectedYear != null && selectedYear != year) return false
        val include = when (filter) {
            ShelfFilter.ALL -> true
            ShelfFilter.WRITING -> written
            ShelfFilter.STAR -> starred
            ShelfFilter.VIDEO -> video
            ShelfFilter.UNDATED -> year == null
        }
        return include && words.all { it in searchText }
    }

    companion object {
        fun from(book: PhotoBook, resolve: (com.traveler.core.model.MediaItem) -> com.traveler.core.model.MediaItem = { it }): List<ShelfDay> {
            val trip = book.trip
            val common = listOf(trip.title, book.title).plus(trip.cities).plus(trip.countries).joinToString("\n")
            return book.chapters.map { ch ->
                val index = buildString {
                    appendLine(common)
                    appendLine(ch.dateLabel)
                    appendLine(ch.heading)
                    appendLine(ch.edit.note)
                    ch.places.forEach { appendLine(it) }
                    val topics = mutableSetOf<String>()
                    ch.media.forEach { item ->
                        appendLine(item.fileName)
                        item.visualFeatures?.let { v ->
                            if (v.faceCount > 0) topics.add("인물 사람")
                            topics.add(v.category)
                            com.traveler.core.media.PhotoTaste.categories[v.category]?.let(topics::add)
                            v.subjectCandidate?.let(topics::add)
                            topics.addAll(v.labels)
                        }
                    }
                    topics.forEach { appendLine(it) }
                }
                // Keep only the frames used by the shelf. Full photo lists and tracks stay in the diary.
                ShelfDay(trip.id, trip.title, ch.copy(media = emptyList(), spread = ch.spread.map(resolve)),
                    ch.stats, ch.media.size, ch.media.any { it.isRepresentative }, ch.media.any { it.isVideo }, normalized(index),
                    ch.media.firstNotNullOfOrNull { it.location?.latitude }?.let { it<0.0 } ?: false)
            }
        }
    }
}

internal data class ShelfIndex(val days: List<ShelfDay>, val failed: Int) {
    val byId = days.associateBy { it.id }
    val years = days.mapNotNull { it.year }.distinct().sortedDescending()
    fun search(query: String, year: String?, filter: ShelfFilter,
               today: java.time.LocalDate = java.time.LocalDate.now()): List<ShelfDay> {
        val parsed = MemoryQuery(query, today)
        return days.filter { it.matches(emptyList(), year, filter) && parsed.matches(it) }
    }

    companion object {
        val recent = compareByDescending<ShelfDay> { it.year != null }.thenByDescending { it.chapter.key }.thenBy { it.id }
        suspend fun load(context: Context, repository: TripRepository, trips: List<Trip>, progress: (Int) -> Unit) =
            withContext(Dispatchers.IO) {
                val (days,failed) = LibraryIndex.shelfPage(context,trips,repository,progress) { trip ->
                    val cached = tripMemoryStore(context,trip.id).withCachedFeatures(trip)
                    ShelfDay.from(PhotoBook.from(cached)) { TripMediaFiles.resolveMedia(context,trip.id,it) }
                }
                ShelfIndex(days.sortedWith(recent), failed)
            }
    }
}

@Serializable
internal data class ShelfDraft(val title: String = "", val ids: List<String> = emptyList()) {
    fun toggle(id: String): ShelfDraft = when {
        id in ids -> copy(ids = ids - id)
        ids.size < PhotoExhibition.MAX_CHAPTERS -> copy(ids = ids + id)
        else -> this
    }

    fun move(from: Int, to: Int): ShelfDraft {
        if (from !in ids.indices || to !in ids.indices) return this
        val updated = ids.toMutableList()
        updated.add(to, updated.removeAt(from))
        return copy(ids = updated)
    }

    // Give each journey a place before filling the remaining slots with different months and days.
    fun highlights(days: List<ShelfDay>): ShelfDraft {
        val ranked = days.sortedWith(compareByDescending<ShelfDay> { it.chapter.spread.isNotEmpty() }
            .thenByDescending { it.written }.thenByDescending { it.starred }
            .thenByDescending { it.chapter.spread.size }.then(ShelfIndex.recent))
            .distinctBy { day ->
                day.chapter.spread.ifEmpty { day.chapter.media }
                    .map { it.suggestionIdentity() }.toSet().ifEmpty { setOf("entry:" + day.id) }
            }
        val picked = linkedSetOf<ShelfDay>()
        fun addUntilFull(candidates: List<ShelfDay>) {
            for (day in candidates) {
                if (picked.size == PhotoExhibition.MAX_CHAPTERS) break
                picked.add(day)
            }
        }
        addUntilFull(ranked.distinctBy { it.tripId })
        addUntilFull(ranked.distinctBy { it.chapter.key.take(7) })
        addUntilFull(ranked)
        val ordered = picked.sortedWith(compareBy<ShelfDay> { it.year == null }.thenBy { it.chapter.key }.thenBy { it.id })
        return copy(ids = ordered.map { it.id })
    }
}
