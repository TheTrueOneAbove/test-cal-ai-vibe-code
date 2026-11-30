package app.shard

import app.shard.ui.components.MarkdownChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownChunkerTest {

    @Test
    fun `short text stays in one chunk`() {
        assertEquals(listOf("# Title\n\nHello"), MarkdownChunker.chunks("# Title\n\nHello"))
    }

    @Test
    fun `long text splits only at paragraph boundaries`() {
        val paragraph = "word ".repeat(60).trim()
        val text = List(8) { "$paragraph $it" }.joinToString("\n\n")
        val chunks = MarkdownChunker.chunks(text, target = 600)
        assertTrue(chunks.size > 1)
        assertEquals(text, chunks.joinToString("\n\n"))
    }

    @Test
    fun `code fences and lists are never split`() {
        val code = "```\n" + List(40) { "line $it" }.joinToString("\n\n") + "\n```"
        val list = List(40) { "- item $it" }.joinToString("\n\n")
        val chunks = MarkdownChunker.chunks("$code\n\n$list\n\nAfter", target = 50)
        chunks.forEach { chunk -> assertEquals("unbalanced fence in: $chunk", 0, Regex("```").findAll(chunk).count() % 2) }
        // The whole list ends up in a single chunk.
        assertEquals(1, chunks.count { "- item" in it })
    }

    @Test
    fun `reference link definitions are repeated in every chunk`() {
        val paragraph = "see [the docs][docs] ".repeat(40)
        val text = "$paragraph\n\n$paragraph\n\n[docs]: https://example.com"
        val chunks = MarkdownChunker.chunks(text, target = 200)
        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue(it.contains("[docs]: https://example.com")) }
    }
}
