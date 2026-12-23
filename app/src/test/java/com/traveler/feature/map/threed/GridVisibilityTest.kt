package com.traveler.feature.map.threed

import java.nio.FloatBuffer
import org.junit.Assert.*
import org.junit.Test

class GridVisibilityTest {
    private val identity = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

    @Test fun globeAndAtlasRetainEveryTriangleAndWinding() {
        for (cols in listOf(64, 128)) {
            val actual = GridVisibility(64, cols).indices().toList().chunked(6)
            val expected = (0 until 64).flatMap { r ->
                (0 until cols).map { c ->
                    val a = r * (cols + 1) + c
                    val b = a + cols + 1
                    listOf(a, b, a+1, a+1, b, b+1).map(Int::toShort)
                }
            }
            assertEquals(expected.size, actual.size)
            assertEquals(expected.toSet(), actual.toSet())
        }
    }

    private fun ranges(vertices: FloatArray, matrix: FloatArray = identity): List<Pair<Int,Int>> {
        val grid = GridVisibility(8, 16)
        grid.measure(FloatBuffer.wrap(vertices))
        val result = mutableListOf<Pair<Int,Int>>()
        grid.spans(matrix) { start, count -> result.add(start to count) }
        return result
    }

    @Test fun touchingNearPlaneOrCrossingTheSeamNeverDisappears() {
        val vertices = FloatArray(9 * 17 * 9)
        for (i in vertices.indices step 9) vertices[i + 2] = -2f
        assertTrue(ranges(vertices).isEmpty())
        vertices[(4 * 17 + 8) * 9 + 2] = -1f
        assertEquals(listOf(0 to 768), ranges(vertices))
        vertices[(4 * 17 + 8) * 9 + 2] = -2f
        vertices[(4 * 17 + 10) * 9 + 2] = 0f
        assertEquals(listOf(384 to 384), ranges(vertices))
    }

    @Test fun perspectiveCullingKeepsBlocksCrossingBehindTheCamera() {
        val m = identity.copyOf()
        m[10] = 0f
        m[11] = -1f
        m[15] = 0f
        val vertices = FloatArray(9 * 17 * 9)
        for (i in vertices.indices step 9) vertices[i + 2] = 1f
        assertTrue(ranges(vertices, m).isEmpty())
        vertices[2] = -1f
        assertEquals(listOf(0 to 384), ranges(vertices, m))
    }
}
