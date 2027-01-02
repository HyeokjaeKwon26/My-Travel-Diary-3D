package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Test

class CameraTilesTest {
    @Test fun everyIntersectedTileMustExistEvenAtAnInternalCorner() {
        val n=8192.0
        for(missing in -1..24) {
            val grid=DetailGrid(13,8190,20,5,BooleanArray(25){it!=missing})
            check((grid.clearance(-2/n,20/n,5/n,5/n)>=0)==(missing<0))
            check((grid.clearance(8191.5/n,21.5/n,1/n,1/n)>=0)==(missing !in listOf(6,7,11,12)))
            check(grid.clearance(-2.001/n,20/n,5/n,5/n)<0)
        }
    }
    @Test fun completeRangesWrapAtDateLineAndRejectOversizedViews() {
        val n=16384.0
        val r=checkNotNull(TileRange.covering(14,-1/n,0.0,2/n,2/n,4))
        check(r.key(0).x==16383 && r.key(1).x==0 && r.key(3).y==1)
        check(TileRange.covering(14,0.0,0.0,2.01/n,2/n,4)==null)
        check(TileRange.covering(14,0.0,0.0,1.0,1.0,48)==null)
        check(TileRange.covering(14,0.0,-1/n,2/n,2/n,48)==null)
    }
    @Test fun automaticStreetDownloadsRequireUnmeteredValidatedWifi() {
        for(mask in 0..15) {
            val allowed=routeWifiEligible(mask and 1!=0,mask and 2!=0,mask and 4!=0,mask and 8!=0)
            check(allowed==(mask==9))
        }
    }
    @Test fun harborHasFullCameraMargin() {
        val a=GeoPoint(40.68925,-74.0445)
        val b=GeoPoint(40.6996,-74.04185)
        val leg=MovementSegment("harbor",0,60000L,a,b,distanceMeters=1400.0,
            durationMillis=60000L,transport=TransportPrediction(TransportMode.FERRY,.99f,"test"))
        val model=TravelMapRenderModel(emptyList(),listOf(leg))
        val keys=CameraTiles.plan(model)
        for(p in listOf(a,b)) check(keys.containsAll(CameraTiles.around(RoutePack.key(p,13),2)))
        check(keys.containsAll(RoutePack.plan(model)))
        check(keys.take(48).containsAll(CameraTiles.around(RoutePack.key(a,12),1)))
        check(keys.take(48).containsAll(CameraTiles.around(RoutePack.key(a,13),1)))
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

    @Test fun streetScaleFollowsTheCameraAndRetainsTerrainAtRegionalScale() {
        val spans=(1..120).map { it/81920.0 }
        for (curve in listOf(DetailZoom.Companion::city, DetailZoom.Companion::streets)) {
            val levels=spans.map { curve(it) }
            check(levels.first()==1f && levels.last()==0f)
            check(levels.zipWithNext().all { (a,b) -> a>=b && a-b<.1f })
        }
        check(DetailZoom.city(4.0/8192)==1f && DetailZoom.streets(4.0/8192)==0f)
    }
    @Test fun walkBetweenStopsIsReadyDuringFirstBatch() {
        val points=List(41){GeoPoint(48.85,2.29+it*.002)}
        val walk=MovementSegment("walk",0,6000000L,points.first(),points.last(),
            simplifiedPoints=points,distanceMeters=5800.0,durationMillis=6000000L,
            transport=TransportPrediction(TransportMode.WALK,.99f,"test"))
        val plan=CameraTiles.plan(TravelMapRenderModel(emptyList(),listOf(walk)))
        check(plan.distinct()==plan && plan.size<=1024)
        check(plan.take(2)==listOf(RoutePack.key(points.first(),13), RoutePack.key(points.first(),14)))
        for(p in points) {
            check(RoutePack.key(p,14) in plan.take(48))
            check(RoutePack.key(p,13) in plan.take(48))
        }
    }
    @Test fun onlyEightMapChoicesAndNoRetiredPreferenceLeak() {
        check(JourneyTheme.choices.size==8)
        for (theme in JourneyTheme.entries)
            check(JourneyTheme.from(theme.id)==if(theme.imagery) JourneyTheme.ORIGINAL else theme)
    }
}
