package com.mcpegsr.core

import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Writes the patched material into an importable Minecraft resource pack (.mcpack). */
object McpackWriter {
    const val PACK_UUID = "d146d0b6-26cf-4a77-b5ef-22b0a5e5c6b3"
    const val MODULE_UUID = "d46f261a-ebb2-4b8e-84b8-81d8b4ae2366"
    const val PACK_NAME = "Snapdragon GSR Upscaler"

    /** Minutes since 2026-01-01: grows on every rebuild so Minecraft accepts re-imports. */
    fun timeBasedVersion(nowMillis: Long = System.currentTimeMillis()): Int =
        ((nowMillis / 1000 - 1_767_225_600L) / 60).toInt().coerceAtLeast(1)

    /**
     * @param packVersion third component of the pack version; must grow every time the pack is
     *   regenerated, otherwise Minecraft refuses to import it again as a duplicate.
     */
    fun write(patchedMaterial: ByteArray, config: GsrConfig, packVersion: Int, gameVersion: String?): ByteArray {
        val version = "[1, 0, $packVersion]"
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
            |    "version": $version,
            |    "min_engine_version": [1, 21, 90]
            |  },
            |  "modules": [
            |    {
            |      "type": "resources",
            |      "uuid": "$MODULE_UUID",
            |      "version": $version
            |    }
            |  ],
            |  "metadata": {
            |    "authors": ["MCPE GSR"]
            |  }
            |}
            |""".trimMargin()

        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            fun put(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            put("manifest.json", manifest.toByteArray(Charsets.UTF_8))
            put("renderer/materials/${GsrPatcher.MATERIAL_FILE}", patchedMaterial)
            resource("/gsr/pack_icon.png")?.let { put("pack_icon.png", it) }
            resource("/gsr/LICENSE-SGSR.txt")?.let { put("LICENSE-SGSR.txt", it) }
        }
        return bos.toByteArray()
    }

    private fun resource(path: String): ByteArray? =
        McpackWriter::class.java.getResourceAsStream(path)?.use { it.readBytes() }

    private fun jsonEscape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
