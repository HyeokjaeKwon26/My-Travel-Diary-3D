package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.trip.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ReturnStoriesTest {
    private val point=GeoPoint(48.8583,2.2945)
    private fun trip(id:String="A", date:String="2024-03-02", name:String="Paris",p:GeoPoint=point, poi:String?=null):Trip {
        val instant=LocalDate.parse(date).atTime(10,0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val shot=MediaItem("img-$id","content://test/$id","$id.jpg","image/jpeg",instant,TimestampConfidence.EXIF_EXACT,
            "UTC",p,LocationConfidenceLevel.GPS_EXACT,matchedVisitId="v",assignedDayIso=date,
            visualFeatures=PhotoVisualFeatures(15,450f,.8f,listOf(.1f),"scenery",listOf("tower"),true,
                subjectCandidate="Eiffel Tower",subjectScore=.92f))
        val stop=Visit("v",name,placeId=poi,location=p,startTimestampEpochMs=instant,endTimestampEpochMs=instant)
        return Trip(id,"Paris",date,date,0.0,days=listOf(TripDay(1,date,items=listOf(TripDayItem.VisitItem(stop,listOf(shot))))))
    }
    private fun index(t:Trip)=TravelArchive.index(t,emptyMap())
    @Test fun compareOnlyIndependentTripsToSamePlaceAndCorrectYear() {
        val a=index(trip())
        val b=index(trip("B","2025-05-06",p=GeoPoint(48.8585,2.2945)))
        val c=index(trip("C","2026-05-06"))
        val pair=returnVisits(b+c+a).single()
        assertEquals("img-A",pair.before.image.photo.id)
        assertEquals("img-C",pair.after.image.photo.id)
        assertEquals(3,pair.count)
        assertEquals("B",returnVisits(c+a+b,"2025").single().after.image.trip)
        assertTrue(returnVisits(c+a+b,"2024").isEmpty())
    }
    @Test fun refusesSameNameElsewhereSameTripShortGapsAndDifferentPlaceIds() {
        val a=index(trip(poi="one"))
        for(other in listOf(trip("B","2025-01-01",p=GeoPoint(42.0,-71.0)),trip("A","2025-10-02"),
            trip("C","2024-03-03"),trip("B","2026-01-01",poi="other"))) {
            assertTrue(returnVisits(a+index(other)).isEmpty())
        }
    }
    @Test fun protectedPhotosAndNamesAreNotResurfaced() {
        for(label in listOf("INFERRED_HOME","집","회사","Work")) {
            val home=trip(name=label)
            val archive=TravelArchive(index(home))
            assertTrue(archive.frames.single().sensitive)
            assertTrue(archive.memories(LocalDate.parse("2026-03-02")).isEmpty())
            assertTrue(archive.highlights().isEmpty())
            assertTrue(archive.days.single().prints.isEmpty())
            assertTrue(DayWriter.draft(home,home.startDateIso,Writing.KO).isEmpty())
        }
    }
    @Test fun draftIsEditableMultilingualAndNeverLeaksUnconfirmedSubject() {
        val t=trip()
        val drafts=Writing.entries.map { DayWriter.draft(t,t.startDateIso,it) }
        assertEquals(3,drafts.distinct().size)
        assertTrue("파리" in drafts[0] && "Paris" in drafts[1] && "パリ" in drafts[2])
        assertTrue(drafts.all { "Eiffel Tower" !in it && "에펠탑" !in it && "エッフェル塔" !in it && it.length<=240 })
        val old=t.bookEdits.withChapter(t.startDateIso,ChapterEdit(note="handwritten"))
        val edited=t.copy(bookEdits=old)
        DayWriter.draft(edited,t.startDateIso,Writing.EN)
        assertEquals("handwritten",edited.bookEdits.chapters[t.startDateIso]?.note)
    }
    @Test fun automaticGuideUsesSpatiallyCheckedLandmarkAndLocalTime() {
        val prev=WorldPlaces.index
        try {
            WorldPlaces.index=PlaceIndex { java.io.File("src/main/assets/world.gaz").inputStream() }
            val t=trip()
            val draft=DayWriter.draft(t,t.startDateIso,Writing.EN)
            assertTrue(draft, "Eiffel Tower" in draft && "morning" in draft)
            assertEquals("파리에서 오전에 에펠탑을 사진에 담았다.",DayWriter.draft(t,t.startDateIso,Writing.KO))
            val guide=spreads(t).single().guide!!
            assertTrue(guide.matched)
            assertEquals("Eiffel Tower",guide.searchTitle)
            assertTrue(guide.describe(Writing.KO).contains("지명이 일치"))
            assertTrue(guide.describe(Writing.JA).contains("写真"))
            assertTrue(DayWriter.draft(t,t.startDateIso,Writing.EN,true).length<draft.length)
        } finally { WorldPlaces.index=prev }
    }
    @Test fun inconsistentContinentCannotSupplyWeakLabelWhenLocationIsMissing() {
        assertFalse(Recognition("Yokohama Marine Tower",.8511f).supported(null))
        assertFalse(Recognition("Yokohama Marine Tower",.8511f).supported(point))
        assertTrue(Recognition("Eiffel Tower",.9842f).supported(null))
        assertFalse(Recognition("Eiffel Tower",Float.NaN).supported(point))
    }

    @Test fun feedbackIsReversibleBoundedAndIgnoresUnknownClasses() {
        assertEquals(emptyMap<String,Int>(),PhotoTaste.combine(emptySet(),emptyList(),listOf("food","-food","random")))
        assertEquals(-135,PhotoTaste.combine(emptySet(),emptyList(),List(50){"-food"})["food"])
        assertEquals(260,PhotoTaste.combine(setOf("people"),List(20){"people"},List(25){"people"})["people"])
    }
}
