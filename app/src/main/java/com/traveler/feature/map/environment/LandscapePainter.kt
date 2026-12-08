package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.JourneyTheme
import kotlin.math.*
import kotlin.random.Random

/** A moving window into two fixed Mercator grids. Only newly exposed tiles need
 * habitat samples or illustration work. The same shaders fill every mainland,
 * island and peninsula in a frame, using the basemap's exact shoreline. */
internal class LandscapePainter(val theme: JourneyTheme, val ecology: Ecology, private val groundOnly: Boolean = false) {
    private val pixel = theme == JourneyTheme.PIXEL
    private val illustrations = LandscapeSymbols(theme)
    private val paper by lazy { paperTexture() }
    private val grid = Bitmap.createBitmap(N+2, N+2, Bitmap.Config.ARGB_8888)
    private val colors = IntArray((N+2)*(N+2))
    private val samples = arrayOfNulls<Habitat>((N+4)*(N+4))
    private val filter = Paint(Paint.FILTER_BITMAP_FLAG)
    private val levels = Array(2) { Level() }
    private var west = 0.0
    private var north = 0.0
    private var scale = 1.0
    private var zoom = 0
    private var blend = 0
    private var ready = false

    fun prepare(left: Double, top: Double, pixels: Double, shortSide: Float) {
        west = left
        north = top
        scale = pixels
        val z = log2(pixels / max(1f, shortSide) * 1.22).coerceIn(0.0, 21.0)
        zoom = z.toInt()
        val t = ((z - zoom - .18) / .64).coerceIn(0.0, 1.0)
        blend = (255 * t*t*(3 - 2*t)).roundToInt()
        ready = false
    }

    fun paintLand(c: Canvas, path: Path) {
        if (!ready) {
            if (blend < 255) levels[zoom and 1].align(c, zoom, 255)
            if (blend > 0) levels[(zoom+1) and 1].align(c, zoom+1, blend)
            ready = true
        }
        if (blend < 255) c.drawPath(path, levels[zoom and 1].ink)
        if (blend > 0) c.drawPath(path, levels[(zoom+1) and 1].ink)
    }

    private inner class Level {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = !pixel }
        private val matrix = Matrix()
        private var image: Bitmap? = null
        private var level = -1
        private var x0 = 0
        private var y0 = 0
        private var x1 = 0
        private var y1 = 0

        fun align(c: Canvas, z: Int, alpha: Int) {
            val count = 1 shl z
            val side = scale / count
            val x = west * count
            val y = north * count
            val l = floor(x - .01).toInt()
            val t = floor(y - .01).toInt()
            val r = ceil(x + c.width/side + .01).toInt()
            val b = ceil(y + c.height/side + .01).toInt()
            if (level != z || l < x0 || t < y0 || r > x1 || b > y1) {
                val bitmap = Bitmap.createBitmap((r-l)*TILE, (b-t)*TILE, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                if (z == level) image?.let { canvas.drawBitmap(it, (x0-l)*TILE.toFloat(), (y0-t)*TILE.toFloat(), null) }
                for (row in t until b) for (col in l until r) {
                    if (level == z && col in x0 until x1 && row in y0 until y1) continue
                    canvas.save()
                    canvas.translate((col-l)*TILE.toFloat(), (row-t)*TILE.toFloat())
                    canvas.clipRect(0, 0, TILE, TILE)
                    tile(canvas, col and (count-1), row, count)
                    canvas.restore()
                }
                x0 = l
                y0 = t
                x1 = r
                y1 = b
                level = z
                image = bitmap
                ink.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            matrix.setScale((side/TILE).toFloat(), (side/TILE).toFloat())
            matrix.postTranslate(((x0-x)*side).toFloat(), ((y0-y)*side).toFloat())
            ink.shader.setLocalMatrix(matrix)
            ink.alpha = alpha
        }
    }

    private fun latitude(y: Double) = Math.toDegrees(atan(sinh(PI*(1 - 2*y.coerceIn(0.0,1.0)))))

    private fun tile(c: Canvas, tx: Int, ty: Int, count: Int) {
        if (ty !in 0 until count) {
            c.drawColor(theme.land)
            return
        }
        // Halo samples keep both interpolation and directional relief continuous at seams.
        val stride = N + 4
        for (y in 0 until stride) {
            val lat = latitude((ty + (y-1.5)/N)/count)
            for (x in 0 until stride) {
                val wx = (tx + (x-1.5)/N)/count
                samples[y*stride+x] = ecology.at(lat, (wx-floor(wx))*360 - 180)
            }
        }
        for (y in 0..N+1) for (x in 0..N+1) {
            val i = (y+1)*stride + x+1
            val h = samples[i]!!
            val w = samples[i-1]!!
            val e = samples[i+1]!!
            val n = samples[i-stride]!!
            val s = samples[i+stride]!!
            val slope = e.elevation - w.elevation + s.elevation - n.elevation
            val shore = w.cover == 1 || e.cover == 1 || n.cover == 1 || s.cover == 1
            var color = ground(h)
            if (shore && h.cover > 1 && !h.snowy && h.elevation < 70) color = mix(color, 0xffdfa3, 72)
            if (h.cover > 1) color = mix(color, if (slope > 0) 0xfff6d2 else theme.ink, min(60,abs(slope)/14))
            colors[y*(N+2)+x] = color
        }
        grid.setPixels(colors, 0, N+2, 0, 0, N+2, N+2)
        val pad = TILE.toFloat()/N
        c.drawBitmap(grid, null, RectF(-pad, -pad, TILE+pad, TILE+pad), filter)
        c.drawBitmap(paper, 0f, 0f, null)

        if (theme == JourneyTheme.REALM) RealmArt.terrain(c, tx, ty, count, TILE)
        if (groundOnly) return

        // Stable jitter in *world cells*. Repeat the halo across the antimeridian.
        val step = TILE.toFloat()/CELLS
        for (row in -1..CELLS) for (col in -1..CELLS) {
            val gx = Math.floorMod(tx*CELLS + col, count*CELLS)
            val gy = ty*CELLS + row
            if (gy !in 0 until count*CELLS) continue
            var hash = gx*73856093 xor (gy*19349663) xor (count*83492791)
            hash = (hash xor (hash ushr 16)) * 0x45d9f3b
            hash = hash xor (hash ushr 16)
            val fx = .17f + (hash and 255)*.00258f
            val fy = .17f + ((hash ushr 8) and 255)*.00258f
            val lat = latitude((gy+fy.toDouble())/(count*CELLS))
            val lon = (gx+fx.toDouble())/(count*CELLS)*360 - 180
            if (lon in -112.25..-111.75 && lat in 35.96..36.23) continue
            val h = ecology.at(lat, lon)
            if (h.cover <= 1) continue
            val v = (hash ushr 16) and 255
            val density = sin(gx*.92 + gy*.44) + cos(gy*.81 - gx*.27)
            val grove = h.cover in 2..5
            if (grove && density < -.76 && v and 3 != 0) continue
            val size = step*(.80f + (hash ushr 24)*.0026f) *
                (if (grove) 1.05f + density.toFloat()*.115f else 1f) *
                (if (theme == JourneyTheme.REALM) 1.19f else 1f)
            illustrations.draw(c, h, v, (col+fx)*step, (row+fy)*step, size)
        }
    }

    private fun ground(h: Habitat): Int {
        if (h.cover <= 1) return theme.land
        val color = when {
            h.cover == 11 -> 0xe1f4f3
            h.snowy -> if (h.cover in 2..5) 0xabcac6 else 0xd4e6e9
            h.cover == 9 -> when (h.season) {
                Season.WINTER -> 0xc6cbd1
                Season.SPRING -> 0xeac2ab
                Season.AUTUMN -> 0xe7ab79
                else -> 0xd6b595
            }
            h.cover == 10 -> if (h.dry) 0xefad69 else 0xc2ad97
            h.cover == 13 -> 0x6cb592
            h.cover == 12 -> 0x96caa9
            h.cover == 14 -> 0xb2b996
            h.cover == 8 -> when (h.season) {
                Season.SPRING, Season.WET -> 0xc7d87d
                Season.SUMMER -> 0xb3cc71
                Season.WINTER -> 0xd2c5ab
                else -> 0xf0bf5b
            }
            h.cover == 2 -> 0x659d7b
            h.cover == 3 -> 0x57a673
            h.cover in 4..5 -> when (h.season) {
                Season.SPRING -> 0xc1d889
                Season.AUTUMN -> 0xe3995c
                Season.WINTER -> 0xa3bdb5
                Season.DRY -> 0xc8ba6d
                else -> 0x82bc72
            }
            h.dry || h.season == Season.DRY -> 0xe8bd72
            h.season == Season.WINTER -> 0xc5c8b4
            h.season == Season.AUTUMN -> 0xe2b968
            else -> 0xc1d585
        }
        return when (theme) {
            JourneyTheme.REALM -> mix(theme.land, color, if (h.snowy) 230 else 200)
            JourneyTheme.SCROLL -> mix(theme.land, color, if (h.snowy) 166 else 103)
            JourneyTheme.PIXEL -> mix(theme.land, color, 197)
            JourneyTheme.MINI -> mix(theme.land, color, 169)
            else -> mix(theme.land, color, 152)
        }
    }

    private fun paperTexture(): Bitmap {
        val b = Bitmap.createBitmap(TILE,TILE,Bitmap.Config.ARGB_8888)
        val random = Random(4943)
        val wave = DoubleArray(TILE) { sin(it*2*PI/TILE) }
        fun w(i: Int) = wave[Math.floorMod(i,TILE)]
        val line = IntArray(TILE)
        for (y in 0 until TILE) {
            for (x in 0 until TILE) {
                val u = x + (13*w(x+2*y) + 5*w(5*y-2*x)).toInt()
                val v = y + (12*w(2*x-y) + 4*w(4*x+3*y)).toInt()
                val f = w(u+v)+.55*w(3*u-v)+.32*w(u-4*v)+.15*w(8*x+5*y)
                val grain = random.nextInt(-12,13)
                val shade = when (theme) {
                    JourneyTheme.REALM -> (f*15).toInt() + grain/2
                    JourneyTheme.PIXEL -> if (f > 1.1) -23 else if (f < -.9) 19 else if (grain == 0) 33 else 0
                    JourneyTheme.SCROLL -> (f*12).toInt()+grain+if (random.nextInt(70)==0) -23 else 0
                    JourneyTheme.MINI -> (f*12).toInt()+grain/3
                    else -> if (abs(f*3-round(f*3)) < .036) -30 else (f*11).toInt()+grain
                }
                line[x] = (abs(shade) shl 24) or (if (shade < 0) theme.ink and 0xffffff else 0xfff9dd)
            }
            b.setPixels(line,0,TILE,0,y,TILE,1)
        }
        return b
    }

    private companion object {
        const val TILE = 288
        const val CELLS = 9
        const val N = 24
    }
}

internal fun mix(a: Int, b: Int, amount: Int): Int {
    fun channel(shift: Int) = (((a ushr shift and 255)*(255-amount) + (b ushr shift and 255)*amount)/255) shl shift
    return -0x1000000 or channel(16) or channel(8) or channel(0)
}
