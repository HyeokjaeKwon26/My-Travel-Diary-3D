package com.traveler.core.media

import com.traveler.core.model.*
import com.traveler.core.common.geo.GeoPoint
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RouteEditsTest {
    private val date="2026-01-01"
    private val point=GeoPoint(32.0,126.0)
    private val input=Trip("day","Old",date,date,0.0,days=listOf(TripDay(1,date,
        items=listOf("a","b","c").mapIndexed { n,id ->
            TripDayItem.VisitItem(Visit(id,id,location=point,startTimestampEpochMs=n*100L,endTimestampEpochMs=n*100L+60),
                listOf(MediaItem("p"+id,"content://album/"+id,"p.jpg","image/jpeg",n*100L,matchedVisitId=id,isRepresentative=n==1)))
        })),createdAtEpochMs=10)
    private val changes=RouteEdits(setOf("c"),mapOf("b" to "a"),true,"2025-12-31",null)
    @Test fun mergedAndHiddenPreserveEditsAndOriginals() {
        val original=Json.encodeToString(input)
        assertFalse(original.contains("routeEdits"))
        val edited=input.copy(routeEdits=changes)
        val projection=edited.displayRoute()
        assertEquals(projection,projection.displayRoute())
        assertEquals("2025-12-31",projection.startDateIso)
        assertEquals(date,projection.days.single().dateIso)
        assertEquals(3,projection.allMedia().size)
        val stop=projection.days.single().items.filterIsInstance<TripDayItem.VisitItem>().single()
        assertEquals(160L,stop.visit.endTimestampEpochMs)
        assertEquals("a",stop.photos.single { it.isRepresentative }.matchedVisitId)
        assertNull(projection.allMedia().single { it.id=="pc" }.matchedVisitId)
        assertEquals(original,Json.encodeToString(edited.copy(routeEdits=RouteEdits())))
        val atlas=com.traveler.feature.atlas.TravelArchive.index(edited,emptyMap())
        assertEquals(1,atlas.single().visits)
        assertEquals(1,com.traveler.feature.trip.PhotoBook.from(edited).chapters.single().visits)
        assertFalse(Json.encodeToString(projection).contains("sourceDays"))
    }
    @Test fun backupRemapsReferencesAndRejectsForeignAndFutureMergeTargets() {
        val trip=Json.decodeFromString<Trip>(Json.encodeToString(input.copy(routeEdits=changes)))
        val restored=PortableTripArchive.remap(trip,"new")
        assertEquals("new:a",restored.routeEdits.merged["new:b"])
        assertEquals(setOf("new:c"),restored.routeEdits.hidden)
        assertEquals(3,restored.displayRoute().allMedia().size)
        val invalid=RouteEdits(merged=mapOf("a" to "b","b" to "n/a"),from="2026-02-30")
        assertFalse(invalid.validDates(date,date))
        val stale=invalid.copy(hidden=setOf("leftover"))
        val stripped=PortableTripArchive.remap(input.copy(routeEdits=stale),"clean").routeEdits
        assertTrue(stripped.hidden.isEmpty() && stripped.merged.isEmpty())
        assertEquals(input.days,input.copy(routeEdits=invalid).displayRoute().days)
    }
    @Test fun routeFilterIsConservativeAndKeepsEndpoints() {
        val path=listOf(point,GeoPoint(38.1,126.0),point)
        assertEquals(listOf(point,point),cleanSpikes(path){it})
        assertEquals(path,path.toList())
        val valid=listOf(point,GeoPoint(32.003,126.0),point)
        assertEquals(valid,cleanSpikes(valid){it})
    }
}
