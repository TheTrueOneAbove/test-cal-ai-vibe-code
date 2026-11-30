package app.shard.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shard.data.ProjectPreview
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.glassCard
import app.shard.ui.glass.rememberPressProgress
import app.shard.ui.theme.Shard
import app.shard.ui.theme.vividTint
import app.shard.util.Format
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle

@Composable
fun ProjectIcon(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    color: Int? = null,
) {
    val colors = Shard.colors
    val shape = RoundedRectangle(size * 0.27f)
    val placeholder = color?.let { vividTint(it).copy(alpha = 0.28f) } ?: colors.cardFillTop
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(placeholder),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(Icons.Rounded.Extension, null, tint = colors.textSecondary, modifier = Modifier.size(size * 0.5f))
        } else {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun Stat(icon: ImageVector, text: String, modifier: Modifier = Modifier, tint: Color = Shard.colors.textSecondary) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

@Composable
fun TagPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, tint: Color = Color.Unspecified) {
    val colors = Shard.colors
    val fill = if (tint == Color.Unspecified) colors.textPrimary.copy(alpha = if (colors.isDark) 0.08f else 0.06f) else tint.copy(alpha = 0.18f)
    val content = if (tint == Color.Unspecified) colors.textSecondary else tint
    Row(
        modifier
            .clip(Capsule())
            .background(fill)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

/** Search result / library card. [iconModifier] lets callers attach shared-element transitions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectCard(
    preview: ProjectPreview,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    categories: List<String> = emptyList(),
    updated: String? = null,
    showBanner: Boolean = true,
    iconModifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Shard.colors
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val shape = RoundedRectangle(26.dp)
    val tint = preview.color?.let { vividTint(it).copy(alpha = if (colors.isDark) 0.05f else 0.06f) } ?: Color.Unspecified
    Column(
        modifier
            .graphicsLayer {
                val s = 1f - 0.025f * press.value
                scaleX = s
                scaleY = s
            }
            .glassCard(colors, shape, tint)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
    ) {
        val banner = preview.bannerUrl
        if (showBanner && banner != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2.4f),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(banner).crossfade(260).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Melt the banner into the glass below.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.45f to Color.Transparent,
                                1f to colors.wallpaperBottom.copy(alpha = if (colors.isDark) 0.75f else 0.45f),
                            ),
                        ),
                )
            }
        }
        Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp), verticalAlignment = Alignment.Top) {
            ProjectIcon(preview.iconUrl, iconModifier, size = 60.dp, color = preview.color)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    preview.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!preview.author.isNullOrBlank()) {
                    Text(
                        "by ${preview.author}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    preview.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                trailing()
            }
        }
        FlowRow(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            maxLines = 2,
        ) {
            Stat(Icons.Rounded.Download, Format.compact(preview.downloads))
            Stat(Icons.Rounded.FavoriteBorder, Format.compact(preview.follows))
            if (!updated.isNullOrBlank()) Stat(Icons.Rounded.Update, Format.timeAgo(updated))
            categories.take(3).forEach { TagPill(Format.tag(it)) }
        }
    }
}

/** Animated shimmer used by loading skeletons. */
fun Modifier.shimmer(): Modifier = composed {
    val colors = Shard.colors
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    val base = colors.textPrimary.copy(alpha = if (colors.isDark) 0.07f else 0.06f)
    val shine = colors.textPrimary.copy(alpha = if (colors.isDark) 0.15f else 0.12f)
    drawWithCache {
        onDrawBehind {
            val w = size.width
            val x = -w + progress * w * 3f
            drawRect(
                Brush.linearGradient(
                    listOf(base, shine, base),
                    start = Offset(x, 0f),
                    end = Offset(x + w, size.height),
                ),
            )
        }
    }
}

@Composable
fun SkeletonBlock(modifier: Modifier, corner: Dp = 8.dp) {
    Box(modifier.clip(RoundedRectangle(corner)).shimmer())
}

@Composable
fun ProjectCardSkeleton(modifier: Modifier = Modifier, showBanner: Boolean = false) {
    val colors = Shard.colors
    Column(modifier.glassCard(colors, RoundedRectangle(26.dp))) {
        if (showBanner) SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2.4f), corner = 0.dp)
        Row(Modifier.padding(14.dp)) {
            SkeletonBlock(Modifier.size(60.dp), corner = 16.dp)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(16.dp))
                Spacer(Modifier.height(8.dp))
                SkeletonBlock(Modifier.fillMaxWidth(0.3f).height(10.dp))
                Spacer(Modifier.height(10.dp))
                SkeletonBlock(Modifier.fillMaxWidth().height(12.dp))
                Spacer(Modifier.height(6.dp))
                SkeletonBlock(Modifier.fillMaxWidth(0.8f).height(12.dp))
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Shard.colors
    Column(
        modifier
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(30.dp))
            .padding(horizontal = 24.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(RoundedRectangle(22.dp))
                .background(Brush.linearGradient(listOf(colors.accent.copy(alpha = 0.35f), colors.blobB.copy(alpha = 0.2f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = colors.textPrimary, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            GlassButton(actionLabel, onAction, accent = true)
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        icon = Icons.Rounded.CloudOff,
        title = "Couldn't load",
        message = message,
        modifier = modifier,
        actionLabel = "Try again",
        onAction = onRetry,
    )
}

/** Small inline retry row for pagination failures. */
@Composable
fun InlineRetry(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    Row(
        modifier
            .clip(Capsule())
            .clickable(onClick = onRetry)
            .glassCard(colors, Capsule())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Refresh, null, tint = colors.accentContent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(message, style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
    }
}

/** A coil image with a shimmer while loading; used for gallery tiles. */
@Composable
fun ShimmerImage(url: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier,
        loading = { Box(Modifier.fillMaxSize().shimmer()) },
    )
}

/** Maps network failures to friendly copy. */
fun Throwable.friendlyMessage(): String = when (this) {
    is java.net.UnknownHostException, is java.net.ConnectException -> "You appear to be offline. Check your connection and try again."
    is java.net.SocketTimeoutException -> "Modrinth is taking too long to respond."
    is retrofit2.HttpException -> when (code()) {
        404 -> "This project could not be found."
        429 -> "Too many requests. Give it a moment and try again."
        in 500..599 -> "Modrinth is having trouble right now."
        else -> "Request failed (${code()})."
    }
    else -> "Something went wrong."
}

/** Selectable chip for use inside content and sheets (lightweight glass). */
@Composable
fun LiteChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = Shard.colors
    val fill by androidx.compose.animation.animateColorAsState(
        if (selected) colors.accent.copy(alpha = if (colors.isDark) 0.9f else 0.85f) else colors.textPrimary.copy(alpha = if (colors.isDark) 0.07f else 0.05f),
        label = "liteChipFill",
    )
    val content by androidx.compose.animation.animateColorAsState(
        if (selected) colors.onAccent else colors.textPrimary,
        label = "liteChipContent",
    )
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Row(
        modifier
            .graphicsLayer {
                val s = 1f - 0.05f * press.value
                scaleX = s
                scaleY = s
            }
            .height(36.dp)
            .clip(Capsule())
            .background(fill)
            .then(
                if (selected) Modifier
                else Modifier.background(Brush.verticalGradient(listOf(colors.rimLight.copy(alpha = colors.rimLight.alpha * 0.25f), Color.Transparent))),
            )
            .clickable(interaction, indication = null, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = Shard.colors.textTertiary,
        modifier = modifier,
    )
}
