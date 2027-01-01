package com.traveler.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.environment.ChartRoute
import com.traveler.feature.map.environment.ChartStore
import com.traveler.feature.map.renderer.BundledBasemapCache
import com.traveler.feature.map.renderer.MapNetworks
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CoastalCitiesAndroidTest {
    @Test fun cityTintCannotOverwriteHarborWater() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val theme = JourneyTheme.ORIGINAL
        val chart = ChartStore.layer(app)
        val streets = MapNetworks(BundledBasemapCache.load(app).second)
        val w = 800
        val h = 600
        val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        fun sample() = IntArray(w*h).also { bitmap.getPixels(it,0,w,0,0,w,h) }
        val center = ChartRoute.xy(GeoPoint(40.701,-74.02))
        val results = mutableListOf<String>()
        for (scale in listOf(2_000_000.0, 4_000_000.0)) {
            val left = center.first/16.0-w*.5/scale
            val top = center.second/16.0-h*.5/scale
            val tint = checkNotNull(streets.cities(c,left,top,scale,scale,theme))
            chart.draw(c,left,top,scale,scale,theme.land,theme.water,null)
            val base = sample()
            // Reproduce an unbounded city overlay as a positive control.
            tint.onLand(c,Path().apply { addRect(0f,0f,w.toFloat(),h.toFloat(),Path.Direction.CW) })
            val control = sample()
            chart.draw(c,left,top,scale,scale,theme.land,theme.water,null,cities=tint)
            val actual = sample()
            var wet = 0
            var old = 0
            var changed = 0
            var dry = 0
            var redDelta = 0
            for (i in w until base.size-w) {
                if (base[i] == theme.land && base[i] != actual[i]) {
                    dry++
                    val red = android.graphics.Color.red(actual[i])
                    redDelta = maxOf(redDelta, android.graphics.Color.red(base[i]) - red)
                }
                if (i%w == 0 || i%w == w-1 || base[i] != theme.water ||
                    base[i-1] != theme.water || base[i+1] != theme.water ||
                    base[i-w] != theme.water || base[i+w] != theme.water) continue
                wet++
                if (base[i] != control[i]) old++
                if (base[i] != actual[i]) changed++
            }
            val result = "scale=$scale water=$wet old=$old changed=$changed tintedLand=$dry maxRedChange=$redDelta"
            results += result
            check(old > 100 && changed == 0 && dry > 100 && redDelta in 1..10) { result }
        }
        File(app.getExternalFilesDir(null),"coast-counts.txt").writeText(results.joinToString("\n"))
        bitmap.recycle()
    }
}
