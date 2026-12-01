package com.mcpegsr.core

/**
 * A bgfx compiled shader blob ("VSH"/"FSH" version 5, "CSH" version 3), as embedded in
 * RenderDragon materials. For GLSL / ESSL platforms [code] is the shader source text.
 *
 * Only [code] is ever changed; everything else is written back exactly as it was read.
 */
class BgfxShader(
    val magic: String,
    val version: Int,
    val hash: Long,
    /** Raw bytes of the uniform table (count included), kept verbatim. */
    private val uniformTable: ByteArray,
    val uniformNames: List<String>,
    /** Compute group size for Metal compute shaders, kept verbatim (usually empty). */
    private val groupSize: ByteArray,
    val code: ByteArray,
    /** Everything after the code + padding byte (attributes, constant buffer size). */
    private val trailer: ByteArray,
) {
    val codeText: String get() = String(code, Charsets.UTF_8)

    fun withCode(newCode: ByteArray) =
        BgfxShader(magic, version, hash, uniformTable, uniformNames, groupSize, newCode, trailer)

    fun serialize(): ByteArray {
        val w = LeWriter()
        w.bytes(magic.toByteArray(Charsets.US_ASCII))
        w.u8(version)
        w.u32(hash)
        w.bytes(uniformTable)
        w.bytes(groupSize)
        w.u32(code.size.toLong())
        w.bytes(code)
        w.u8(0)
        w.bytes(trailer)
        return w.toByteArray()
    }

    companion object {
        fun parse(blob: ByteArray, platform: String, stage: String): BgfxShader {
            val r = LeReader(blob)
            val magic = String(r.bytes(3), Charsets.US_ASCII)
            if (magic !in setOf("VSH", "FSH", "CSH")) {
                throw MaterialFormatException("Unrecognized bgfx shader header \"$magic\"")
            }
            val version = r.u8()
            if (!(version == 5 || (version == 3 && magic == "CSH"))) {
                throw MaterialFormatException(
                    "Unsupported bgfx shader version $version. This Minecraft version is newer than the patcher supports."
                )
            }
            val hash = r.u32()

            val tableStart = r.pos
            val names = ArrayList<String>()
            repeat(r.u16()) {
                names += String(r.bytes(r.u8()), Charsets.UTF_8)
                r.skip(1 + 1 + 2 + 2) // type bits, count, reg index, reg count
            }
            val uniformTable = blob.copyOfRange(tableStart, r.pos)

            val groupSize = if (platform == "Metal" && stage == "Compute") r.bytes(6) else ByteArray(0)

            val codeLen = r.u32()
            if (codeLen > r.remaining) throw MaterialFormatException("bgfx shader code length $codeLen is out of range")
            val code = r.bytes(codeLen.toInt())
            r.u8() // padding, always 0
            val trailer = r.bytes(r.remaining)
            return BgfxShader(magic, version, hash, uniformTable, names, groupSize, code, trailer)
        }
    }
}
