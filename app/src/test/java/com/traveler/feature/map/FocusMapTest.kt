package com.traveler.feature.map
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.Visit
import com.traveler.feature.map.environment.RoutePack
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Test
import org.junit.Assert.*

class FocusMapTest {
    @Test fun preserveLongStopAndSkipPrivateStop() {
        val stops=List(200) { i -> Visit("v$i","city",location=GeoPoint(35.0,i*.4),
            startTimestampEpochMs=0,endTimestampEpochMs=if(i==91) 9_000_000L else 5000L) }
        val hidden=Visit("home","Private place",location=GeoPoint(10.0,10.0),startTimestampEpochMs=0,endTimestampEpochMs=100_000_000L)
        val keys=RoutePack.plan(TravelMapRenderModel(stops+hidden,emptyList()))
        assertTrue(keys.size<=96)
        assertTrue(RoutePack.key(stops[91].location,14) in keys)
        assertFalse(RoutePack.key(hidden.location,14) in keys)
    }
}
