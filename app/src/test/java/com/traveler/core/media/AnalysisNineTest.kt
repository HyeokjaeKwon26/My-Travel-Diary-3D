package com.traveler.core.media

import org.junit.Assert.*
import org.junit.Test
import com.traveler.core.common.geo.GeoPoint

class AnalysisNineTest {
    private val tower=Sight(GeoPoint(0.0,0.0),"tower","North Tower","",34,12.0)
    private val view=PhotoVisualFeatures(5,1f,1f,listOf(),labels=listOf("tower","sky"))
    @Test fun geoNeedsAnUnambiguousCompatibleScene() {
        assertEquals(tower.name,LandmarkEvidence.nearby(null,view,listOf(tower))?.name)
        assertNull(LandmarkEvidence.nearby(null,view.copy(faceCount=1),listOf(tower)))
        assertNull(LandmarkEvidence.nearby(null,view.copy(category="food"),listOf(tower)))
        assertNull(LandmarkEvidence.nearby(null,view,listOf(tower.copy(distance=140.0))))
        assertNull(LandmarkEvidence.nearby(null,view,listOf(tower,tower.copy(name="South Tower"))))
        assertNull(LandmarkEvidence.nearby(null,view.copy(labels=listOf("cloud")),listOf(tower)))
    }
    @Test fun noGpsDoesNotPromoteWeakVisualGuess() {
        assertNull(LandmarkEvidence.resolve(Recognition("Tower",.87f),null,false,view))
    }
}
