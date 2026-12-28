package com.traveler.feature.atlas
import com.traveler.core.common.geo.GeoPoint
import org.junit.Assert.*
import org.junit.Test

class SafeRouteTest {
    private fun p(lon:Double)=GeoPoint(0.0,lon)
    @Test fun crossingAndDateline() {
        assertFalse(PublicRoute.clear(p(-.2),p(.2),p(.03),500))
        assertFalse(PublicRoute.clear(p(179.8),p(-179.8),p(180.0),500))
        assertTrue(PublicRoute.clear(p(179.8),p(-179.8),p(0.0),500))
        assertTrue(runCatching { p(Double.NaN) }.exceptionOrNull() is IllegalArgumentException)
        assertFalse(PublicRoute.clear(p(0.0),p(.01),p(.02),0))
    }
    @Test fun neverBridgesRedactions() {
        val path=listOf(p(-.3),p(-.2),p(.2),p(.3))
        val route=PublicRoute.build(sequenceOf(path),listOf(p(0.0)),500)
        assertEquals(2,route.lines.size)
        assertEquals(1,route.omitted)
        assertTrue(route.metres in 22000.0..22500.0)
        assertTrue(PublicRoute.build(sequenceOf(path),emptyList(),500).lines.isEmpty())
    }
}
