package com.mcpegsr.app

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLES30

/**
 * Compiles the generated GSR shaders with this phone's own GPU driver (offscreen EGL context),
 * so a broken shader is caught here instead of as a black screen inside Minecraft.
 */
object GlCheck {
    data class Report(val renderer: String, val glVersion: String, val ok: Boolean, val log: String) {
        val isAdreno: Boolean get() = renderer.contains("Adreno", ignoreCase = true)
    }

    fun compileFragmentShaders(sources: List<String>): Report {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            return Report("unknown", "unknown", false, "eglInitialize failed")
        }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_NONE,
        )
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            return Report("unknown", "unknown", false, "This device has no OpenGL ES 3 support")
        }
        val context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0
        )
        val surface = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        try {
            if (context == EGL14.EGL_NO_CONTEXT || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
                return Report("unknown", "unknown", false, "Could not create an OpenGL ES 3 context")
            }
            val renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: "unknown"
            val glVersion = GLES20.glGetString(GLES20.GL_VERSION) ?: "unknown"
            val log = StringBuilder()
            var ok = true
            sources.forEachIndexed { i, src ->
                // bgfx inserts a #version line at load time when the game's shader has none
                val code = if (Regex("""^\s*#\s*version""", RegexOption.MULTILINE).containsMatchIn(src)) src
                else "#version 310 es\n$src"
                val shader = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER)
                GLES30.glShaderSource(shader, code)
                GLES30.glCompileShader(shader)
                val status = IntArray(1)
                GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
                if (status[0] == 0) {
                    ok = false
                    log.append("Shader ${i + 1}: ").append(GLES30.glGetShaderInfoLog(shader).trim()).append('\n')
                }
                GLES30.glDeleteShader(shader)
            }
            if (ok) log.append("${sources.size} GSR shader(s) compiled on this GPU")
            return Report(renderer, glVersion, ok, log.toString().trim())
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            // no eglTerminate: the display is shared with the preview's GLSurfaceView
        }
    }
}
