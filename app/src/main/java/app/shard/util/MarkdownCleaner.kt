package app.shard.util

/**
 * Modrinth descriptions mix Markdown with raw HTML (centered banners, <img> tags, <details>...).
 * The Compose Markdown renderer only understands Markdown, so common HTML is rewritten into its
 * Markdown equivalent and the remaining layout-only tags are dropped.
 */
object MarkdownCleaner {

    private val opt = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

    private val comment = Regex("""<!--.*?-->""", opt)
    private val br = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val hr = Regex("""<hr\s*/?>""", RegexOption.IGNORE_CASE)
    private val img = Regex("""<img\b[^>]*?\bsrc\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val altAttr = Regex("""\balt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val anchor = Regex("""<a\b[^>]*?\bhref\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", opt)
    private val heading = Regex("""<h([1-6])\b[^>]*>(.*?)</h\1>""", opt)
    private val bold = Regex("""<(b|strong)\b[^>]*>(.*?)</\1>""", opt)
    private val italic = Regex("""<(i|em)\b[^>]*>(.*?)</\1>""", opt)
    private val strike = Regex("""<(s|del|strike)\b[^>]*>(.*?)</\1>""", opt)
    private val code = Regex("""<code\b[^>]*>(.*?)</code>""", opt)
    private val summary = Regex("""<summary\b[^>]*>(.*?)</summary>""", opt)
    private val iframe = Regex("""<iframe\b[^>]*?\bsrc\s*=\s*["']([^"']+)["'][^>]*>(\s*</iframe>)?""", RegexOption.IGNORE_CASE)
    private val listItem = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val paragraph = Regex("""</?p\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val blockTags = Regex(
        """</?(center|div|span|font|section|article|table|tbody|thead|tr|td|th|sup|sub|u|small|big|ul|ol|li|details|picture|source|figure|figcaption|video|kbd|abbr|ins|mark|header|footer|nav|aside)\b[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val manyNewlines = Regex("""\n{3,}""")

    private val entities = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&lt;" to "<", "&gt;" to ">",
        "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…",
    )

    fun clean(source: String): String {
        var s = source.replace("\r\n", "\n")
        s = comment.replace(s, "")
        s = iframe.replace(s) { m ->
            val url = m.groupValues[1].let { if (it.startsWith("//")) "https:$it" else it }
            "\n\n[▶ Watch video]($url)\n\n"
        }
        s = img.replace(s) { m ->
            val alt = altAttr.find(m.value)?.groupValues?.get(1).orEmpty().replace("]", "")
            val url = m.groupValues[1].let { if (it.startsWith("//")) "https:$it" else it }
            "![$alt]($url)"
        }
        // Run twice so links wrapping formatted text are handled after inner tags are converted.
        repeat(2) {
            s = bold.replace(s) { m -> "**${m.groupValues[2].trim()}**" }
            s = italic.replace(s) { m -> "*${m.groupValues[2].trim()}*" }
            s = strike.replace(s) { m -> "~~${m.groupValues[2].trim()}~~" }
            s = code.replace(s) { m -> "`${m.groupValues[1]}`" }
            s = anchor.replace(s) { m -> "[${m.groupValues[2].trim().ifEmpty { m.groupValues[1] }}](${m.groupValues[1]})" }
        }
        s = heading.replace(s) { m ->
            "\n\n" + "#".repeat(m.groupValues[1].toInt()) + " " + m.groupValues[2].trim().replace("\n", " ") + "\n\n"
        }
        s = summary.replace(s) { m -> "\n\n**${m.groupValues[1].trim()}**\n\n" }
        s = br.replace(s, "  \n")
        s = hr.replace(s, "\n\n---\n\n")
        s = listItem.replace(s, "\n- ")
        s = paragraph.replace(s, "\n\n")
        s = blockTags.replace(s, "\n")
        entities.forEach { (k, v) -> s = s.replace(k, v, ignoreCase = true) }
        s = s.lines().joinToString("\n") { it.trimEnd().let { line -> if (line.isBlank()) "" else line } }
        s = manyNewlines.replace(s, "\n\n")
        return s.trim()
    }
}
