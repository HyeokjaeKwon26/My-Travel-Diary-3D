package com.traveler.feature.home

import com.traveler.core.model.BookEdits
import com.traveler.core.model.ChapterEdit
import com.traveler.core.model.MediaItem
import com.traveler.core.model.Trip
import com.traveler.core.model.TripDay
import com.traveler.feature.trip.ExhibitionOptions
import com.traveler.feature.trip.PhotoBook
import com.traveler.feature.trip.PhotoExhibition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TravelShelfTest {
    private fun day(id: String, date: String = "2026-10-11", written: Boolean = true, undated: Boolean = false): ShelfDay {
        val picture = MediaItem("shared", "content://example/$id", "Dawn-$id.jpg", "image/jpeg", null, isRepresentative = true)
        val movie = MediaItem("video", "content://example/movie", "Waves.mp4", "video/mp4", null)
        val photos = listOf(picture, movie)
        val edit = ChapterEdit(if (written) "아침 산책" else "", if (written) "조용한 물가" else "", listOf("shared"))
        val trip = Trip(id, "Acadia $id", date, date, 0.0, cities = listOf("Bar Harbor"),
            days = if (undated) emptyList() else listOf(TripDay(1, date, unassignedPhotos = photos)),
            uncertainDateMedia = if (undated) photos else emptyList(),
            bookEdits = BookEdits(title = "서쪽 해안").withChapter(if (undated) "undated" else date, edit))
        return ShelfDay.from(PhotoBook.from(trip)).single()
    }

    @Test fun matchesTermsAcrossFieldsAndAppliesFiltersToTheSameDay() {
        val a = day("A")
        val b = day("B", "2024-01-01", written = false)
        val c = day("C", undated = true)
        val index = ShelfIndex(listOf(a,b,c), 0)
        assertEquals(listOf("2026","2024"),index.years)
        assertEquals(listOf(a),index.search("ＡＣＡＤＩＡ dawn-A   물가 10-11", "2026", ShelfFilter.VIDEO))
        assertEquals(listOf(b),index.search("서쪽 harbor WAVES", "2024", ShelfFilter.STAR))
        assertTrue(index.search("아침", "2024", ShelfFilter.WRITING).isEmpty())
        assertEquals(listOf(c),index.search("날짜 미확인", null, ShelfFilter.UNDATED))
        assertTrue(index.search("waves", "2026", ShelfFilter.UNDATED).isEmpty())
        assertEquals(2,a.mediaCount)
        assertEquals(1,a.chapter.spread.size)
    }

    @Test fun selectionRetainsOrderAcrossIdenticalDatesAndRepeatedIds() {
        val a = day("A"); val b = day("B")
        val draft = ShelfDraft("골라낸 순간").toggle(a.id).toggle(b.id).move(1,0)
        assertEquals(listOf(b.id,a.id),draft.ids)
        assertEquals(draft,Json.decodeFromString<ShelfDraft>(Json.encodeToString(draft)))
        assertEquals(listOf(a.id),draft.toggle(b.id).ids)
        assertEquals(draft,draft.move(0,-1))
        val index = ShelfIndex(listOf(a,b),0)
        val frames = PhotoExhibition.collectionFrames(draft.title,draft.ids.map { index.byId.getValue(it).chapter },
            ExhibitionOptions(false,false,false))
        assertEquals(listOf("content://example/B","content://example/B","content://example/A"),frames.map { it.media?.contentUriString })
        assertEquals("여행 사진전",frames.first().title)
        assertTrue(frames.all { it.note.isBlank() && !it.caption.contains("2026") })
        assertEquals("CHAPTER 02",frames.last().label)
    }

    @Test fun restoredDayIsOnlySkippedForAutomaticSuggestions() {
        val a = day("A")
        val copy = a.copy(tripId = "copy")
        val draft = ShelfDraft().highlights(listOf(a, copy))
        assertEquals(1, draft.ids.size)
        assertEquals(2, ShelfDraft().toggle(a.id).toggle(copy.id).ids.size)
    }

    @Test fun automaticPicksAreStableBoundedAndIncludeOtherTrips() {
        val many = (1..18).map {
            val day = day("A","2025-12-"+it.toString().padStart(2,'0'))
            day.copy(chapter = day.chapter.copy(spread = day.chapter.spread.map { photo ->
                photo.copy(contentUriString = photo.contentUriString + "/" + day.id)
            }))
        }
        val other = day("B","2022-01-01",written = false)
        val days = many + other
        val draft = ShelfDraft().highlights(days)
        assertEquals(12,draft.ids.distinct().size)
        assertEquals(other.id,draft.ids.first())
        assertEquals(draft,ShelfDraft().highlights(days.reversed()))
        assertEquals(draft,draft.toggle("extra"))
        assertEquals(11,draft.toggle(other.id).ids.size)
    }

    @Test fun anEmptyManualSpreadIsNeverReplacedAndUndatedStaysLast() {
        val a = day("a")
        val b = day("b",undated = true)
        val textOnly = a.copy(chapter = a.chapter.copy(spread = emptyList()))
        assertEquals(listOf(a.id,b.id),ShelfDraft().highlights(listOf(b,textOnly)).ids)
        val frames = PhotoExhibition.collectionFrames("Summer", listOf(textOnly.chapter,b.chapter),ExhibitionOptions(true,true,true))
        assertEquals("Summer",frames.first().title)
        assertNull(frames[1].media)
        assertEquals("조용한 물가",frames[1].note)
        assertEquals("2026-10-11",frames[1].caption)
        assertTrue(frames.last().caption.isBlank())
    }
}
