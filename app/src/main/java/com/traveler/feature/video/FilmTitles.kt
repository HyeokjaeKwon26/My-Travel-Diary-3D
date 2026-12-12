package com.traveler.feature.video

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

/**
 * A pair of illustrated title sequences. Only the supplied text describes the trip.
 * All positions are in a 360-unit short edge coordinate system. This instance belongs
 * to one exporter; no shared bitmaps, random state or frame-to-frame integration.
 */
internal class FilmTitles {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val serif = Typeface.create("serif", Typeface.NORMAL)
    private val sans = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val fullDate = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
    private var cached: Composition? = null

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    private fun ease(value: Float): Float {
        val x = 1f - value.coerceIn(0f, 1f)
        return 1f - x * x * x
    }

    private fun dates(raw: String): String = runCatching {
        val parts = raw.split(" — ")
        val from = LocalDate.parse(parts.first())
        val to = LocalDate.parse(parts.last())
        when {
            from == to -> from.format(fullDate)
            from.year != to.year -> from.format(fullDate) + " – " + to.format(fullDate)
            from.month == to.month -> from.format(shortDate) +
                "–" + to.dayOfMonth + ", " + to.year
            else -> from.format(shortDate) + " – " + to.format(fullDate)
        }
    }.getOrDefault(raw).uppercase(Locale.US)

    private inner class Composition(
        val width: Int, val height: Int, val title: String, val subtitle: String,
        val stats: List<String>, val night: Boolean, val tagline: String
    ) {
        val detail = if (night) stats.joinToString("  ·  ").uppercase(Locale.US) else dates(subtitle)
        val scale = min(width, height) / 360f
        val w = width / scale
        val h = height / scale
        val wide = w > h
        val horizon = h * if (wide) .62f else .56f
        val hutX = w * if (wide) .68f else .54f
        val sunX = w * if (wide) .74f else .61f
        val hutY = horizon + if (wide) 21f else 32f
        val left = w * if (wide) .1f else .075f
        val textWidth = (w * if (wide) .66f else .85f).toInt()
        val titleY = h * (if (wide) .30f else .265f) - if (tagline.isBlank()) 0f else 12f
        val textColor = if (night) 0xfff3ece1.toInt() else 0xfffaf2e6.toInt()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = serif
            color = textColor
            letterSpacing = .035f
            setShadowLayer(4f, 0f, 1f, 0x35202938)
        }
        val titleLayout: StaticLayout
        val caption = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = sans
            textAlign = if (wide) Paint.Align.LEFT else Paint.Align.CENTER
            letterSpacing = .135f
            textSize = if (wide) 12f else 11.3f
            color = if (night) 0xffbacde1.toInt() else 0xffffefdc.toInt()
            fontFeatureSettings = "tnum"
        }
        val subPaint = TextPaint(caption).apply {
            color = textColor
            letterSpacing = .025f
            textSize = if (wide) 15f else 14f
            setShadowLayer(3f, 0f, 1f, 0x60202938)
        }
        val subLine = TextUtils.ellipsize(tagline, subPaint, textWidth.toFloat(), TextUtils.TruncateAt.END).toString()
        val ridges = (0..3).map { ridge(it) }
        val sky = LinearGradient(0f, 0f, 0f, horizon, if (night)
            intArrayOf(0xff070d1a.toInt(), 0xff122038.toInt(), 0xff284261.toInt())
            else intArrayOf(0xff24344b.toInt(), 0xff7d677b.toInt(), 0xfff2c48d.toInt()),
            floatArrayOf(0f, .59f, 1f), Shader.TileMode.CLAMP)
        val water = LinearGradient(0f, horizon, 0f, h, if (night)
            intArrayOf(0xff1d3652.toInt(), 0xff101f36.toInt(), 0xff050912.toInt())
            else intArrayOf(0xfff7ca99.toInt(), 0xffb78b78.toInt(), 0xff334358.toInt()),
            floatArrayOf(0f,.28f,1f), Shader.TileMode.CLAMP)

        init {
            val label = title.trim().replace(Regex("\\s+"), " ").ifEmpty { "My Travel Diary" }
            val limit = if (wide) 89f else 124f
            val maxLines = if (wide) 2 else 3
            fun layout(size: Float, text: String = label): StaticLayout {
                titlePaint.textSize = size
                return StaticLayout.Builder.obtain(text, 0, text.length, titlePaint, textWidth)
                    .setAlignment(if (wide) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false).setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
                    .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED).setLineSpacing(0f, 1.02f).build()
            }
            var size = if (wide) 43f else 38f
            var candidate = layout(size)
            while (size > 18f && (candidate.height > limit ||
                    candidate.getEllipsisCount(candidate.lineCount - 1) > 0)) {
                size -= 1f
                candidate = layout(size)
            }
            // Korean can break at any syllable. Prefer a balanced break between words.
            if (candidate.lineCount == 2 && label.length <= 100 && ' ' in label) {
                val originalSize = size
                while (size >= max(18f, originalSize - 3f)) {
                    titlePaint.textSize = size
                    val split = label.indices.filter { label[it] == ' ' }.minByOrNull {
                        max(titlePaint.measureText(label, 0, it), titlePaint.measureText(label, it+1, label.length))
                    } ?: break
                    val balanced = layout(size, label.replaceRange(split, split+1, "\n"))
                    if (balanced.lineCount == 2 && balanced.height <= limit && balanced.getEllipsisCount(1) == 0 &&
                        balanced.getLineStart(1) == split+1) {
                        candidate = balanced
                        break
                    }
                    size -= 1f
                }
                if (size < max(18f, originalSize - 3f)) titlePaint.textSize = originalSize
            }
            titleLayout = candidate
            if (caption.measureText(detail) > textWidth) caption.letterSpacing = .045f
            caption.textSize *= min(1f, (textWidth - 2f) / max(1f, caption.measureText(detail)))
        }

        // Four receding coastlines, cut from the same silhouettes at dawn and at night.
        private fun ridge(layer: Int): Path {
            val profile = when (layer) {
                0 -> floatArrayOf(.24f,.22f,.25f,.16f,.20f,.15f,.11f,.13f,.09f,.16f,.23f,.18f,.23f)
                1 -> floatArrayOf(.19f,.17f,.14f,.15f,.105f,.09f,.11f,.06f,.045f,.08f,.14f,.15f,.12f)
                2 -> floatArrayOf(.14f,.12f,.13f,.10f,.065f,.055f,.03f,.015f,-.02f,-.03f,-.04f,-.04f,-.04f)
                else -> floatArrayOf(-.12f,-.12f,-.12f,-.12f,-.12f,-.12f,-.08f,-.04f,.006f,.022f,.06f,.078f,.113f)
            }
            val shape = Path()
            val amp = if (wide) 161f else 307f
            shape.moveTo(-30f, horizon + 4f)
            for (i in -24..(w.toInt()+24)) {
                val t = (i / w).coerceIn(0f,.99999f) * (profile.size - 1)
                val j = t.toInt()
                val v = profile[j] + (profile[j + 1] - profile[j]) * smooth(t - j)
                val x = i + layer * 133f
                val grain = 1.65f*sin(x*.129f) + .77f*cos(x*.37f) + .5f*sin(x*1.93f) + .21f*cos(x*4.1f)
                shape.lineTo(i.toFloat(), min(horizon+1f,horizon - amp*v + grain))
            }
            shape.lineTo(w+30f, horizon+4f)
            shape.close()
            return shape
        }
    }

    private fun paint(color: Int, opacity: Float = 1f): Paint {
        ink.shader = null
        ink.style = Paint.Style.FILL
        ink.color = color
        ink.alpha = (Color.alpha(color) * opacity.coerceIn(0f,1f)).roundToInt()
        return ink
    }

    private fun line(c: Canvas, x: Float, y: Float, x2: Float, y2: Float, size: Float, color: Int, a: Float = 1f) {
        paint(color,a).strokeWidth = size
        c.drawLine(x,y,x2,y2,ink)
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int, a: Float) {
        if (a <= 0f) return
        paint(Color.WHITE,a).shader = RadialGradient(x,y,r,color,color and 0xffffff,Shader.TileMode.CLAMP)
        c.drawCircle(x,y,r,ink)
    }

    private fun sky(c: Canvas, s: Composition, time: Float) = with(s) {
        paint(Color.WHITE).shader = sky
        c.drawRect(-1f,-1f,w+1f,horizon+1f,ink)
        if (night) {
            val stars = ease(time / .6f)
            for (i in 1..113) {
                val x = ((i * 137.50776f) % 360f) * w / 360f
                val y = ((i * 79.7f + 22f*sin(i*3.019f)) % 360f) * horizon / 410f
                val quiet = if (y < horizon*.68f && (!wide || x < .7f*w)) .38f else 1f
                val shimmer = .64f+.25f*sin(i*9.1f+time*1.7f)
                c.drawCircle(x,y,if (i%11==0) .78f else .32f+(i%7)*.035f,
                    paint(0xffd8ecff.toInt(),quiet*stars*shimmer))
                if (i%11==0) glow(c,x,y,3f,0xffd4e9ff.toInt(),.17f*stars*quiet)
            }
            glow(c,sunX,horizon,119f,0xff6699ca.toInt(),.18f)
        } else {
            val sunrise = ease(time/.7f)
            val y = horizon - (if (wide) 22f else 30f) - 2.2f*sunrise
            glow(c,sunX,y,118f,0xffffc27d.toInt(),.30f+.32f*sunrise)
            glow(c,sunX,y,48f,0xffffdf9a.toInt(),.52f)
            c.drawCircle(sunX,y,if (wide) 12.5f else 14f,paint(0xfffff1c2.toInt()))
        }
        val saved = c.save()
        c.clipRect(0f,0f,w,horizon+.5f)
        val colors = if (night) NIGHT_RIDGES else DAWN_RIDGES
        for ((i, ridge) in ridges.withIndex()) {
            c.drawPath(ridge,paint(colors[i]))
            if (!night && i < 2) {
                val drift = time * 6f - i * 35f
                for (j in 0..3) {
                    val x = w * (.04f + j*.32f) + drift
                    val y = horizon - (if (wide) 10f else 19f) - (j%2)*5f + 7f*i
                    val save = c.save()
                    c.scale(1f,.083f,x,y)
                    glow(c,x,y,w*.35f,0xfff7e5cc.toInt(),.39f)
                    c.restoreToCount(save)
                }
            }
        }
        c.restoreToCount(saved)
        if (!night) {
            for (i in 0..2) {
                val x = w * (if (wide) .8f else .265f) + i*12f + time*5f
                val y = horizon*(if (wide) .63f else .79f) + (if (i==1) -5f else i*2f)
                val flap = 1.2f + sin(time*4f+i)*.65f
                path.rewind()
                path.moveTo(x-3.9f,y-flap)
                path.quadTo(x-1.4f,y-flap,x,y)
                path.quadTo(x+1.3f,y-flap,x+3.6f,y-flap)
                paint(0xff384454.toInt(),.84f).apply { style = Paint.Style.STROKE; strokeWidth = .64f }
                c.drawPath(path,ink)
            }
        }
    }

    private fun sea(c: Canvas, s: Composition, time: Float, light: Float) = with(s) {
        paint(Color.WHITE).shader = water
        c.drawRect(-1f,horizon,w+1f,h+1f,ink)
        val depth = h - horizon
        val skyColor = if (night) 0xff80abcc.toInt() else 0xffffe7ca.toInt()
        for (i in 0..350) {
            val q = ((i*109)%353)/353f
            val x = ((i*271)%359)*w/359f + sin(time*1.18f+i*.1f)*1.3f
            val y = horizon + depth*q*q
            val span = (1.5f+(i%9))*(.37f+q*1.3f)
            line(c,x,y,x+span,y,.22f+.46f*q,if (i%4==0) 0xff182d45.toInt() else skyColor,
                (.075f+.095f*(.5f+.5f*cos(i*7f+time*1.8f))))
        }
        val center = if (night) hutX + 6f else sunX
        val start = if (night) hutY else horizon
        val shine = if (night) 0xffffb957.toInt() else 0xffffefbe.toInt()
        val strength = if (night) light else .83f
        val save = c.save()
        c.clipRect(-1f,horizon,w+1f,h+1f)
        c.scale(.20f,1f,center,start)
        glow(c,center,start,depth*.86f,shine,strength*.27f)
        c.restoreToCount(save)
        for (i in 0 until 115) {
            val q = i/115f
            val y = start + (h - start)*q*q
            val x = center + sin(i*47.31f+time*1.56f)*(4f+q*14f)
            val len = (2f+7f*q)*(1.15f+.8f*sin(59f*i+time*2.1f))
            line(c,x-len,y,x+len,y,.32f+q*.67f,shine,
                strength*(1-q)*(.65f+.31f*sin(16f*i+time*4f)))
        }
    }


    private fun weir(c: Canvas, s: Composition) = with(s) {
        val x = hutX
        val y = hutY
        val wood = if (night) 0xff04070e.toInt() else 0xff161c26.toInt()
        val edge = if (night) 0xff233347.toInt() else 0xff775956.toInt()
        // Perspective spacing, paired crossbars and their broken reflections.
        fun fence(side: Int, endX: Float, endY: Float, count: Int) {
            val startX = x + side * 10f
            var prevX = startX
            var prevY = y
            for (i in 0..count) {
                val t = i.toFloat() / count
                val q = t * (.4f + .6f * t)
                val px = startX + (endX - startX) * q
                val py = y + 3f + (endY - y - 3f) * q
                val height = (8f + 25f * q) * (1f + .1f * sin(i * 2.7f))
                val lean = sin(i * 4.31f) * height * .09f
                val thickness = .85f + 2.3f * q
                line(c,px,py,px-lean,py+height*.63f,thickness,wood,.43f)
                line(c,px-lean+.7f,py+height*.71f,px-lean*1.4f,py+height*.92f,thickness,wood,.23f)
                line(c,px-2f-q*4f,py,px+3f+q*5f,py,.6f,wood,.6f)
                line(c,px,py,px+lean,py-height,thickness,wood)
                val railY = py - (6f + 17f * q)
                if (i > 0) {
                    line(c,prevX,prevY,px,railY,.65f+q,wood)
                    line(c,prevX,prevY+3f+q*6f,px,railY+3f+q*6f,.48f+.6f*q,wood,.95f)
                    if (i % 4 == 1) line(c,prevX,prevY,px,py,thickness*.72f,wood)
                }
                prevX = px
                prevY = railY
            }
        }
        fence(-1, if (wide) .22f*w else -.08f*w, h*if (wide) .966f else .885f, if (wide) 31 else 25)
        fence(1, 1.09f*w, h*if (wide) .92f else .81f, 23)
        c.drawOval(x-23f,y-1f,x+23f,y+6f,paint(wood,.52f))
        for (i in 0..18) {
            val a = PI.toFloat() * i / 18
            val px = x + 22f * cos(a)
            val py = y + sin(a)*5f
            line(c,px,py,px,py-10f+sin(i*19f),1f,wood)
            line(c,px,py,px,py+10f,1.2f,wood,.26f)
        }
        paint(wood).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f }
        c.drawArc(x-22f,y-13f,x+22f,y-3f,0f,180f,false,ink)
        for (i in -2..2) {
            val px = x + i*7.5f
            line(c,px,y+1f,px,y-15f,1.9f,wood)
            line(c,px,y+1f,px+.2f,y+16f,1.9f,wood,.29f)
        }
        c.drawRect(x-19f,y-14f,x+19f,y-11f,paint(wood))
        c.drawRect(x-12f,y-26f,x+12f,y-13f,paint(wood))
        path.rewind()
        path.moveTo(x-18f,y-24f)
        path.quadTo(x-11f,y-26f,x-3f,y-35f)
        path.lineTo(x+5f,y-35f)
        path.quadTo(x+11f,y-27f,x+18f,y-24f)
        path.close()
        c.drawPath(path,paint(wood))
        line(c,x-18f,y-24f,x+18f,y-24f,1f,edge,.65f)
        line(c,x+5f,y-35f,x+17f,y-24f,.65f,edge)
        for (i in -2..2) {
            val px = x + i * 4.4f
            line(c,px,y-23f,px,y-14f,.6f,edge,.47f)
        }
        c.drawRect(x+4f,y-22f,x+8f,y-16f,paint(edge))
    }

    private fun lantern(c: Canvas, s: Composition, amount: Float) {
        val x = s.hutX + 6f
        val y = s.hutY - 19f
        glow(c,x,y,26f,0xffff9036.toInt(),amount*.39f)
        glow(c,x,y,10f,0xffffb957.toInt(),amount*.77f)
        c.drawRect(x-2f,y-3f,x+2f,y+3f,paint(0xffffe5a7.toInt(),amount))
        line(c,x,y-3f,x,y+3f,.46f,0xff99522a.toInt(),amount)
    }

    private fun lettering(c: Canvas, s: Composition, time: Float) = with(s) {
        val reveal = if (night) ease((time-.65f)/.6f) else ease((time-.35f)/.65f)
        if (reveal <= 0f) return@with
        val save = c.save()
        val offset = if (night) 0f else (1f-reveal)*10f
        c.translate(left,titleY-titleLayout.height*.5f+offset)
        titlePaint.alpha = (255f*reveal).roundToInt()
        titleLayout.draw(c)
        c.restoreToCount(save)
        val sub = if (night) ease((time-.95f)/.5f) else ease((time-.6f)/.55f)
        if (sub <= 0f) return@with
        var y = titleY + titleLayout.height*.5f + 8f
        val x = if (wide) left else w*.5f
        if (subLine.isNotBlank()) {
            subPaint.alpha = (255f*sub).roundToInt()
            c.drawText(subLine, x, y+10f, subPaint)
            y += 23f
        }
        val span = sub * if (wide) 64f else 48f
        val start = if (wide) x else x-span*.5f
        line(c,start,y,start+span,y,.9f,textColor,.53f*sub)
        caption.alpha = (255f*sub).roundToInt()
        c.drawText(detail,x,y+20f,caption)
    }

    fun draw(
        canvas: Canvas, width: Int, height: Int, title: String, subtitle: String,
        stats: List<String>, ending: Boolean, seconds: Float, alpha: Float, tagline: String = ""
    ) {
        if (alpha <= 0f || width <= 0 || height <= 0) return
        val s = cached?.takeIf {
            it.width == width && it.height == height && it.title == title &&
                it.subtitle == subtitle && it.stats == stats && it.night == ending && it.tagline == tagline
        } ?: Composition(width,height,title,subtitle,stats.toList(),ending,tagline).also { cached = it }
        val layer = if (alpha >= 1f) canvas.save() else canvas.saveLayerAlpha(
            0f,0f,width.toFloat(),height.toFloat(),(255f*alpha).roundToInt())
        try {
            canvas.scale(s.scale,s.scale)
            val zoom = if (ending) 1.04f-.04f*ease(seconds/2.5f) else 1f+.04f*ease(seconds/2f)
            val light = if (ending) ease((seconds-.35f)/.55f) else 0f
            val scene = canvas.save()
            canvas.scale(zoom,zoom,s.w*.5f,s.horizon)
            sky(canvas,s,seconds)
            sea(canvas,s,seconds,light)
            weir(canvas,s)
            canvas.restoreToCount(scene)
            lettering(canvas,s,seconds)
            if (ending) {
                val dark = smooth((seconds-2.1f)/.28f)
                canvas.drawRect(-1f,-1f,s.w+1f,s.h+1f,paint(0xff04070e.toInt(),dark))
                canvas.scale(zoom,zoom,s.w*.5f,s.horizon)
                lantern(canvas,s,light*(1f-smooth((seconds-2.32f)/.16f)))
            }
        } finally {
            canvas.restoreToCount(layer)
        }
    }

    private companion object {
        val DAWN_RIDGES = intArrayOf(0xffb39187.toInt(), 0xff816f79.toInt(), 0xff4b5b6e.toInt(), 0xff2b3646.toInt())
        val NIGHT_RIDGES = intArrayOf(0xff1c314e.toInt(), 0xff12233b.toInt(), 0xff0b1424.toInt(), 0xff060c16.toInt())
    }
}
