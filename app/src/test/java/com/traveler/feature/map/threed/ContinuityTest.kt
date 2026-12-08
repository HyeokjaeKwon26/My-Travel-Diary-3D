package com.traveler.feature.map.threed

import com.traveler.feature.video.CameraRail
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ContinuityTest {
    @Test fun constantScalePanNeverPumpsAtBudgetBoundary() {
        for (width in listOf(1280,1920)) {
            val live = StableZoom()
            val old = mutableListOf<Int>()
            val current = mutableListOf<Int>()
            for (i in 0 until 180) {
                val x = 1200.05 + 4.0*i/180
                val a = MapFootprint(x/4096,1510.25/4096,(x+5.5)/4096,(1510.25+5.5*9/16)/4096)
                old += StreetTilePlan.visible(a,width,width*9/16).zoom
                val plan = StreetTilePlan.film(a,12)
                assertEquals(12,plan.zoom)
                assertTrue(plan.tiles.size in 24..28)
                current += live.plan(a,width,width*9/16,MapMotion.BALANCED,1f,i*33L).zoom
            }
            assertEquals(8,old.zipWithNext().count { it.first!=it.second })
            assertEquals(1,current.distinct().size)
        }
    }

    @Test fun cameraEasesHairpinWithoutChangingTimeOrCrossingWorld() {
        val source = DoubleArray(181) { abs(it-90.0) }
        val rail = CameraRail.smooth(source,30)
        assertEquals(90,rail.indices.minByOrNull { rail[it] })
        assertEquals(0.0,source[90],0.0)
        fun acceleration(a: DoubleArray) = (1 until a.lastIndex).maxOf { abs(a[it-1]+a[it+1]-2*a[it]) }
        assertTrue(acceleration(rail) < .2*acceleration(source))
        assertEquals(1.001,CameraRail.unwrap(.999,.001),1e-9)
        assertEquals(-.001,CameraRail.unwrap(.001,.999),1e-9)
        assertTrue(abs(CameraRail.correction(1000.0,.09)) <= .09)
        assertArrayEquals(rail,CameraRail.smooth(source,30),0.0)
    }

    @Test fun singleFrameHoldAndEquivalentFrameRates() {
        assertArrayEquals(doubleArrayOf(.1),CameraRail.smooth(doubleArrayOf(.1),60),0.0)
        val a=CameraRail.smooth(DoubleArray(181) { sin(it/30.0) },30)
        val b=CameraRail.smooth(DoubleArray(361) { sin(it/60.0) },60)
        for (i in a.indices) assertEquals(a[i],b[i*2],.008)
    }

    @Test fun filmAtlasRetainsFullDetailAcrossBatchEdges() {
        val span = 13.25/4096
        val run = FilmFlight.Run(OfflineMapDrape.Window(.999,.42,span),0,12)
        val plan = run.plan()
        assertTrue(plan.tiles.size in 169..225)
        assertEquals(plan.tiles.distinct(),plan.tiles)
        assertTrue(plan.tiles.all { it.z==12 && it.x in 0..4095 })
    }

    @Test fun filmPlansAreBoundedAndWrapAtTheDateLine() {
        repeat(140) { i ->
            val span=.00004*1.07.pow(i)
            val p=StreetTilePlan.film(MapFootprint(1-span/2,.4,1+span/2,.4+span*.5625),17)
            assertTrue(p.tiles.size in 1..64)
            assertEquals(p.tiles.distinct(),p.tiles)
            assertTrue(p.tiles.all { it.x in 0 until (1 shl it.z) && it.y in 0 until (1 shl it.z) })
        }
    }
}
