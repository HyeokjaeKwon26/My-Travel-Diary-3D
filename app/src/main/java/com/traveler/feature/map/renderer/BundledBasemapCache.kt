package com.traveler.feature.map.renderer

import android.content.Context
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer

/** Shared preprojected cartography for both 2D and 3D; never parse the large regional JSON in the app. */
object BundledBasemapCache {
    private var value: Pair<PreparedBasemap,PreparedBasemap>? = null
    @Synchronized fun load(context: Context): Pair<PreparedBasemap,PreparedBasemap> = value ?: context.assets
        // AAPT expands .gz source assets and packages this as basemap_3d.bin.
        .open("basemap_3d.bin").use(::decode).also { value = it }

    internal fun decode(stream: InputStream): Pair<PreparedBasemap,PreparedBasemap> {
        val input = Cursor(stream)
        check(input.readInt()==0x4d415033 && input.readInt()==1) { "Unsupported bundled map" }
        return readMap(input) to readMap(input)
    }

    /** The MAP3 asset is big-endian. Keep a single 64 KiB window, including partial
     * fields at a block boundary. Never retain or duplicate the entire inflated asset. */
    private class Cursor(private val source: InputStream) {
        private val bytes = ByteArray(65536)
        // Variable-length labels leave coordinates on any of four byte alignments.
        private val views = Array(4) { ByteBuffer.wrap(bytes,it,bytes.size-it).asFloatBuffer() }
        private var pos = 0
        private var end = 0

        private fun need(n: Int) {
            if (end-pos >= n) return
            if (end>pos) System.arraycopy(bytes,pos,bytes,0,end-pos)
            end -= pos
            pos = 0
            while (end<n) {
                val added = source.read(bytes,end,bytes.size-end)
                if (added<=0) throw EOFException("Truncated bundled map")
                end += added
            }
        }

        private fun bits(): Int {
            val p = pos
            pos += 4
            return (bytes[p].toInt() shl 24) or ((bytes[p+1].toInt() and 255) shl 16) or
                ((bytes[p+2].toInt() and 255) shl 8) or (bytes[p+3].toInt() and 255)
        }

        fun readInt(): Int { need(4); return bits() }
        fun readFloat() = Float.fromBits(readInt())
        fun readBoolean(): Boolean { need(1); return bytes[pos++].toInt()!=0 }

        fun string(): String {
            val n = readInt()
            if (n==0) return ""
            require(n in 1..bytes.size) { "Invalid bundled map label" }
            need(n)
            pos += n
            return String(bytes,pos-n,n,Charsets.UTF_8)
        }

        fun ring(): PreparedPolygonRing {
            need(20)
            val a=Float.fromBits(bits()); val b=Float.fromBits(bits())
            val c=Float.fromBits(bits()); val d=Float.fromBits(bits())
            val coords=FloatArray(bits())
            // Most rings are tiny (median 18 floats). Reserve the whole short ring
            // once. Amortize native bulk-copy setup only on longer coordinate runs.
            if (coords.size<=64) {
                need(coords.size*4)
                for (i in coords.indices) coords[i]=Float.fromBits(bits())
            } else {
                var start=0
                while (start<coords.size) {
                    need(4)
                    val n=minOf((end-pos)/4,coords.size-start)
                    val floats=views[pos and 3]
                    floats.position(pos ushr 2)
                    floats.get(coords,start,n)
                    pos+=n*4
                    start+=n
                }
            }
            return PreparedPolygonRing(a,b,c,d,coords)
        }
    }

    private fun readMap(input: Cursor): PreparedBasemap {
        var count=0
        val polygons=List(input.readInt()) {
            val name=input.string();val lake=input.readBoolean()
            val rings=List(input.readInt()) { input.ring().also { count+=it.pointCount } }
            PreparedBasemapPolygon(name,lake,rings.minOf { it.minWx },rings.maxOf { it.maxWx },
                rings.minOf { it.minWy },rings.maxOf { it.maxWy },rings)
        }
        val lines=List(input.readInt()) {
            val name=input.string();val type=input.string();val r=input.ring();count+=r.pointCount
            PreparedBasemapBoundary(name,type,r.minWx,r.maxWx,r.minWy,r.maxWy,r.worldCoords)
        }
        val places=List(input.readInt()) { PreparedBasemapPlace(input.string(),input.readFloat(),input.readFloat(),input.readInt()) }
        return PreparedBasemap(polygons,lines,places,count)
    }
}
