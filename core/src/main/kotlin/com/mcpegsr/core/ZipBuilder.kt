package com.mcpegsr.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Plain zip writer: stored entries with sizes and CRC in the local headers (no data descriptors)
 * and explicit folder entries, the layout Minecraft's and LeviLauncher's importers both accept.
 */
class ZipBuilder {
    private val entries = LinkedHashMap<String, ByteArray>()

    fun file(path: String, data: ByteArray): ZipBuilder {
        require(!path.startsWith("/") && !path.contains("..")) { "bad zip path $path" }
        val parts = path.split('/')
        for (i in 1 until parts.size) entries.putIfAbsent(parts.subList(0, i).joinToString("/") + "/", ByteArray(0))
        entries[path] = data
        return this
    }

    fun build(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            for ((name, data) in entries) {
                val crc = CRC32().apply { update(data) }
                zip.putNextEntry(ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    compressedSize = data.size.toLong()
                    this.crc = crc.value
                })
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}

/** 64-bit FNV-1a, identical to the hash the native mod uses to recognise the game's original files. */
fun fnv1a64(data: ByteArray): Long {
    var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    for (b in data) {
        h = h xor (b.toLong() and 0xFF)
        h *= 0x100000001b3L
    }
    return h
}

internal fun resourceBytes(path: String): ByteArray? =
    ZipBuilder::class.java.getResourceAsStream(path)?.use { it.readBytes() }
