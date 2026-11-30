package app.shard.ui.project

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shard.data.ContentRepository
import app.shard.data.GalleryItem
import app.shard.data.ProjectDetail
import app.shard.data.Source
import app.shard.ui.components.RemoteImage
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassLevel
import app.shard.ui.glass.GlassScaffold
import app.shard.ui.glass.liquidGlass
import app.shard.ui.theme.Shard
import app.shard.ui.theme.vividTint
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

@Composable
fun GalleryScreen(
    source: Source,
    projectId: String,
    startIndex: Int,
    repository: ContentRepository,
    onBack: () -> Unit,
) {
    var project by remember { mutableStateOf<ProjectDetail?>(repository.cachedProject(source, projectId)) }
    LaunchedEffect(source, projectId) {
        if (project == null) project = runCatching { repository.project(source, projectId) }.getOrNull()
    }
    val images = remember(project) { project?.gallery.orEmpty() }
    // Usually the project is cached from the detail screen, so the start page applies immediately.
    val pager = rememberPagerState(initialPage = startIndex.coerceAtLeast(0)) { images.size }
    val colors = Shard.colors

    GlassScaffold(
        wallpaperTint = project?.color?.let(::vividTint),
        overlay = {
            if (images.isNotEmpty()) {
                GalleryChrome(images, pager.currentPage, onBack)
            } else {
                Row(Modifier.statusBarsPadding().padding(16.dp)) {
                    GlassIconButton(Icons.Rounded.Close, "Close", onClick = onBack)
                }
            }
        },
    ) {
        if (images.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accentContent)
            }
        } else {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = { images[it].fullUrl },
            ) { page ->
                ZoomableImage(images[page].fullUrl, images[page].thumbUrl)
            }
        }
    }
}

@Composable
private fun GalleryChrome(images: List<GalleryItem>, page: Int, onBack: () -> Unit) {
    val colors = Shard.colors
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(Icons.Rounded.Close, "Close", onClick = onBack)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .height(40.dp)
                    .liquidGlass(Capsule(), GlassLevel.Control)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${page + 1} / ${images.size}", style = MaterialTheme.typography.labelLarge, color = colors.textPrimary)
            }
        }
        val image = images.getOrNull(page)
        if (image != null && (!image.title.isNullOrBlank() || !image.description.isNullOrBlank())) {
            AnimatedContent(
                targetState = image,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it.fullUrl },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                label = "caption",
            ) { shown ->
                Column(
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .liquidGlass(RoundedRectangle(26.dp), GlassLevel.Panel)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    if (!shown.title.isNullOrBlank()) {
                        Text(shown.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    }
                    if (!shown.description.isNullOrBlank()) {
                        Text(
                            shown.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pinch to zoom, drag to pan while zoomed, double-tap to toggle zoom. Single-finger swipes at 1x
 * are left alone so the pager can turn pages.
 */
@Composable
private fun ZoomableImage(url: String, thumbUrl: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    val target = if (scale > 1.05f) 1f else 2.5f
                    val startScale = scale
                    val startOffset = offset
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val targetOffset = if (target == 1f) Offset.Zero else (center - tap) * (target - 1f)
                    scope.launch {
                        animate(0f, 1f, animationSpec = spring(dampingRatio = 1f, stiffness = 420f)) { t, _ ->
                            scale = startScale + (target - startScale) * t
                            offset = startOffset + (targetOffset - startOffset) * t
                        }
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val multiTouch = event.changes.count { it.pressed } > 1
                        if (multiTouch || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            val maxX = (size.width * (scale - 1f)) / 2f
                            val maxY = (size.height * (scale - 1f)) / 2f
                            offset = Offset(
                                (offset.x + pan.x).coerceIn(-maxX, maxX),
                                (offset.y + pan.y).coerceIn(-maxY, maxY),
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center,
    ) {
        RemoteImage(url, Modifier.fillMaxSize(), thumbUrl = thumbUrl, contentScale = ContentScale.Fit)
    }
}
