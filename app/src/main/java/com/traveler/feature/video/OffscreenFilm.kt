package com.traveler.feature.video

import android.graphics.Bitmap
import android.opengl.EGL14 as E
import android.opengl.EGLConfig
import android.opengl.GLES20 as GL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Private GLES surface for the editor, kept on a single render thread until close. */
internal class OffscreenFilm(private val width: Int, private val height: Int) : AutoCloseable {
    private val display = E.eglGetDisplay(E.EGL_DEFAULT_DISPLAY)
    private var context = E.EGL_NO_CONTEXT
    private var surface = E.EGL_NO_SURFACE
    private val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
    private val rgba = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val flip = android.graphics.Matrix().apply {
        setScale(1f, -1f)
        postTranslate(0f, height.toFloat())
    }

    init {
        try {
            check(display != E.EGL_NO_DISPLAY && E.eglInitialize(display, null, 0, null, 0))
            val specs = intArrayOf(E.EGL_SURFACE_TYPE, E.EGL_PBUFFER_BIT, E.EGL_RENDERABLE_TYPE,
                E.EGL_OPENGL_ES2_BIT, E.EGL_RED_SIZE, 8, E.EGL_GREEN_SIZE, 8, E.EGL_BLUE_SIZE, 8,
                E.EGL_ALPHA_SIZE, 8, E.EGL_DEPTH_SIZE, 16, E.EGL_NONE)
            val configs = arrayOfNulls<EGLConfig>(1)
            check(E.eglChooseConfig(display, specs, 0, configs, 0, 1, IntArray(1), 0))
            val config = checkNotNull(configs[0])
            context = E.eglCreateContext(display, config, E.EGL_NO_CONTEXT,
                intArrayOf(E.EGL_CONTEXT_CLIENT_VERSION, 2, E.EGL_NONE), 0)
            check(context != E.EGL_NO_CONTEXT)
            surface = E.eglCreatePbufferSurface(display, config,
                intArrayOf(E.EGL_WIDTH, width, E.EGL_HEIGHT, height, E.EGL_NONE), 0)
            check(surface != E.EGL_NO_SURFACE && E.eglMakeCurrent(display, surface, surface, context))
        } catch (failure: Throwable) { close(); throw failure }
    }

    fun capture(image: Bitmap) {
        pixels.clear()
        android.os.Trace.beginSection("Diary.readback")
        try { GL.glReadPixels(0, 0, width, height, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixels) }
        finally { android.os.Trace.endSection() }
        check(GL.glGetError() == GL.GL_NO_ERROR)
        // Android ARGB_8888 uses RGBA byte order for raw buffer transfers. Only flip the Y axis.
        pixels.rewind()
        rgba.setHasAlpha(false)
        rgba.copyPixelsFromBuffer(pixels)
        android.graphics.Canvas(image).drawBitmap(rgba, flip, null)
    }

    override fun close() {
        rgba.recycle()
        if (display == E.EGL_NO_DISPLAY) return
        E.eglMakeCurrent(display, E.EGL_NO_SURFACE, E.EGL_NO_SURFACE, E.EGL_NO_CONTEXT)
        if (surface != E.EGL_NO_SURFACE) E.eglDestroySurface(display, surface)
        if (context != E.EGL_NO_CONTEXT) E.eglDestroyContext(display, context)
        E.eglReleaseThread()
        E.eglTerminate(display)
    }
}
