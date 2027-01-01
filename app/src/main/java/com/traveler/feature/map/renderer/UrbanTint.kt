package com.traveler.feature.map.renderer

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * A city outline describes development, never a shoreline. Draw its tint as a
 * second fill of the actual land path. The chart's lake and island order and
 * cell clip apply to both fills. Bridges and tunnels stay in the line pass.
 */
internal class UrbanTint {
    private val footprint = Path()
    private val bounds = RectF()
    private val matrix = Matrix()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffc3bdb1.toInt() }

    fun project(city: Path, dx: Float, dy: Float, rx: Float, ry: Float, opacity: Int): UrbanTint {
        matrix.setScale(rx, ry)
        matrix.postTranslate(dx, dy)
        city.transform(matrix, footprint)
        footprint.fillType = Path.FillType.EVEN_ODD
        footprint.computeBounds(bounds, true)
        ink.alpha = opacity
        return this
    }

    fun onLand(canvas: Canvas, land: Path) {
        if (bounds.isEmpty || ink.alpha == 0) return
        val saved = canvas.save()
        try {
            if (canvas.clipRect(bounds) && canvas.clipPath(footprint)) canvas.drawPath(land, ink)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}
