package com.traveler.feature.map

import kotlin.math.max
import kotlin.math.min

/** All coordinates are in the current render target, which may be smaller than the GL surface. */
internal data class DiaryBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(l: Float, t: Float, r: Float, b: Float) =
        left < r && right > l && top < b && bottom > t
}

/** Include the selected ring, count badge, leader and geographic dot, not just the image. */
internal fun pinObstacle(x: Float, y: Float, ax: Float, ay: Float, sx: Float, sy: Float) =
    DiaryBox(min(x-26f,ax-5f)*sx, min(y-26f,ay-5f)*sy,
        max(x+26f,ax+5f)*sx, max(y+26f,ay+5f)*sy)

/**
 * Search nearby shelves before dropping a diary label. Keep the existing type size
 * and the ordinary town anchor whenever possible. Never move the pin itself.
 */
internal fun diaryCaption(
    x: Float, y: Float, width: Float, height: Float, screenWidth: Float,
    unit: Float, stop: Boolean, symbols: Boolean, pins: List<DiaryBox>,
    free: (Float,Float,Float,Float) -> Boolean
): DiaryBox? {
    val margin = 6*unit
    val right = screenWidth-width-margin
    if (right < margin) return null
    val base = (if (stop) x-width/2 else x-7*unit).coerceIn(margin,right)
    val above = y-height-(if (symbols) 42 else 11)*unit
    val below = y+11*unit
    fun tryAt(left: Float, top: Float): DiaryBox? {
        val l = left.coerceIn(margin,right)
        val r = l+width
        val b = top+height
        if (pins.any { it.intersects(l-4*unit,top-3*unit,r+4*unit,b+3*unit) }) return null
        return if (free(l,top,r,b)) DiaryBox(l,top,r,b) else null
    }
    if (!stop) {
        val top = y-height*.5f
        tryAt(base,top)?.let { return it }
        // A town may only move if obscured by a photo. Preserve ordinary cartographic density.
        if (pins.none { it.intersects(base-4*unit,top-3*unit,base+width+4*unit,top+height+3*unit) })
            return null
    } else {
        tryAt(base,above)?.let { return it }
        tryAt(base,below)?.let { return it }
    }
    for (pin in pins) {
        if (!pin.intersects(x-18*unit,y-18*unit,x+18*unit,y+18*unit)) continue
        tryAt(base,pin.top-height-5*unit)?.let { return it }
        if (!stop) {
            // A nearby destination flag may have claimed the first clear row.
            // Stay close to the geographic point, rather than jumping below the long stem.
            // The gap between a nearby flag and the next photo can be only a
            // few pixels taller than the name. Probe nearest offsets first.
            val side = pin.right + 6*unit
            val centerTop = y - height*.5f
            tryAt(side,centerTop)?.let { return it }
            for (step in 1..12) {
                val dy = step * unit
                tryAt(side,centerTop-dy)?.let { return it }
                tryAt(side,centerTop+dy)?.let { return it }
            }
            for (row in 0..1) {
                val t = pin.top-height-5*unit-row*(height+8*unit)
                if (y-t > 75*unit) continue
                for (dx in listOf(0f, -width*.5f, width*.5f)) {
                    tryAt(base+dx,t)?.let { return it }
                }
            }
            continue
        }
        tryAt(base,pin.bottom+5*unit)?.let { return it }
        tryAt(pin.right+6*unit,y-height*.5f)?.let { return it }
        tryAt(pin.left-width-6*unit,y-height*.5f)?.let { return it }
    }
    if (!stop) return null
    // Two nearby visits can share one pin. Stack their flags on either side of it.
    for (row in 0..3) {
        val dy = row*(height+10*unit)
        for (shift in 0..4) {
            val dx = when (shift) {
                0 -> 0f
                1 -> -width*.25f
                2 -> width*.25f
                3 -> -width*.5f
                else -> width*.5f
            }
            tryAt(base+dx,above-dy)?.let { return it }
            tryAt(base+dx,below+dy)?.let { return it }
        }
    }
    return null
}
