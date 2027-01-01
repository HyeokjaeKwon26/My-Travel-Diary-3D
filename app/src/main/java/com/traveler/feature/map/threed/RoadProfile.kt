package com.traveler.feature.map.threed

import com.traveler.feature.map.renderer.PrecomputedHeadingTrack
import kotlin.math.*

/**
 * A display-only profile indexed by travelled distance. The route, wheel contact point and
 * terrain remain untouched. Holds, scrubbing and out-of-order shutter samples are stateless.
 */
internal class RoadProfile(private val route: SceneRoute, seconds: Double, headings: PrecomputedHeadingTrack) {
    private val length = route.distances.last()
    private val duration = seconds.coerceAtLeast(.001)
    // Limit allocation on long recordings and on journeys with thousands of short legs.
    private val steps = min(ceil(duration * 60).toInt(), min(1200, route.xyz.size * 2)).coerceAtLeast(8)
    private val stride = length / steps
    private val grade: DoubleArray
    private val bank: DoubleArray
    private val follow = DoubleArray(steps + 1)

    init {
        val radii = DoubleArray(route.xyz.size) { route.xyz[it].length() }
        val unknown = IntArray(route.xyz.size)
        for (i in route.uncertainEdges.indices) unknown[i+1] = unknown[i] + if (route.uncertainEdges[i]) 1 else 0
        val raw = DoubleArray(steps + 1)
        val valid = BooleanArray(steps + 1)
        // Use path length, not the chord across a switchback. A tunnel, missing DEM sample
        // or sharp cliff cannot contribute a grade to the road on the other side.
        for (i in raw.indices) {
            val at = i * stride
            val left = max(0.0, at - 150.0)
            val right = min(length, at + 150.0)
            val a = edge(left)
            val b = edge(right)
            if (right - left < 1.0 || unknown[b+1] != unknown[a]) continue
            val rise = (radius(b, right, radii) - radius(a, left, radii)) * EarthGeometry.R
            raw[i] = atan2(rise, right - left).coerceIn(-.20, .20)
            valid[i] = true
        }
        grade = smooth(raw, valid, .15, 9.0)

        // Unwrap before averaging so 359° to 1° never swings the camera south.
        val course = DoubleArray(steps + 1)
        for (i in course.indices) {
            val angle = Math.toRadians(headings.evaluate(headings.totalDistanceMeters * i / steps).toDouble())
            val prev = course.getOrElse(i-1) { angle }
            course[i] = prev + atan2(sin(angle-prev), cos(angle-prev))
        }
        val span = (.25 * steps / duration).roundToInt().coerceIn(1, 20)
        val bends = DoubleArray(steps + 1)
        for (i in course.indices) {
            var sum = 0.0
            var weights = 0
            val from = max(0, i-span)
            val to = min(steps, i+span)
            for (j in from..to) {
                val weight = span + 1 - abs(i-j)
                sum += course[j] * weight
                weights += weight
            }
            follow[i] = sum / weights
            bends[i] = (course[from] - course[to]).coerceIn(-1.0, 1.0)
        }
        bank = smooth(bends, valid, .10, 70.0)
    }

    private fun edge(at: Double): Int {
        val found = route.distances.binarySearch(at)
        return (if (found < 0) -found-2 else found).coerceIn(0, route.xyz.lastIndex-1)
    }

    private fun radius(i: Int, at: Double, radii: DoubleArray): Double {
        val span = route.distances[i+1] - route.distances[i]
        val f = if (span > 0) ((at - route.distances[i]) / span).coerceIn(0.0, 1.0) else 0.0
        return radii[i] + (radii[i+1] - radii[i]) * f
    }

    private fun smooth(raw: DoubleArray, valid: BooleanArray, radius: Double, rate: Double): DoubleArray {
        val width = (radius * steps / duration).roundToInt().coerceIn(1, 12)
        val values = DoubleArray(raw.size)
        for (i in raw.indices) {
            if (!valid[i]) continue
            var total = raw[i] * (width + 1)
            var weights = width + 1
            for (direction in -1..1 step 2) {
                for (k in 1..width) {
                    val j = i + direction * k
                    if (j !in raw.indices || !valid[j]) break
                    total += raw[j] * (width + 1 - k)
                    weights += width + 1 - k
                }
            }
            values[i] = total / weights
        }
        // The maximum derivative of the timeline's smoothstep is 1.5. Pin both ends
        // and each missing-data boundary to neutral before bounding both directions.
        val limit = Math.toRadians(rate) * duration / (1.5 * steps)
        val alpha = 1 - exp(-duration / (steps * .12))
        values[0] = 0.0
        values[steps] = 0.0
        val result = DoubleArray(raw.size)
        for (indices in listOf(values.indices, values.indices.reversed())) {
            var previous = 0.0
            for (i in indices) {
                previous = if (!valid[i] || i == 0 || i == steps) 0.0 else
                    previous + ((values[i] - previous) * alpha).coerceIn(-limit, limit)
                result[i] += previous * .5
            }
        }
        // Each pass could otherwise drop abruptly where its far end meets a gap.
        for (indices in listOf(values.indices, values.indices.reversed())) {
            var previous = 0.0
            for (i in indices) {
                result[i] = if (!valid[i] || i == 0 || i == steps) 0.0 else
                    result[i].coerceIn(previous - limit, previous + limit)
                previous = result[i]
            }
        }
        return result
    }

    private fun sample(values: DoubleArray, distance: Double): Double {
        val at = (distance / stride).coerceIn(0.0, steps.toDouble())
        val i = min(steps - 1, at.toInt())
        return values[i] + (values[i+1] - values[i]) * (at-i)
    }

    // Distance drives the spokes, including through photo holds. Limit apparent
    // revolutions on compressed journeys to avoid high-frequency strobing.
    private val revolutions = min(length / (2 * PI * .34), duration * .75)
    fun phase(distance: Double) = 2 * PI * revolutions * (distance / length).coerceIn(0.0, 1.0)

    fun turn(distance: Double) = sample(bank, distance)
    fun cameraHeading(distance: Double) = Math.toDegrees(sample(follow, distance))
    fun slope(distance: Double) = sample(grade, distance)
}
