package com.mcpegsr.app

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.mcpegsr.core.GsrConfig
import com.mcpegsr.core.GsrShader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Live preview: renders a pixel-art test scene at a reduced resolution and upscales it with the
 * exact GSR shader the patcher generates (left half bilinear, right half GSR), magnified so the
 * difference is visible on a high-dpi phone screen.
 */
class GsrPreviewRenderer(
    private val onError: (String) -> Unit,
) : GLSurfaceView.Renderer {

    private data class Settings(val config: GsrConfig, val renderScale: Float, val zoom: Int)

    @Volatile private var settings = Settings(GsrConfig(), 0.5f, 3)
    private var builtFor: GsrConfig? = null

    private var viewW = 1
    private var viewH = 1
    private var vbo = 0
    private var sceneProg = 0
    private var gsrProg = 0
    private var blitProg = 0
    private val low = Target()
    private val disp = Target()

    private class Target {
        var tex = 0
        var fbo = 0
        var w = 0
        var h = 0
    }

    fun update(config: GsrConfig, renderScale: Float, zoom: Int) {
        settings = Settings(config.copy(temporal = false, debugSplit = true), renderScale, zoom)
    }

    override fun onSurfaceCreated(unused: GL10?, eglConfig: EGLConfig?) {
        val buf = ByteBuffer.allocateDirect(6 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)).position(0)
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 6 * 4, buf, GLES30.GL_STATIC_DRAW)
        sceneProg = program(SCENE_FS_HEAD + Shaders.scene + SCENE_FS_MAIN, "scene")
        blitProg = program(BLIT_FS, "blit")
        gsrProg = 0
        builtFor = null
        low.w = 0
        disp.w = 0
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        viewW = max(1, width)
        viewH = max(1, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        val s = settings
        if (builtFor != s.config) {
            if (gsrProg != 0) GLES30.glDeleteProgram(gsrProg)
            gsrProg = program(GsrShader.build(PREVIEW_INTERFACE, s.config).source, "GSR")
            builtFor = s.config
        }
        if (sceneProg == 0 || gsrProg == 0 || blitProg == 0) {
            GLES30.glClearColor(0.2f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val dw = max(8, viewW / s.zoom)
        val dh = max(8, viewH / s.zoom)
        val rw = max(4, (dw * s.renderScale).roundToInt())
        val rh = max(4, (dh * s.renderScale).roundToInt())
        ensure(low, rw, rh)
        ensure(disp, dw, dh)
        val ratio = rw.toFloat() / dw

        // 1) scene at render resolution (aliased, like the game's low-res 3D pass)
        bind(sceneProg, low.fbo, rw, rh)
        GLES30.glUniform1f(loc(sceneProg, "u_ratio"), ratio)
        GLES30.glUniform2f(loc(sceneProg, "u_jitter"), 0f, 0f)
        GLES30.glUniform2f(loc(sceneProg, "u_offset"), 530f - dw / 2f, 430f - dh / 2f)
        draw()

        // 2) GSR upscale to display resolution, with the same uniforms Minecraft provides
        bind(gsrProg, disp.fbo, dw, dh)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, low.tex)
        GLES30.glUniform1i(loc(gsrProg, "s_InputFinalColor"), 0)
        GLES30.glUniform4f(loc(gsrProg, "DisplayResolution"), dw.toFloat(), dh.toFloat(), 0f, 0f)
        GLES30.glUniform4f(loc(gsrProg, "RecipDisplayResolution"), 1f / dw, 1f / dh, 0f, 0f)
        GLES30.glUniform4f(loc(gsrProg, "RenderResolution"), rw.toFloat(), rh.toFloat(), 0f, 0f)
        GLES30.glUniform4f(loc(gsrProg, "ResolutionRatiosAndFPEpsilon"), ratio, 1f / ratio, 1e-5f, 0f)
        GLES30.glUniform4f(loc(gsrProg, "SubPixelJitterAndValidHistory"), 0f, 0f, 0f, 0f)
        GLES30.glUniform4f(loc(gsrProg, "TAAUpscalingParameters"), 1f, 1.5f, 1f, 0f)
        draw()

        // 3) magnify to the screen with nearest filtering
        bind(blitProg, 0, viewW, viewH)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, disp.tex)
        GLES30.glUniform1i(loc(blitProg, "u_tex"), 0)
        GLES30.glUniform1f(loc(blitProg, "u_zoom"), s.zoom.toFloat())
        draw()
    }

    private fun ensure(t: Target, w: Int, h: Int) {
        if (t.w == w && t.h == h && t.tex != 0) return
        val ids = IntArray(1)
        if (t.tex != 0) GLES30.glDeleteTextures(1, intArrayOf(t.tex), 0)
        if (t.fbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(t.fbo), 0)
        GLES30.glGenTextures(1, ids, 0)
        t.tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t.tex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, w, h)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenFramebuffers(1, ids, 0)
        t.fbo = ids[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, t.fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, t.tex, 0)
        t.w = w
        t.h = h
    }

    private fun bind(prog: Int, fbo: Int, w: Int, h: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glUseProgram(prog)
    }

    private fun draw() {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun loc(prog: Int, name: String) = GLES30.glGetUniformLocation(prog, name)

    private fun compile(type: Int, src: String, label: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            onError("$label shader: ${GLES30.glGetShaderInfoLog(s).trim()}")
            GLES30.glDeleteShader(s)
            return 0
        }
        return s
    }

    private fun program(fs: String, label: String): Int {
        val v = compile(GLES30.GL_VERTEX_SHADER, VS, "$label vertex")
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fs, label)
        if (v == 0 || f == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glBindAttribLocation(p, 0, "a_pos")
        GLES30.glLinkProgram(p)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            onError("$label link: ${GLES30.glGetProgramInfoLog(p).trim()}")
            GLES30.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private object Shaders {
        val scene: String by lazy {
            GsrPreviewRenderer::class.java.getResourceAsStream("/gsr/preview_scene.glsl")!!
                .use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }

    companion object {
        private const val VS = """#version 300 es
in vec2 a_pos;
out highp vec2 v_texcoord0;
void main() {
    v_texcoord0 = a_pos * 0.5 + 0.5;
    gl_Position = vec4(a_pos, 0.0, 1.0);
}
"""
        private const val SCENE_FS_HEAD = "#version 300 es\nprecision highp float;\n"
        private const val SCENE_FS_MAIN = """
uniform highp vec2 u_jitter;
uniform highp float u_ratio;
out vec4 o;
void main() {
    highp vec2 rp = gl_FragCoord.xy + vec2(u_jitter.x, -u_jitter.y);
    o = vec4(scene(rp / u_ratio), 1.0);
}
"""
        private const val BLIT_FS = """#version 300 es
precision mediump float;
uniform highp sampler2D u_tex;
uniform highp float u_zoom;
out vec4 o;
void main() {
    ivec2 size = textureSize(u_tex, 0);
    ivec2 p = min(ivec2(gl_FragCoord.xy / u_zoom), size - ivec2(1));
    o = vec4(texelFetch(u_tex, p, 0).rgb, 1.0);
}
"""
        /** Same declarations as Minecraft's TAAU pass, at ES 3.00 so the preview runs everywhere. */
        const val PREVIEW_INTERFACE = """#version 300 es
precision mediump float;
precision highp int;
uniform highp sampler2D s_InputBufferMotionVectors;
uniform highp sampler2D s_InputFinalColor;
uniform highp sampler2D s_InputTAAHistory;
uniform highp vec4 DisplayResolution;
uniform highp vec4 RecipDisplayResolution;
uniform highp vec4 RenderResolution;
uniform highp vec4 ResolutionRatiosAndFPEpsilon;
uniform highp vec4 SubPixelJitterAndValidHistory;
uniform highp vec4 TAAUpscalingParameters;
in highp vec2 v_texcoord0;
layout(location = 0) out highp vec4 bgfx_FragData0;
void main() { bgfx_FragData0 = vec4(0.0); }
"""
    }
}
