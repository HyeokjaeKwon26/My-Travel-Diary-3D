package com.traveler.feature.map.threed

import android.opengl.GLES20 as GL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Keep the Android Surface full-size for its entire lifetime. A change in the
 * power budget only reallocates this private target. Nothing is presented
 * until the entire replacement frame, including its depth pass, is ready. */
internal class PlaybackTarget {
    private val quad=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f));position(0)
    }
    private var width=0
    private var height=0
    private var texture=0
    private var depth=0
    private var target=0
    private var program=0
    private var failed=false

    private fun drop() {
        if(target!=0) GL.glDeleteFramebuffers(1,intArrayOf(target),0)
        if(depth!=0) GL.glDeleteRenderbuffers(1,intArrayOf(depth),0)
        if(texture!=0) GL.glDeleteTextures(1,intArrayOf(texture),0)
        texture=0;depth=0;target=0;width=0;height=0
    }

    fun release() {
        drop()
        if(program!=0) GL.glDeleteProgram(program)
        program=0
    }

    private fun program():Boolean {
        program=GL.glCreateProgram()
        if(program==0) return false
        fun add(type:Int, code:String) {
            val shader=GL.glCreateShader(type)
            GL.glShaderSource(shader,code)
            GL.glCompileShader(shader)
            GL.glAttachShader(program,shader)
            GL.glDeleteShader(shader)
        }
        add(GL.GL_VERTEX_SHADER,"attribute vec2 p; varying vec2 uv; void main(){uv=p*.5+.5;gl_Position=vec4(p,0.,1.);}")
        add(GL.GL_FRAGMENT_SHADER,"precision mediump float; varying vec2 uv; uniform sampler2D s; void main(){gl_FragColor=vec4(texture2D(s,uv).rgb,1.);}")
        GL.glBindAttribLocation(program,0,"p")
        GL.glLinkProgram(program)
        val ok=IntArray(1)
        GL.glGetProgramiv(program,GL.GL_LINK_STATUS,ok,0)
        return ok[0]!=0
    }

    private fun allocate(w:Int,h:Int):Boolean {
        if (target!=0 && width==w && height==h) return true
        drop()
        if (program==0 && !program()) return false
        val name=IntArray(1)
        GL.glActiveTexture(GL.GL_TEXTURE4)
        GL.glGenTextures(1,name,0);texture=name[0]
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        GL.glTexImage2D(GL.GL_TEXTURE_2D,0,GL.GL_RGBA,w,h,0,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,null)
        GL.glGenRenderbuffers(1,name,0);depth=name[0]
        GL.glBindRenderbuffer(GL.GL_RENDERBUFFER,depth)
        GL.glRenderbufferStorage(GL.GL_RENDERBUFFER,GL.GL_DEPTH_COMPONENT16,w,h)
        GL.glGenFramebuffers(1,name,0);target=name[0]
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,target)
        GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER,GL.GL_COLOR_ATTACHMENT0,GL.GL_TEXTURE_2D,texture,0)
        GL.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER,GL.GL_DEPTH_ATTACHMENT,GL.GL_RENDERBUFFER,depth)
        val ready=target!=0 && texture!=0 && depth!=0 &&
            GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER)==GL.GL_FRAMEBUFFER_COMPLETE
        GL.glBindRenderbuffer(GL.GL_RENDERBUFFER,0)
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,0)
        GL.glBindTexture(GL.GL_TEXTURE_2D,0)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        width=w;height=h
        return ready
    }

    fun draw(w:Int,h:Int,scale:Float,scene:(Int,Int)->Unit) {
        if (scale>=.999f || failed) { scene(w,h);return }
        if (!allocate((w*scale).toInt().coerceAtLeast(1),(h*scale).toInt().coerceAtLeast(1))) {
            failed=true
            release()
            scene(w,h)
            return
        }
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,target)
        try { scene(width,height) } finally { GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,0) }
        GL.glViewport(0,0,w,h)
        GL.glDisable(GL.GL_DEPTH_TEST)
        GL.glDisable(GL.GL_BLEND)
        GL.glUseProgram(program)
        GL.glActiveTexture(GL.GL_TEXTURE4)
        GL.glBindTexture(GL.GL_TEXTURE_2D,texture)
        GL.glUniform1i(GL.glGetUniformLocation(program,"s"),4)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER,0)
        GL.glEnableVertexAttribArray(0)
        GL.glVertexAttribPointer(0,2,GL.GL_FLOAT,false,0,quad)
        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP,0,4)
        GL.glDisableVertexAttribArray(0)
        GL.glBindTexture(GL.GL_TEXTURE_2D,0)
        GL.glActiveTexture(GL.GL_TEXTURE0)
        GL.glEnable(GL.GL_DEPTH_TEST)
        GL.glEnable(GL.GL_BLEND)
    }
}
