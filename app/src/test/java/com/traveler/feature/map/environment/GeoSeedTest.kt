package com.traveler.feature.map.environment

import org.junit.Test
import org.junit.Assert.*

class GeoSeedTest {
    @Test fun everyParentRetainsItsExactWorldCoordinate() {
        for (z in 0..23) for (x in listOf(0, (1 shl z)-1, (1 shl z)/3)) {
            val y = (1 shl z)/2
            val parent = GeoSeed().apply { locate(x,y,z) }
            var inherited = 0
            for (i in 0..1) for (j in 0..1) {
                val child = GeoSeed().apply { locate(x*2+i,y*2+j,z+1) }
                if (child.inherited) {
                    inherited++
                    assertEquals(parent.code, child.code)
                    assertEquals(parent.x, (i+child.x)/2, 0.0)
                    assertEquals(parent.y, (j+child.y)/2, 0.0)
                }
            }
            assertEquals(1,inherited)
        }
    }
}
