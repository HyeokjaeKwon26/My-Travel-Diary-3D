package com.traveler.feature.trip

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.traveler.core.media.PortableTripArchive

class PhotoBookTest {
    @Test fun exhibitionProjectsOnlySelectedTextAndPreservesEditorialSequence() {
        val a = media("a"); val b = media("b"); val c = media("c")
        val first = TripDay(1,"2026-09-01",unassignedPhotos = listOf(a,b))
        val visit = Visit("v", "Secret Cove", location = GeoPoint(44.3,-68.2), startTimestampEpochMs = 0, endTimestampEpochMs = 100)
        val second = TripDay(2,"2026-09-02",items = listOf(TripDayItem.VisitItem(visit, listOf(c))))
        val edits = BookEdits("Private title", c.id).withChapter(first.dateIso, ChapterEdit("First light", "Shared note", listOf(b.id,a.id)))
        val book = PhotoBook.from(trip(first,second).copy(bookEdits = edits))
        val hidden = PhotoExhibition.frames(book, book.chapters, ExhibitionOptions(false,false,false))
        assertEquals(listOf("c","b","a","c"), hidden.map { it.media?.id })
        assertEquals(listOf("여행 사진전","여행 1일째","여행 1일째","여행 2일째"), hidden.map { it.title })
        assertTrue(hidden.all { it.note.isEmpty() && !it.caption.contains("2026") && !it.caption.contains("Secret") })
        for (writing in listOf(true,false)) for (places in listOf(true,false)) for (dates in listOf(true,false)) {
            val frames = PhotoExhibition.frames(book, book.chapters, ExhibitionOptions(writing,places,dates))
            assertEquals(writing, frames.first().title == "Private title")
            assertEquals(if (writing) 1 else 0, frames.count { it.note == "Shared note" })
            assertEquals(places, frames.last().title.contains("Secret Cove"))
            assertEquals(dates, frames.last().caption.contains(second.dateIso))
        }
        val one = PhotoExhibition.frames(book, book.chapters.take(1), ExhibitionOptions(true,true,true))
        assertEquals(listOf("b","b","a"), one.map { it.media?.id })
    }

    @Test fun exhibitionPreservesTextOnlyDaysAndEscapesLiteralMarkup() {
        val day = TripDay(1,"2026-09-01",unassignedPhotos = listOf(media("a")))
        val book = PhotoBook.from(trip(day).copy(bookEdits = BookEdits().withChapter(day.dateIso,
            ChapterEdit(note = "A quiet day", photoIds = emptyList()))))
        val frames = PhotoExhibition.frames(book,book.chapters,ExhibitionOptions(true,false,false))
        assertEquals(2,frames.size); assertTrue(frames.all { it.media == null })
        assertEquals("A quiet day",frames.last().note)
        assertEquals("&lt;/title&gt;&amp;&quot;&#39;", PhotoExhibition.htmlText("</title>&\"'"))
    }

    private fun media(id: String, visit: String? = null, star: Boolean = false, video: Boolean = false) =
        MediaItem(id, "content://example/$id", "$id.jpg", if (video) "video/mp4" else "image/jpeg",
            null, matchedVisitId = visit, isRepresentative = star)
    private fun trip(vararg days: TripDay, unknown: List<MediaItem> = emptyList()) =
        Trip("sample", "Book", "2026-09-01", "2026-09-30", 0.0, days = days.toList(), uncertainDateMedia = unknown)

    @Test fun skipsEmptyDaysButLinksToTheirActualDiaryOffsets() {
        val m = media("photo")
        val book = PhotoBook.from(trip(TripDay(1, "2026-09-01"), TripDay(2, "2026-09-02",
            items = listOf(TripDayItem.UnassignedPhotosItem(listOf(m))), unassignedPhotos = listOf(m)),
            unknown = listOf(m, media("undated"))))
        assertEquals(listOf(2, 4), book.chapters.map { it.diaryRow })
        assertEquals(listOf("2026-09-02", "undated"), book.chapters.map { it.key })
        assertEquals(listOf("photo", "undated"), book.chapters.flatMap { it.media }.map { it.id })
        assertNull(book.chapters.last().dayNumber)
    }

    @Test fun honorsManualPicksAndIncludesDifferentStopsWithoutLosingOtherPhotos() {
        val media = listOf(media("x", "A", star = true), media("a", "A"),
            media("b", "B"), media("c", "C", video = true))
        fun chapter(items: List<MediaItem>) = PhotoBook.from(trip(TripDay(1, "2026-09-01",
            unassignedPhotos = items))).chapters.single()
        val ch = chapter(media)
        assertEquals(listOf("x", "b", "c"), ch.spread.map { it.id })
        assertEquals(ch.spread, chapter(media.reversed()).spread)
        assertEquals(4, ch.media.size)
        assertTrue(ch.stats.contains("사진 3장")); assertTrue(ch.stats.contains("동영상 1개"))
    }

    @Test fun contextualStayKeepsPlaceAndSearchFindsFilenameAndDateTogether() {
        val v = Visit("v", "Jordan Pond", location = GeoPoint(44.3, -68.2),
            startTimestampEpochMs = 0, endTimestampEpochMs = 100)
        val ch = PhotoBook.from(trip(TripDay(2, "2026-09-02", items = listOf(
            TripDayItem.VisitItem(v), TripDayItem.ContextualPhotosItem(parentVisit = v,
                contextLabel = "continued", photos = listOf(media("SunSet"))))))).chapters.single()
        assertEquals(listOf("Jordan Pond"), ch.places)
        assertEquals(1, ch.visits)
        assertTrue(ch.matches("sunset  09-02 jordan")); assertFalse(ch.matches("jordan winter"))
    }

    @Test fun undatedOnlyAndEmptyBooksAreValid() {
        val m = media("v", video = true)
        val book = PhotoBook.from(trip(unknown = listOf(m)))
        assertEquals(m, book.cover); assertEquals("날짜 미확인", book.chapters.single().dateLabel)
        assertTrue(PhotoBook.from(trip(TripDay(1, "2026-09-01"))).chapters.isEmpty())
    }

    @Test fun manualOrderingOverridesStarsAndCoverCanComeFromAnotherChapter() {
        val a = media("A", star = true)
        val b = media("B")
        val c = media("C")
        val edits = BookEdits("Our weekend", c.id).withChapter("2026-09-01",
            ChapterEdit("A slow morning", "Herons on the water", listOf(b.id, a.id)))
        val book = PhotoBook.from(trip(TripDay(1, "2026-09-01", unassignedPhotos = listOf(a,b)),
            TripDay(2, "2026-09-02", unassignedPhotos = listOf(c))).copy(bookEdits = edits))
        val first = book.chapters.first()
        assertEquals(listOf(b,a), first.spread)
        assertEquals(c, book.coverFor(listOf(first)))
        assertTrue(checkNotNull(book.coverFor(listOf(first),selectedOnly=true)) in first.media)
        assertTrue(first.matches("herons slow")); assertEquals("Our weekend", book.title)
    }

    @Test fun legacyJsonAndRepeatedPortableImportsKeepSelectionsInTheirOwnNamespace() {
        val old = trip(unknown = listOf(media("a"),media("b")))
        val json = Json { encodeDefaults = true }
        val legacy = json.encodeToString(old)
        assertFalse(legacy.contains("bookEdits"))
        assertEquals(BookEdits(), json.decodeFromString<Trip>(legacy).bookEdits)
        val original = old.copy(bookEdits = BookEdits(coverId = "b").withChapter("undated",
            ChapterEdit(note = "첫날", photoIds = listOf("a","b"))))
        val restored = PortableTripArchive.remap(json.decodeFromString(json.encodeToString(original)), "new")
        val again = PhotoBook.from(PortableTripArchive.remap(restored, "another"))
        assertEquals(listOf("another:new:a","another:new:b"), again.chapters.single().spread.map { it.id })
        assertEquals("another:new:b", again.cover?.id)
        assertEquals("첫날", again.chapters.single().edit.note)
    }

    @Test fun explicitTextOnlyAndMissingMediaDoNotInventReplacementImages() {
        val day = TripDay(1, "2026-09-01", unassignedPhotos = listOf(media("old")))
        val source = trip(day)
        for (ids in listOf(emptyList(), listOf("removed"))) {
            val draft = BookEdits().withChapter(day.dateIso, ChapterEdit(note = "새벽 산책", photoIds = ids))
            val ch = PhotoBook.from(source.copy(bookEdits = draft)).chapters.single()
            assertTrue(ch.spread.isEmpty()); assertEquals(1, ch.media.size)
            assertTrue(ch.matches("새벽")); assertEquals(BookEdits(), draft.withChapter(day.dateIso, ChapterEdit()))
        }
    }
}
