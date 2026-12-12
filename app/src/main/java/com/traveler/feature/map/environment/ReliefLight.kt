package com.traveler.feature.map.environment

import android.content.Context
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.DataInputStream
import kotlin.math.*

/** NOAA ETOPO 2022 relief. This is light on the surface, never an altitude for a route. */
internal class ReliefLight(private val assets: AssetManager) {
    private val grain by lazy {
        assets.open("environment/grain.bin").use { it.readBytes() }.also { check(it.size == 4*576*576) }
    }
    private val offsets = IntArray(650)
    private val tiles = object : LruCache<Int, ByteArray>(10) {
        override fun create(key: Int) = read(key)
    }
    private val overview by lazy { read(648) }
    private val neutral = ByteArray(0)
    init {
        assets.open(FILE).use { stream ->
            val input = DataInputStream(stream.buffered())
            check(input.readInt() == 0x52454c31)
            offsets[0] = 4 + 649*4
            for (i in 1..649) offsets[i] = offsets[i-1] + input.readInt()
        }
    }

    private fun read(key: Int): ByteArray {
        val size = offsets[key+1] - offsets[key]
        if (size == 0) return neutral
        val buf = ByteArray(size)
        assets.openFd(FILE).use { fd ->
            fd.createInputStream().use { stream ->
                check(stream.skip(offsets[key].toLong()) == offsets[key].toLong())
                DataInputStream(stream).readFully(buf)
            }
        }
        val bitmap = checkNotNull(BitmapFactory.decodeByteArray(buf,0,size))
        val w = bitmap.width
        val line = IntArray(w)
        val bytes = ByteArray(w*bitmap.height)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(line,0,w,0,y,w,1)
            for (x in 0 until w) bytes[y*w+x] = line[x].toByte()
        }
        bitmap.recycle()
        return bytes
    }

    /** Each painter has its own hot-tile pointer. The bounded backing cache is shared. */
    inner class Sampler {
        fun material() = grain
        private var last = -1
        private var tile = neutral
        private fun sample(x: Int, y: Int, fine: Boolean): Int {
            if (!fine) return overview[y.coerceIn(0,1079)*2160 + Math.floorMod(x,2160)].toInt() and 255
            val ix = Math.floorMod(x,21600)
            val iy = y.coerceIn(0,10799)
            val key = iy/600*36 + ix/600
            if (last != key) { tile = checkNotNull(tiles[key]); last = key }
            return if (tile.isEmpty()) 128 else tile[iy%600*600+ix%600].toInt() and 255
        }
        fun light(wx: Double, latitude: Double, fine: Boolean): Int {
            val n = if (fine) 60 else 6
            val x = wx*360*n - .5
            val y = (90-latitude)*n - .5
            val ix = floor(x).toInt()
            val iy = floor(y).toInt()
            val ax = x-ix
            val ay = y-iy
            val a = sample(ix,iy,fine)*(1-ax) + sample(ix+1,iy,fine)*ax
            val b = sample(ix,iy+1,fine)*(1-ax) + sample(ix+1,iy+1,fine)*ax
            return (a*(1-ay)+b*ay-128).roundToInt()
        }
    }

    companion object {
        private const val FILE = "environment/world.hshade"
        @Volatile private var shared: ReliefLight? = null
        fun get(context: Context) = shared ?: synchronized(this) {
            shared ?: ReliefLight(context.applicationContext.assets).also { shared = it }
        }
    }
}
