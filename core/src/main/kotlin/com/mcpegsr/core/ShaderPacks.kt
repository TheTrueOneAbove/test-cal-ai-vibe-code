package com.mcpegsr.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A RenderDragon shader pack (e.g. Newb): the material.bin files it replaces. */
class ShaderPack(
    val name: String,
    /** material file name (e.g. "RenderChunk.material.bin") to file contents */
    val materials: Map<String, ByteArray>,
    val warnings: List<String>,
)

object ShaderPacks {
    private val MATERIAL_NAME = Regex("""[A-Za-z0-9._-]+\.material\.bin""")
    private val MATERIAL_PATH = Regex("""^(.*?)renderer/materials/([^/]+\.material\.bin)$""")

    /**
     * Reads a shader pack from an .mcpack / .zip (materials under `renderer/materials/`, optionally
     * inside a top folder) or a single `.material.bin` file. Subpack variants are ignored; the pack's
     * main materials are used.
     */
    fun read(bytes: ByteArray, fileName: String): ShaderPack {
        if (fileName.endsWith(".material.bin", ignoreCase = true)) {
            val name = fileName.substringAfterLast('/')
            val mat = MaterialBin.parse(bytes) // throws with a clear message when it is not a material
            return ShaderPack(mat.name.ifBlank { name.removeSuffix(".material.bin") }, mapOf(name to bytes), emptyList())
        }
        return readZip(ByteArrayInputStream(bytes), fileName)
    }

    private fun readZip(input: InputStream, fileName: String): ShaderPack {
        val found = HashMap<String, Pair<String, ByteArray>>() // name -> (prefix, bytes); shortest prefix wins
        val manifests = HashMap<String, ByteArray>()
        var sawZipEntry = false
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                sawZipEntry = true
                if (e.isDirectory) continue
                val path = e.name.replace('\\', '/').trimStart('/')
                if (path.contains("subpacks/")) continue
                if (path == "manifest.json" || path.endsWith("/manifest.json")) {
                    manifests[path.removeSuffix("manifest.json")] = zip.readBytes()
                    continue
                }
                val m = MATERIAL_PATH.find(path) ?: continue
                val (prefix, name) = m.destructured
                val current = found[name]
                if (current == null || prefix.length < current.first.length) found[name] = prefix to zip.readBytes()
            }
        }
        if (!sawZipEntry) throw MaterialFormatException("$fileName is not a zip / .mcpack file")
        if (found.isEmpty()) {
            throw MaterialFormatException("$fileName has no renderer/materials/*.material.bin files, so it is not a shader pack")
        }

        val warnings = ArrayList<String>()
        val materials = sortedMapOf<String, ByteArray>()
        for ((name, pair) in found) {
            if (!MATERIAL_NAME.matches(name)) {
                warnings += "skipped $name (unsupported file name)"
                continue
            }
            try {
                MaterialBin.parse(pair.second)
                materials[name] = pair.second
            } catch (e: MaterialFormatException) {
                warnings += "skipped $name: ${e.message}"
            }
        }
        if (materials.isEmpty()) throw MaterialFormatException("No usable materials in $fileName (${warnings.joinToString()})")

        val prefix = found.values.minByOrNull { it.first.length }!!.first
        val manifest = manifests[prefix] ?: manifests.minByOrNull { it.key.length }?.value
        val name = manifest?.let { manifestName(String(it, Charsets.UTF_8)) }
            ?: fileName.substringAfterLast('/').substringBeforeLast('.')
        return ShaderPack(name, materials, warnings)
    }

    /** header.name from a pack manifest, with Minecraft § formatting codes removed. */
    internal fun manifestName(json: String): String? {
        val header = Regex(""""header"\s*:\s*\{""").find(json) ?: return null
        val name = Regex(""""name"\s*:\s*"((?:[^"\\]|\\.)*)"""").find(json, header.range.last) ?: return null
        return name.groupValues[1]
            .replace(Regex("""\\u00a7.|§."""), "")
            .replace("\\\"", "\"")
            .trim()
            .ifBlank { null }
    }
}
