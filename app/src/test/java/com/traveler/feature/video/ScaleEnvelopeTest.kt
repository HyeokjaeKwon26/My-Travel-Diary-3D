package com.traveler.feature.video

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ScaleEnvelopeTest {
    @Test fun continuousAndReversibleAcrossShortStops() {
        for (fps in intArrayOf(24,30,60)) {
            val x = DoubleArray(fps * 6) { if (it < fps*2 || it > fps*4) -2.0 else -9.0 }
            val y = CameraRail.zoom(x, fps)
            assertArrayEquals(y,CameraRail.zoom(x.reversedArray(),fps).reversedArray(),1e-10)
            assertTrue(y.min() > -3.0)
            for (i in 1 until y.size) assertTrue(abs(y[i]-y[i-1])*fps <= ln(2.0)*1.350001)
        }
    }
}
