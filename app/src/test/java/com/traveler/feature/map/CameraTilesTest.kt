package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Test

class CameraTilesTest {
    @Test fun harborHasFullCameraMargin() {
        val a=GeoPoint(40.68925,-74.0445)
        val b=GeoPoint(40.6996,-74.04185)
        val leg=MovementSegment("harbor",0,60000L,a,b,distanceMeters=1400.0,
            durationMillis=60000L,transport=TransportPrediction(TransportMode.FERRY,.99f,"test"))
        val model=TravelMapRenderModel(emptyList(),listOf(leg))
        val keys=CameraTiles.plan(model)
        for(p in listOf(a,b)) check(keys.containsAll(CameraTiles.around(RoutePack.key(p,13),2)))
        check(keys.containsAll(RoutePack.plan(model)))
        check(keys.distinct()==keys && keys.size<=192)
        check(CameraTiles.plan(model.copy(segments=emptyList())).isEmpty())
    }
    @Test fun wrapsLongitudeAndClipsLatitude() {
        val edge=CameraTiles.around(GeoDetail.Key(13,0,0),2)
        check(edge.size==15 && edge.any { it.x==8191 } && edge.all { it.y in 0..2 })
    }
    @Test fun longTripCoversLateStopsAndNeverDownloadsACorridorAcrossAFlight() {
        val points=List(470){GeoPoint(38.0,-100.0+it*.055)}
        val leg=MovementSegment("road",0,100000000L,points.first(),points.last(),
            simplifiedPoints=points,distanceMeters=2250000.0,durationMillis=100000000L,
            transport=TransportPrediction(TransportMode.CAR,.99f,"test"))
        val road=TravelMapRenderModel(emptyList(),listOf(leg))
        val keys=CameraTiles.plan(road)
        check(keys==keys.distinct() && keys.size in 193..1024)
        check(keys==CameraTiles.plan(road))
        check(points.all { RoutePack.key(it,13) in keys })
        check(keys.containsAll(RoutePack.plan(road)))
        val flight=road.copy(segments=listOf(leg.copy(transport=TransportPrediction(TransportMode.AIRPLANE,.95f,"test"))))
        check(RoutePack.key(points[200],13) !in CameraTiles.plan(flight))
    }
}
