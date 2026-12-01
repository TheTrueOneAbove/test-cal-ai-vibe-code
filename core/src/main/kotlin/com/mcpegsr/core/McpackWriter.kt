package com.mcpegsr.core

import java.util.Locale

/** Writes the patched material into an importable Minecraft resource pack (.mcpack). */
object McpackWriter {
    const val PACK_UUID = "d146d0b6-26cf-4a77-b5ef-22b0a5e5c6b3"
    const val MODULE_UUID = "d46f261a-ebb2-4b8e-84b8-81d8b4ae2366"
    const val PACK_NAME = "Snapdragon GSR Upscaler"

    /** Minecraft stores each pack version component as an unsigned 16-bit number. */
    const val MAX_VERSION_PART = 65535

    private const val EPOCH_2026 = 1_767_225_600L // 2026-01-01T00:00:00Z

    /**
     * `[1, day, time]` with day = days since 2026-01-01 and time = second of the day / 2, so every
     * rebuild (2 s apart) gets a higher version and Minecraft re-imports it instead of reporting a
     * duplicate. Every component stays within Minecraft's 16-bit limit.
     */
    fun timeBasedVersion(nowMillis: Long = System.currentTimeMillis()): IntArray {
        val seconds = (nowMillis / 1000 - EPOCH_2026).coerceAtLeast(0)
        val day = (seconds / 86_400 + 1).coerceAtMost(MAX_VERSION_PART.toLong()).toInt()
        val time = ((seconds % 86_400) / 2).toInt()
        return intArrayOf(1, day, time)
    }

    /**
     * @param version pack version `[major, minor, patch]`; must grow every time the pack is
     *   regenerated, otherwise Minecraft refuses to import it again as a duplicate.
     */
    fun write(patchedMaterial: ByteArray, config: GsrConfig, version: IntArray, gameVersion: String?): ByteArray {
        require(version.size == 3 && version.all { it in 0..MAX_VERSION_PART }) {
            "Pack version ${version.joinToString(".")} is outside Minecraft's 0..$MAX_VERSION_PART range"
        }
        val versionJson = version.joinToString(", ", "[", "]")
        val c = config.validated()
        val summary = buildString {
            append("§7Qualcomm Snapdragon GSR for Vibrant Visuals")
            append("\\n§7")
            append(if (c.temporal) "GSR + temporal" else "GSR spatial")
            append(String.format(Locale.ROOT, ", sharpness %.2f, threshold %.0f/255", c.edgeSharpness, c.edgeThreshold255))
            if (c.debugSplit) append(", split screen")
            if (gameVersion != null) append("\\n§8Built for Minecraft ").append(jsonEscape(gameVersion))
        }
        val manifest = """
            |{
            |  "format_version": 2,
            |  "header": {
            |    "name": "$PACK_NAME",
            |    "description": "$summary",
            |    "uuid": "$PACK_UUID",
            |    "version": $versionJson,
            |    "min_engine_version": [1, 21, 90]
            |  },
            |  "modules": [
            |    {
            |      "type": "resources",
            |      "uuid": "$MODULE_UUID",
            |      "version": $versionJson
            |    }
            |  ],
            |  "metadata": {
            |    "authors": ["Dih Client"]
            |  }
            |}
            |""".trimMargin()

        val zip = ZipBuilder().file("manifest.json", manifest.toByteArray(Charsets.UTF_8))
        resourceBytes("/gsr/pack_icon.png")?.let { zip.file("pack_icon.png", it) }
        resourceBytes("/gsr/LICENSE-SGSR.txt")?.let { zip.file("LICENSE-SGSR.txt", it) }
        zip.file("renderer/materials/${GsrPatcher.MATERIAL_FILE}", patchedMaterial)
        return zip.build()
    }

    private fun jsonEscape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
