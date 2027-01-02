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
    // One streaming buffer for the whole pass. Preserve independent texture sampling,
    // strip order, exact clip coordinates and premultiplied alpha for every glyph run.
    private val ids = IntArray(MapLettering.MAX_LABELS)
    private val vertices = FloatArray(ids.size * 4 * 5)
    private val quads = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun vertex(i: Int, x: Float, y: Float, s: Float, t: Float) {
        vertices[i]=x
        vertices[i+1]=y
        vertices[i+2]=type.opacity
        vertices[i+3]=s
        vertices[i+4]=t
    }
    // Generating/deleting one texture for every new town serializes some GL drivers.
    // Keep a fixed pool in this context. LRU capacity exceeds the largest label batch,
    // so a later miss cannot overwrite an earlier quad waiting to be submitted.
    private val pool = IntArray(maxOf(32, MapLettering.MAX_LABELS))
    private val textures = LinkedHashMap<Bitmap,Int>(pool.size*2,.75f,true)
    private fun texture(image: Bitmap): Int {
        textures[image]?.let { return it }
        if (pool[0] == 0) GL.glGenTextures(pool.size,pool,0)
        val fresh = textures.size < pool.size
        val id = if (fresh) pool[textures.size] else {
            val oldest = textures.entries.iterator()
            val slot = oldest.next().value
            oldest.remove()
            slot
        }
        GL.glBindTexture(GL.GL_TEXTURE_2D,id)
        GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,image,0)
        if (fresh) {
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        }
        textures[image] = id
        return id
    }
    // A scene owns immutable terrain. Cache only world anchors, never visibility
    // or screen coordinates. A collision can only trigger a fresh projection.
    private val points = arrayOfNulls<GeoPoint>(1024)
    private val positions = arrayOfNulls<Vec3>(points.size)
    private fun anchor(point: GeoPoint): Vec3 {
        val slot = System.identityHashCode(point) and (points.size - 1)
        if (points[slot] === point) return checkNotNull(positions[slot])
        val world = EarthGeometry.position(point,scene.surface(point))
        positions[slot] = world
        points[slot] = point
        return world
    }
    fun render(width: Int,height: Int,center: GeoPoint,distance: Double,state: TravelPlaybackState?,
               moving: Vec3?,eye: Vec3,m: FloatArray,film: Boolean,diary: com.traveler.feature.map.DiaryJourney?,
               sourceFootprint: com.traveler.feature.map.SourceFootprint?, draw: (FloatBuffer,IntArray,Int)->Unit) {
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
            labelInSight(anchor(point),eye,scene::ground)
        }
        type.sourceFootprint = sourceFootprint
        var count = 0
        type.layout(width,height,scene.model,state,center,radius,longitudeRadius,film,style.styled,
            project@{ point,out ->
                val p=if (point===state?.currentPosition && moving!=null) moving
                    else anchor(point)
                if (p.dot(eye)<=p.dot(p)) return@project false
                fun row(i: Int) = m[i]*p.x+m[i+4]*p.y+m[i+8]*p.z+m[i+12]
                val w=row(3)
                if (w<=0 || abs(row(2))>w) return@project false
                out[0]=((1+row(0)/w)*width*.5).toFloat()
                out[1]=((1-row(1)/w)*height*.5).toFloat()
                true
            }, { image,box ->
                // Upload misses before the first draw so texture creation never
                // interrupts a series of draws already in flight.
                val i = count * 20
                ids[count++] = texture(image)
                val l=box.left*2/width-1
                val r=box.right*2/width-1
                val t=1-box.top*2/height
                val b=1-box.bottom*2/height
                vertex(i,l,t,0f,0f)
                vertex(i+5,r,t,1f,0f)
                vertex(i+10,l,b,0f,1f)
                vertex(i+15,r,b,1f,1f)
            }, diary)
        if (count != 0) {
            quads.clear()
            quads.put(vertices,0,count*20)
            quads.flip()
            draw(quads,ids,count)
        }
        GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
    }
    fun release() {
        if (pool[0] != 0) GL.glDeleteTextures(pool.size,pool,0)
        pool.fill(0)
        textures.clear()
    }
}
