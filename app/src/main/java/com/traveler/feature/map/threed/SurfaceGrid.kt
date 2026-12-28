package com.traveler.feature.map.threed

import android.opengl.GLES20 as GL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Each cell still draws the original two triangles. Reject a block only when a
 * homogeneous clip plane excludes its entire box, including curved edges and
 * the antimeridian. No projection division, even for points behind the eye.
 */
internal class GridVisibility(val rows: Int, val columns: Int) {
    companion object {
        const val BLOCK = 8
        const val ELEMENTS = BLOCK * BLOCK * 6
    }

    init {
        require(rows > 0 && columns > 0 && rows % BLOCK == 0 && columns % BLOCK == 0)
        require((rows + 1L) * (columns + 1L) <= 65536)
    }

    private val blocks = (columns / BLOCK) * (rows / BLOCK)
    private val boxes = FloatArray(blocks * 6)
    private val planes = FloatArray(24)

    fun indices(): ShortArray {
        val result = ShortArray(rows * columns * 6)
        var k = 0
        for (top in 0 until rows step BLOCK) for (left in 0 until columns step BLOCK) {
            for (r in top until top + BLOCK) for (c in left until left + BLOCK) {
                val a = r * (columns + 1) + c
                val b = a + columns + 1
                result[k++] = a.toShort()
                result[k++] = b.toShort()
                result[k++] = (a + 1).toShort()
                result[k++] = (a + 1).toShort()
                result[k++] = b.toShort()
                result[k++] = (b + 1).toShort()
            }
        }
        return result
    }

    fun measure(vertices: FloatBuffer, stride: Int = 9) {
        require(stride >= 3 && vertices.remaining() == (rows + 1) * (columns + 1) * stride)
        var box = 0
        for (top in 0 until rows step BLOCK) for (left in 0 until columns step BLOCK) {
            for (axis in 0..2) {
                boxes[box + axis] = Float.POSITIVE_INFINITY
                boxes[box + axis + 3] = Float.NEGATIVE_INFINITY
            }
            for (r in top..top + BLOCK) for (c in left..left + BLOCK) {
                val vertex = (r * (columns + 1) + c) * stride
                for (axis in 0..2) {
                    val coord = vertices.get(vertex + axis)
                    val slot = box + axis
                    if (coord < boxes[slot]) boxes[slot] = coord
                    if (coord > boxes[slot + 3]) boxes[slot + 3] = coord
                }
            }
            box += 6
        }
    }

    private fun visible(box: Int): Boolean {
        for (i in 0 until 24 step 4) {
            var support = planes[i + 3]
            for (axis in 0..2) {
                val slope = planes[i + axis]
                support += slope * boxes[box + axis + if (slope >= 0f) 3 else 0]
            }
            // Coordinates are in Earth radii. Leave room for GPU rounding at the limb.
            if (support < -0.00001f) return false
        }
        return true
    }

    fun spans(matrix: FloatArray, submit: (Int, Int) -> Unit) {
        for (i in 0..5) for (j in 0..3) {
            val axis = matrix[4 * j + i / 2]
            planes[4 * i + j] = matrix[4 * j + 3] + if (i % 2 == 0) axis else -axis
        }
        var start = -1
        for (i in 0..blocks) {
            if (i < blocks && visible(i * 6)) {
                if (start < 0) start = i
            } else if (start >= 0) {
                submit(start * ELEMENTS, (i - start) * ELEMENTS)
                start = -1
            }
        }
    }
}

/** Owned by one renderer and one EGL context. Texture changes often reuse the same base. */
internal class SurfaceGrid(rows: Int, columns: Int) {
    private val layout = GridVisibility(rows, columns)
    private val names = IntArray(2)
    private var current: FloatBuffer? = null

    fun draw(vertices: FloatBuffer, matrix: FloatArray, position: Int, color: Int, uv: Int) {
        if (names[0] == 0) {
            GL.glGenBuffers(2, names, 0)
            check(names[0] != 0 && names[1] != 0)
            val indices = layout.indices()
            val data = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            data.put(indices).position(0)
            GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, names[1])
            GL.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, data, GL.GL_STATIC_DRAW)
        } else GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, names[1])
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, names[0])
        if (vertices !== current) {
            vertices.position(0)
            layout.measure(vertices)
            GL.glBufferData(GL.GL_ARRAY_BUFFER, vertices.remaining() * 4, vertices, GL.GL_STATIC_DRAW)
            current = vertices
        }
        GL.glEnableVertexAttribArray(position)
        GL.glEnableVertexAttribArray(color)
        GL.glEnableVertexAttribArray(uv)
        GL.glVertexAttribPointer(position, 3, GL.GL_FLOAT, false, 36, 0)
        GL.glVertexAttribPointer(color, 4, GL.GL_FLOAT, false, 36, 12)
        GL.glVertexAttribPointer(uv, 2, GL.GL_FLOAT, false, 36, 28)
        layout.spans(matrix) { first, count ->
            GL.glDrawElements(GL.GL_TRIANGLES, count, GL.GL_UNSIGNED_SHORT, first * 2)
        }
        GL.glDisableVertexAttribArray(position)
        GL.glDisableVertexAttribArray(color)
        GL.glDisableVertexAttribArray(uv)
        GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (names[0] != 0) GL.glDeleteBuffers(2, names, 0)
        names.fill(0)
        current = null
    }
}
