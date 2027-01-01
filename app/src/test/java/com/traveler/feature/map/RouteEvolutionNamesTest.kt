package com.traveler.feature.map

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.Visit
import com.traveler.feature.map.environment.*
import java.io.File
import java.nio.channels.FileChannel
import org.junit.Assert.*
import org.junit.Test

class RouteEvolutionNamesTest {
    @Test fun noNamesAcrossWaterOrFromCompetingVenues() {
        val p = GeoPoint(40.0,-74.0)
        val a = Sight(p, "heritage", "Museum", "", 20, 18.0)
        assertEquals("Museum 인근",VisitLandmarks.choose(p, listOf(a)) { false })
        assertNull(VisitLandmarks.choose(p,listOf(a,a.copy(name="Theatre",distance=27.0))) { false })
        assertNull(VisitLandmarks.choose(p,listOf(a)) { null })
        val island = a.copy(point=GeoPoint(40.002,-74.0),kind="island",distance=222.0)
        assertNull(VisitLandmarks.choose(p,listOf(island)) { it.latitude in 40.0005..40.0015 })
    }

    @Test fun anonymousStopsResolveFromOfflineDataWithoutOverwritingRecords() {
        val old = WorldPlaces.index
        try {
            WorldPlaces.index=PlaceIndex { File("src/main/assets/world.gaz").inputStream() }
            val atlas=File("src/main/assets/charts/earth.coast").inputStream().channel.use {
                CoastAtlas(it.map(FileChannel.MapMode.READ_ONLY,0,it.size()))
            }
            val a=Visit("a",location=GeoPoint(40.6892494,-74.0445004),startTimestampEpochMs=0,endTimestampEpochMs=360000)
            val b=a.copy(id="b",location=GeoPoint(40.6994748,-74.0395587))
            val names = VisitLandmarks.resolve(listOf(a,b,a.copy(id="c",placeName="Private place"),
                b.copy(id="d",placeName="Custom"),a.copy(id="e",isUserOverride=true),
                a.copy(id="f",endTimestampEpochMs=60000)),CoastIndex(atlas::tile)::water)
            assertEquals(mapOf("a" to "리버티섬","b" to "엘리스섬"),names)
            assertNull(a.placeName)
        } finally {
            WorldPlaces.index=old
        }
    }
}
