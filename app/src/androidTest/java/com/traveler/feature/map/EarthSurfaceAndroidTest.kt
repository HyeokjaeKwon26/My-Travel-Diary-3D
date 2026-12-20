package com.traveler.feature.map

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.renderer.*
import org.junit.Test
import java.io.File

class EarthSurfaceAndroidTest {
    @Test fun genuineTilesStayAlignedAndDetailedAcrossTheDateLine() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        for(style in JourneyTheme.entries.filterNot { it.styled }) {
            val surface=EarthSurface(context,style)
            val image=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
            fun paint(left:Double,top:Double,scale:Double):IntArray {
                val texture=checkNotNull(surface.shader(640,360,left,top,scale,scale))
                val brush=Paint(Paint.FILTER_BITMAP_FLAG).apply { shader=texture }
                Canvas(image).drawRect(0f,0f,640f,360f,brush)
                return IntArray(640*360).also { image.getPixels(it,0,640,0,0,640,360) }
            }
            val continental=paint(.262,.348,16384.0)
            check(continental.toSet().size>70)
            val wrapped=paint(.986,.414,12000.0)
            val west=paint(-.014,.414,12000.0)
            check(wrapped.contentEquals(west))
            check(paint(.262,.348,16384.0).contentEquals(continental))
            image.recycle()
        }
        EarthSurface.trim()
    }
}
