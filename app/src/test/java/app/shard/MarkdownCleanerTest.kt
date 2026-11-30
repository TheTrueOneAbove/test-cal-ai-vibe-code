package app.shard

import app.shard.util.MarkdownCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownCleanerTest {

    @Test
    fun `images and links become markdown`() {
        val html = """<a href="https://example.com/donate"><img src="https://cdn.example.com/badge.png" alt="Donate"></a>"""
        assertEquals("[![Donate](https://cdn.example.com/badge.png)](https://example.com/donate)", MarkdownCleaner.clean(html))
    }

    @Test
    fun `protocol relative urls get https`() {
        assertEquals("![](https://i.imgur.com/x.png)", MarkdownCleaner.clean("""<img src="//i.imgur.com/x.png" width="200"/>"""))
    }

    @Test
    fun `layout tags are dropped and headings converted`() {
        val html = """<center><h2>Features</h2></center><p>Fast &amp; <b>light</b><br>weight</p>"""
        val md = MarkdownCleaner.clean(html)
        assertTrue(md, md.contains("## Features"))
        assertTrue(md, md.contains("Fast & **light**"))
        assertTrue(md, md.contains("weight"))
        assertFalse(md, md.contains("<"))
    }

    @Test
    fun `details summary and lists`() {
        val html = "<details><summary>Show more</summary><ul><li>One</li><li>Two</li></ul></details>"
        val md = MarkdownCleaner.clean(html)
        assertTrue(md, md.contains("**Show more**"))
        assertTrue(md, md.contains("- One"))
        assertTrue(md, md.contains("- Two"))
    }

    @Test
    fun `plain markdown passes through untouched`() {
        val md = "# Title\n\nSome **bold** text and a [link](https://modrinth.com).\n\n- item"
        assertEquals(md, MarkdownCleaner.clean(md))
    }

    @Test
    fun `youtube embeds become links`() {
        val md = MarkdownCleaner.clean("""<iframe width="560" src="https://www.youtube.com/embed/abc"></iframe>""")
        assertEquals("[▶ Watch video](https://www.youtube.com/embed/abc)", md)
    }
}
