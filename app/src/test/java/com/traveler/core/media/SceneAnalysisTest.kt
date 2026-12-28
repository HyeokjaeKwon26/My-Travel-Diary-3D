package com.traveler.core.media

import org.junit.Assert.*
import org.junit.Test

class SceneAnalysisTest {
    private val old = SavedPhotoFeatures("s", PhotoVisualFeatures(1L,1f,1f,emptyList(),labels=listOf("castle"),labelsComputed=true), "a","old-model")
    @Test fun distinguishMissingEvidenceFromAnIntentionalNegative() {
        assertEquals(SceneStatus.FILTERED,SceneAnalysis.decide(1,emptyList(),old,"a").status)
        assertEquals(listOf("sky"),SceneAnalysis.decide(1,listOf("sky"),old,"a").labels)
        for (n in listOf(null,0)) {
            val d = SceneAnalysis.decide(n,emptyList(),old,"a")
            assertTrue(d.complete)
            assertEquals(listOf("castle"),d.labels)
            assertEquals(SceneStatus.PRESERVED,d.status)
            assertTrue(SceneAnalysis.decide(n,emptyList(),old,"changed").labels.isEmpty())
            assertTrue(SceneAnalysis.decide(n,emptyList(),old.copy(imageKey=null),null).labels.isEmpty())
        }
    }
    @Test fun normalEmptyIsCacheableButSdkExceptionsAreNot() {
        for(n in listOf(null,0)) {
            val d=SceneAnalysis.decide(n,emptyList(),null,"a")
            assertEquals(if (n==null) SceneStatus.FAILED else SceneStatus.NO_OUTPUT,d.status)
            assertEquals(n!=null,PhotoTriage.reusable(old.features!!.copy(facesComputed=true,labelsComputed=d.complete),null,false))
        }
    }
}
