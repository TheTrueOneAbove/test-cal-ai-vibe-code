package app.shard.util

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Format {

    /** 258588659 -> "258.6M", 43215 -> "43.2K". */
    fun compact(value: Long): String {
        val v = abs(value)
        return when {
            v >= 1_000_000_000 -> trim(value / 1_000_000_000.0) + "B"
            v >= 1_000_000 -> trim(value / 1_000_000.0) + "M"
            v >= 1_000 -> trim(value / 1_000.0) + "K"
            else -> value.toString()
        }
    }

    private fun trim(d: Double): String {
        val s = if (abs(d) >= 100) String.format(Locale.US, "%.0f", d) else String.format(Locale.US, "%.1f", d)
        return s.removeSuffix(".0")
    }

    fun fileSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }

    fun parseInstant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

    fun timeAgo(iso: String?, now: Instant = Instant.now()): String {
        val then = parseInstant(iso) ?: return ""
        val d = Duration.between(then, now)
        val minutes = d.toMinutes()
        val hours = d.toHours()
        val days = d.toDays()
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> plural(minutes, "minute")
            hours < 24 -> plural(hours, "hour")
            days < 30 -> plural(days, "day")
            days < 365 -> plural(days / 30, "month")
            else -> plural(days / 365, "year")
        }
    }

    private fun plural(n: Long, unit: String) = if (n == 1L) "1 $unit ago" else "$n ${unit}s ago"

    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

    fun date(iso: String?): String =
        parseInstant(iso)?.atZone(ZoneId.systemDefault())?.format(dateFormatter) ?: ""

    private val specialNames = mapOf(
        "neoforge" to "NeoForge",
        "liteloader" to "LiteLoader",
        "modloader" to "ModLoader",
        "optifine" to "OptiFine",
        "bungeecord" to "BungeeCord",
        "worldgen" to "World Generation",
        "datapack" to "Data Pack",
        "resourcepack" to "Resource Pack",
        "modpack" to "Modpack",
        "java-agent" to "Java Agent",
        "nilloader" to "NilLoader",
        "legacy-fabric" to "Legacy Fabric",
        "bta-babric" to "BTA (Babric)",
        "kitchen-sink" to "Kitchen Sink",
        "game-mechanics" to "Game Mechanics",
        "16x" to "16x", "32x" to "32x", "48x" to "48x", "64x" to "64x", "128x" to "128x",
        "256x" to "256x", "512x" to "512x+", "8x-" to "8x or lower",
    )

    /** "game-mechanics" -> "Game Mechanics", "neoforge" -> "NeoForge". */
    fun tag(name: String): String = specialNames[name] ?: name
        .split('-', '_', ' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ") { part -> part.replaceFirstChar { it.titlecase(Locale.getDefault()) } }

    fun side(value: String?): String = when (value) {
        "required" -> "Required"
        "optional" -> "Optional"
        "unsupported" -> "Unsupported"
        else -> "Unknown"
    }

    /**
     * Summarises a list of game versions, e.g. ["1.20.1", "1.20.4", "1.21"] -> "1.20.1 – 1.21".
     */
    fun gameVersionRange(versions: List<String>): String {
        val releases = versions.filter { RELEASE_VERSION.matches(it) }
        val list = releases.ifEmpty { versions }
        if (list.isEmpty()) return ""
        if (list.size == 1) return list.first()
        val sorted = list.sortedWith(VersionComparator)
        return "${sorted.first()} – ${sorted.last()}"
    }

    val RELEASE_VERSION = Regex("""^\d+(\.\d+)+$""")
}

/** Compares dotted numeric versions ("1.9" < "1.10" < "26.1"), falling back to text order. */
object VersionComparator : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        val pa = a.split('.', '-')
        val pb = b.split('.', '-')
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i)
            val y = pb.getOrNull(i)
            if (x == null) return -1
            if (y == null) return 1
            val nx = x.toIntOrNull()
            val ny = y.toIntOrNull()
            val c = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
            if (c != 0) return c
        }
        return 0
    }
}
