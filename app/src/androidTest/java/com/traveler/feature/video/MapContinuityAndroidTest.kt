package com.traveler.feature.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

/** A synthetic street grid. Alternating inks expose LOD flicker, without network or user data. */
class MapContinuityAndroidTest {
    @Test fun cinematic() = render(false, shutter=true)
    @Test fun localZoom() = render(false)
    @Test fun premium() = render(true)

    @Test fun highFrameRate() = render(true, true)

    private fun render(premium: Boolean, hd: Boolean = false, shutter: Boolean = false) = runBlocking {
        val spec = if (hd) VideoResolution.LANDSCAPE_HD.select(60)
            else if (premium) VideoResolution.LANDSCAPE_FULL_HD.select(60)
            else VideoResolution.LANDSCAPE_HD.select(30)
        if (hd) org.junit.Assume.assumeTrue("No 720p60 surface encoder",spec.fps==60)
        val width = spec.resolution.width
        val height = spec.resolution.height
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(ctx.cacheDir, "grid-${System.nanoTime()}").apply { mkdirs() }
        val t = 1_780_060_000_000L
        val origin = GeoPoint(40.71, -74.00)
        val points = listOf(origin, GeoPoint(40.723,-73.96), GeoPoint(40.71,-73.925),
            GeoPoint(40.748,-73.902), GeoPoint(40.73,-73.86), GeoPoint(40.74,-73.82))
        val leg = MovementSegment("grid",t,t+900000L,origin,points.last(),simplifiedPoints=points,
            distanceMeters=18700.0,durationMillis=900000L,transport=TransportPrediction(TransportMode.CAR,.98f,"test"))
        val model = TravelMapRenderModel(emptyList(),listOf(leg))
        val story = TravelStoryTimeline.build(model, StoryDurationProfile.SHORT)
        val file = File(ctx.getExternalFilesDir(null),if (shutter) "shutter.mp4" else if (hd) "smooth.mp4" else if (premium) "premium.mp4" else "grid.mp4")
        try {
            val p = WebMercator.project(40.73,-73.91)
            val tile = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(tile)
            val pen = Paint().apply { color = 0xfffbfaf4.toInt(); strokeWidth = 4f }
            for (z in 7..14) {
                canvas.drawColor(if (z%2==0) 0xffadc3ac.toInt() else 0xffe4d6bb.toInt())
                for (i in 0..255 step 64) {
                    canvas.drawLine(0f,i+20f,256f,i+20f,pen)
                    canvas.drawLine(i+20f,0f,i+20f,256f,pen)
                }
                val data = java.io.ByteArrayOutputStream().use { tile.compress(Bitmap.CompressFormat.PNG,100,it);it.toByteArray() }
                val n = 1 shl z
                val x = (p.x*n).toInt()
                val y = (p.y*n).toInt()
                for (dx in -7..7) for (dy in -5..5) {
                    File(directory,"$z-${x+dx}-${y+dy}.png").writeBytes(data)
                }
            }
            tile.recycle()
            val renderer = TravelVideoRenderer(ctx,ctx.assets.open("basemap_world.json"),model,story,
                streetCacheDirectory=directory).also { it.cinematic=shutter }
            check(TravelVideoEncoder(ctx,story,renderer).encodeToMp4(file,width,height,spec.fps,premium))
            check(file.length()>1024)
            val samples = android.media.MediaExtractor()
            try {
                samples.setDataSource(file.path)
                val index = (0 until samples.trackCount).first {
                    samples.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/")==true
                }
                samples.selectTrack(index)
                var frames = 0
                while (samples.sampleTime>=0) {
                    check(kotlin.math.abs(samples.sampleTime-frames*1_000_000L/spec.fps)<30)
                    frames++
                    if (!samples.advance()) break
                }
                check(frames == maxOf(30,(story.totalStoryDurationSeconds*spec.fps).toInt()))
            } finally { samples.release() }
        } finally {
            directory.listFiles()?.forEach { it.delete() }
            directory.delete()
        }
    }
}
