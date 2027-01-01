package com.traveler.core.timeline

import com.traveler.core.model.*
import com.traveler.core.common.geo.GeoPoint
import kotlinx.coroutines.runBlocking
import org.junit.Test

class RouteEvolutionSignalsTest {
    private fun point(k:Int,seconds:Long,lat:Double=0.4, gps:Boolean=true) =
        LocationPoint("p$k",seconds*1000,GeoPoint(lat,2.0+k*.001,accuracyMeters=5f),
            if (gps) LocationSource.DEVICE_SENSOR else LocationSource.TIMELINE_JSON)

    @Test fun nestedGpsAndLegacySignalsUseTheirOwnClock() = runBlocking {
        val json="""{"rawSignals":[{"position":{"LatLng":"1°, 2°","source":"GPS","accuracyMeters":5,"timestamp":"2024-01-01T00:01:00Z"}},
            {"timestamp":"2024-01-01T00:02:00Z","position":{"LatLng":"1°, 3°"}},
            {"position":{"LatLng":"1°, 4°","timestamp":"2024-01-01T02:00:00Z"}}]}"""
        val result=GoogleTimelineJsonParser().parse(json.byteInputStream(),DateRangeFilter(1704067200000,1704067800000))
        check(result.rawLocationPoints.size==2)
        check(result.rawLocationPoints.first().source==LocationSource.DEVICE_SENSOR)
    }

    @Test fun rejectsRadioDetourButRetainsRealTurnAndDoesNotTouchFlight() {
        val start=point(0,0,gps=false)
        val end=point(9,540,gps=false)
        val weak=point(1,60,.45,false)
        val summary=listOf(start,weak,end)
        val reliable=listOf(point(2,120),point(6,360))
        val signals=TimelineSignals(reliable + weak,setOf(weak.id))
        val clean=signals.refine(summary,0,540000,TransportMode.FERRY)
        check(clean.corrected && clean.points == listOf(start)+reliable+end)
        check(signals.refine(summary,0,540000,TransportMode.AIRPLANE).points==summary)
        check(TimelineSignals(listOf(weak),setOf(weak.id)).refine(summary,0,540000,TransportMode.FERRY).points==summary)
        val turn=point(3,240,.401,false)
        check(turn in signals.refine(listOf(start,turn,end),0,540000,TransportMode.FERRY).points)
    }
}
