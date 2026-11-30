package org.librehu.dashcam.record.gl

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** EGL display + OpenGL ES 2 context able to draw into a MediaCodec input surface (EGL_RECORDABLE_ANDROID). */
class EglCore {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    val context: EGLContext
    private val pbuffer: EGLSurface

    init {
        check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize" }
        val attribs =
            intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0) && n[0] > 0) { "no recordable EGL config" }
        config = configs[0]!!
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(pbuffer)
    }

    fun windowSurface(surface: Any): EGLSurface {
        val s = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(s != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface 0x${Integer.toHexString(EGL14.eglGetError())}" }
        return s
    }

    fun makeCurrent(s: EGLSurface) {
        check(EGL14.eglMakeCurrent(display, s, s, context)) { "eglMakeCurrent" }
    }

    fun makeNothingCurrent() = makeCurrent(pbuffer)

    fun swap(s: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, s)

    fun presentationTime(
        s: EGLSurface,
        nanos: Long,
    ) = EGLExt.eglPresentationTimeANDROID(display, s, nanos)

    fun release(s: EGLSurface) {
        EGL14.eglDestroySurface(display, s)
    }

    fun surfaceSize(s: EGLSurface): Pair<Int, Int> {
        val v = IntArray(1)
        EGL14.eglQuerySurface(display, s, EGL14.EGL_WIDTH, v, 0)
        val w = v[0]
        EGL14.eglQuerySurface(display, s, EGL14.EGL_HEIGHT, v, 0)
        return w to v[0]
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, pbuffer)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}

/**
 * Draws a full-frame textured quad: the camera picture (external OES texture of a SurfaceTexture, or a 2D texture
 * filled from a Bitmap) with the user's flip / mirror, then the overlay (2D texture, premultiplied alpha) on top.
 */
class FrameRenderer {
    private val oes = program(FRAGMENT_OES)
    private val tex2d = program(FRAGMENT_2D)
    private val quad: FloatBuffer =
        ByteBuffer.allocateDirect(QUAD.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(QUAD)
            position(0)
        }
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    /** Rows of a Bitmap go top to bottom, GL textures bottom to top. */
    val bitmapMatrix = FloatArray(16).also {
        Matrix.setIdentityM(it, 0)
        Matrix.translateM(it, 0, 0f, 1f, 0f)
        Matrix.scaleM(it, 0, 1f, -1f, 1f)
    }

    fun newTexture(external: Boolean): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        val target = if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D
        GLES20.glBindTexture(target, t[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    /** Uploads [b] into 2D texture [tex]; [allocated] = same size already uploaded once (then only the pixels). */
    fun upload(
        tex: Int,
        b: Bitmap,
        allocated: Boolean,
    ) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        if (allocated) GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, b) else GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
    }

    /** Clears to black and sets the viewport to the [w]×[h] area of the target that keeps the [srcW]:[srcH] aspect. */
    fun viewport(
        targetW: Int,
        targetH: Int,
        srcW: Int,
        srcH: Int,
    ) {
        GLES20.glViewport(0, 0, targetW, targetH)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (srcW <= 0 || srcH <= 0) return
        val scale = minOf(targetW.toFloat() / srcW, targetH.toFloat() / srcH)
        val w = (srcW * scale).toInt()
        val h = (srcH * scale).toInt()
        GLES20.glViewport((targetW - w) / 2, (targetH - h) / 2, w, h)
    }

    /** The picture: [tex] (OES when [external]) with texture matrix [texMatrix]. */
    fun drawFrame(
        tex: Int,
        external: Boolean,
        texMatrix: FloatArray,
    ) {
        GLES20.glDisable(GLES20.GL_BLEND)
        draw(if (external) oes else tex2d, if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, tex, texMatrix)
    }

    /** The overlay texture over the whole viewport (premultiplied alpha). */
    fun drawOverlay(tex: Int) {
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        draw(tex2d, GLES20.GL_TEXTURE_2D, tex, bitmapMatrix)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun draw(
        p: Program,
        target: Int,
        tex: Int,
        texMatrix: FloatArray,
    ) {
        GLES20.glUseProgram(p.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, tex)
        GLES20.glUniformMatrix4fv(p.mvp, 1, false, identity, 0)
        GLES20.glUniformMatrix4fv(p.tex, 1, false, texMatrix, 0)
        quad.position(0)
        GLES20.glVertexAttribPointer(p.pos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(p.pos)
        quad.position(2)
        GLES20.glVertexAttribPointer(p.coord, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(p.coord)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(p.pos)
        GLES20.glDisableVertexAttribArray(p.coord)
        GLES20.glBindTexture(target, 0)
    }

    fun deleteTexture(tex: Int) = GLES20.glDeleteTextures(1, intArrayOf(tex), 0)

    private class Program(
        val id: Int,
        val pos: Int,
        val coord: Int,
        val mvp: Int,
        val tex: Int,
    )

    private fun program(fragment: String): Program {
        val vs = shader(GLES20.GL_VERTEX_SHADER, VERTEX)
        val fs = shader(GLES20.GL_FRAGMENT_SHADER, fragment)
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vs)
        GLES20.glAttachShader(id, fs)
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "link: " + GLES20.glGetProgramInfoLog(id) }
        return Program(
            id,
            GLES20.glGetAttribLocation(id, "aPosition"),
            GLES20.glGetAttribLocation(id, "aTexCoord"),
            GLES20.glGetUniformLocation(id, "uMvp"),
            GLES20.glGetUniformLocation(id, "uTexMatrix"),
        )
    }

    private fun shader(
        type: Int,
        src: String,
    ): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { "shader: " + GLES20.glGetShaderInfoLog(s) }
        return s
    }

    companion object {
        /** x, y, s, t of a full-viewport triangle strip. */
        private val QUAD = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)

        private const val VERTEX =
            "uniform mat4 uMvp;\nuniform mat4 uTexMatrix;\nattribute vec4 aPosition;\nattribute vec4 aTexCoord;\n" +
                "varying vec2 vTexCoord;\nvoid main() {\n  gl_Position = uMvp * aPosition;\n  vTexCoord = (uTexMatrix * aTexCoord).xy;\n}\n"

        private const val FRAGMENT_OES =
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float;\nvarying vec2 vTexCoord;\n" +
                "uniform samplerExternalOES sTexture;\nvoid main() {\n  gl_FragColor = texture2D(sTexture, vTexCoord);\n}\n"

        private const val FRAGMENT_2D =
            "precision mediump float;\nvarying vec2 vTexCoord;\nuniform sampler2D sTexture;\n" +
                "void main() {\n  gl_FragColor = texture2D(sTexture, vTexCoord);\n}\n"

        /** Texture matrix for the user's choices: [flip] = turned 180°, [mirror] = left-right; applied after [base]. */
        fun userMatrix(
            base: FloatArray,
            flip: Boolean,
            mirror: Boolean,
        ): FloatArray {
            val u = FloatArray(16)
            Matrix.setIdentityM(u, 0)
            var sx = 1f
            var sy = 1f
            if (flip) {
                sx = -sx
                sy = -sy
            }
            if (mirror) sx = -sx
            Matrix.translateM(u, 0, 0.5f, 0.5f, 0f)
            Matrix.scaleM(u, 0, sx, sy, 1f)
            Matrix.translateM(u, 0, -0.5f, -0.5f, 0f)
            val out = FloatArray(16)
            Matrix.multiplyMM(out, 0, base, 0, u, 0)
            return out
        }
    }
}
