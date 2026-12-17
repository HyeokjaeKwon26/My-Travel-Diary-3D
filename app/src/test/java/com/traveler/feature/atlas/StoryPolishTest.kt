package com.traveler.feature.atlas

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.video.MusicCues
import org.junit.Test
import org.junit.Assert.*

class StoryPolishTest {
    @Test fun musicalEditsAreBoundedAndRepeatable() {
        var changed=0
        for (i in 0..4000) {
            val t=i*.13f
            val out=MusicCues.near(t)
            assertTrue(kotlin.math.abs(t-out)<=.181f)
            assertTrue(out>=0f)
            assertEquals(out, MusicCues.near(out),.001f)
            if (kotlin.math.abs(t-out)>.003f) changed++
        }
        assertTrue(changed>2500)
    }

    @Test fun excludedAreasWorkAcrossTheDateLine() {
        val points=listOf(GeoPoint(0.0,179.999),GeoPoint(0.0,175.0),GeoPoint(0.0,176.0))
        val stops=points.mapIndexed { i,p -> Visit("v$i", "Stop$i", location=p,
            startTimestampEpochMs=i*10000L,endTimestampEpochMs=i*10000L+2000L,timezoneId="UTC") }
        val date="2026-08-23"
        val t=Trip("t","trip",date,date,0.0,days=listOf(TripDay(1,date,"UTC",
            stops.map { TripDayItem.VisitItem(it,emptyList()) })),totalMediaCount=0)
        val rule=PublicAreas(t)
        val p=MediaItem("p","file://example","file.jpg","image/jpeg",12000L,location=points[1],locationConfidence=LocationConfidenceLevel.GPS_EXACT,matchedVisitId="v1")
        assertFalse(rule.blocked(p))
        assertTrue(rule.blocked(p.copy(location=GeoPoint(0.0,-179.999))))
        assertTrue(rule.blocked(p.copy(location=null)))
        assertTrue(rule.blocked(p.copy(matchedVisitId="v0")))
        assertTrue(rule.blocked(p.copy(location=points.last())))
        assertTrue(PublicAreas(t,setOf("v1")).blocked(p))
    }
}
