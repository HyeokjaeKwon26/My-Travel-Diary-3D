package com.traveler.feature.map.threed

import android.graphics.*
import android.opengl.GLES20 as GL
import android.opengl.GLUtils
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.Ecology
import com.traveler.feature.map.environment.LandscapeSymbols
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.*

/**
 * Terrain-following feet with camera-facing crowns. Project the root once, then
 * expand the silhouette in screen pixels. Neither pitch nor bearing can turn it
 * into a painted road marking. Shared by the view and the EGL encoder.
 */
internal class UprightGrove(private val scene: SceneGeometry, private val style: JourneyTheme) {
    private val symbols = LandscapeSymbols(style)
    private val board = style == JourneyTheme.REALM
    private val vertices = ByteBuffer.allocateDirect(MAX*12*36).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var texture = 0
    private var current: Ecology? = null
    private class Root(val p: Vec3, val index: Int, val width: Float, val tall: Boolean, val inherited: Boolean)
    private class Item {
        var x=0f; var y=0f; var depth=0f; var size=0f; var opacity=0f; var haze=0f; var index=0
        var tall=false
    }
    private val pool = Array(MAX) { Item() }
    private val visible = ArrayList<Item>(MAX)
    private val order = compareByDescending<Item> { it.depth }

    // 8x8 geography cells per block, independent of the moving imagery atlas.
    private val blocks = object : LinkedHashMap<Long,List<Root>>(96,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long,List<Root>>?) = size > 160
    }

    private fun block(layer: Ecology, z: Int, bx: Int, by: Int): List<Root> {
        val n=1 shl z
        val col=Math.floorMod(bx,n/8)
        val key=(z.toLong() shl 54) or (col.toLong() shl 27) or by.toLong()
        blocks[key]?.let { return it }
        val result=ArrayList<Root>(44)
        val seed = com.traveler.feature.map.environment.GeoSeed()
        for (iy in by*8 until by*8+8) for (ix in col*8 until col*8+8) {
            seed.locate(ix,iy,z)
            val hash=seed.code
            val v=(hash ushr 16) and 255
            val lon=(ix+seed.x)/n*360-180
            val lat=Math.toDegrees(atan(sinh(PI*(1-2*(iy+seed.y)/n))))
            val h=layer.at(lat,lon)
            if (h.cover<2) continue
            val cluster=seed.cluster
            val grove=h.cover in 2..5
            if (grove && cluster<-.48 && v and 3!=0) continue
            if (h.cover==9 && cluster<-.85) continue
            val index=symbols.sprite(h,v)
            if (index<0) continue
            val point=GeoPoint(lat,lon)
            val root=EarthGeometry.position(point,scene.surface(point)+3)
            val gain=when {
                grove -> 1.08+cluster*.125
                h.cover==9 -> .98
                h.elevation>1100 -> 1.12
                else -> .82
            }
            result.add(Root(root,index,((.70+(hash ushr 24)*.0022)*gain).toFloat(),grove || h.cover==9,seed.inherited))
        }
        blocks[key]=result
        return result
    }

    private fun atlas() {
        val id=IntArray(1)
        GL.glGenTextures(1,id,0)
        texture=id[0]
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        val b=Bitmap.createBitmap(1024,1024,Bitmap.Config.ARGB_8888)
        val c=Canvas(b)
        val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (i in 0 until symbols.count) {
            val x=(i%10)*100; val y=(i/10)*100
            c.drawBitmap(symbols.imageAt(i),null,Rect(x+3,y+3,x+97,y+97),ink)
        }
        ink.shader=RadialGradient(950f,950f,47f,0x98332518.toInt(),0x00332518,Shader.TileMode.CLAMP)
        c.drawCircle(950f,950f,47f,ink)
        GLUtils.texImage2D(GL.GL_TEXTURE_2D,0,b,0)
        b.recycle()
        val filter=if (style==JourneyTheme.PIXEL) GL.GL_NEAREST else GL.GL_LINEAR
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,filter)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,filter)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
    }

    private fun row(m: FloatArray,p: Vec3,i: Int) =
        m[i]*p.x+m[i+4]*p.y+m[i+8]*p.z+m[i+12]

    fun render(layer: Ecology, m: FloatArray, center: GeoPoint, eye: Vec3, distance: Double,
               width: Int, height: Int, draw: (FloatBuffer,Int)->Unit) {
        if (distance !in 0.000001..0.15 || abs(center.latitude)>84 || width<=0 || height<=0) return
        if (current !== layer) { blocks.clear(); current=layer }
        val lat=Math.toRadians(center.latitude)
        val circumference=2*PI*cos(lat)
        val aspect=width.toDouble()/height
        val short=min(width,height)
        val zoom=log2(circumference/(distance*min(1.0,aspect))*(if(board) 8.0 else 9.7)).coerceIn(5.0,23.0)
        val base=floor(zoom).toInt()
        val t=((zoom-base-.05)/.90).coerceIn(0.0,1.0)
        val fade=t*t*(3-2*t)
        val visibility=((.15-distance)/.085).coerceIn(0.0,1.0)
        visible.clear()
        val z = base+1
        if (visibility > .01) {
            val n=1 shl z
            val x=(center.longitude+180)/360*n
            val y=(1-asinh(tan(lat))/PI)*.5*n
            val span=distance*n/circumference
            val range=(span*(1.25+.78*max(1.0,aspect))+2).coerceAtMost(68.0)
            val screenScale=height*circumference/n/(2*tan(Math.toRadians(21.0)))
            for (by in max(0,floor((y-range)/8).toInt())..min(n/8-1,((y+range)/8).toInt())) {
                for (bx in floor((x-range)/8).toInt()..floor((x+range)/8).toInt()) {
                    for (root in block(layer,z,bx,by)) {
                        val strength = visibility * (if (root.inherited) 1.0 else fade)
                        if (strength < .015) continue
                        val p=root.p
                        val w=row(m,p,3)
                        if (w<distance*.22 || w>distance*2.55 || p.dot(eye)<=p.dot(p)) continue
                        val sx=row(m,p,0)/w
                        val sy=row(m,p,1)/w
                        if (abs(sx)>1.24 || sy !in -1.48..1.12) continue
                        val depth=(row(m,p,2)/w).toFloat()
                        if (depth !in -1f..1f || visible.size>=MAX) continue
                        val item=pool[visible.size]
                        item.x=sx.toFloat();item.y=sy.toFloat();item.depth=depth
                        val perspective=(screenScale/w/short*(if (root.inherited) 2.0-fade else 1.0)).coerceIn(.039,.174)
                        item.size=(perspective*short*root.width*(if(board) .77 else .70)).toFloat()
                        item.haze=((w/distance-1.02)*.55).coerceIn(0.0,.52).toFloat()
                        item.opacity=(strength*(1-item.haze)*((2.55-w/distance)*2).coerceIn(0.0,1.0)).toFloat()
                        item.index=root.index; item.tall=root.tall
                        visible.add(item)
                    }
                }
            }
        }
        if (visible.isEmpty()) return
        visible.sortWith(order)
        vertices.clear()
        for (i in visible) if(i.tall) {
            val u=i.size/width;val v=i.size/height
            quad(i.x-.49f*u,i.y+.13f*v,i.x+1.24f*u,i.y-.32f*v,i.depth,99,i.opacity*.78f,0f)
        }
        for (i in visible) {
            val u=i.size/width
            val v=i.size/height*(if(i.tall) 1.13f else 1f)
            quad(i.x-u,i.y+1.63f*v,i.x+u,i.y-.37f*v,i.depth,i.index,i.opacity,i.haze)
        }
        val count=vertices.position()/9
        vertices.flip()
        GL.glActiveTexture(GL.GL_TEXTURE0)
        if (texture==0) atlas() else GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glEnable(GL.GL_DEPTH_TEST)
        GL.glDepthMask(false)
        GL.glBlendFunc(GL.GL_ONE,GL.GL_ONE_MINUS_SRC_ALPHA)
        draw(vertices,count)
        GL.glDepthMask(true)
        GL.glBlendFunc(GL.GL_SRC_ALPHA,GL.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun quad(l: Float,t: Float,r: Float,b: Float,z: Float,index: Int,a: Float,haze: Float) {
        val x=(index%10)*100f;val y=(index/10)*100f
        for (j in 0..5) {
            val right=j==1 || j==4 || j==5
            val top=j<2 || j==4
            vertices.put(if(right) r else l).put(if(top) t else b).put(z-.0006f)
            vertices.put(1f).put(1f).put(haze).put(a)
            vertices.put((x+if(right) 97f else 3f)/1024).put((y+if(top) 3f else 97f)/1024)
        }
    }
    fun release() {
        if (texture!=0) GL.glDeleteTextures(1,intArrayOf(texture),0)
        texture=0;blocks.clear();current=null
    }
    companion object { private const val MAX=1152 }
}
