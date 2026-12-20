package com.traveler.feature.map.renderer

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MapNetworksTest {
    private fun line(l: Float, r: Float, t: Float, b: Float, type: String = "ROAD", name: String = "Road") =
        PreparedBasemapBoundary(name, type, l, r, t, b, floatArrayOf(l, t, r, b))

    @Test fun crossesTheDateLineWithoutRepeatingLongSegmentsOrDrawingFerries() {
        val lines = listOf(
            line(.986f, 1.006f, .49f, .515f, "RIVER"),
            line(.001f, .015f, .48f, .51f),
            line(.004f, .01f, .49f, .51f, name = "Ferry"),
            line(.99f, 1f, .49f, .51f, "ADMIN_1"),
            line(.002f, .006f, .514f, .516f)
        )
        val ring = PreparedPolygonRing(.991f, .998f, .498f, .501f,
            floatArrayOf(.991f,.498f, .998f,.501f, .998f,.498f))
        val map = PreparedBasemap(listOf(
            PreparedBasemapPolygon("Urban area", false, .991f, .998f, .498f, .501f, listOf(ring)),
            PreparedBasemapPolygon("Lake", true, .991f, .998f, .498f, .501f, listOf(ring))
        ), lines, emptyList(), 16)
        val grid = NetworkGrid.of(map)
        assertSame(grid, NetworkGrid.of(map))
        val window = grid.Window()
        for (world in listOf(1, 0, -1, 2)) {
            val visible = mutableListOf<Pair<Int, Int>>()
            window.visit(world - .015, .49, world + .015, .512) { id, shift ->
                visible.add(id to shift.toInt())
            }
            assertEquals(listOf(0 to world - 1, 2 to world - 1, 3 to world), visible.sortedBy { it.first })
        }
    }

    @Test fun movingWindowsMatchExhaustiveIntersectionAtLocalAndRegionalScales() {
        val random = Random(125)
        val lines = List(3500) {
            val left = random.nextFloat()
            val top = random.nextFloat() * .98f
            line(left, left + random.nextFloat() * .02f, top, top + random.nextFloat() * .02f)
        }
        val grid = NetworkGrid(PreparedBasemap(emptyList(), lines, emptyList(), 7000))
        val first = grid.Window()
        val second = grid.Window()
        repeat(160) { frame ->
            val left = random.nextDouble(-.03, 1.0)
            val top = random.nextDouble(-.01, .99)
            val right = left + if (frame % 2 == 0) .003 else .03
            val bottom = top + if (frame % 3 == 0) .055 else .014
            val expected = mutableMapOf<Int, Int>()
            lines.forEachIndexed { id, line ->
                if (line.minWy <= bottom && line.maxWy >= top) for (offset in -1..1) {
                    if (line.minWx.toDouble() + offset <= right && line.maxWx.toDouble() + offset >= left)
                        expected[id] = offset
                }
            }
            for (window in listOf(first, second)) {
                val actual = mutableMapOf<Int, Int>()
                window.visit(left, top, right, bottom) { id, offset -> check(actual.put(id, offset.toInt()) == null) }
                assertEquals(expected, actual)
            }
        }
    }
}
