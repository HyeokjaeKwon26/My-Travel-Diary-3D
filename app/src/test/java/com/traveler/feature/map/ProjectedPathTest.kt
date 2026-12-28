package com.traveler.feature.map
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import com.traveler.feature.video.CameraRail

class ProjectedPathTest {
    @Test fun offscreenAndGaps() {
        val r=ScreenRouteIndex()
        r.reset(400,400)
        r.add(-20f,0f); r.add(420f,400f)
        assertTrue(r.intersects(180f,190f,220f,210f))
        assertFalse(r.intersects(300f,5f,330f,50f))
        r.gap(); r.add(0f,400f)
        assertFalse(r.intersects(180f,390f,220f,400f))
        r.reset(400,400)
        repeat(2000) { r.add(300f,(it%400).toFloat()) }
        assertTrue(r.intersects(300f,190f,320f,210f))
        assertFalse(r.intersects(198f,190f,220f,210f))
    }
    @Test fun railCoversEveryFrameAtEachFrameRate() {
        for (fps in listOf(24,30,60)) for (phase in 0..15) {
            val raw=DoubleArray(513){ if ((it+phase)%73==0) 1.0 else .7*sin(it*.09) }
            val zoom=CameraRail.zoom(raw,fps)
            for (i in raw.indices) {
                assertTrue(zoom[i]>=raw[i]-1e-10)
                if (i>0) assertTrue(abs(zoom[i]-zoom[i-1])<=ln(2.0)*1.35/fps+1e-9)
            }
        }
    }
}
