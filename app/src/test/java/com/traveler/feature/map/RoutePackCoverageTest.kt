package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.video.ui.availableMapLevel
import org.junit.Assert.*
import org.junit.Test

class RoutePackCoverageTest {
    private fun leg(a: GeoPoint, b: GeoPoint) = MovementSegment("road",0,900000L,a,b,
        distanceMeters=720000.0,durationMillis=900000L,transport=TransportPrediction(TransportMode.CAR,.98f,"test"))

    @Test fun longRouteRetainsContinuousParentsAndBothCloseUpsWithinBudget() {
        val route = List(2401) { GeoPoint(35.0,-125.0+it*.05) }
        val model = TravelMapRenderModel(emptyList(), listOf(leg(route.first(),route.last())))
        val keys = RoutePack.plan(model)
        val saved = keys.toSet()
        // The old planner never downloaded z6..8 and could cover at most 96 z9 cells,
        // even if it spent no slots on visits. This track crosses more than 170.
        val oldUpperBound = 96
        val cells = route.distinctBy { RoutePack.key(it,9) }
        assertTrue(cells.size > 170)
        val visible = cells.count { pt -> (6..9).any { RoutePack.key(pt,it) in saved } }
        assertEquals(cells.size,visible)
        assertTrue(visible > oldUpperBound)
        assertTrue(keys.size in 97..192 && keys.size==saved.size)
        assertEquals(keys,RoutePack.plan(model))
        assertTrue(keys.all { it.z in 6..14 && it.x in 0 until (1 shl it.z) && it.y in 0 until (1 shl it.z) })
        for (point in route) {
            assertTrue(RoutePack.key(point,6) in saved)
            val zoom = RoutePack.key(point,10)
            assertTrue(DetailDemand.plan(listOf(zoom),emptyList(),saved::contains).isNotEmpty())
        }
        for (z in 11..13) {
            val covered = route.count { p -> (z-4..z).any { level -> RoutePack.key(p,level) in saved } }
            assertTrue(covered > route.size * .55)
        }
        assertTrue(keys.count { it.z == 10 } >= 20)
        assertTrue(keys.count { it.z == 12 } >= 12)
        for (p in listOf(route.first(),route.last())) assertTrue(RoutePack.key(p,14) in saved)
        assertEquals(24L * 1024 * 1024, RoutePack.PASS_BYTES)
        println("route z9 cells=${cells.size} formerUpperBound=$oldUpperBound now=$visible tiles=${keys.groupingBy { it.z }.eachCount()}")
    }

    @Test fun omitHiddenVisitAndRecordingGapAndWrapAtDateline() {
        val west=GeoPoint(67.0,-170.0)
        val east=GeoPoint(67.0,170.0)
        val hidden=Visit("home","Private place",location=GeoPoint(10.0,10.0),startTimestampEpochMs=0,endTimestampEpochMs=6000L)
        val gap=leg(east,west).copy(id="bridge_5",geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
        val model=TravelMapRenderModel(listOf(hidden),listOf(gap),focusedLocation=hidden.location)
        assertTrue(RoutePack.plan(model).isEmpty())
        val keys=RoutePack.plan(model.copy(segments=listOf(leg(east,west)))).toSet()
        assertTrue(keys.none { it.x == 1 shl (it.z-1) })
        assertTrue(keys.none { it==RoutePack.key(hidden.location,it.z) })
        for (x in -100..100) {
            val p=GeoPoint(67.0,Math.IEEEremainder(180.0+x*.10,360.0))
            assertTrue(RoutePack.key(p,6) in keys)
        }
    }

    @Test fun movieReadinessSeparatesOverviewAndCloseUpsAndIgnoresUnsupportedZooms() {
        val point = GeoPoint(37.5,127.1)
        fun level(vararg levels: Int) = availableMapLevel(point, levels.map { RoutePack.key(point,it).name }.toSet())
        assertEquals(0,level(5,15,16,17))
        assertEquals(6,level(6))
        assertEquals(9,level(6,9))
        assertEquals(14,level(7,12,14))
    }
}
