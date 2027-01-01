package com.traveler.feature.map.environment

import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream

/** MTC7 stores the original delta-encoded land and lake polygons, indexed at z8.
 * A zero-length entry is a verified open-water cell, never a missing download. */
internal class CoastAtlas(private val data: ByteBuffer) {
    init {
        require(data.getInt(0) == 0x4d544337)
        require(data.getInt(4) == 4 + 65537 * 4 && data.getInt(4 + 65536 * 4) == data.limit())
    }

    fun tile(x: Int, y: Int): ByteBuffer {
        require(x in 0..255 && y in 0..255)
        val key = 4 + (y * 256 + x) * 4
        val start = data.getInt(key)
        val end = data.getInt(key + 4)
        require(start >= 4 + 65537 * 4 && end in start..data.limit())
        if (end == start) return ByteBuffer.allocate(0)
        val input = ByteArray(end - start)
        data.duplicate().apply { position(start); get(input) }
        val bytes = InflaterInputStream(input.inputStream()).use { stream ->
            val output = java.io.ByteArrayOutputStream(input.size * 2)
            val chunk = ByteArray(8192)
            while (true) {
                val n = stream.read(chunk)
                if (n < 0) break
                require(output.size() + n <= 4 * 1024 * 1024)
                output.write(chunk, 0, n)
            }
            output.toByteArray()
        }
        return ByteBuffer.wrap(bytes)
    }
}
