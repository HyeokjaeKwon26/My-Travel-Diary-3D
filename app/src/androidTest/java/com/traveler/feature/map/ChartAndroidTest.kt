package com.traveler.feature.map

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.TravelStoryTimeline
import com.traveler.core.model.TripDayItem
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.video.*
import org.junit.Test
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.*
import com.traveler.feature.map.threed.*
import android.opengl.EGL14
import android.opengl.GLES20

class ChartAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val dest get()=File(context.getExternalFilesDir(null),"chart-results").apply { mkdirs() }

    @Test fun checkCatalog() {
        val catalog=ChartStore.catalog(context)
        check(catalog.size==256 && catalog.keys== (0..255).toSet())
        check(catalog.values.sumOf { it.size }==41727374)
        check(catalog.all { permittedReleaseUri(java.net.URI(it.value.url)) })
    }

    @Test fun shorelineMasks() {
        val cases=listOf("bay" to GeoPoint(37.8,-122.42),"island" to GeoPoint(33.38,126.55),
            "alps" to GeoPoint(46.42,6.42),"canyon" to GeoPoint(36.1,-112.1),
            "amazon" to GeoPoint(-3.14,-60.0),"delta" to GeoPoint(22.4,89.7),
            "dateline" to GeoPoint(-16.67,179.98),"polar" to GeoPoint(69.66,18.95))
        val folder=File(context.getExternalFilesDir(null),"chart-input")
        // The independent regional release is supplied only by the offline QA harness.
        val expected=InstrumentationRegistry.getArguments().getString("chartFixtures")=="yes"
        if (!expected) {
            org.junit.Assume.assumeTrue(folder.isDirectory)
        }
        val regions=folder.listFiles().orEmpty().filter { it.extension=="mtc" }.associate {
            val id=it.nameWithoutExtension.substringAfter('-').toInt()
            val spec=ChartStore.catalog(context).getValue(id)
            val bytes=ChartStore.validate(spec,it.readBytes())
            id to ChartRegion(ByteBuffer.wrap(bytes),id)
        }
        check(regions.isNotEmpty())
        val layer=ChartLayer(regions)
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        val pixels=IntArray(w*h)
        val summary=File(dest,"boundaries.csv")
        summary.printWriter().use { out ->
            out.println("fixture,theme,waterPixels,landPixels,interiorDifferences")
            for((name,p) in cases) {
                val (cx,cy)=ChartRoute.xy(p)
                val scale=144000.0
                var reference:IntArray?=null
                for (theme in JourneyTheme.entries) {
                    bitmap.eraseColor(Color.TRANSPARENT)
                    val cover=layer.draw(c,cx/16-w/2/scale,cy/16-h/2/scale,scale,scale,theme.land,theme.water,null)
                    check(cover==1f) { "Missing cell in $name" }
                    bitmap.getPixels(pixels,0,w,0,0,w,h)
                    val mask=IntArray(pixels.size) { j->
                        check(Color.alpha(pixels[j])==255)
                        when(pixels[j]) { theme.land->1;theme.water->2;else->0 }
                    }
                    if (name=="bay") {
                        // Dry land spans two synthetic tile cuts east of the bay.
                        check((365..452).all { x -> (198..205).all { y -> mask[y*w+x]==1 } })
                        check((267..273).all { x -> (66..90).all { y -> mask[y*w+x]==1 } })
                    }
                    val ref=reference ?: mask.also { reference=it }
                    val diff=mask.indices.count { mask[it]*ref[it]==2 }
                    check(diff==0)
                    if(name=="island" || name=="bay") check(1 in mask && 2 in mask)
                    out.println("$name,${theme.id},${mask.count{it==2}},${mask.count{it==1}},$diff")
                    File(dest,"$name-${theme.id}.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                }
            }
        }
        bitmap.recycle()
    }

    @Test fun liveScaleChanges() {
        val trip=CanyonDemo.trip()
        val items=trip.days.single().items
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val timeline=TravelStoryTimeline.build(model)
        val start=(timeline.titleCard?.durationSeconds ?: 0f)+.1f
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(w*h)
        val summary=File(dest,"motion.csv")
        val display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        assertTrue(EGL14.eglInitialize(display,IntArray(2),0,IntArray(2),1))
        val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
        val attrs=intArrayOf(EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,
            EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_DEPTH_SIZE,16,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_NONE)
        assertTrue(EGL14.eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val egl=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
        val width=w;val height=h
        val surface=EGL14.eglCreatePbufferSurface(display,configs[0],
            intArrayOf(EGL14.EGL_WIDTH,width,EGL14.EGL_HEIGHT,height,EGL14.EGL_NONE),0)
        assertTrue(EGL14.eglMakeCurrent(display,surface,surface,egl))
        val scene=SceneGeometry(model,timeline,emptyList())
        val session=StreetMapSession(context,network=true,vectorOnly=true)
        session.setActive(false)
        val renderer=TravelGlRenderer(context,scene,session,asyncMaps=true)
        renderer.initialize()
        val target=PlaybackTarget()
        val rgba=ByteBuffer.allocateDirect(w*h*4)
        try {
            summary.printWriter().use { out ->
                out.println("rate,frame,scale,distinctSamples,ms")
                for(rate in listOf(1,4,8)) for(i in 0 until 36) {
                    val time=(start+i*rate/30f).coerceAtMost(timeline.totalStoryDurationSeconds-.05f)
                    val state=timeline.evaluate(time/timeline.totalStoryDurationSeconds)
                    val scale=listOf(1f,.85f,.65f,.5f,.75f,1f)[i/6]
                    val then=System.nanoTime()
                    renderer.playbackRate=rate.toFloat()
                    target.draw(w,h,scale) { width0,height0 ->
                        renderer.render(width0,height0,state,true,1.0,w,h)
                    }
                    rgba.rewind()
                    GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,rgba)
                    check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                    rgba.rewind()
                    bitmap.copyPixelsFromBuffer(rgba)
                    bitmap.getPixels(pixels,0,w,0,0,w,h)
                    val unique=(pixels.indices step 317).map { pixels[it] }.distinct().size
                    out.println("$rate,$i,$scale,$unique,${(System.nanoTime()-then)/1e6}")
                    check(unique>3) { "Empty frame $i at $rate" }
                }
            }
        } finally {
            bitmap.recycle()
            target.release()
            renderer.release()
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display,surface); EGL14.eglDestroyContext(display,egl); EGL14.eglTerminate(display)
        }
    }
}
