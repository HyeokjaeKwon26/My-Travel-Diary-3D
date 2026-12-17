package com.traveler.core.media

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.importtrip.PhotoJourney
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlaceStoriesTest {
    private val p=GeoPoint(43.0962,-79.0377)
    private val start=1782900000000L
    private fun photo(id:String,min:Int,point:GeoPoint?=p,category:String="scenery",tag:String="water")=
        MediaItem(id,"content://qa/$id","$id.jpg","image/jpeg",start+min*60000L,TimestampConfidence.EXIF_EXACT,"UTC",
            point,if(point==null) LocationConfidenceLevel.TIME_ONLY else LocationConfidenceLevel.GPS_EXACT,
            assignedDayIso="2026-07-01",visualFeatures=PhotoVisualFeatures(id.hashCode().toLong(),700f,.9f,
                listOf(min.toFloat()),category,listOf(tag),true))
    private fun make(vararg photos:MediaItem)=PhotoJourney.compose("p",photos.toList(),null,"QA")
    private fun index()=PlaceIndex { File("src/main/assets/world.gaz").inputStream() }

    @Test fun worldTilesIncludeBothHemispheresAndNearbySubjects() {
        val db=index()
        for((point,name) in listOf(p to "Niagara Falls", GeoPoint(37.5796,126.977) to "경복궁",
            GeoPoint(48.8583,2.2945) to "Tour Eiffel", GeoPoint(35.1531,129.1186) to "광안대교")) {
            assertTrue(name,db.near(point,1000.0).any { it.name==name })
        }
        for(point in listOf(GeoPoint(-33.86,151.21),GeoPoint(-22.95,-43.21),GeoPoint(-33.92,18.42)))
            assertTrue(db.near(point,6000.0).isNotEmpty())
        db.near(GeoPoint(0.0,179.999),6000.0)
        db.near(GeoPoint(-90.0,-180.0),6000.0)
    }

    @Test fun maskedCaptureLinksButKeepsItsGpsEmpty() {
        val b=photo("B",3,null)
        val trip=make(photo("C",6,GeoPoint(43.0963,-79.0377)),b,photo("A",0))
        val restored=trip.memoryPhotos().single { it.id=="B" }
        assertNull(restored.location)
        assertEquals(LocationConfidenceLevel.VISIT_INFERRED,restored.locationConfidence)
        assertEquals(trip.memoryRenderModel().visits.single().id,restored.matchedVisitId)
        assertEquals(3,trip.allMedia().size)
    }

    @Test fun abstainsOnConflictsUncertainTimeAndUserDecisions() {
        val b=photo("B",3,null)
        val a=photo("A",0)
        val c=photo("C",6)
        for(group in listOf(listOf(a,b),listOf(a,b,c.copy(timestampEpochMs=start+610000)),
            listOf(a,b,c.copy(location=GeoPoint(43.0974,-79.0377))),listOf(a,b,c.copy(captureTimezoneId="EST")),
            listOf(a,b.copy(isUserLocationOverride=true),c),listOf(a,b.copy(timestampConfidence=TimestampConfidence.UNKNOWN),c),
            listOf(a,b.copy(assignedDayIso="2026-07-02"),c),listOf(a,b,c.copy(location=GeoPoint(46.0,13.0))))) {
            val trip=make(*group.toTypedArray())
            assertNull(trip.memoryPhotos().single { it.id=="B" }.matchedVisitId)
        }
    }

    @Test fun aVisualMatchRequiresGeographicSupport() {
        val prev=WorldPlaces.index
        try {
            WorldPlaces.index=index()
            val plan=PlaceStories()
            val a=photo("A",0)
            fun candidate(name:String,point:GeoPoint)=plan.scene(a.copy(location=point,
                visualFeatures=a.visualFeatures!!.copy(subjectCandidate=name,subjectScore=.92f)))
            assertTrue(candidate("Eiffel Tower",GeoPoint(48.85,2.29)).corroborated)
            assertFalse(candidate("Eiffel Tower",p).corroborated)
            assertTrue(plan.scene(a).matchingTags)
            assertEquals(0,plan.scene(photo("B",3,p,"food","food")).bonus)
        } finally { WorldPlaces.index=prev }
    }

    @Test fun placeAndPeopleSurviveFilmAndStayChronological() {
        val trip=make(photo("view",0),photo("view2",2),photo("together",4,p,"people","portrait"),
            photo("meal",6,p,"food","food"))
        val item=trip.days.single().items.filterIsInstance<TripDayItem.VisitItem>().single()
        assertEquals(listOf(SceneRole.VIEW,SceneRole.PEOPLE,SceneRole.EXPERIENCE),PlaceStories().frames(item).map { it.scene.role })
        val story=TravelStoryTimeline.build(trip.memoryRenderModel())
        val moments=story.photoMoments
        assertTrue(moments.any { "view" in it.reasons })
        assertTrue(moments.any { "people" in it.reasons || "experience" in it.reasons })
        assertTrue(moments.zipWithNext().all { (a,b) -> a.displayEndStorySeconds<=b.displayStartStorySeconds+.01f })
    }
}
