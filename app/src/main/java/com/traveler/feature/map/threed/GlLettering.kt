package com.traveler.feature.map.threed

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20 as GL
import android.opengl.GLUtils
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.MapLettering
import com.traveler.feature.map.renderer.TravelPlaybackState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

/** Labels stay upright and use the exact frame's view projection, including in the encoder.
 * Cache individual glyph runs in this EGL context. No full-frame CPU overlay or readback. */
internal class GlLettering(context: Context, private val style: JourneyTheme, private val scene: SceneGeometry,
    geo:com.traveler.feature.map.environment.GeoDetail?) {
    private val type = MapLettering(context,style).apply { detail=geo }
    private val quad = ByteBuffer.allocateDirect(4*36).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val textures = object : android.util.LruCache<Bitmap,Int>(32) {
        override fun create(key: Bitmap): Int {
            val id = IntArray(1)
            GL.glGenTextures(1,id,0)
            GL.glBindTexture(GL.GL_TEXTURE_2D,id[0])
            GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,key,0)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
            return id[0]
        }
        override fun entryRemoved(evicted: Boolean,key: Bitmap,oldValue: Int,newValue: Int?) {
            GL.glDeleteTextures(1,intArrayOf(oldValue),0)
        }
    }
    private val anchors = android.util.LruCache<GeoPoint,Vec3>(640)
    fun render(width: Int,height: Int,center: GeoPoint,distance: Double,state: TravelPlaybackState?,
               moving: Vec3?,eye: Vec3,m: FloatArray,film: Boolean,diary: com.traveler.feature.map.DiaryJourney?,
               sourceFootprint: com.traveler.feature.map.SourceFootprint?, draw: (FloatBuffer)->Unit) {
        val radius = Math.toDegrees(distance)*max(1.0,width.toDouble()/height)*1.16
        // TravelGlRenderer has a vertical FOV of 42 degrees. The central ground
        // footprint, not the conservative culling radius, determines local detail.
        type.groundRadius = Math.toDegrees(distance) * tan(Math.toRadians(21.0)) * min(1.0, width.toDouble()/height)
        val longitudeRadius = radius/max(.045,cos(Math.toRadians(center.latitude)))
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glDisable(GL.GL_DEPTH_TEST)
        GL.glBlendFunc(GL.GL_ONE,GL.GL_ONE_MINUS_SRC_ALPHA)
        // Check only surviving label candidates, never every route vertex. Reuse
        // the ground-projected anchor. Flat views and distant globes need no DEM probe.
        type.lineOfSight=if(scene.packs.isEmpty() || distance>.055) null else { point ->
            val target=anchors[point]
            target==null || labelInSight(target,eye,scene::ground)
        }
        type.sourceFootprint = sourceFootprint
        type.layout(width,height,scene.model,state,center,radius,longitudeRadius,film,style.styled,
            project@{ point,out ->
                val p=if (point===state?.currentPosition && moving!=null) moving
                    else anchors[point] ?: EarthGeometry.position(point,scene.surface(point)).also { anchors.put(point,it) }
                if (p.dot(eye)<=p.dot(p)) return@project false
                fun row(i: Int) = m[i]*p.x+m[i+4]*p.y+m[i+8]*p.z+m[i+12]
                val w=row(3)
                if (w<=0 || abs(row(2))>w) return@project false
                out[0]=((1+row(0)/w)*width*.5).toFloat()
                out[1]=((1-row(1)/w)*height*.5).toFloat()
                true
            }, { image,box ->
                GL.glBindTexture(GL.GL_TEXTURE_2D,checkNotNull(textures[image]))
                quad.clear()
                for (j in 0..3) {
                    val x=(if (j%2==0) box.left else box.right)*2/width-1
                    val y=1-(if (j<2) box.top else box.bottom)*2/height
                    quad.put(x).put(y).put(0f)
                    repeat(4) { quad.put(1f) }
                    quad.put((j%2).toFloat()).put((j/2).toFloat())
                }
                quad.flip()
                draw(quad)
            }, diary)
        GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
    }
    fun release() = textures.evictAll()
}
