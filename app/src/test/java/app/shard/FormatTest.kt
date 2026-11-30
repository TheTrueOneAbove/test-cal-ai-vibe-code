package app.shard

import app.shard.util.Format
import app.shard.util.VersionComparator
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FormatTest {

    @Test
    fun `compact numbers`() {
        assertEquals("999", Format.compact(999))
        assertEquals("1K", Format.compact(1_000))
        assertEquals("43.2K", Format.compact(43_215))
        assertEquals("259M", Format.compact(258_588_659))
        assertEquals("1.5M", Format.compact(1_500_000))
        assertEquals("2.1B", Format.compact(2_100_000_000))
    }

    @Test
    fun `file sizes`() {
        assertEquals("512 B", Format.fileSize(512))
        assertEquals("2 KB", Format.fileSize(2048))
        assertEquals("1.2 MB", Format.fileSize(1_298_413))
    }

    @Test
    fun `relative times`() {
        val now = Instant.parse("2026-11-30T12:00:00Z")
        assertEquals("just now", Format.timeAgo("2026-11-30T11:59:40Z", now))
        assertEquals("5 minutes ago", Format.timeAgo("2026-11-30T11:55:00Z", now))
        assertEquals("1 hour ago", Format.timeAgo("2026-11-30T11:00:00Z", now))
        assertEquals("1 day ago", Format.timeAgo("2026-11-28T21:19:38.555140Z", now))
        assertEquals("2 days ago", Format.timeAgo("2026-11-28T11:00:00Z", now))
        assertEquals("3 months ago", Format.timeAgo("2026-08-30T12:00:00Z", now))
        assertEquals("5 years ago", Format.timeAgo("2021-01-03T00:53:34.185936Z", now))
        assertEquals("", Format.timeAgo("not a date", now))
        assertEquals("", Format.timeAgo(null, now))
    }

    @Test
    fun `tag names are prettified`() {
        assertEquals("NeoForge", Format.tag("neoforge"))
        assertEquals("Game Mechanics", Format.tag("game-mechanics"))
        assertEquals("Fabric", Format.tag("fabric"))
        assertEquals("Performance Impact", Format.tag("performance impact"))
    }

    @Test
    fun `game version ranges prefer releases and sort numerically`() {
        assertEquals("1.20.1 – 1.21.10", Format.gameVersionRange(listOf("1.21.10", "1.20.1", "1.21.2", "24w14a")))
        assertEquals("1.21", Format.gameVersionRange(listOf("1.21")))
        assertEquals("24w14a", Format.gameVersionRange(listOf("24w14a")))
        assertEquals("", Format.gameVersionRange(emptyList()))
    }

    @Test
    fun `version comparator orders numerically`() {
        val sorted = listOf("1.10", "1.9", "26.1", "1.21.1", "1.21").sortedWith(VersionComparator)
        assertEquals(listOf("1.9", "1.10", "1.21", "1.21.1", "26.1"), sorted)
    }
}
