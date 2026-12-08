package com.traveler.feature.map.environment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.JourneyTheme
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SeasonMatrixAndroidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cover by lazy { EnvironmentStore.base(context) }
    private val climate by lazy { Climate.load(context) }

    @Test fun packagedGridsReflectBothHemispheresAndMonsoon() {
        fun at(month: Int, lat: Double, lon: Double) = Ecology(cover, climate, month).at(lat, lon)
        assertTrue(at(1,37.75,128.45).snowy)
        assertFalse(at(10,37.75,128.45).snowy)
        assertEquals(Season.SUMMER, at(1,-33.87,151.20).season)
        assertEquals(Season.WINTER, at(7,-33.87,151.20).season)
        assertEquals(Season.DRY, at(1,13.75,100.5).season)
        assertEquals(Season.WET, at(9,13.75,100.5).season)
        assertTrue(at(7,25.05,15.05).dry)
        assertTrue(at(1,-80.0,0.0).snowy)
        assertEquals(at(6,5.0,180.0),at(6,5.0,-180.0))
    }

    @Test fun allFiveThemesChangeWithSeasonAndKeepStableCoordinates() {
        val path = Path().apply { addRect(0f,0f,320f,180f,Path.Direction.CW) }
        val bitmap = Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = 390000.0
        fun draw(theme: JourneyTheme, month: Int): Int {
            val painter = LandscapePainter(theme,Ecology(cover,climate,month))
            val x = (128.45+180)/360 - 160/scale
            val y = (1-asinh(tan(Math.toRadians(37.75)))/PI)/2 - 90/scale
            painter.prepare(x,y,scale,180f)
            bitmap.eraseColor(0)
            painter.paintLand(canvas,path)
            val pixels = IntArray(320*180)
            bitmap.getPixels(pixels,0,320,0,0,320,180)
            assertTrue(pixels.none { it == 0 })
            return pixels.contentHashCode()
        }
        try {
            val signatures = mutableSetOf<Int>()
            for (theme in JourneyTheme.entries.filter { it.styled }) {
                for (month in listOf(1,4,7,10)) {
                    val frame = draw(theme,month)
                    assertTrue("$theme / $month",signatures.add(frame))
                    if (month==10) assertEquals(frame,draw(theme,month))
                }
            }
            assertEquals(20,signatures.size)
        } finally { bitmap.recycle() }
    }
}
