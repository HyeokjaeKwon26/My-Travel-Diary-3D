package com.traveler.feature.map

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelPlaybackState
import org.junit.Assert.*
import org.junit.Test

class PlaceContextAndroidTest {
    @Test fun offlineLakeSurvivesLayoutAndClearsOnGap() {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val p = GeoPoint(36.91472, -111.45584)
        val model = TravelMapRenderModel(emptyList(), emptyList()).apply {
            regionalNames = RegionalNames(PlaceAtlas.load(c), emptyList())
        }
        val state = TravelPlaybackState(.5f, 1L, p, TransportMode.CAR, 0f,
            cameraCenter = p, cameraSpanLat = .14, cameraSpanLng = .14)
        for (theme in JourneyTheme.entries) {
            val lettering = MapLettering(c, theme)
            fun draw(s: TravelPlaybackState) {
                lettering.layout(720, 1400, model, s, p, .07, .07, false, false, { pt, xy ->
                    xy[0] = (360 + (pt.longitude - p.longitude) * 4900).toFloat()
                    xy[1] = (700 - (pt.latitude - p.latitude) * 8500).toFloat()
                    true
                }, { _, _ -> })
            }
            // Everything occluded. Measure candidates but allocate no sprites.
            lettering.lineOfSight = { false }
            draw(state)
            assertTrue(lettering.visibleNames.isEmpty())
            assertEquals(0, lettering.rasterizedCount)
            lettering.lineOfSight = null
            draw(state)
            val count = lettering.rasterizedCount
            assertEquals(lettering.visibleNames.size, count)
            draw(state)
            assertEquals(count, lettering.rasterizedCount)
            assertTrue("$theme ${lettering.visibleNames}", "파월호" in lettering.visibleNames)
            val gap = MovementSegment("bridge_test", 1L, 10001L, p, p, distanceMeters = 0.0,
                durationMillis = 10000L, transport = TransportPrediction(TransportMode.CAR, 0f, "test"),
                geometryProvenance = GeometryProvenance.CONTINUITY_ESTIMATE)
            draw(state.copy(currentSegment = gap))
            assertTrue(lettering.visibleNames.isEmpty())
        }
    }
}
