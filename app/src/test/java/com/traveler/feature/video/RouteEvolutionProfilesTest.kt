package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.*
import org.junit.Test

class RouteEvolutionProfilesTest {
    @Test fun profilesChangePacingButNeverDropTheRoute() {
        val stops = (0..62).map { i ->
            Visit("v$i",if (i == 0) "Home" else "Station $i",
                location=GeoPoint(41.0, 3.0 + i * .0008),
                startTimestampEpochMs=i * 120000L, endTimestampEpochMs=i * 120000L + 60000)
        }
        val legs = stops.zipWithNext { a,b -> MovementSegment("leg"+a.id,a.endTimestampEpochMs,b.startTimestampEpochMs,
            a.location,b.location,simplifiedPoints=listOf(a.location,b.location),distanceMeters=67.0,durationMillis=60000,
            transport=TransportPrediction(TransportMode.WALK,.9f,"sample")) }
        val trip = Trip("test","Work","2026-01-01","2026-01-01",legs.sumOf{it.distanceMeters})
        val model = TravelMapRenderModel(stops,legs)
        val times = StoryDurationProfile.entries.map { profile ->
            val reel = TravelVideoExporter.buildExportTimeline(trip,model,profile)
            check(reel.episodes.filterIsInstance<StoryEpisode.VisitEpisode>().map{it.visit.id} == stops.map{it.id})
            check(reel.episodes.filterIsInstance<StoryEpisode.MovementEpisode>().map{it.segment.id} == legs.map{it.id})
            check(reel.titleCard!!.title == trip.title)
            reel.totalStoryDurationSeconds
        }
        check(times.distinct().size == times.size)
    }
}
