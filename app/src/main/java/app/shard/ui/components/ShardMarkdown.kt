package app.shard.ui.components

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.shard.ui.theme.Shard
import app.shard.util.MarkdownCleaner
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Precision
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.ImageData
import com.mikepenz.markdown.model.ImageTransformer
import com.mikepenz.markdown.model.ImageWidth
import com.mikepenz.markdown.model.PlaceholderConfig
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState

/**
 * Renders Markdown (with common HTML converted) in the app's style.
 *
 * @param clean set to false when [source] already went through [MarkdownCleaner].
 * @param retainState keeps showing the previous render while new text is parsed (streaming).
 */
@Composable
fun ShardMarkdown(
    source: String,
    modifier: Modifier = Modifier,
    clean: Boolean = true,
    retainState: Boolean = false,
) {
    val colors = Shard.colors
    val type = MaterialTheme.typography
    val content = remember(source, clean) { if (clean) MarkdownCleaner.clean(source) else source }
    val state = rememberMarkdownState(content, retainState = retainState)
    Markdown(
        markdownState = state,
        modifier = modifier.fillMaxWidth(),
        colors = markdownColor(
            text = colors.textPrimary,
            codeBackground = colors.textPrimary.copy(alpha = 0.07f),
            dividerColor = colors.textPrimary.copy(alpha = 0.12f),
            tableBackground = colors.textPrimary.copy(alpha = 0.03f),
        ),
        typography = markdownTypography(
            h1 = type.headlineSmall.copy(color = colors.textPrimary),
            h2 = type.titleLarge.copy(color = colors.textPrimary),
            h3 = type.titleMedium.copy(color = colors.textPrimary),
            h4 = type.titleMedium.copy(color = colors.textPrimary),
            h5 = type.titleSmall.copy(color = colors.textPrimary),
            h6 = type.titleSmall.copy(color = colors.textSecondary),
            text = type.bodyLarge.copy(color = colors.textSecondary),
            paragraph = type.bodyLarge.copy(color = colors.textSecondary),
            bullet = type.bodyLarge.copy(color = colors.textSecondary),
            ordered = type.bodyLarge.copy(color = colors.textSecondary),
            list = type.bodyLarge.copy(color = colors.textSecondary),
            quote = type.bodyMedium.copy(color = colors.textTertiary),
            textLink = TextLinkStyles(style = SpanStyle(color = colors.accentContent, fontWeight = FontWeight.SemiBold)),
        ),
        padding = markdownPadding(block = 6.dp, list = 4.dp),
        imageTransformer = ShardImageTransformer,
    )
}

/**
 * Loads description images sized for the screen instead of at full resolution, shows them at
 * their natural size (1 image pixel ≈ 1 dp, like CSS pixels on the web) capped to the column
 * width, and collapses images that fail to load instead of leaving a gap.
 */
object ShardImageTransformer : ImageTransformer {

    @Composable
    override fun transform(link: String): ImageData {
        val context = LocalPlatformContext.current
        val density = LocalDensity.current
        val windowWidth = LocalWindowInfo.current.containerSize.width
        val maxPx = windowWidth.coerceIn(480, 1600)
        val vector = isVector(link)
        val request = remember(link, maxPx) {
            ImageRequest.Builder(context)
                .data(link)
                .size(if (vector) coil3.size.Size.ORIGINAL else coil3.size.Size(maxPx, maxPx))
                .precision(Precision.INEXACT)
                .build()
        }
        val painter = rememberAsyncImagePainter(request)
        val state by painter.state.collectAsState()
        val modifier = when (val s = state) {
            is AsyncImagePainter.State.Success -> {
                val image = s.result.image
                val width = image.width.coerceAtLeast(1)
                val height = image.height.coerceAtLeast(1)
                // Vector images are rasterised at screen density already; raster pixels map to dp.
                val naturalDp = if (vector) width / density.density else width.toFloat()
                Modifier.widthIn(max = naturalDp.dp).fillMaxWidth().aspectRatio(width.toFloat() / height)
            }
            is AsyncImagePainter.State.Error -> Modifier.size(0.dp)
            else -> Modifier.size(0.dp)
        }
        return ImageData(painter = painter, modifier = modifier, contentDescription = null, contentScale = ContentScale.Fit)
    }

    @Composable
    override fun intrinsicSize(painter: Painter): Size {
        if (painter is AsyncImagePainter) {
            val state by painter.state.collectAsState()
            (state as? AsyncImagePainter.State.Success)?.painter?.intrinsicSize?.let { return it }
        }
        return painter.intrinsicSize
    }

    /**
     * Inline images (badges, buttons inside links) get a placeholder slot in the text. The
     * library's default reserves 200×200 dp until the size is known, so images that are slow or
     * broken left large blank boxes; here they take no space until they have loaded.
     */
    override fun placeholderConfig(
        link: String,
        density: Density,
        containerSize: Size,
        imageWidth: ImageWidth,
        imageSize: Size,
        imageSizeChanged: ((link: String, Size) -> Unit)?,
    ): PlaceholderConfig {
        if (imageSize.isUnspecified || imageSize.width <= 0f || imageSize.height <= 0f) {
            return PlaceholderConfig(Size(1f, 1f))
        }
        // Same sizing as block images: raster pixels act like CSS pixels (dp).
        val scale = if (isVector(link)) 1f / density.density else 1f
        var width = imageSize.width * scale
        var height = imageSize.height * scale
        if (containerSize.isSpecified) {
            val maxWidth = containerSize.width / density.density
            if (width > maxWidth) {
                height *= maxWidth / width
                width = maxWidth
            }
        }
        return PlaceholderConfig(Size(width, height))
    }

    private fun isVector(link: String): Boolean {
        val path = link.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".svg") || "shields.io" in link || "badgen.net" in link || "badge.fury.io" in link
    }
}

/**
 * Splits a long description into chunks rendered as separate lazy list items, so only the
 * visible part is composed. Splits only at blank lines outside code fences, lists and tables;
 * reference-style link definitions are repeated in every chunk so links keep working.
 */
object MarkdownChunker {
    private val referenceDefinition = Regex("""^\s{0,3}\[[^\]]+]:\s*\S+.*$""")
    private val listItem = Regex("""^\s*([-*+]|\d+[.)])\s+.*""")

    fun chunks(source: String, target: Int = 1400): List<String> {
        val cleaned = MarkdownCleaner.clean(source)
        val lines = cleaned.lines()
        val definitions = lines.filter { referenceDefinition.matches(it) }.joinToString("\n")
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        var inFence = false
        var lastContent = ""
        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) inFence = !inFence
            current.append(line).append('\n')
            if (line.isNotBlank()) {
                lastContent = line
                continue
            }
            val insideBlock = listItem.matches(lastContent) || lastContent.trimStart().startsWith("|") ||
                lastContent.startsWith("    ") || lastContent.startsWith("\t")
            if (!inFence && !insideBlock && current.length >= target) {
                chunks += current.toString().trim()
                current.clear()
            }
        }
        if (current.isNotBlank()) chunks += current.toString().trim()
        if (definitions.isEmpty()) return chunks
        return chunks.map { "$it\n\n$definitions" }
    }
}
