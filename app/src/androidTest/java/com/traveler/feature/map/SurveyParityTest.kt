package com.traveler.feature.map

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.renderer.SurveyRelief
import org.junit.Test

class SurveyParityTest {
    @Test fun allPixelsAndBoundsMatchTheOriginalComputation() {
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        check(SurveyRelief(assets).identical("grand_canyon"))
    }
}
