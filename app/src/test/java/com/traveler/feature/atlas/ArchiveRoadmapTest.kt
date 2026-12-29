package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.importtrip.PhotoJourney
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.time.*

class ArchiveRoadmapTest {
    @get:Rule val temp=TemporaryFolder()
    private val start=Instant.parse("2025-12-31T23:45:00Z").toEpochMilli()
    private fun photo(id:String,minutes:Int,place:GeoPoint?=null) =
        MediaItem(id,"content://test/$id","$id.jpg","image/jpeg",start+minutes*60000L,
            TimestampConfidence.EXIF_EXACT,"UTC",place, if (place==null) LocationConfidenceLevel.TIME_ONLY
                else LocationConfidenceLevel.GPS_EXACT,
            assignedDayIso=Instant.ofEpochMilli(start+minutes*60000L).atZone(ZoneOffset.UTC).toLocalDate().toString())

    @Test fun photosAreSortedDeduplicatedAndLinkedOnlyWithEvidence() {
        val a=photo("a",0,GeoPoint(42.35,-71.06))
        val b=photo("b",1,GeoPoint(42.3501,-71.06))
        val c=photo("c",32,GeoPoint(42.45,-71.06))
        val unknown=photo("unknown",3).copy(timestampEpochMs=null,assignedDayIso=null)
        val trip=PhotoJourney.compose("x",listOf(c,b,a,a,unknown,photo("d",4)),null,"")
        assertEquals(5,trip.allMedia().size)
        assertEquals(1,trip.uncertainDateMedia.size)
        assertEquals(2,trip.days.size)
        assertEquals(2,trip.memoryRenderModel().visits.size)
        val leg=trip.memoryRenderModel().segments.single()
        assertEquals(GeometryProvenance.ESTIMATED_GEODESIC,leg.geometryProvenance)
        assertEquals(TransportMode.UNKNOWN,leg.effectiveMode)
        assertEquals(1,trip.days.first().unassignedPhotos.size)
        assertTrue(trip.totalDistanceMeters in 11000.0..11200.0)
        assertEquals(5,TravelArchive.index(trip,emptyMap()).sumOf { it.media })
    }

    @Test fun dateOnlyPhotosDoNotInventTravelOrTime() {
        val photo=photo("unknown",1).copy(timestampEpochMs=null,assignedDayIso=null)
        assertTrue(runCatching { PhotoJourney.compose("x",listOf(photo),null,"") }.isFailure)
        val trip=PhotoJourney.compose("x",listOf(photo),LocalDate.parse("2025-04-02"),"제주")
        assertNull(trip.allMedia().single().timestampEpochMs)
        assertTrue(trip.memoryRenderModel().visits.isEmpty())
        assertTrue(trip.memoryRenderModel().segments.isEmpty())
        assertEquals("2025-04-02",trip.days.single().dateIso)
    }

    @Test fun impossibleOrSimultaneousJourneysAreNotMappedAsRoutes() {
        for (n in listOf(0,1,60*24*2)) {
            val trip=PhotoJourney.compose("x",listOf(photo("a",0,GeoPoint(40.0,-75.0)),
                photo("b",n,GeoPoint(36.0,129.0))),null,"")
            assertTrue(trip.memoryRenderModel().segments.isEmpty())
        }
    }

    @Test fun daysAcrossNewYearHaveNoDoubleCountAndNoFutureMemories() {
        val trip=PhotoJourney.compose("x",listOf(photo("a",0),photo("b",30)),null,"")
        val archive=TravelArchive(listOf(trip,trip.copy(id="y")).flatMap { TravelArchive.index(it,emptyMap()) })
        assertEquals(2,archive.dates)
        assertEquals(2,archive.year("2026").trips.size)
        assertEquals(2,archive.year("2025").media)
        assertEquals(4,archive.frames.size) // both trips retain every frame
        assertEquals(2,archive.highlights().size)
        assertEquals(2,archive.memories(LocalDate.parse("2026-12-31")).size)
        assertEquals("1년 전 오늘",archive.memories(LocalDate.parse("2026-12-31")).first().reason)
        assertTrue(archive.memories(LocalDate.parse("2025-12-30")).isEmpty())
        assertEquals(2,archive.highlights(2).distinctBy { it.day }.size)
    }

    @Test fun globeHandlesAntimeridianBackFacePolesAndZoomLimits() {
        val globe=EarthView(true,179.0,0.0)
        assertTrue(globe.project(GeoPoint(0.0,-179.0))!!.first in .03.. .04)
        assertNull(globe.project(GeoPoint(0.0,-1.0)))
        assertEquals(0.0,globe.copy(lat=90.0).project(GeoPoint(90.0,45.0))!!.second,1e-8)
        assertEquals(16.0,globe.move(900.0,160.0,999.0).zoom,0.0)
        assertEquals(1.0,globe.move(0.0,0.0,.2).zoom,0.0)
        assertEquals(0.0,globe.copy(globe=false).move(0.0,82.0,1.0).lat,0.0)
        assertEquals(45.0,globe.copy(globe=false).move(0.0,82.0,2.0).lat,0.0)
        assertEquals(2.0/180,globe.copy(globe=false).project(GeoPoint(0.0,-179.0))!!.first,1e-8)
    }

    @Test fun learningSaturatesAndCannotOutrankManualChoices() {
        val profile=PhotoTaste.weights(setOf("people"),List(500){"food"}+listOf("custom"))
        assertEquals(mapOf("people" to 135,"food" to 88),profile)
        val v=Visit("v",location=GeoPoint(42.0,-71.0),startTimestampEpochMs=start,endTimestampEpochMs=start+150000)
        val p=photo("p",0).copy(matchedVisitId="v",visualFeatures=PhotoVisualFeatures(0,150f,.5f,emptyList(),"people"))
        val q=p.copy(id="q",timestampEpochMs=start+1500,visualFeatures=p.visualFeatures!!.copy(category="food"))
        fun pick(first:MediaItem)=PhotoStoryEngine.buildGlobalPhotoStoryMoments(listOf(v),emptyList(),listOf(p,first),taste=profile).first()
        assertEquals("p",pick(q).mediaId)
        assertEquals("q",pick(q.copy(isRepresentative=true)).mediaId)
    }

    @Test fun protectionChecksBothCoordinatesAndMatchedPrivateVisits() {
        val base=GeoPoint(37.5,127.0)
        val home=Visit("home",placeName="우리 집",location=base,startTimestampEpochMs=start,endTimestampEpochMs=start+1)
        val visit=TripDayItem.VisitItem(home)
        val trip=Trip("privacy","Test","2025-12-31","2025-12-31",0.0,
            days=listOf(TripDay(1,"2025-12-31",items=listOf(visit))))
        val shield=PhotoShield(trip)
        assertTrue(shield.hidden(photo("near",0,GeoPoint(37.504,127.0))))
        assertTrue(shield.hidden(photo("linked",0).copy(matchedVisitId=home.id)))
        assertFalse(shield.hidden(photo("away",0,GeoPoint(37.52,127.0))))
        assertFalse(shield.hidden(photo("unknown",0)))
        val tagged=photo("manual",0,base).copy(isRepresentative=true)
        val record=trip.copy(days=listOf(trip.days.single().copy(items=listOf(visit.copy(photos=listOf(tagged))))))
        val archive=TravelArchive(TravelArchive.index(record,emptyMap()))
        assertEquals(1,archive.frames.size)
        assertTrue(archive.highlights().isEmpty())
    }

    @Test fun tasteChangeReusesVisualAnalysisAndInvalidatesOnlyTheCut()=runBlocking {
        var prefs=emptyMap<String,Int>()
        var calls=0
        val store=TripMemoryStore(temp.root,{prefs}) { rows,_,_ -> calls++;rows }
        val trip=PhotoJourney.compose("x",listOf(photo("a",0,GeoPoint(40.0,-75.0))),null,"")
        val key=store.prepare(trip).memorySnapshot!!.inputKey
        prefs=mapOf("food" to 100)
        assertNotEquals(key,store.prepare(trip).memorySnapshot!!.inputKey)
        assertEquals(1,calls)
    }
}
