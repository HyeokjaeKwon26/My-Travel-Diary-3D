package com.traveler.feature.map.environment

/**
 * Each parent passes its exact position and seed to one of four children. The other
 * three get new anchors. No random state, lookup table or path-dependent placement.
 */
internal class GeoSeed {
    var x = 0.0
    var y = 0.0
    var code = 0
    var inherited = false
    val cluster get() = ((code ushr 4 and 255) + (code ushr 14 and 255) - 255) / 128.0

    fun locate(ix: Int, iy: Int, level: Int) {
        for (d in level downTo 0) {
            inherited = d != level && (x >= .5) == ((ix ushr d and 1) != 0) &&
                (y >= .5) == ((iy ushr d and 1) != 0)
            if (inherited) {
                x = x * 2 - (ix ushr d and 1)
                y = y * 2 - (iy ushr d and 1)
            } else {
                var h = (ix ushr d) * 73856093 xor ((iy ushr d) * 19349663) xor ((level-d+1)*83492791)
                h = (h xor (h ushr 16)) * 0x45d9f3b
                code = h xor (h ushr 16)
                // Binary fractions guarantee exact agreement, including across the date line.
                x = .125 + ((code and 65535) * 3 + 1) / 262144.0
                y = .125 + ((code ushr 16) * 3 + 1) / 262144.0
            }
        }
    }
}
