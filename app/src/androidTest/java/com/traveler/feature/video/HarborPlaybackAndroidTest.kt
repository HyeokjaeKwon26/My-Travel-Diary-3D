package com.traveler.feature.video

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.PlaceResolver
import com.traveler.feature.map.environment.ChartStore
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

import android.graphics.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.RoutePack
import com.traveler.feature.map.story.StoryEpisode
import org.junit.Assert.*
import android.opengl.EGL14
import android.opengl.GLES20
import java.nio.ByteBuffer
import com.traveler.feature.map.threed.*

@RunWith(AndroidJUnit4::class)
class HarborPlaybackAndroidTest {
    @Test fun scene() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val a = GeoPoint(40.68925,-74.0445)
        val b = GeoPoint(40.6996,-74.04185)
        val water = ChartStore.coastLookup(app)
        check(water(a) == false && water(b) == false)
        check(water(GeoPoint(40.695,-74.032)) == true)
        check(ChartStore.layer(app).covers(.293,.376,.001,.001))
        val start = java.time.Instant.parse("2026-05-02T16:00:00Z").toEpochMilli()
        val stops = listOf(
            Visit("south", location=a, startTimestampEpochMs=start, endTimestampEpochMs=start+360000),
            Visit("north", location=b, startTimestampEpochMs=start+1080000, endTimestampEpochMs=start+1440000))
        val path = listOf(a, GeoPoint(40.689,-74.042), GeoPoint(40.695,-74.037), GeoPoint(40.698,-74.038), b)
        val length = GeodesicUtils.pathDistanceMeters(path)
        val ferry = MovementSegment("sailing",start+360000,start+1080000,a,b,
            simplifiedPoints=path,distanceMeters=length,durationMillis=720000,
            transport=TransportPrediction(TransportMode.FERRY,.99f,"synthetic"),
            geometryProvenance=GeometryProvenance.SIMPLIFIED_OBSERVED)
        val trip = Trip("demo","뉴욕항의 두 섬","2026-05-02","2026-05-02",length)
        val model = TravelMapRenderModel(stops,listOf(ferry))
        val live = TravelStoryTimeline.build(model)
        val ep=live.episodes.indexOfFirst { it is StoryEpisode.MovementEpisode }
        val startLeg=(live.titleCard?.durationSeconds?:0f)+live.episodes.take(ep).sumOf { it.durationStorySeconds.toDouble() }.toFloat()
        val lengthLeg=live.episodes[ep].durationStorySeconds
        val samples=mutableListOf<Long>()
        val context=app
        fun state(i:Int)=live.evaluateAtStoryTime(startLeg+lengthLeg*((i.coerceAtLeast(0)+.5f)/180))
        check(state(0).episodeIndex==ep && state(179).episodeIndex==ep)
        val display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        assertTrue(EGL14.eglInitialize(display,IntArray(2),0,IntArray(2),1))
        val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
        val attrs=intArrayOf(EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,
            EGL14.EGL_ALPHA_SIZE,8,EGL14.EGL_DEPTH_SIZE,16,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_NONE)
        assertTrue(EGL14.eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val egl=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
        val width=720;val height=480
        val surface=EGL14.eglCreatePbufferSurface(display,configs[0],
            intArrayOf(EGL14.EGL_WIDTH,width,EGL14.EGL_HEIGHT,height,EGL14.EGL_NONE),0)
        assertTrue(EGL14.eglMakeCurrent(display,surface,surface,egl))
        var renderer:TravelGlRenderer?=null
        try {
            val scene=SceneGeometry(model,live,emptyList())
            val session=StreetMapSession(context,network=true,vectorOnly=true)
            session.setActive(false)
            renderer=TravelGlRenderer(context,scene,session,asyncMaps=true)
            renderer.initialize()
        val started=System.nanoTime()
        if (RoutePack.folder(app).list().orEmpty().any { it.startsWith("13-") && it.endsWith(".mvt") }) {
            while (session.geo?.atlas?.ready!=true && System.nanoTime()-started<12_000_000_000L) Thread.sleep(12)
            check(session.geo?.atlas?.ready==true)
        }
        val prep=System.nanoTime()-started
        for(i in -24 until 180){
            val st=state(i)
            val clock=System.nanoTime()
            renderer.render(width,height,st); GLES20.glFinish()
            val dt=System.nanoTime()-clock
            if(i>=0)samples+=dt
            if(i==90){             val bytes=ByteBuffer.allocateDirect(width*height*4)
            GLES20.glReadPixels(0,0,width,height,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,bytes)
            val pixels=IntArray(width*height)
            for(y in 0 until height) for(x in 0 until width) {
                val i=(y*width+x)*4
                pixels[(height-1-y)*width+x]=Color.argb(255,bytes.get(i).toInt() and 255,
                    bytes.get(i+1).toInt() and 255,bytes.get(i+2).toInt() and 255)
            }
            val bitmap=Bitmap.createBitmap(pixels,width,height,Bitmap.Config.ARGB_8888)
            val output=File(context.getExternalFilesDir(null),"live.png")
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
 }
            Thread.sleep((16L-dt/1_000_000L).coerceAtLeast(1L))
        }
        File(app.getExternalFilesDir(null),"live.txt").writeText("prepare="+prep+" "+"ready="+(session.geo?.atlas?.ready==true)+"\n"+samples.joinToString(","))
            assertTrue(renderer.mapAvailable)
            assertEquals(GLES20.GL_NO_ERROR,GLES20.glGetError())
        } finally {
            renderer?.release()
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display,surface);EGL14.eglDestroyContext(display,egl);EGL14.eglTerminate(display)
        }
    }
}
