package com.traveler.feature.map

import kotlin.math.abs

/** An immutable measurement in Compose map pixels. GL may draw at a lower resolution. */
internal data class SourceFootprint(val width: Int, val height: Int, val row: DiaryBox, val controlsHidden: Boolean = false) {
    fun project(w: Int, h: Int, film: Boolean): DiaryBox? {
        if (film || width <= 0 || height <= 0 || w <= 0 || h <= 0 ||
            row.left >= row.right || row.top >= row.bottom) return null
        if (width == w && height == h) return row
        val sx = w.toFloat() / width
        val sy = h.toFloat() / height
        return DiaryBox(row.left * sx, row.top * sy, row.right * sx, row.bottom * sy)
    }
}

/** Stay near the original label. A long credit must not push a name across the map.
 * Every candidate goes through the usual route, HUD, pin and other label checks. */
internal inline fun DiaryBox.nearbyCaption(
    x: Float, y: Float, w: Float, h: Float, screenWidth: Float, u: Float,
    free: (Float, Float, Float, Float) -> Boolean
): Boolean {
    val margin = 6 * u
    if (w + 2 * margin > screenWidth) return false
    val aligned = x.coerceIn(margin, screenWidth - w - margin)
    val after = right + margin
    val before = left - margin - w
    val above = top - margin - h
    val below = bottom + margin
    val reach = 54 * u
    val side = when {
        after + w <= screenWidth - margin && abs(after - x) <= reach -> after
        before >= margin && abs(before - x) <= reach -> before
        else -> null
    }
    if (side != null) {
        if (free(side, y, side + w, y + h)) return true
        // The car or a nearby stop can take just the upper edge of this row.
        // Probe small offsets before giving up the entire name.
        for (step in 1..4) {
            val dy = step * 4 * u
            if (free(side, y + dy, side + w, y + dy + h) ||
                free(side, y - dy, side + w, y - dy + h)) return true
        }
    }
    return (abs(above - y) <= reach && free(aligned, above, aligned + w, above + h)) ||
        (abs(below - y) <= reach && free(aligned, below, aligned + w, below + h))
}
