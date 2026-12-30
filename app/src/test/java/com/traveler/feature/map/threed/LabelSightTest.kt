package com.traveler.feature.map.threed
import org.junit.Assert.*
import org.junit.Test
import com.traveler.core.common.geo.GeoPoint

class LabelSightTest {
    @Test fun phase158RidgeBlocksOnlyBehindLabels() {
        val target=EarthGeometry.position(GeoPoint(36.91,-111.45))
        val eye=EarthGeometry.position(GeoPoint(36.96,-111.45),1300.0)
        assertTrue(labelInSight(target,eye){ null })
        assertTrue(labelInSight(target,eye){ 20.0 })
        assertFalse(labelInSight(target,eye){ if(it.latitude in 36.92..36.94) 1150.0 else 0.0 })
    }
}
