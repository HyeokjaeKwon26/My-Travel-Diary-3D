package com.traveler.feature.video

import org.junit.Assert.*
import org.junit.Test

class FilmBudgetTest {
    @Test fun previewAccountsForRateAndHeadroom() {
        val a = FilmBudget.estimate(VideoResolution.HD,30,false,60f,100000000,0f)
        val b = FilmBudget.estimate(VideoResolution.LANDSCAPE_FULL_HD,60,true,60f,100000000,1.5f)
        assertFalse(a.short)
        assertTrue(b.short)
        assertTrue(b.mib >= 4 * a.mib)
        assertNull(a.etaSeconds)
        assertEquals(90f,b.etaSeconds)
    }
}
