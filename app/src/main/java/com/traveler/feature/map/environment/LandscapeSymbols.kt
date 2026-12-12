package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.JourneyTheme
import kotlin.math.*
import kotlin.random.Random

/** These are area textures, never named places. One small raster per motif and
 * variation, generated on first use. No geometry allocation during playback. */
internal class LandscapeSymbols(private val theme: JourneyTheme) {
    private enum class Art {
        PINE, FIR, LEAF, BLOOM, MAPLE, GOLD, WINTER, PALM, BRUSH, GRASS, STRAW,
        GREEN_FIELD, RIPE_FIELD, STUBBLE, CITY, ROOFS, FROST_TOWN, DUNE, STONE,
        RIDGE, SNOWCAP, REEDS, ICE
    }
    private val pixel = theme == JourneyTheme.PIXEL
    private val scroll = theme == JourneyTheme.SCROLL
    private val mini = theme == JourneyTheme.MINI
    private val atlas = theme == JourneyTheme.ATLAS
    private val cache = arrayOfNulls<Bitmap>(Art.entries.size*4)
    private val stamp = Paint().apply { isFilterBitmap = !pixel }
    private val bounds = RectF()

    fun sprite(h: Habitat, v: Int): Int {
        val roll = v shr 2
        val snow = h.snowy || h.cover == 11
        val dry = h.dry || h.season == Season.DRY
        val art = when {
            h.cover == 9 -> when {
                roll < 29 -> return -1
                snow -> Art.FROST_TOWN
                roll < 44 -> Art.ROOFS
                else -> Art.CITY
            }
            h.cover == 8 -> when {
                roll < 15 -> return -1
                snow -> Art.ICE
                h.season == Season.WINTER -> Art.STUBBLE
                dry || h.season == Season.AUTUMN -> Art.RIPE_FIELD
                else -> Art.GREEN_FIELD
            }
            h.elevation >= 1100 && roll < (h.elevation/100).coerceAtMost(33) ->
                if (snow || h.elevation > 3900) Art.SNOWCAP else Art.RIDGE
            h.cover == 11 -> if (roll < 32) return -1 else Art.ICE
            h.cover in 2..5 || h.cover == 13 -> when {
                roll < 15 -> return -1
                snow -> if (h.cover == 4 && roll < 27) Art.WINTER else Art.FIR
                h.cover == 2 -> Art.PINE
                h.tropical || h.cover == 13 -> if (roll < 27) Art.PALM else Art.LEAF
                h.cover == 3 -> Art.LEAF
                h.cover == 5 && roll < 25 -> Art.PINE
                h.season == Season.SPRING && roll > 52 -> Art.BLOOM
                h.season == Season.AUTUMN -> if (roll < 38) Art.GOLD else Art.MAPLE
                h.season == Season.WINTER -> Art.WINTER
                else -> Art.LEAF
            }
            roll < 26 -> return -1
            snow -> Art.ICE
            h.cover == 10 -> if (dry && roll < 55) Art.DUNE else Art.STONE
            h.cover == 12 -> Art.REEDS
            h.cover == 14 -> if (roll < 40) Art.STONE else Art.STRAW
            h.cover == 6 && roll > 43 -> Art.BRUSH
            dry || h.season == Season.AUTUMN || h.season == Season.WINTER -> Art.STRAW
            else -> Art.GRASS
        }
        return art.ordinal*4 + (v and 3)
    }

    fun imageAt(index: Int): Bitmap = cache[index] ?: render(Art.entries[index/4],index%4).also { cache[index]=it }
    val count get() = cache.size

    fun draw(c: Canvas, h: Habitat, v: Int, x: Float, y: Float, size: Float) {
        val index = sprite(h,v)
        if (index<0) return
        val art = Art.entries[index/4]
        val snow = h.snowy || h.cover == 11
        val image = imageAt(index)
        val radius = size * when (art) {
            Art.RIDGE, Art.SNOWCAP -> .71f
            Art.ICE, Art.STRAW, Art.GRASS, Art.STONE -> .37f
            Art.CITY, Art.ROOFS, Art.FROST_TOWN -> .46f
            else -> .5f
        }
        bounds.set(x-radius, y-radius, x+radius, y+radius)
        c.drawBitmap(image, null, bounds, stamp)
        if (h.cover == 9 && v and 3 != 2) {
            val streetTree = when {
                snow -> Art.FIR
                h.tropical -> Art.PALM
                h.season == Season.SPRING -> Art.BLOOM
                h.season == Season.AUTUMN -> if (v and 1 == 0) Art.GOLD else Art.MAPLE
                h.season == Season.WINTER -> Art.WINTER
                else -> Art.LEAF
            }
            val key = streetTree.ordinal*4 + 2
            val tree = cache[key] ?: render(streetTree,2).also { cache[key] = it }
            val u = x + (if (v and 1 == 0) -.69f else .7f)*radius
            val w = radius*.53f
            bounds.set(u-w, y-.28f*radius, u+w, y+.78f*radius)
            c.drawBitmap(tree, null, bounds, stamp)
        }
    }

    private val brush = Paint().apply {
        isAntiAlias = !pixel
        strokeJoin = if (pixel) Paint.Join.MITER else Paint.Join.ROUND
        strokeCap = if (pixel) Paint.Cap.SQUARE else Paint.Cap.ROUND
    }
    private val path = Path()
    private lateinit var canvas: Canvas
    private lateinit var random: Random
    private val ink = when (theme) {
        JourneyTheme.SCROLL -> 0x422f23
        JourneyTheme.PIXEL -> 0x32254d
        JourneyTheme.MINI -> 0x61402c
        else -> 0x214940
    }
    private val cream = if (scroll) 0xffebba else 0xfff6d7
    private val weight = when { pixel -> 2.3f; scroll -> 1.65f; mini -> .95f; else -> 1.35f }

    private fun paint(rgb: Int, alpha: Int, stroke: Float = 0f): Paint {
        brush.color = rgb or -0x1000000
        brush.alpha = alpha
        brush.style = if (stroke == 0f) Paint.Style.FILL else Paint.Style.STROKE
        brush.strokeWidth = if (pixel) max(2f,stroke) else stroke
        return brush
    }
    private fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Int, a: Int = 255) {
        canvas.drawOval(x-rx,y-ry,x+rx,y+ry,paint(color,a))
    }
    private fun polygon(color: Int, vararg p: Float, a: Int = 255, edge: Boolean = false) {
        path.rewind()
        path.moveTo(p[0],p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i],p[i+1])
        path.close()
        canvas.drawPath(path,paint(color,a))
        if (edge) canvas.drawPath(path,paint(ink,if (mini) 96 else 214,weight))
    }
    private fun line(color: Int, width: Float, vararg p: Float, a: Int = 255) {
        path.rewind()
        path.moveTo(p[0],p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i],p[i+1])
        canvas.drawPath(path,paint(color,a,width))
    }
    private fun shadow(x: Float, y: Float, w: Float) {
        if (mini || theme == JourneyTheme.REALM) oval(x+4,y+1,w+3,5f,ink,28)
        oval(x+2,y,w,if (scroll) 1.6f else 3.6f,ink,if (mini) 86 else 51)
        if (scroll || atlas) line(ink,1f,x-w-2,y+1,x+2,y+2,x+w,y,a=128)
    }
    private fun render(art: Art, variant: Int): Bitmap {
        val n = if (pixel) 32 else 88
        val b = Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888)
        canvas = Canvas(b)
        canvas.scale(n/64f,n/64f)
        random = Random(713*art.ordinal + variant)
        if (theme == JourneyTheme.REALM && RealmArt.draw(canvas,art.name,variant)) return b
        val left = variant and 1 == 0
        when (art) {
            Art.PINE, Art.FIR, Art.LEAF, Art.BLOOM, Art.MAPLE, Art.GOLD, Art.WINTER -> {
                if (variant != 2) tree(art, if (left) 47f else 17f, 44f, .62f)
                tree(art, if (left) 25f else 36f, 52f, if (variant == 3) .86f else 1f)
                if (variant == 0) tree(if (art == Art.BLOOM) Art.LEAF else art, 45f,55f,.5f)
            }
            Art.PALM -> {
                if (variant != 3) palm(45f,46f,.65f,1f)
                palm(if (left) 23f else 34f,55f,1f,if (left) 1f else -1f)
            }
            Art.CITY, Art.ROOFS, Art.FROST_TOWN -> {
                val frost = art == Art.FROST_TOWN
                val tall = art == Art.CITY || (frost && left)
                shadow(31f,50f,23f)
                house(18f,41f,if (tall) 19f else 11f,frost,variant)
                house(37f,42f,if (tall) 25f+variant*2 else 14f,frost,variant+1)
                if (variant != 2) house(if (left) 26f else 44f,53f,11f,frost,variant+2)
            }
            Art.RIDGE, Art.SNOWCAP -> {
                peak(if (left) 42f else 24f,42f,.68f,art == Art.SNOWCAP)
                peak(if (left) 26f else 36f,51f,1f,art == Art.SNOWCAP)
            }
            Art.GREEN_FIELD, Art.RIPE_FIELD, Art.STUBBLE -> field(art,left)
            Art.DUNE -> {
                val sand = if (scroll) 0xbe925c else 0xe39846
                for (i in 0..1) {
                    val base = 32f+i*11
                    val crest = if ((i==0) == left) 22f else 41f
                    path.rewind()
                    path.moveTo(5f,base+4)
                    path.quadTo(18f,base+1,crest,base-10)
                    path.quadTo(crest+8,base-5,59f,base)
                    path.quadTo(30f,base+6,5f,base+4)
                    canvas.drawPath(path,paint(sand,176))
                    polygon(cream,5f,base+4,crest,base-10,crest-4,base-4,a=220)
                    line(ink,weight,crest,base-10,crest+6,base-6,57f,base,a=156)
                }
            }
            Art.STONE, Art.ICE -> {
                val ice = art == Art.ICE
                for (i in 0..2) {
                    val x = 15f+i*15
                    val y = 32f+random.nextInt(-7,8)
                    val h = if (ice) 3f else random.nextInt(5,13).toFloat()
                    polygon(if (ice) 0x87b4ba else 0x9d765b,x-9,y+3,x-3,y-h,x+4,y-h+1,x+8,y+2,x,y+5,a=179)
                    polygon(cream,x-9,y+3,x-3,y-h,x+4,y-h+1,x-1,y,a=225)
                }
            }
            else -> grass(art,variant)
        }
        if (mini || atlas || scroll) finish(b)
        return b
    }

    // Shade the model from the upper left. On paper use transparent pigment,
    // with broken flecks at dry edges and more saturation in the interior.
    private val pixels = IntArray(88*88)
    private fun finish(b: Bitmap) {
        val n = b.width
        b.getPixels(pixels,0,n,0,0,n,n)
        for (i in 0 until n*n) {
            val rgb = pixels[i]
            val alpha = rgb ushr 24
            if (alpha == 0) continue
            val x = i % n
            val y = i / n
            if (mini) {
                val gain = (n-x-y)*2/3
                pixels[i] = (rgb and -0x1000000) or
                    (mix(rgb,if (gain >= 0) 0xfff9cf else 0x512b33,abs(gain)) and 0xffffff)
            } else {
                val loss = if (scroll) random.nextInt(0,48) else random.nextInt(0,31)
                val pigment = if (scroll) mix(rgb,ink,random.nextInt(0,24)) else rgb
                pixels[i] = ((alpha*(255-loss)/255) shl 24) or (pigment and 0xffffff)
            }
        }
        b.setPixels(pixels,0,n,0,0,n,n)
    }

    private fun tree(art: Art, x: Float, y: Float, s: Float) {
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(s,s)
        shadow(0f,0f,12f)
        val bend = if (scroll) random.nextInt(-6,7).toFloat() else 0f
        line(ink,if (mini) 4.5f else 3f,0f,0f,bend,-15f,0f,-30f)
        val hue = when (art) {
            Art.PINE, Art.FIR -> if (pixel) 0x158366 else 0x287658
            Art.BLOOM -> 0xf28a9d
            Art.GOLD -> 0xf6b125
            Art.MAPLE -> if (pixel) 0xf34d27 else 0xd9552c
            else -> if (mini) 0x57ac45 else 0x499944
        }
        val mid = if (scroll) mix(hue,0x595338,115) else hue
        val dark = mix(mid,ink,if (pixel) 145 else 110)
        val lit = mix(mid,if (art == Art.LEAF) 0xf9f060 else cream,if (scroll) 95 else 130)
        if (scroll && (art == Art.PINE || art == Art.FIR)) {
            line(ink,2.4f,0f,0f,-4f,-13f,3f,-23f,0f,-32f,5f,-41f)
            for (i in 0..3) {
                val u = if (i%2==0) -9f else 9f
                val v = -14f-7*i
                line(ink,1.65f,0f,v+3,u,v+1,u+3,v-4)
                for (j in -2..2) {
                    val rx = u+j*3.5f
                    val ry = v-4+random.nextInt(-2,2)
                    oval(rx,ry,5f,3.5f,dark,205)
                    oval(rx-1,ry-1,4.5f,2.2f,if (art == Art.FIR) cream else lit,180)
                    line(ink,1f,rx-2,ry+1,rx+2,ry-2,a=178)
                }
            }
        } else if (art == Art.PINE || art == Art.FIR) {
            for (i in 0..2) {
                val w = 15f-3*i
                val base = -8f-9*i
                val top = base-19f
                polygon(dark,0f,top,-w,base,-4f,base-1,0f,base+1,w,base-1,edge=true)
                polygon(mid,0f,top+1,-w+2,base-1,-2f,base-5,4f,base-3)
                polygon(if (art == Art.FIR) 0xf8ffff else lit,
                    0f,top,-w*.81f,base-4,-3f,base-7,1f,base-5,4f,base-8,w*.72f,base-5)
                if (scroll || atlas) line(ink,1f,0f,top+3,-w+1,base-2,a=173)
            }
        } else {
            for (i in -1..1) {
                val u = i*11f
                line(ink,2.2f,bend,-13f,u,-24f,u*1.13f,-33f)
                if (art == Art.WINTER) {
                    line(ink,1.45f,u,-25f,u-6,-30f,u-8,-36f)
                    line(ink,1.4f,u,-30f,u+6,-37f)
                    line(0xf4ffff,2.8f,u-6,-31f,u-2,-28f,a=225)
                }
            }
            if (art != Art.WINTER) {
                val rx = if (scroll) 10f else 11f
                val ry = if (scroll) 6f else 10f
                for (pass in 0..1) for (i in 0..3) {
                    val u = when (i) { 0 -> 0f; 1 -> 8f; 2 -> -8f; else -> -1f }
                    val v = when (i) { 0 -> -19f; 1 -> -26f; 2 -> -27f; else -> -35f }
                    if (pass == 0) oval(u,v,rx+weight,ry+weight,if (mini) dark else ink,224)
                    else {
                        oval(u,v,rx,ry,dark)
                        oval(u-1.5f,v-2,rx*.86f,ry*.8f,mid)
                        oval(u-4,v-4,rx*.55f,ry*.46f,lit,if (mini) 240 else 178)
                    }
                }
                repeat(if (mini) 6 else 22) {
                    val u = random.nextInt(-15,16).toFloat()
                    val v = random.nextInt(-34,-17).toFloat()
                    val color = if (it%3 == 0) dark else if (art == Art.BLOOM) cream else lit
                    oval(u,v,if (pixel) 1.6f else 1.35f,if (scroll) .8f else 1.4f,color,214)
                }
                if (scroll) line(ink,1.3f,0f,-6f,bend,-19f,-11f,-26f,a=200)
            }
        }
        canvas.restore()
    }

    private fun palm(x: Float, y: Float, s: Float, dir: Float) {
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(s*dir,s)
        shadow(0f,0f,11f)
        line(ink,4f,0f,0f,4f,-17f,2f,-32f)
        line(0xd5a261,1.6f,-1f,-2f,3f,-17f,1f,-32f)
        canvas.translate(2f,-32f)
        for (i in -2..2) {
            canvas.save()
            canvas.rotate(i*41f)
            polygon(if (scroll) 0x59744c else 0x24895d,0f,0f,-4f,-9f,-2f,-15f,5f,-20f,2f,-13f,4f,-9f,edge=true)
            line(0xc1d961,1.65f,0f,-2f,-1f,-11f,3f,-18f)
            canvas.restore()
        }
        oval(1f,0f,3f,3f,ink)
        canvas.restore()
    }

    private fun house(x: Float, y: Float, h: Float, frost: Boolean, v: Int) {
        val high = h > 16f && !scroll
        val roof = when {
            frost -> 0xebffff
            scroll -> 0x505049
            v%3 == 0 -> 0x36777c
            pixel -> 0xd44b42
            else -> 0xb95537
        }
        val top = y-h
        val wall = if (high) 0xabbfc0 else cream
        polygon(wall,x-9,top,x+2,top+3,x+2,y+3,x-9,y,edge=true)
        polygon(mix(wall,ink,110),x+2,top+3,x+10,top,x+10,y,x+2,y+3,edge=true)
        if (high) {
            polygon(cream,x-9,top,x-1,top-4,x+10,top,x+2,top+3,edge=true)
            for (i in 0 until ((h-4)/5).toInt()) {
                val u = top+5+i*5
                line(ink,2f,x-7,u,x-1,u+1,a=194)
                line(cream,1.4f,x+5,u+1,x+8,u,a=202)
            }
        } else {
            val flare = if (scroll) 4f else 0f
            polygon(roof,x-12,top-flare,x-6,top-6,x+4,top-8,x+13,top-flare,x+2,top+4,edge=true)
            polygon(mix(roof,cream,89),x-12,top-flare,x-6,top-6,x+4,top-8,x-1,top-2)
            line(ink,3f,x-4,y-1,x-4,y-6)
            oval(x+6,y-5,1.65f,1.9f,cream)
        }
    }

    private fun peak(x: Float, y: Float, s: Float, snowy: Boolean) {
        canvas.save()
        canvas.translate(x,y)
        canvas.scale(s,s)
        val bright = if (scroll) 0xd4bc88 else if (mini) 0xd99968 else 0xb7bda4
        val shade = if (scroll) 0x69614b else if (pixel) 0x62517b else 0x6c7975
        val apex = if (scroll) -44f else -37f
        shadow(0f,0f,22f)
        polygon(bright,-25f,0f,-14f,-16f,-9f,-20f,-3f,apex,3f,apex+3,9f,-21f,15f,-16f,26f,0f,edge=true)
        polygon(shade,-3f,apex,3f,apex+3,9f,-21f,15f,-16f,26f,0f,8f,-2f,3f,-15f,0f,-11f)
        polygon(cream,-21f,-4f,-12f,-17f,-8f,-20f,-3f,apex+4,-5f,-16f,a=186)
        if (snowy) polygon(0xf5ffff,-11f,-19f,-3f,apex,3f,apex+3,10f,-19f,4f,-22f,1f,-17f,-4f,-24f)
        if (!mini) for (i in 0..4) {
            val u = 4f + i*3f
            line(ink,1.05f,u,-18f+i*2,u+5f,-5f,a=165)
        }
        if (scroll) {
            line(cream,3f,-22f,-4f,3f,-5f,17f,-3f,a=185)
            line(ink,.9f,-18f,3f,13f,3f,a=130)
        }
        canvas.restore()
    }

    private fun field(art: Art, left: Boolean) {
        canvas.save()
        if (left) { canvas.translate(64f,0f); canvas.scale(-1f,1f) }
        val crop = when (art) {
            Art.GREEN_FIELD -> 0x82ad45
            Art.RIPE_FIELD -> 0xe6992c
            else -> 0xb39871
        }
        polygon(crop,5f,35f,29f,16f,59f,26f,34f,47f,a=145)
        for (i in 0..5) {
            val u = 8f + 5*i
            val v = 34f + 2*i
            line(mix(crop,ink,86),if (scroll) 1.15f else 2.3f,u,v,u+22,v-17,a=197)
            line(cream,1.4f,u+2,v,u+24,v-17,a=196)
        }
        canvas.restore()
    }

    private fun grass(art: Art, variant: Int) {
        val dry = art == Art.STRAW
        val reed = art == Art.REEDS
        val color = if (dry) 0xaf7737 else if (scroll) 0x586444 else 0x457946
        for (i in 0..variant%2+1) {
            val x = 15f+i*14f
            val y = 31f+random.nextInt(-4,11)
            val h = if (reed) 19f else random.nextInt(7,15).toFloat()
            if (art == Art.BRUSH) {
                oval(x,y-3,10f,7f,ink,146)
                oval(x-2,y-5,8f,6f,color)
                oval(x-5,y-8,4f,3f,0xc1cd68)
            } else {
                line(color,weight+1,x-7,y-h*.66f,x,y,x+5,y-h,a=218)
                line(ink,weight,x,y,x-1,y-h-1,a=180)
                line(cream,weight,x+3,y,x+8,y-h*.65f,a=214)
                if (reed) oval(x-1,y-h,2f,4f,0x995d38)
                if (art == Art.GRASS && variant == 1) oval(x+5,y-h,2.7f,2.7f,0xfff4a9)
            }
        }
    }
}
