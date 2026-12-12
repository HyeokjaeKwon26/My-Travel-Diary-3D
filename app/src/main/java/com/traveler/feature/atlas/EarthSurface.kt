package com.traveler.feature.atlas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import com.traveler.feature.map.environment.EnvironmentStore
import com.traveler.feature.map.environment.ReliefLight
import kotlinx.coroutines.*
import kotlin.math.*

internal class EarthSurface private constructor(private val image: Bitmap) {
    // Use the same inverse orthographic projection on Android 8–12 and on software canvases.
    private val pixels by lazy {
        IntArray(W*H).also { image.getPixels(it,0,W,0,0,W,H) }
    }
    fun hardware(): ((android.graphics.Canvas,EarthView,Float,Float) -> Unit)? =
        if (Build.VERSION.SDK_INT >= 33) runCatching { shader(image) }.getOrNull() else null

    suspend fun raster(view: EarthView, width: Int, height: Int): Bitmap {
        val output = IntArray(width*height)
        val data = pixels
        for (row in 0 until height) {
            currentCoroutineContext().ensureActive()
            val y = (1.0 - (row+.5)*2/height)/view.zoom
            for (col in 0 until width) {
                val x = ((col+.5)*2/width-1.0)/view.zoom
                val latitude: Double
                val longitude: Double
                var light = 1.0
                if (view.globe) {
                    val sq = 1.0-x*x-y*y
                    if (sq < 0) continue
                    val z = sqrt(sq)
                    latitude = Math.toDegrees(asin((view.sp*z+view.cp*y).coerceIn(-1.0,1.0)))
                    longitude = view.lon + Math.toDegrees(atan2(x, view.cp*z-view.sp*y))
                    light = (.51 + .5*z - .22*x + .18*y).coerceIn(.32,1.15)
                } else {
                    latitude = view.lat + 90*y
                    longitude = view.lon + 180*x
                    if (abs(latitude)>90) continue
                }
                val rgb = data[((90-latitude)*6).toInt().coerceIn(0,H-1)*W +
                    ((EarthView.wrap(longitude)+180)*6).toInt().coerceIn(0,W-1)]
                output[row*width+col] = shade(rgb,light)
            }
        }
        return Bitmap.createBitmap(output,width,height,Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val W = 2160
        private const val H = 1080
        private fun shade(rgb: Int, light: Double): Int {
            val r = ((rgb shr 16 and 255)*light).toInt().coerceIn(0,255)
            val g = ((rgb shr 8 and 255)*light).toInt().coerceIn(0,255)
            val b = ((rgb and 255)*light).toInt().coerceIn(0,255)
            return -0x1000000 or (r shl 16) or (g shl 8) or b
        }
        private var cached = java.lang.ref.WeakReference<EarthSurface>(null)
        @Synchronized fun make(context: Context): EarthSurface {
            cached.get()?.let { return it }
            val cover = EnvironmentStore.base(context)
            val relief = ReliefLight.get(context).Sampler()
            val palette = intArrayOf(0x0d3648,0x123f53,0x286557,0x347967,0x45806b,0x548669,
                0x819869,0xabb57d,0xb5aa76,0xc3986d,0xe3bf8a,0xd6e9e3)
            val bitmap = Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888)
            val line = IntArray(W)
            for (y in 0 until H) {
                val lat = 90-(y+.5)/6
                for (x in line.indices) {
                    val lon = (x+.5)/6-180
                    val c = cover.at(lat,lon).coerceIn(0,11)
                    val slope = relief.light((x+.5)/W,lat,false)
                    val coast = c > 1 && (cover.at(lat,lon+.19)==1 || cover.at(lat+.19,lon)==1)
                    line[x] = shade(if (coast) 0xb9cd98 else palette[c],
                        (1.0 + slope/(if (c < 2) 270.0 else 106.0)).coerceIn(.47,1.45))
                }
                bitmap.setPixels(line,0,W,0,y,W,1)
            }
            return EarthSurface(bitmap).also { cached = java.lang.ref.WeakReference(it) }
        }

        @RequiresApi(33)
        private fun shader(bitmap: Bitmap): (android.graphics.Canvas,EarthView,Float,Float) -> Unit {
            val globe = RuntimeShader("""
                uniform shader earth;
                uniform float2 size;
                uniform float4 eye;
                uniform float2 pole;
                half4 main(float2 p) {
                    float2 xy = (2.0 * p / size - 1.0) * float2(1.0,-1.0) / eye.z;
                    float latitude;
                    float longitude;
                    float light = 1.0;
                    if (eye.w > 0.5) {
                        float sq = 1.0 - dot(xy,xy);
                        if (sq < 0.0) return half4(0.0);
                        float z = sqrt(sq);
                        latitude = asin(clamp(pole.y*z + pole.x*xy.y,-1.0,1.0))*57.2957795;
                        longitude = eye.x + atan(xy.x, pole.x*z-pole.y*xy.y)*57.2957795;
                        light = clamp(0.51 + 0.50*z - 0.22*xy.x + 0.18*xy.y,0.32,1.15);
                    } else {
                        latitude = eye.y + 90.0*xy.y;
                        if (abs(latitude) > 90.0) return half4(0.0);
                        longitude = eye.x + 180.0*xy.x;
                    }
                    half4 color = earth.eval(float2((longitude+180.0)*6.0,(90.0-latitude)*6.0));
                    return half4(color.rgb*light,1.0);
                }
            """.trimIndent())
            val texture = BitmapShader(bitmap,Shader.TileMode.REPEAT,Shader.TileMode.CLAMP)
            texture.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            globe.setInputShader("earth",texture)
            val paint = Paint().apply { shader = globe }
            return { canvas,view,w,h ->
                globe.setFloatUniform("size",w,h)
                globe.setFloatUniform("eye",view.lon.toFloat(),view.lat.toFloat(),view.zoom.toFloat(),if (view.globe) 1f else 0f)
                globe.setFloatUniform("pole",view.cp.toFloat(),view.sp.toFloat())
                canvas.drawRect(0f,0f,w,h,paint)
            }
        }
    }
}
