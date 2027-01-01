package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.*
import org.junit.Assert.*
import org.junit.Test

class RouteEvolutionParityTest {
    @Test fun sameStopsGeometryTimestampsAndDistanceEvenAtHomeOrWork() {
        val a=GeoPoint(39.1,179.997)
        val b=GeoPoint(39.2,-179.996)
        val c=GeoPoint(39.3,-179.961)
        val stops=listOf(
            Visit("home","Home",location=a,startTimestampEpochMs=0,endTimestampEpochMs=300000),
            Visit("work","Work",location=b,startTimestampEpochMs=1200000,endTimestampEpochMs=1600000),
            Visit("end","Home",location=a,startTimestampEpochMs=3100000,endTimestampEpochMs=3600000))
        val outward=MovementSegment("out",300000,1200000,a,b,simplifiedPoints=listOf(a,c,b),
            distanceMeters=30200.0,durationMillis=900000,transport=TransportPrediction(TransportMode.CAR,.8f,"sample"))
        val back=outward.copy(id="back",startTimestampEpochMs=1600000,endTimestampEpochMs=3100000,
            startPoint=b,endPoint=a,simplifiedPoints=listOf(b,c,a),durationMillis=1500000)
        val model=TravelMapRenderModel(stops.reversed(),listOf(back,outward))
        val trip=Trip("route","Home","2026-01-01","2026-01-01",60400.0)
        val live=TravelStoryTimeline.build(model)
        assertEquals(5,live.episodes.size)
        for (profile in StoryDurationProfile.entries) for (music in listOf(false,true)) {
            val film=TravelVideoExporter.buildExportTimeline(trip,model,profile,music)
            assertEquals(live.episodes.size,film.episodes.size)
            assertEquals("Home",film.titleCard?.title)
            assertEquals(60400.0,film.evaluate(.5f).totalTripDistanceMeters,.01)
            live.episodes.zip(film.episodes).forEach { (l,r) ->
                assertEquals(l.stableId,r.stableId)
                assertEquals(l.startTimestampEpochMs,r.startTimestampEpochMs)
                assertEquals(l.endTimestampEpochMs,r.endTimestampEpochMs)
                when (l) {
                    is StoryEpisode.VisitEpisode -> assertEquals(l.visit,(r as StoryEpisode.VisitEpisode).visit)
                    is StoryEpisode.MovementEpisode -> {
                        val f=r as StoryEpisode.MovementEpisode
                        assertEquals(l.pathPoints,f.pathPoints)
                        assertEquals(l.segment.effectiveMode,f.segment.effectiveMode)
                        assertFalse(f.segment.isRecordingGap)
                    }
                }
            }
        }
    }
}
