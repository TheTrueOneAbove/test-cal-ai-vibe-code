package com.mcpegsr.core

import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Locates `Upscaling.material.bin` inside Minecraft's APK (or split APKs / extracted folders). */
object GameFiles {
    private val ENTRY_SUFFIX = "renderer/materials/${GsrPatcher.MATERIAL_FILE}"

    fun isMaterialEntry(name: String): Boolean =
        name.replace('\\', '/').endsWith(ENTRY_SUFFIX) && !name.contains("resource_packs/")

    /** Searches an APK (zip) file; returns the material bytes or null. */
    fun fromApk(apk: File): ByteArray? = ZipFile(apk).use { zip ->
        val entry = zip.entries().asSequence().firstOrNull { !it.isDirectory && isMaterialEntry(it.name) }
        entry?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
    }

    /** Same as [fromApk] for a stream (e.g. a file picked through the Storage Access Framework). */
    fun fromZipStream(stream: InputStream): ByteArray? {
        ZipInputStream(stream).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: return null
                if (!e.isDirectory && isMaterialEntry(e.name)) return zip.readBytes()
            }
        }
    }

    /** Accepts a material.bin, an APK, or a folder containing either. */
    fun load(path: File): ByteArray {
        if (path.isDirectory) {
            path.walkTopDown().firstOrNull { it.isFile && isMaterialEntry(it.path) }?.let { return it.readBytes() }
            throw MaterialFormatException("No ${GsrPatcher.MATERIAL_FILE} found under $path")
        }
        if (path.name.endsWith(".material.bin")) return path.readBytes()
        return fromApk(path) ?: throw MaterialFormatException("No ${GsrPatcher.MATERIAL_FILE} inside $path")
    }
}
