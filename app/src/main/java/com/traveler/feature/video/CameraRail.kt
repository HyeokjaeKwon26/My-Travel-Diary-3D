package com.traveler.feature.video

import kotlin.math.*

/**
 * Offline, zero-phase camera filter. Three symmetric box passes approximate a Gaussian in
 * linear time. End samples extend past the cut, so a hold never pulls the opposite shot in.
 * Input is a projected coordinate or log(distance), never a route or vehicle coordinate.
 */
internal object CameraRail {
    fun smooth(samples: DoubleArray, fps: Int, seconds: Double = .18): DoubleArray {
        require(fps > 0 && seconds >= 0.0)
        if (samples.size < 2) return samples.copyOf()
        val radius = (seconds * fps).roundToInt().coerceAtLeast(1)
        var src = samples.copyOf()
        var dst = DoubleArray(samples.size)
        repeat(3) {
            var sum = (radius + 1) * src.first()
            for (j in 1..radius) sum += src[min(j,src.lastIndex)]
            for (i in src.indices) {
                dst[i] = sum / (2 * radius + 1)
                sum += src[min(i+radius+1,src.lastIndex)] - src[max(0,i-radius)]
            }
            val tmp = src
            src = dst
            dst = tmp
        }
        return src
    }

    fun unwrap(previous: Double, next: Double) = next + round(previous - next)

    /** Bound drift on hairpins and extreme scale changes without clipping the trajectory. */
    fun correction(delta: Double, limit: Double): Double =
        if (limit <= 0.0) 0.0 else limit * tanh(delta / limit)
}

/** Four local cubic B-spline knots. Seeking is stateless and a pan adds just one knot per 0.24s. */
internal class LiveCamera<T> {
    private val samples = LinkedHashMap<Int,T>()
    private var width = 0
    private var height = 0

    fun sample(w: Int, h: Int, seconds: Float, at: (Float) -> T, accumulate: (T,Double) -> Unit) {
        if (w != width || h != height) {
            samples.clear()
            width = w
            height = h
        }
        val tick = seconds.toDouble() / .24
        val i = floor(tick).toInt()
        val t = tick - i
        val u = 1-t
        fun add(index: Int,weight: Double) {
            val value = samples.getOrPut(index) { at((index*.24).toFloat()) }
            accumulate(value,weight/6)
            if (samples.size > 8) samples.remove(samples.keys.first())
        }
        add(i-1,u*u*u)
        add(i,4-6*t*t+3*t*t*t)
        add(i+1,4-6*u*u+3*u*u*u)
        add(i+2,t*t*t)
    }
}
