package com.mcpegsr.core

import java.util.Locale

/**
 * Builds the Dih Client native mod for LeviLauncher for Android (`.levipack`):
 *
 * ```
 * manifest.json               type preload-native, entry libdihclient.so
 * libdihclient.so             the native mod (arm64)
 * dih.cfg                     which game materials to replace and with what
 * materials/NAME.material.bin shader pack materials and the GSR upscaler
 * ```
 *
 * At launch the mod redirects the game's reads of renderer/materials/<name> to these files.
 */
object DihModBuilder {
    const val MOD_FILE_NAME = "dih-client.levipack"
    const val ENTRY = "libdihclient.so"

    class Gsr(
        /** patched Upscaling.material.bin */
        val material: ByteArray,
        /** the game's own Upscaling.material.bin the patch was made from */
        val vanilla: ByteArray,
    )

    class Result(val levipack: ByteArray, val config: String, val materials: Map<String, String>, val warnings: List<String>)

    /**
     * @param shaderPacks in priority order: a later pack replaces the same material of an earlier one
     * @param gsr GSR upscaler, applied last (it replaces any shader pack's Upscaling material)
     */
    fun build(nativeLib: ByteArray, shaderPacks: List<ShaderPack>, gsr: Gsr?, modVersion: String): Result {
        require(nativeLib.size > 4 && nativeLib[0] == 0x7F.toByte() && nativeLib[1] == 'E'.code.toByte()) {
            "native mod library is not an ELF file"
        }
        val warnings = ArrayList<String>()
        val chosen = LinkedHashMap<String, Pair<String, ByteArray>>() // material -> (label, bytes)
        for (pack in shaderPacks) {
            for ((name, bytes) in pack.materials) {
                chosen[name]?.let { warnings += "$name from ${it.first} replaced by ${pack.name}" }
                chosen[name] = pack.name to bytes
            }
        }
        if (gsr != null) {
            chosen[GsrPatcher.MATERIAL_FILE]?.let { warnings += "${GsrPatcher.MATERIAL_FILE} from ${it.first} replaced by Snapdragon GSR" }
            chosen[GsrPatcher.MATERIAL_FILE] = GSR_LABEL to gsr.material
        }
        require(chosen.isNotEmpty()) { "Nothing to install: enable a shader pack or GSR" }

        val cfg = StringBuilder()
        cfg.append("# Dih Client mod configuration (generated, version ").append(modVersion).append(")\n")
        cfg.append("version 1\n")
        for ((name, pair) in chosen) {
            cfg.append("override ").append(name)
                .append(" file=materials/").append(name)
                .append(" label=").append(cfgLabel(pair.first))
            if (gsr != null && name == GsrPatcher.MATERIAL_FILE && pair.first == GSR_LABEL) {
                cfg.append(" expect_size=").append(gsr.vanilla.size)
                    .append(" expect_fnv=").append(String.format(Locale.ROOT, "%016x", fnv1a64(gsr.vanilla)))
            }
            cfg.append('\n')
        }

        val manifest = """
            |{
            |  "type": "preload-native",
            |  "name": "Dih Client",
            |  "author": "Dih Client",
            |  "version": "${jsonEscape(modVersion)}",
            |  "entry": "$ENTRY",
            |  "minecraft_versions": []
            |}
            |""".trimMargin()

        val readme = buildString {
            append("Dih Client $modVersion: native mod for LeviLauncher for Android.\n\n")
            append("Replaces these game materials at launch:\n")
            chosen.forEach { (name, pair) -> append("  $name  <-  ${pair.first}\n") }
            append("\nAfter launching, dih_status.txt in this mod's folder lists what was served or skipped.\n")
        }

        val zip = ZipBuilder()
            .file("manifest.json", manifest.toByteArray(Charsets.UTF_8))
            .file(ENTRY, nativeLib)
            .file("dih.cfg", cfg.toString().toByteArray(Charsets.UTF_8))
            .file("README.txt", readme.toByteArray(Charsets.UTF_8))
        resourceBytes("/gsr/LICENSE-SGSR.txt")?.let { zip.file("LICENSE-SGSR.txt", it) }
        for ((name, pair) in chosen) zip.file("materials/$name", pair.second)
        return Result(zip.build(), cfg.toString(), chosen.mapValues { it.value.first }, warnings)
    }

    const val GSR_LABEL = "Snapdragon GSR"

    private fun cfgLabel(label: String): String =
        label.replace(Regex("""[^A-Za-z0-9.+-]+"""), "_").trim('_').ifBlank { "shader" }

    private fun jsonEscape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
