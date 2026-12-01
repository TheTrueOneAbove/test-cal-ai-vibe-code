package com.mcpegsr.core

/**
 * Builds synthetic `Upscaling.material.bin` files with the same record layout the game uses
 * (field order transcribed from lazurite's writer). Shader code is our own stand-in that only
 * mirrors the vanilla TAAU *interface* (uniform / varying names and types).
 */
object MaterialFixture {
    val TAAU_FRAGMENT_ESSL = """
        #version 310 es
        /* stand-in for the game's TAAU fragment shader: same interface, trivial body */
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
        highp vec3 helper(highp vec2 p) { // a helper function that must be dropped
            return texelFetch(s_InputFinalColor, ivec2(p), 0).xyz;
        }
        void main() {
            highp vec2 p = DisplayResolution.xy * v_texcoord0 * ResolutionRatiosAndFPEpsilon.x;
            bgfx_FragData0 = vec4(helper(p) + texture(s_InputTAAHistory, v_texcoord0).xyz * 0.0
                + texture(s_InputBufferMotionVectors, v_texcoord0).xyz * 0.0
                + vec3(RecipDisplayResolution.x + RenderResolution.x + SubPixelJitterAndValidHistory.x
                + TAAUpscalingParameters.x) * 0.0, 0.0);
        }
    """.trimIndent()

    val TAAU_VERTEX_ESSL = """
        #version 310 es
        in vec3 a_position;
        in vec2 a_texcoord0;
        out vec2 v_texcoord0;
        void main() {
            v_texcoord0 = a_texcoord0;
            gl_Position = vec4(a_position.xy * 2.0 - vec2(1.0), a_position.z, 1.0);
        }
    """.trimIndent()

    val FALLBACK_FRAGMENT_ESSL = """
        #version 310 es
        precision mediump float;
        layout(location = 0) out highp vec4 bgfx_FragData0;
        void main() { bgfx_FragData0 = vec4(0.0); }
    """.trimIndent()

    private val FRAGMENT_UNIFORMS = listOf(
        "s_InputBufferMotionVectors" to 0x10, "s_InputFinalColor" to 0x10, "s_InputTAAHistory" to 0x10,
        "DisplayResolution" to 2, "RecipDisplayResolution" to 2, "RenderResolution" to 2,
        "ResolutionRatiosAndFPEpsilon" to 2, "SubPixelJitterAndValidHistory" to 2, "TAAUpscalingParameters" to 2,
    )

    fun bgfx(magic: String, code: String, uniforms: List<Pair<String, Int>>, attributes: List<Int>? = null): ByteArray {
        val w = LeWriter()
        w.bytes(magic.toByteArray())
        w.u8(5)
        w.u32(0x3C3E1A6FL)
        w.u16(uniforms.size)
        uniforms.forEachIndexed { i, (name, type) ->
            w.u8(name.length); w.bytes(name.toByteArray())
            w.u8(type); w.u8(1); w.u16(i); w.u16(1)
        }
        val bytes = code.toByteArray()
        w.u32(bytes.size.toLong()); w.bytes(bytes); w.u8(0)
        if (attributes != null) {
            w.u8(attributes.size); attributes.forEach { w.u16(it) }
            w.u16(0)
        }
        return w.toByteArray()
    }

    private class Shader(val stage: String, val platform: String, val platformIndex: Int, val blob: ByteArray)

    private fun LeWriter.shaderDefinition(s: Shader, inputs: List<String>) {
        string(s.stage); string(s.platform)
        u8(if (s.stage == "Vertex") 0 else 1); u8(s.platformIndex)
        u16(inputs.size)
        inputs.forEachIndexed { i, name ->
            string(name); u8(1); u8(i); u8(0); bool(false)
            bool(i % 2 == 0); if (i % 2 == 0) u8(2)   // precision present on some inputs
            bool(i == 1); if (i == 1) u8(1)           // interpolation present on one
        }
        u64(0x5F7E4E1D2C3B4A59L)
        array(s.blob)
    }

    /**
     * @param version material format version (25 or 26 change some records)
     * @param withVulkan add a binary (SPIR-V-like) Vulkan TAAU fragment that cannot be patched
     * @param taauFragment fragment code to use for the ESSL TAAU pass
     */
    fun build(version: Long = 26, withVulkan: Boolean = true, taauFragment: String = TAAU_FRAGMENT_ESSL): ByteArray {
        val essl = if (version >= 25) 8 else 9
        val vulkan = if (version >= 26) 11 else 10
        val w = LeWriter()
        w.u64(MaterialBin.MAGIC)
        w.string(MaterialBin.DEFINITION)
        w.u64(version)
        w.bytes("ENON".toByteArray())
        w.string("Upscaling")
        w.bool(false) // no parent

        // buffers
        val buffers = listOf("s_InputBufferMotionVectors", "s_InputFinalColor", "s_InputTAAHistory")
        w.u8(buffers.size)
        buffers.forEachIndexed { i, name ->
            w.string(name); w.u16(i); w.u8(1); w.u8(2); w.bool(false); w.u8(1)
            w.string(""); w.u32(1); w.u8(i)
            if (version >= 26) w.u32(0)
            w.bool(true); w.u8(if (i == 2) 1 else 0) // sampler state
            w.bool(i == 0); if (i == 0) w.string("white")
            w.bool(false)
            w.bool(false)
        }

        // uniforms: vec4 with default, mat4 without, external
        val uniforms = FRAGMENT_UNIFORMS.filter { it.second == 2 }.map { it.first }
        w.u16(uniforms.size + 2)
        uniforms.forEach { name ->
            w.string(name); w.u16(2); w.u32(1); w.bool(true)
            repeat(4) { w.f32(1f) }
        }
        w.string("CurrentViewProjectionMatrixUniform"); w.u16(4); w.u32(1); w.bool(false)
        w.string("SomeExternal"); w.u16(5)

        // uniform overrides
        w.u16(1); w.string("RenderResolution"); w.string("BUILTIN_Something")

        // passes
        w.u16(2)
        writePass(w, version, "Fallback", listOf(
            listOf(
                Shader("Vertex", "ESSL_310", essl, bgfx("VSH", TAAU_VERTEX_ESSL, emptyList(), listOf(1, 16))),
                Shader("Fragment", "ESSL_310", essl, bgfx("FSH", FALLBACK_FRAGMENT_ESSL, emptyList())),
            )
        ))
        val taauVariant = buildList {
            add(Shader("Vertex", "ESSL_310", essl, bgfx("VSH", TAAU_VERTEX_ESSL, emptyList(), listOf(1, 16))))
            add(Shader("Fragment", "ESSL_310", essl, bgfx("FSH", taauFragment, FRAGMENT_UNIFORMS)))
            if (withVulkan) {
                add(Shader("Fragment", "Vulkan", vulkan,
                    bgfx("FSH", "\u0003\u0002#\u0007binary-spirv-stand-in", FRAGMENT_UNIFORMS)))
            }
        }
        writePass(w, version, "TAAU", listOf(taauVariant, taauVariant))

        w.u64(MaterialBin.MAGIC)
        return w.toByteArray()
    }

    private fun writePass(w: LeWriter, version: Long, name: String, variants: List<List<Shader>>) {
        w.string(name)
        w.string("11111111111111")
        w.string(if (name == "TAAU") "Fallback" else "")
        w.bool(true); w.u16(0)
        // flag domain
        w.u16(1)
        w.string("Instancing")
        if (version >= 26) {
            w.u16(2); w.string("Off"); w.string("On")
        } else {
            w.string("Off")
        }
        if (version >= 23) w.u32(1268872610L)
        w.u16(variants.size)
        variants.forEachIndexed { vi, shaders ->
            w.bool(true)
            w.u16(1)
            w.u16(shaders.size)
            w.string("Instancing"); w.string(if (vi == 0) "Off" else "On")
            shaders.forEach { s ->
                w.shaderDefinition(s, if (s.stage == "Vertex") listOf("position", "texcoord0") else listOf("texcoord0"))
            }
        }
    }
}
