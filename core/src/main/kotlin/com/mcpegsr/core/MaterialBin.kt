package com.mcpegsr.core

/**
 * Reader for RenderDragon `*.material.bin` files (format versions 22-26, the layout documented
 * by the lazurite project: https://github.com/veka0/lazurite).
 *
 * The file is a flat sequence of length-prefixed records with no absolute offsets, so we walk the
 * whole structure to find where every shader blob lives, and patch by splicing new blobs into the
 * original bytes. Everything we do not touch is copied byte for byte.
 */
class MaterialBin private constructor(
    val bytes: ByteArray,
    val version: Long,
    val name: String,
    val passes: List<PassInfo>,
    val shaders: List<ShaderEntry>,
) {
    data class PassInfo(val name: String, val variantCount: Int)

    /** One compiled shader inside the material. */
    class ShaderEntry(
        val passName: String,
        val variantIndex: Int,
        val variantFlags: Map<String, String>,
        val stage: String,
        val platform: String,
        /** Offset of the u32 length prefix of the bgfx blob. */
        internal val blobOffset: Int,
        /** Offset just past the end of the bgfx blob. */
        internal val blobEnd: Int,
        val shader: BgfxShader,
    ) {
        val isTextShader: Boolean get() = platform.startsWith("ESSL") || platform.startsWith("GLSL")
        override fun toString() = "$passName#$variantIndex $stage/$platform $variantFlags"
    }

    /**
     * Returns a new material.bin where the blob of each shader in [replacements] is replaced.
     * All other bytes are identical to the input.
     */
    fun withReplacedShaders(replacements: Map<ShaderEntry, BgfxShader>): ByteArray {
        if (replacements.isEmpty()) return bytes.copyOf()
        val w = LeWriter()
        var cursor = 0
        for (entry in shaders) {
            val newShader = replacements[entry] ?: continue
            w.bytes(bytes.copyOfRange(cursor, entry.blobOffset))
            w.array(newShader.serialize())
            cursor = entry.blobEnd
        }
        w.bytes(bytes.copyOfRange(cursor, bytes.size))
        return w.toByteArray()
    }

    companion object {
        const val MAGIC = 168942106L // 0x0A11DA1A
        const val DEFINITION = "RenderDragon.CompiledMaterialDefinition"
        const val MIN_VERSION = 22L
        const val MAX_VERSION = 26L

        fun parse(bytes: ByteArray): MaterialBin {
            val r = LeReader(bytes)
            if (bytes.size < 8 || r.u64() != MAGIC) throw MaterialFormatException("Not a material.bin file (bad magic)")
            if (r.string() != DEFINITION) throw MaterialFormatException("Not a RenderDragon compiled material")
            val version = r.u64()
            if (version !in MIN_VERSION..MAX_VERSION) {
                throw MaterialFormatException(
                    "Unsupported material format version $version (supported: $MIN_VERSION-$MAX_VERSION)"
                )
            }
            when (val enc = String(r.bytes(4), Charsets.US_ASCII).reversed()) {
                "NONE" -> Unit
                "SMPL", "KYPR" -> throw MaterialFormatException("Encrypted materials ($enc) are not supported")
                else -> throw MaterialFormatException("Unknown encryption type \"$enc\"")
            }

            val name = r.string()
            if (r.bool()) r.string() // parent material

            repeat(r.u8()) { skipBuffer(r, version) }
            repeat(r.u16()) { skipUniform(r) }
            if (name != "Core/Builtins") {
                repeat(r.u16()) { r.string(); r.string() } // uniform overrides
            }

            val passes = ArrayList<PassInfo>()
            val shaders = ArrayList<ShaderEntry>()
            repeat(r.u16()) { readPass(r, version, passes, shaders) }

            if (r.u64() != MAGIC) throw MaterialFormatException("Material end marker missing; file layout not understood")
            if (r.remaining != 0) throw MaterialFormatException("${r.remaining} unexpected trailing bytes")
            return MaterialBin(bytes, version, name, passes, shaders)
        }

        private fun skipBuffer(r: LeReader, version: Long) {
            r.string()      // name
            r.u16()         // register slot
            r.u8()          // access
            r.u8()          // precision
            r.bool()        // unordered access
            r.u8()          // type
            r.string()      // texture format
            r.u32()         // slot count
            r.u8()          // binding slot
            if (version >= 26) r.u32()
            if (r.bool()) r.u8()        // sampler state
            if (r.bool()) r.string()    // default texture
            if (r.bool()) r.string()    // texture path
            if (r.bool()) { r.string(); r.u32() } // custom type info
        }

        private fun skipUniform(r: LeReader) {
            r.string()
            when (val type = r.u16()) {
                2, 3, 4 -> {
                    r.u32() // count
                    if (r.bool()) r.skip(4 * when (type) { 2 -> 4; 3 -> 9; else -> 16 })
                }
                5 -> Unit // external
                else -> throw MaterialFormatException("Unknown uniform type $type at offset ${r.pos - 2}")
            }
        }

        private fun readPass(r: LeReader, version: Long, passes: MutableList<PassInfo>, shaders: MutableList<ShaderEntry>) {
            val passName = r.string()
            r.string() // supported platforms bit string
            r.string() // fallback pass
            if (r.bool()) r.u16() // default blend mode
            repeat(r.u16()) {
                r.string()
                if (version >= 26) repeat(r.u16()) { r.string() } else r.string()
            }
            if (version >= 23) r.u32() // output binding signature

            val variantCount = r.u16()
            for (vi in 0 until variantCount) {
                r.bool() // is supported
                val flagCount = r.u16()
                val shaderCount = r.u16()
                val flags = LinkedHashMap<String, String>()
                repeat(flagCount) { flags[r.string()] = r.string() }
                repeat(shaderCount) {
                    val stage = r.string()
                    val platform = r.string()
                    r.u8() // stage index
                    r.u8() // platform index
                    repeat(r.u16()) { skipShaderInput(r) }
                    r.u64() // hash
                    val blobOffset = r.pos
                    val blob = r.array()
                    val shader = BgfxShader.parse(blob, platform, stage)
                    shaders += ShaderEntry(passName, vi, flags, stage, platform, blobOffset, r.pos, shader)
                }
            }
            passes += PassInfo(passName, variantCount)
        }

        private fun skipShaderInput(r: LeReader) {
            r.string() // name
            r.u8()     // type
            r.u8()     // semantic index
            r.u8()     // semantic sub index
            r.bool()   // per instance
            if (r.bool()) r.u8() // precision
            if (r.bool()) r.u8() // interpolation
        }
    }
}
