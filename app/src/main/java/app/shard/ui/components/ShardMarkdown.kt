package app.shard.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.shard.ui.theme.Shard
import app.shard.util.MarkdownCleaner
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownPadding

/** Renders a Modrinth description or changelog (Markdown with some HTML) in the app's style. */
@Composable
fun ShardMarkdown(source: String, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val type = MaterialTheme.typography
    val cleaned = remember(source) { MarkdownCleaner.clean(source) }
    Markdown(
        content = cleaned,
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
        imageTransformer = Coil3ImageTransformerImpl,
    )
}
