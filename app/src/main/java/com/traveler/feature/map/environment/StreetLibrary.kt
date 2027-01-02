package com.traveler.feature.map.environment

import android.content.res.AssetManager
import android.graphics.Bitmap
import com.traveler.feature.map.JourneyTheme
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import com.traveler.feature.map.environment.GeoDetail.Key
import java.io.File
import java.util.zip.GZIPInputStream

/** Read-only street geometry shipped in the APK. File names follow the same XYZ grid
 * as route downloads. No coordinates, network access or user storage writes here. */
internal class StreetLibrary(private val assets: AssetManager) {
    // AAPT strips .gz and exposes a decoded .mvt in packaged APKs. Asset
    // providers for tests and development may instead expose the source gzip.
    private val entries by lazy {
        assets.list("streets").orEmpty()
            .filter { it.endsWith(".mvt") || it.endsWith(".mvt.gz") }
            .associateBy { it.removeSuffix(".gz") }
    }
    val names get() = entries.keys

    fun bytes(key: Key): ByteArray? {
        val name=entries[key.name] ?: return null
        return assets.open("streets/$name").use { stream ->
            if (name.endsWith(".gz")) GZIPInputStream(stream).use { it.readBytes() }
            else stream.readBytes()
        }.also { require(it.size in 1..GeoDetail.LIMIT) }
    }

    // Only APK-owned, little-endian ARGB_8888 data. The packed pixels and anchor
    // sequence come from VectorInk, including premultiplied anti-aliased edges.
    // Reuse one buffer per decoder thread, never share mutable bitmaps.
    private val scratch = ThreadLocal<ByteBuffer>()
    fun raster(key: Key, labels: MutableList<VectorInk.Anchor>): Bitmap? {
        if(key.name !in names) return null
        return try {
            DataInputStream(InflaterInputStream(assets.open("street-ink/${key.name}.ink").buffered(16384)).buffered()).use { input ->
                check(input.readInt()==0x53545231)
                val count=input.readInt().also { require(it in 0..64) }
                val anchors=List(count) { VectorInk.Anchor(input.readFloat(),input.readFloat(),input.readUTF(),input.readUTF()) }
                val raw=scratch.get() ?: ByteBuffer.allocate(384*384*4).also { scratch.set(it) }
                raw.clear()
                input.readFully(raw.array())
                check(input.read()==-1)
                val bitmap=Bitmap.createBitmap(384,384,Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(raw)
                labels.addAll(anchors)
                bitmap
            }
        } catch (_:Exception) { null }
    }
}

/** Saved geometry wins, including when it overlaps a built-in sample. A missing
 * raster is a recoverable miss. Alternate palettes always use the original MVT. */
internal fun streetBitmap(file:File, key:Key, library:StreetLibrary?, theme:JourneyTheme,
                          shelf:RasterShelf?, anchors:MutableList<VectorInk.Anchor>):Bitmap? {
    val stored=file.length() in 1L..GeoDetail.LIMIT.toLong()
    if (!stored && theme==JourneyTheme.ORIGINAL) {
        library?.raster(key,anchors)?.let { return it }
    }
    val data=if (stored) file.readBytes() else library?.bytes(key) ?: return null
    if(stored && key.z>=12 && theme==JourneyTheme.ORIGINAL)
        shelf?.get(data,anchors)?.let { return it }
    return VectorInk.draw(data,theme,anchors)
}
