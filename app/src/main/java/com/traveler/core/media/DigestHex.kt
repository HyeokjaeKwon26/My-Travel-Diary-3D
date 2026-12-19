package com.traveler.core.media

private const val HEX = "0123456789abcdef"
internal fun ByteArray.fastDigestHex(): String = buildString(size * 2) {
    for (b in this@fastDigestHex) {
        val value = b.toInt() and 255
        append(HEX[value ushr 4])
        append(HEX[value and 15])
    }
}
