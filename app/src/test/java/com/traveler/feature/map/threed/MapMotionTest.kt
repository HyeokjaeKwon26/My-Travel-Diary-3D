package com.traveler.feature.map.threed

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class MapMotionTest {
    private fun area(span: Double, x: Double=.5) = MapFootprint(x-span/2,.5-span/2,x+span/2,.5+span/2)

    @Test fun oscillatingAtZoomBoundaryDoesNotRedrawTheWholeLevel() {
        val stable=StableZoom()
        val old=mutableListOf<Int>()
        val current=mutableListOf<Int>()
        repeat(240) { i ->
            val f=area((2.0/1024)*(if(i%2==0) 1.01 else .99))
            old+=StreetTilePlan.visible(f,512,512).zoom
            current+=stable.plan(f,512,512,MapMotion.BALANCED,1f,i*16L).zoom
        }
        fun changes(a:List<Int>)=a.zipWithNext().count { (x,y) -> x!=y }
        println("240-frame zoom threshold: before=${changes(old)} after=${changes(current)}")
        assertEquals(239,changes(old))
        assertEquals(0,changes(current))
        assertEquals(11,stable.plan(area(.0019),512,512,MapMotion.BALANCED,1f,4300).zoom)
        assertEquals(15,stable.plan(area(.00007),512,512,MapMotion.BALANCED,1f,4320).zoom)
    }

    @Test fun adaptivePlanningNeverRequestsAHiddenAreaAcrossDateLine() {
        val stable=StableZoom()
        for (mode in MapMotion.entries) for (speed in listOf(.5f,1f,1.5f,2f,3f)) {
            repeat(150) { i ->
                val f=area(.0001*1.04.pow(i),.99+i/7500.0)
                val plan=stable.plan(f,1080,720,mode,speed,i*33L)
                assertTrue(plan.tiles.size in 1..24)
                assertEquals(plan.tiles.distinct(),plan.tiles)
                val n=1 shl plan.zoom
                for (tile in plan.tiles) {
                    val cx=(tile.x+.5)/n
                    val wrapped=cx+round((f.left+f.right)*.5-cx)
                    assertTrue(wrapped+.5/n>f.left && wrapped-.5/n<f.right)
                    assertTrue((tile.y+1.0)/n>f.top && tile.y.toDouble()/n<f.bottom)
                }
            }
        }
    }

    @Test fun localAtlasFadesBeforeItCanFloatOverTheRegion() {
        val city=OfflineMapDrape.Window(.2,.3,.001)
        assertEquals(1f,city.visibilityAt(.0013))
        assertTrue(city.visibilityAt(.002) in .01f.. .99f)
        assertEquals(0f,city.visibilityAt(.003))
        assertEquals(0f,city.visibilityAt(.11))
    }

    @Test fun transitionsAreBoundedAndSpeedAware() {
        assertEquals(MapMotion.BALANCED,MapMotion.restore("obsolete"))
        assertEquals(MapMotion.OFFLINE,MapMotion.restore("OFFLINE"))
        assertTrue(MapMotion.BALANCED.scale(3f)<MapMotion.BALANCED.scale(1f))
        assertTrue(MapMotion.DETAIL.scale(3f)>MapMotion.SMOOTH.scale(3f))
        for (mode in MapMotion.entries) {
            assertTrue(mode.leadSeconds(3f)>mode.leadSeconds(1f))
            val length=mode.fadeMs(1f)
            val curve=(-20L..length+20L).map { mixProgress(it,length) }
            assertEquals(0f,curve.first(),0f)
            assertEquals(1f,curve.last(),0f)
            assertEquals(.5f,mixProgress(length/2,length),.005f)
            assertTrue(curve.zipWithNext().all { (a,b) -> b>=a && b-a<.01f })
        }
    }
}
