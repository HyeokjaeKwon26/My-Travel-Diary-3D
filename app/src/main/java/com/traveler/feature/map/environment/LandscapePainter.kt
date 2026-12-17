package com.traveler.feature.map.environment

import android.graphics.*
import com.traveler.feature.map.JourneyTheme
import kotlin.math.*
import kotlin.random.Random

/** A moving window into two fixed Mercator grids. Only newly exposed tiles need
 * habitat samples or illustration work. The same shaders fill every mainland,
 * island and peninsula in a frame, using the basemap's exact shoreline. */
internal class LandscapePainter(val theme: JourneyTheme, val ecology: Ecology, private val groundOnly: Boolean = false,
                                private val relief: ReliefLight.Sampler? = null,
                                private val tiles: android.util.LruCache<Long, Bitmap> = android.util.LruCache(48)) {
    private val seed = GeoSeed()
    private fun patch(z: Int, x: Int, y: Int): Bitmap {
        val n = 1 shl z
        val col = x and (n-1)
        val key = (z.toLong() shl 52) or (col.toLong() shl 26) or (y.toLong() and 0x3ffffff)
        tiles.get(key)?.let { return it }
        val result = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        tile(Canvas(result), col, y, n)
        tiles.put(key, result)
        return result
    }

    // Worker and foreground share only finished, immutable-in-use tiles.
    fun predictor(sun: ReliefLight.Sampler) = LandscapePainter(theme, ecology, groundOnly, sun, tiles)
    fun warm(left: Double, top: Double, pixels: Double, width: Int, height: Int, stale: () -> Boolean) {
        prepare(left,top,pixels,min(width,height).toFloat())
        for (z in zoom..zoom+1) {
            if (z == zoom && blend == 255 || z > zoom && blend == 0) continue
            val n = 1 shl z
            val side = pixels / n
            val x = left * n
            val y = top * n
            for (row in floor(y-.01).toInt() until ceil(y+height/side+.01).toInt())
                for (col in floor(x-.01).toInt() until ceil(x+width/side+.01).toInt()) {
                    if (stale()) return
                    patch(z,col,row)
                }
        }
    }
    private val pixel = theme == JourneyTheme.PIXEL
    private val illustrations = LandscapeSymbols(theme)
    private val paper by lazy { paperTexture() }
    private val lightMap = Bitmap.createBitmap(L+2, L+2, Bitmap.Config.ARGB_8888)
    private val lighting = IntArray((L+2)*(L+2))
    private val marks = Bitmap.createBitmap(TILE,TILE,Bitmap.Config.ARGB_8888)
    private val fibers = IntArray(TILE*TILE)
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
        val t = ((z - zoom - .05) / .90).coerceIn(0.0, 1.0)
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
                    canvas.drawBitmap(patch(z,col,row), (col-l)*TILE.toFloat(), (row-t)*TILE.toFloat(), null)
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
            if (h.cover > 1) color = mix(color, if (slope > 0) 0xfff6d2 else theme.ink, min(19,abs(slope)/38))
            colors[y*(N+2)+x] = color
        }
        grid.setPixels(colors, 0, N+2, 0, 0, N+2, N+2)
        val pad = TILE.toFloat()/N
        c.drawBitmap(grid, null, RectF(-pad, -pad, TILE+pad, TILE+pad), filter)
        // Keep the illumination fixed to geography across pan, zoom and tile boundaries.
        relief?.let { sun ->
            val shadow = when (theme) {
                JourneyTheme.SCROLL -> 0x243531
                JourneyTheme.PIXEL -> 0x392d50
                else -> 0x0d3839
            }
            val gain = if (theme == JourneyTheme.SCROLL) .98 else .86
            for (y in 0..L+1) {
                val lat = latitude((ty+(y-.5)/L)/count)
                for (x in 0..L+1) {
                    val raw = sun.light((tx+(x-.5)/L)/count,lat,count >= 128)
                    val value = if (pixel) (raw/19)*19 else raw
                    val tone = if (value >= 0) 0xfff6cf else shadow
                    lighting[y*(L+2)+x] = tone or ((abs(value)*gain).toInt().coerceAtMost(165) shl 24)
                }
            }
            lightMap.setPixels(lighting,0,L+2,0,0,L+2,L+2)
            val margin = TILE.toFloat()/L
            c.drawBitmap(lightMap,null,RectF(-margin,-margin,TILE+margin,TILE+margin),filter)
            detail(c,tx,ty,sun.material())
        }
        c.drawBitmap(paper, 0f, 0f, null)

        if (theme == JourneyTheme.REALM) RealmArt.terrain(c, tx, ty, count, TILE)
        if (groundOnly) return

        // Stable jitter in *world cells*. Repeat the halo across the antimeridian.
        val step = TILE.toFloat()/CELLS
        for (row in -1..CELLS) for (col in -1..CELLS) {
            val gx = Math.floorMod(tx*CELLS + col, count*CELLS)
            val gy = ty*CELLS + row
            if (gy !in 0 until count*CELLS) continue
            seed.locate(gx,gy,Integer.numberOfTrailingZeros(count))
            val hash = seed.code
            val fx = seed.x.toFloat()
            val fy = seed.y.toFloat()
            val lat = latitude((gy+fy.toDouble())/(count*CELLS))
            val lon = (gx+fx.toDouble())/(count*CELLS)*360 - 180
            if (lon in -112.25..-111.75 && lat in 35.96..36.23) continue
            val h = ecology.at(lat, lon)
            if (h.cover <= 1) continue
            val v = (hash ushr 16) and 255
            val density = seed.cluster
            val grove = h.cover in 2..5
            if (grove && density < -.76 && v and 3 != 0) continue
            val size = step*(.54f + (hash ushr 24)*.0022f) *
                (if (grove) 1f + density.toFloat()*.17f else 1f) *
                (if (theme == JourneyTheme.REALM) 1.04f else 1f)
            illustrations.draw(c, h, v, (col+fx)*step, (row+fy)*step, size)
        }
    }

    // Fine-scale engraving is a material, not additional height or road information.
    // Keep shading and the biome palette legible between sparse landmark illustrations.
    private fun detail(c: Canvas, tx: Int, ty: Int, material: ByteArray) {
        val edge = TILE*2
        val area = edge*edge
        val stride = N+4
        val block = TILE/N
        val forest = 0x0b3c38
        val width = if (pixel) 3 else 1
        val gain = if (theme==JourneyTheme.SCROLL) 113 else if (theme==JourneyTheme.REALM) 93 else 100
        for (y in 0 until TILE step width) {
            val start = ((ty and 1)*TILE+y)*edge+(tx and 1)*TILE
            val row = (2+y/block)*stride+2
            for (cell in 0 until N) {
                val h = samples[row+cell]!!
                val band = when {
                    h.cover==9 -> 3
                    h.dry && h.cover !in 2..5 -> 2
                    h.cover in 2..5 && h.elevation<450 && !h.snowy -> 1
                    else -> 0
                }
                val shadow = when (band) {
                    1 -> forest
                    2 -> 0x79331b
                    3 -> 0x433835
                    else -> if (h.snowy) 0x24485c else 0x153937
                }
                val sun = if (h.snowy) 0xf6feff else if (band==1) 0xe1ec9c else 0xfff2c6
                val base = band*area+start
                for (x in cell*block until (cell+1)*block step width) {
                    val value = material[base+x].toInt()
                    val color = (if (value<0) shadow else sun) or ((abs(value)*gain/100) shl 24)
                    val i = y*TILE+x
                    if (pixel) {
                        for (k in i..i+2*TILE step TILE) {
                            fibers[k] = color; fibers[k+1] = color; fibers[k+2] = color
                        }
                    } else fibers[i] = color
                }
            }
        }
        marks.setPixels(fibers,0,TILE,0,0,TILE,TILE)
        c.drawBitmap(marks,0f,0f,null)
    }

    private fun ground(h: Habitat): Int {
        if (h.cover <= 1) return theme.land
        val color = when {
            h.cover == 11 -> 0xe1f4f3
            h.snowy -> if (h.cover in 2..5) 0xb5d1d8 else 0xe1e9e9
            h.cover == 9 -> when (h.season) {
                Season.WINTER -> 0xc6cbd1
                Season.SPRING -> 0xc7c4ae
                Season.AUTUMN -> 0xe7ab79
                else -> 0xcabda9
            }
            h.cover == 10 -> if (h.dry) 0xe1a964 else 0xc2ad97
            h.cover == 13 -> 0x6cb592
            h.cover == 12 -> 0x96caa9
            h.cover == 14 -> 0xb2b996
            h.cover == 8 -> when (h.season) {
                Season.SPRING, Season.WET -> 0xc7d87d
                Season.SUMMER -> 0xb3cc71
                Season.WINTER -> 0xd2c5ab
                else -> 0xf0bf5b
            }
            h.cover == 2 -> 0x42866a
            h.cover == 3 -> 0x24664d
            h.cover in 4..5 -> when (h.season) {
                Season.SPRING -> 0x79ab63
                Season.AUTUMN -> 0xca8340
                Season.WINTER -> 0x9db4ae
                Season.DRY -> 0xc8ba6d
                else -> 0x659f64
            }
            h.dry || h.season == Season.DRY -> 0xe8bd72
            h.season == Season.WINTER -> 0xc5c8b4
            h.season == Season.AUTUMN -> 0xe2b968
            else -> 0xc1d585
        }
        return when (theme) {
            JourneyTheme.REALM -> mix(theme.land, color, if (h.snowy) 230 else 220)
            JourneyTheme.SCROLL -> mix(theme.land, color, if (h.snowy) 188 else 133)
            JourneyTheme.PIXEL -> mix(theme.land, color, 197)
            JourneyTheme.MINI -> mix(theme.land, color, 193)
            else -> mix(theme.land, color, 199)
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
        const val L = 72
    }
}

internal fun mix(a: Int, b: Int, amount: Int): Int {
    fun channel(shift: Int) = (((a ushr shift and 255)*(255-amount) + (b ushr shift and 255)*amount)/255) shl shift
    return -0x1000000 or channel(16) or channel(8) or channel(0)
}
