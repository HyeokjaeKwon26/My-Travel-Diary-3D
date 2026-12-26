package com.traveler.feature.map.renderer

import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class BasemapRoundTripTest {
    @Test fun everyCoordinateAndLabelMatchesTheBundledFile() {
        val source = javaClass.getResourceAsStream("/basemap_3d.bin.gz")
            ?: File("src/main/assets/basemap_3d.bin.gz").inputStream()
        val original = MessageDigest.getInstance("SHA-256")
        val actual = MessageDigest.getInstance("SHA-256")
        val maps = DigestInputStream(GZIPInputStream(source.buffered()),original).use { input ->
            BundledBasemapCache.decode(input).also { check(input.read()==-1) }
        }
        val discard = object : OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }
        // Reconstruct the canonical big-endian payload, including rings larger than a block.
        DataOutputStream(BufferedOutputStream(DigestOutputStream(discard,actual))).use { out ->
            fun text(s: String) {
                val bytes=s.toByteArray()
                out.writeInt(bytes.size)
                out.write(bytes)
            }
            fun ring(a: Float,b: Float,c: Float,d: Float,coords: FloatArray) {
                out.writeFloat(a);out.writeFloat(b);out.writeFloat(c);out.writeFloat(d)
                out.writeInt(coords.size)
                coords.forEach { out.writeFloat(it) }
            }
            out.writeInt(0x4d415033);out.writeInt(1)
            for (map in listOf(maps.first,maps.second)) {
                out.writeInt(map.polygons.size)
                for (polygon in map.polygons) {
                    text(polygon.name);out.writeBoolean(polygon.isLake);out.writeInt(polygon.rings.size)
                    for (r in polygon.rings) ring(r.minWx,r.maxWx,r.minWy,r.maxWy,r.worldCoords)
                }
                out.writeInt(map.boundaries.size)
                for (line in map.boundaries) {
                    text(line.name);text(line.boundaryType)
                    ring(line.minWx,line.maxWx,line.minWy,line.maxWy,line.worldCoords)
                }
                out.writeInt(map.places.size)
                for (place in map.places) {
                    text(place.name);out.writeFloat(place.wx);out.writeFloat(place.wy);out.writeInt(place.rank)
                }
            }
        }
        assertArrayEquals(original.digest(),actual.digest())
    }
}
