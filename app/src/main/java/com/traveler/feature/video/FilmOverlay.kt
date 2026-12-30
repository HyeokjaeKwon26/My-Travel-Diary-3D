package com.traveler.feature.video

import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import com.traveler.feature.map.renderer.PlaybackOverlayContent
import kotlin.math.*

/** Typography, photographic print and edge light, shared by Canvas and the GL surface. */
internal class FilmOverlay {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val serif = Typeface.create("serif", Typeface.NORMAL)
    private val sans = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val cream = 0xfff7f2e9.toInt()
    private val amber = 0xfff3b76b.toInt()
    private val navy = 0xff192638.toInt()
    private var edgeHeight = -1f
    private var edge: Shader? = null
    private val paper by lazy {
        val noise = java.util.Random(260L)
        val tile = Bitmap.createBitmap(IntArray(128*128) {
            if (noise.nextBoolean()) 0x06ffffff else 0x060e172a
        },128,128,Bitmap.Config.ARGB_8888)
        BitmapShader(tile,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT)
    }

    private fun fill(color: Int, alpha: Float = 1f): Paint {
        pen.shader = null
        pen.color = color
        pen.alpha = (Color.alpha(color)*alpha.coerceIn(0f,1f)).roundToInt()
        return pen
    }

    private fun title(c: Canvas, label: String, x: Float, y: Float, width: Float, size: Float,
                      alpha: Float, face: Typeface = sans, tracking: Float = .07f, color: Int = cream) {
        if (label.isBlank() || width <= 0 || alpha <= 0f) return
        text.typeface = face
        text.textSize = size
        text.color = color
        text.alpha = (255 * alpha.coerceIn(0f,1f)).toInt()
        text.letterSpacing = tracking
        text.fontFeatureSettings = "tnum"
        val measured = text.measureText(label)
        if (measured > width) text.textSize = max(size*.73f,size*width/measured)
        val fitted = TextUtils.ellipsize(label,text,width,TextUtils.TruncateAt.END)
        c.drawText(fitted,0,fitted.length,x,y,text)
    }

    fun draw(canvas: Canvas, width: Int, height: Int, shot: FilmShot, media: Bitmap?, previous: Bitmap?, flat: Boolean, region: String? = null, country: String? = null) {
        val u = min(width,height)/360f
        val w = width/u
        val h = height/u
        val wide = w > h
        val save = canvas.save()
        canvas.scale(u,u)
        val amount = if (media != null) shot.media else 0f
        if (flat) {
            fill(Color.WHITE).shader = paper
            canvas.drawRect(0f,0f,w,h,pen)
        }
        if (edgeHeight != h) {
            edgeHeight = h
            edge = LinearGradient(0f,h-127f,0f,h,intArrayOf(0x00152032,0x89152032.toInt(),0xed0b1628.toInt()),
                floatArrayOf(0f,.53f,1f),Shader.TileMode.CLAMP)
        }
        fill(Color.WHITE).shader = edge
        canvas.drawRect(0f,h-127f,w,h,pen)
        if (amount > 0 && media != null) {
            canvas.drawRect(0f,0f,w,h,fill(navy,amount*.35f))
            fun printImage(image: Bitmap, phase: Float, alpha: Float) {
                val base = 43f
                val safeHeight = h - base - 57f
                val fitted = PlaybackOverlayContent.printSize(image.width.toFloat()/image.height, w, safeHeight)
                val zoom = .976f + .024f*easeFilm(phase)
                val x = w*.5f
                val y = base + safeHeight*.5f
                val dx = fitted.width*zoom*.5f
                val dy = fitted.height*zoom*.5f
                val rect = RectF(x-dx,y-dy,x+dx,y+dy)
                val mat = if (shot.light.dark) 0xff242b3d.toInt() else cream
                for (i in 1..6) {
                    val r = 4f + i
                    canvas.drawRoundRect(rect.left-r,rect.top-r+3,rect.right+r,rect.bottom+r+3,
                        r*.45f,r*.45f,fill(navy,alpha*.041f))
                }
                canvas.drawRoundRect(rect.left-4,rect.top-4,rect.right+4,rect.bottom+4,2f,2f,fill(mat,alpha))
                canvas.drawBitmap(image,null,rect,fill(Color.WHITE,alpha))
            }
            if (previous != null && shot.crossfade < 1f) {
                printImage(previous,1f,1f-shot.crossfade)
                printImage(media,shot.mediaPhase,shot.crossfade)
            } else printImage(media,shot.mediaPhase,amount)
        }
        val bar = min(w - 24f, if (wide) 302f else 324f)
        val top = 12f
        canvas.drawRoundRect(12f,top,12f+bar,top+26,4f,4f,fill(0xff232a38.toInt(),.84f))
        val split = bar*.49f
        title(canvas,shot.date,22f,top+17,split-16f,10.5f,1f)
        canvas.drawRect(12+split,top+7,12.7f+split,top+19,fill(cream,.44f))
        title(canvas,shot.detail,22+split,top+17,bar-split-20,10.4f,1f,tracking=.035f)
        if (shot.detail.isNotEmpty()) {
            canvas.drawRect(16f,top+25,16f+(bar-8)*shot.progress,top+26.2f,fill(amber,.95f))
        }

        val reveal = easeFilm(shot.elapsed/.28f) * easeFilm((1f-shot.phase)/.072f)
        val titleWidth = w-36f
        val lower = h-43f+10f*amount
        val opacity = if (region != null) 1f else max(reveal, amount)
        val size = (if (wide) 25f else 22f) * (1f-.34f*amount)
        if (region != null && shot.photo == null && amount < .01f) {
            val detail = shot.title.takeUnless { it.isBlank() || it=="Stop" || it==region }
            // Keep place and itinerary on separate baselines, even on a portrait export.
            val y = h-35f
            val area = if (country.isNullOrBlank() || country==region || region.length>17) region else region+"   /   "+country
            if (detail != null) {
                canvas.drawRect(18f,y-43f,39f,y-41f,fill(amber))
                title(canvas,detail,47f,y-38f,titleWidth-33,13.4f,1f,sans,.025f)
            }
            title(canvas,area,17f,y,titleWidth,size,1f,Typeface.DEFAULT_BOLD,.014f)
        } else {
            canvas.drawRect(18f,lower-31f+11f*amount,18+32*opacity,lower-29.7f+11f*amount,fill(amber,opacity))
            val caption = if (region==null) shot.title else if (region==shot.title || shot.title=="Stop" ||
                shot.title.isBlank()) region else "$region  ·  ${shot.title}"
            title(canvas,caption,17f,lower+(1-opacity)*7f,titleWidth,size,opacity,serif,.012f)
        }
        canvas.restoreToCount(save)
    }

    fun credit(c: Canvas, width: Int, height: Int, relief: Boolean = false) {
        val u = min(width,height)/360f
        val label = "© OpenStreetMap contributors · Natural Earth" + if (relief) " · OpenFreeMap · © OpenMapTiles · GeoNames · MODIS / OpenGeoHub · Beck et al. · NOAA" else " · OpenFreeMap · © OpenMapTiles · GeoNames · NASA · NOAA"
        text.typeface = Typeface.DEFAULT
        text.textSize = 8f*u
        text.letterSpacing = .01f
        text.color = cream
        text.textSize *= min(1f,(width-28*u)/text.measureText(label))
        val w = text.measureText(label)
        val x = width - w - 13*u
        c.drawRoundRect(x-4*u,height-20*u,width-9*u,height-6*u,2*u,2*u,fill(navy,.69f))
        c.drawText(label,x,height-10*u,text)
    }
}
