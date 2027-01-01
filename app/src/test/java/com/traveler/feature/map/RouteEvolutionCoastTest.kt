package com.traveler.feature.map

import com.traveler.feature.map.environment.*
import com.traveler.core.common.geo.GeoPoint
import java.io.File
import java.nio.channels.FileChannel
import org.junit.Test
import org.junit.Assert.*

class RouteEvolutionCoastTest {
    @Test fun shippedOfflineCellsRetainSmallIslandsAndWater() {
        val atlas=File("src/main/assets/charts/earth.coast").inputStream().channel.use {
            CoastAtlas(it.map(FileChannel.MapMode.READ_ONLY,0,it.size()))
        }
        val coast=CoastIndex(atlas::tile)
        assertEquals(false,coast.water(GeoPoint(40.6892494,-74.0445004)))
        assertEquals(false,coast.water(GeoPoint(40.6994748,-74.0395587)))
        assertEquals(true,coast.water(GeoPoint(40.695,-74.032)))
        assertEquals(true,coast.water(GeoPoint(0.0,180.0)))
        assertEquals(true,coast.water(GeoPoint(0.0,-180.0)))
        assertEquals(false,coast.water(GeoPoint(37.5665,126.978)))
        assertNull(coast.water(GeoPoint(89.0,0.0)))
        assertNull(CoastIndex { _,_->null }.water(GeoPoint(40.695,-74.032)))
    }
}
