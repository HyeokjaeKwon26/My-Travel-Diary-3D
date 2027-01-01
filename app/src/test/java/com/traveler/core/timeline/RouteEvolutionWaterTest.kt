package com.traveler.core.timeline

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import org.junit.Assert.*
import org.junit.Test

class RouteEvolutionWaterTest {
    private val samples = listOf(0.0, .004, .008, .012, .013, .014).mapIndexed { i, x ->
        LocationPoint("p$i", (i+1)*90_000L, GeoPoint(0.0,x))
    }
    private val walk = MovementSegment("second",90000,540000,samples.first().coordinate,samples.last().coordinate,
        rawPoints=samples,distanceMeters=1550.0,durationMillis=450000,
        transport=TransportPrediction(TransportMode.WALK,.5f,"test"))
    private val inbound = walk.copy(id="first",startTimestampEpochMs=0,endTimestampEpochMs=60000,
        endPoint=walk.startPoint,transport=TransportPrediction(TransportMode.FERRY,.9f,"test"))
    private fun wet(p:GeoPoint) = p.longitude in .0001..0.0119

    @Test fun splitSeaAndLandAtSharedFix() {
        val legs = WaterCrossings.resolve(listOf(inbound,walk),::wet)
        assertEquals(listOf(TransportMode.FERRY,TransportMode.FERRY,TransportMode.WALK),legs.map { it.effectiveMode })
        assertEquals(legs[1].endPoint,legs[2].startPoint)
        assertEquals(legs[1].endTimestampEpochMs,legs[2].startTimestampEpochMs)
        assertEquals(samples,legs[1].rawPoints+legs[2].rawPoints.drop(1))
        assertEquals(3,legs.distinctBy { it.id }.size)
    }
    @Test fun noInferenceOnMissingCoastOrOrdinaryBridgeOrOverrides() {
        val legs = listOf(inbound,walk)
        assertEquals(legs,WaterCrossings.resolve(legs) { null })
        assertEquals(legs,WaterCrossings.resolve(legs) { false })
        assertEquals(listOf(walk),WaterCrossings.resolve(listOf(walk),::wet))
        for (leg in listOf(walk.copy(userOverrideMode=TransportMode.WALK),walk.copy(isUserOverride=true),
            walk.copy(transport=TransportPrediction(TransportMode.CAR,.9f,"test")))) {
            val route = listOf(inbound,leg)
            assertEquals(route,WaterCrossings.resolve(route,::wet))
        }
    }

    @Test fun startWalkingOnTheFirstDryFixInsteadOfInTheWater() {
        val legs = WaterCrossings.resolve(listOf(inbound,walk)) { it.longitude < .0121 }
        assertEquals(3,legs.size)
        assertEquals(samples[4].coordinate,legs[1].endPoint)
        assertEquals(legs[1].endPoint,legs[2].startPoint)
    }
}
