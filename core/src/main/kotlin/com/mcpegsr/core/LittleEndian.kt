package com.mcpegsr.core

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/** Thrown when a file does not have the structure we expect. */
class MaterialFormatException(message: String) : Exception(message)

/** Little-endian cursor over a byte array, matching the primitives lazurite uses. */
internal class LeReader(private val data: ByteArray, start: Int = 0) {
    var pos: Int = start
        private set

    val remaining: Int get() = data.size - pos

    private fun need(n: Int) {
        if (n < 0 || pos + n > data.size) {
            throw MaterialFormatException("Unexpected end of file at offset $pos (needed $n bytes)")
        }
    }

    fun u8(): Int {
        need(1)
        return data[pos++].toInt() and 0xFF
    }

    fun bool(): Boolean = when (val v = u8()) {
        0 -> false
        1 -> true
        else -> throw MaterialFormatException("Invalid boolean $v at offset ${pos - 1}")
    }

    fun u16(): Int {
        need(2)
        val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
        pos += 2
        return v
    }

    fun u32(): Long {
        need(4)
        var v = 0L
        for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 4
        return v
    }

    fun u64(): Long {
        need(8)
        var v = 0L
        for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
        pos += 8
        return v
    }

    fun bytes(n: Int): ByteArray {
        need(n)
        val out = data.copyOfRange(pos, pos + n)
        pos += n
        return out
    }

    fun skip(n: Int) {
        need(n)
        pos += n
    }

    /** u32 length followed by that many bytes. */
    fun array(): ByteArray {
        val len = u32()
        if (len > Int.MAX_VALUE || len > remaining) {
            throw MaterialFormatException("Array length $len at offset ${pos - 4} exceeds file size")
        }
        return bytes(len.toInt())
    }

    fun string(): String = String(array(), StandardCharsets.UTF_8)
}

internal class LeWriter {
    private val out = ByteArrayOutputStream()

    fun u8(v: Int) = out.write(v and 0xFF)
    fun bool(v: Boolean) = u8(if (v) 1 else 0)
    fun u16(v: Int) {
        u8(v); u8(v ushr 8)
    }

    fun u32(v: Long) {
        for (i in 0 until 4) u8((v ushr (8 * i)).toInt())
    }

    fun u64(v: Long) {
        for (i in 0 until 8) u8((v ushr (8 * i)).toInt())
    }

    fun bytes(b: ByteArray) = out.write(b)
    fun array(b: ByteArray) {
        u32(b.size.toLong()); bytes(b)
    }

    fun string(s: String) = array(s.toByteArray(StandardCharsets.UTF_8))
    fun f32(v: Float) = u32(java.lang.Float.floatToRawIntBits(v).toLong() and 0xFFFFFFFFL)
    fun toByteArray(): ByteArray = out.toByteArray()
}
