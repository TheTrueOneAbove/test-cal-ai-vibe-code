package app.shard.ui.project

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.data.ProjectType
import app.shard.data.api.ModrinthApi
import app.shard.data.api.Project
import app.shard.data.api.Version
import app.shard.data.bannerUrl
import app.shard.ui.components.EmptyState
import app.shard.ui.components.ErrorState
import app.shard.ui.components.InlineRetry
import app.shard.ui.components.LiteChip
import app.shard.ui.components.ProjectIcon
import app.shard.ui.components.ShardMarkdown
import app.shard.ui.components.ShimmerImage
import app.shard.ui.components.SkeletonBlock
import app.shard.ui.components.TagPill
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassLevel
import app.shard.ui.glass.GlassScaffold
import app.shard.ui.glass.GlassSegmented
import app.shard.ui.glass.LocalToaster
import app.shard.ui.glass.ToastHost
import app.shard.ui.glass.glassCard
import app.shard.ui.glass.liquidGlass
import app.shard.ui.navigation.SharedKeys
import app.shard.ui.navigation.sharedElement
import app.shard.ui.theme.Shard
import app.shard.ui.theme.vividTint
import app.shard.util.Format
import coil3.compose.AsyncImage
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.launch

private enum class ProjectTab(val label: String) { About("About"), Versions("Versions"), Gallery("Gallery"), Details("Details") }

@Composable
fun ProjectScreen(
    viewModel: ProjectViewModel,
    onBack: () -> Unit,
    onOpenProject: (slug: String) -> Unit,
    onOpenGallery: (projectId: String, index: Int) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val versionDetail by viewModel.versionDetail.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val toaster = LocalToaster.current
    val tint = state.color?.let(::vividTint)
    val project = state.project

    val tabs = remember(project?.gallery?.isNotEmpty()) {
        ProjectTab.entries.filter { it != ProjectTab.Gallery || project?.gallery?.isNotEmpty() == true }
    }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = tabs.getOrElse(tabIndex) { ProjectTab.About }

    fun download(version: Version) {
        val file = version.primaryFile
        val folder = viewModel.download(version, file)
        if (folder != null && file != null) {
            toaster.show("Downloading ${file.filename} to $folder", Icons.Rounded.DownloadDone)
        } else {
            toaster.show("Couldn't start the download", Icons.Rounded.Download)
        }
    }

    GlassScaffold(
        wallpaperTint = tint,
        overlay = {
            ProjectTopBar(
                title = state.title,
                iconUrl = state.iconUrl,
                color = state.color,
                saved = state.saved,
                listState = listState,
                onBack = onBack,
                onToggleSaved = {
                    viewModel.toggleSaved { saved ->
                        toaster.show(
                            if (saved) "Saved to your library" else "Removed from your library",
                            if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        )
                    }
                },
                shareUrl = project?.let { "${ModrinthApi.SITE_URL}/${ProjectType.fromApi(it.projectType).sitePath}/${it.slug}" },
            )
            VersionSheet(
                detail = versionDetail,
                onDismiss = viewModel::closeVersion,
                onDownload = { version, file ->
                    val folder = viewModel.download(version, file)
                    toaster.show(
                        if (folder != null) "Downloading ${file.filename} to $folder" else "Couldn't start the download",
                        Icons.Rounded.DownloadDone,
                    )
                },
                onOpenProject = { slug ->
                    viewModel.closeVersion()
                    onOpenProject(slug)
                },
            )
            ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp))
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp),
        ) {
            item(key = "hero", contentType = "hero") {
                Hero(bannerUrl = project?.bannerUrl ?: state.preview?.bannerUrl, listState = listState)
            }
            item(key = "header", contentType = "header") {
                Header(state = state, modifier = Modifier.pullUp(if ((project?.bannerUrl ?: state.preview?.bannerUrl) != null) 52.dp else 0.dp))
            }
            item(key = "actions", contentType = "actions") {
                Actions(
                    state = state,
                    onDownload = {
                        val v = viewModel.suggestedVersion()
                        if (v != null) viewModel.openVersion(v) else tabIndex = tabs.indexOf(ProjectTab.Versions)
                    },
                )
            }
            item(key = "tabs", contentType = "tabs") {
                GlassSegmented(
                    options = tabs.map { it.label },
                    selectedIndex = tabIndex.coerceIn(0, tabs.lastIndex),
                    onSelect = { tabIndex = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when {
                project == null && state.error != null -> item(key = "error") {
                    ErrorState(state.error ?: "", onRetry = viewModel::load, modifier = Modifier.padding(16.dp))
                }
                project == null -> item(key = "loading") { BodySkeleton() }
                else -> when (tab) {
                    ProjectTab.About -> item(key = "about") { About(project) }
                    ProjectTab.Versions -> versionItems(viewModel, state, onOpen = viewModel::openVersion, onDownload = ::download)
                    ProjectTab.Gallery -> galleryItems(project, onOpen = { onOpenGallery(project.id, it) })
                    ProjectTab.Details -> item(key = "details") { Details(project, state) }
                }
            }
        }
    }
}

/** Pulls an item up by [amount] so it overlaps the item above (used for the icon over the banner). */
private fun Modifier.pullUp(amount: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val px = amount.roundToPx()
    layout(placeable.width, (placeable.height - px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

@Composable
private fun Hero(bannerUrl: String?, listState: LazyListState) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (bannerUrl == null) {
        Spacer(Modifier.height(top + 68.dp))
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(top + 240.dp)
            .graphicsLayer {
                // Parallax + fade as the banner scrolls away.
                val offset = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat() else size.height
                translationY = offset * 0.45f
                alpha = (1f - offset / size.height).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                // Melt the image into the wallpaper.
                drawRect(
                    Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        AsyncImage(
            model = bannerUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(state: ProjectState, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val project = state.project
    val preview = state.preview
    val id = state.projectId
    Column(modifier.padding(horizontal = 20.dp)) {
        ProjectIcon(
            url = state.iconUrl,
            size = 96.dp,
            color = state.color,
            modifier = if (id != null) Modifier.sharedElement(SharedKeys.icon(id)) else Modifier,
        )
        Spacer(Modifier.height(14.dp))
        Text(state.title, style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
        val author = state.author
        if (!author.isNullOrBlank()) {
            Text("by $author", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            project?.description ?: preview?.description.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textSecondary,
        )
        val tags = remember(project) {
            project?.let { (it.loaders + it.categories).distinct() } ?: emptyList()
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val loaders = project?.loaders.orEmpty()
                tags.forEach { tag ->
                    TagPill(Format.tag(tag), tint = if (tag in loaders) colors.accentContent else Color.Unspecified)
                }
            }
        }
    }
}

@Composable
private fun Actions(state: ProjectState, onDownload: () -> Unit) {
    val colors = Shard.colors
    val project = state.project
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .glassCard(colors, RoundedRectangle(24.dp))
                .padding(vertical = 14.dp),
        ) {
            StatCell(Format.compact(project?.downloads ?: state.preview?.downloads ?: 0), "Downloads", Modifier.weight(1f))
            StatCell(Format.compact(project?.followers ?: state.preview?.follows ?: 0), "Followers", Modifier.weight(1f))
            StatCell(
                project?.updated?.let { Format.timeAgo(it).removeSuffix(" ago") } ?: "—",
                "Updated",
                Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        GlassButton(
            text = if (state.versions == null && project != null) "Loading versions…" else "Download",
            onClick = onDownload,
            icon = Icons.Rounded.Download,
            accent = true,
            height = 52.dp,
            enabled = project != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
    }
}

@Composable
private fun BodySkeleton() {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(7) { i -> SkeletonBlock(Modifier.fillMaxWidth(if (i % 3 == 2) 0.6f else 1f).height(14.dp)) }
    }
}

@Composable
private fun About(project: Project) {
    val colors = Shard.colors
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(26.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        if (project.body.isBlank()) {
            Text(project.description, style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary)
        } else {
            ShardMarkdown(project.body)
        }
    }
}

private fun LazyListScope.versionItems(
    viewModel: ProjectViewModel,
    state: ProjectState,
    onOpen: (Version) -> Unit,
    onDownload: (Version) -> Unit,
) {
    val project = state.project ?: return
    item(key = "version-filters", contentType = "filters") {
        val filter by viewModel.filter.collectAsStateWithLifecycle()
        val gameVersions = remember(project) { viewModel.gameVersionOptions(project) }
        Column(Modifier.padding(vertical = 6.dp)) {
            if (project.loaders.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { LiteChip("All loaders", filter.loader == null, onClick = { viewModel.setLoaderFilter(null) }) }
                    items(project.loaders) { loader ->
                        LiteChip(Format.tag(loader), filter.loader == loader, onClick = {
                            viewModel.setLoaderFilter(if (filter.loader == loader) null else loader)
                        })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (gameVersions.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { LiteChip("All versions", filter.gameVersion == null, onClick = { viewModel.setGameVersionFilter(null) }) }
                    items(gameVersions) { v ->
                        LiteChip(v, filter.gameVersion == v, onClick = {
                            viewModel.setGameVersionFilter(if (filter.gameVersion == v) null else v)
                        })
                    }
                }
            }
        }
    }
    when {
        state.versions == null && state.versionsError != null -> item(key = "versions-error") {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                InlineRetry(state.versionsError, onRetry = viewModel::retryVersions)
            }
        }
        state.versions == null -> items(5, key = { "version-skeleton-$it" }) {
            SkeletonBlock(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().height(76.dp), corner = 22.dp)
        }
        else -> item(key = "versions", contentType = "versions") {
            // Nested in one item so filtering animates as a whole instead of re-keying hundreds of rows.
            val versions by viewModel.filteredVersions.collectAsStateWithLifecycle()
            AnimatedContent(
                targetState = versions,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { list -> list.size to list.firstOrNull()?.id },
                label = "versions",
            ) { list ->
                if (list.isEmpty()) {
                    EmptyState(
                        icon = Icons.Rounded.Inventory2,
                        title = "No matching versions",
                        message = "Try another loader or game version.",
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    VersionList(list, onOpen = onOpen, onDownload = onDownload)
                }
            }
        }
    }
}

@Composable
private fun VersionList(versions: List<Version>, onOpen: (Version) -> Unit, onDownload: (Version) -> Unit) {
    // Render progressively: long version histories (hundreds of entries) stay smooth.
    var shown by rememberSaveable(versions.size) { mutableIntStateOf(30) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        versions.take(shown).forEach { v -> VersionRow(v, onClick = { onOpen(v) }, onDownload = { onDownload(v) }) }
        if (versions.size > shown) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                LiteChip("Show ${minOf(50, versions.size - shown)} more of ${versions.size - shown}", false, onClick = { shown += 50 })
            }
        }
    }
}

@Composable
fun VersionTypeBadge(type: String, size: Dp = 38.dp) {
    val colors = Shard.colors
    val (letter, color) = when (type) {
        "beta" -> "B" to colors.warning
        "alpha" -> "A" to colors.danger
        else -> "R" to colors.success
    }
    Box(
        Modifier
            .size(size)
            .background(color.copy(alpha = 0.18f), RoundedRectangle(size * 0.3f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

@Composable
private fun VersionRow(version: Version, onClick: () -> Unit, onDownload: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(22.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VersionTypeBadge(version.versionType)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(version.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(
                    version.loaders.joinToString { Format.tag(it) },
                    Format.gameVersionRange(version.gameVersions),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${Format.compact(version.downloads)} downloads · ${Format.timeAgo(version.datePublished)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .size(44.dp)
                .clickable(onClick = onDownload),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(colors.accent.copy(alpha = 0.18f), Capsule()),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(Icons.Rounded.Download, "Download", tint = colors.accentContent, modifier = Modifier.size(19.dp))
            }
        }
    }
}

private fun LazyListScope.galleryItems(project: Project, onOpen: (Int) -> Unit) {
    val images = project.gallery.sortedBy { it.ordering }
    items(images.chunked(2).withIndex().toList(), key = { "gallery-${it.index}" }) { (row, pair) ->
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            pair.forEachIndexed { i, image ->
                val index = row * 2 + i
                Column(
                    Modifier
                        .weight(1f)
                        .glassCard(Shard.colors, RoundedRectangle(20.dp))
                        .clickable { onOpen(index) },
                ) {
                    ShimmerImage(image.url, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
                    if (!image.title.isNullOrBlank()) {
                        Text(
                            image.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = Shard.colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * Floating glass toolbar. A compact title capsule fades in once the header has scrolled away.
 */
@Composable
private fun ProjectTopBar(
    title: String,
    iconUrl: String?,
    color: Int?,
    saved: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onToggleSaved: () -> Unit,
    shareUrl: String?,
) {
    val colors = Shard.colors
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val heartScale = remember { Animatable(1f) }
    val collapsed by remember { derivedStateOf { listState.firstVisibleItemIndex >= 2 } }
    val heartTint = Color(0xFFFF5A7A)

    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(
                visible = collapsed && title.isNotEmpty(),
                enter = fadeIn() + scaleIn(spring(dampingRatio = 0.7f, stiffness = 500f), initialScale = 0.8f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
            ) {
                Row(
                    Modifier
                        .widthIn(max = 260.dp)
                        .height(40.dp)
                        .liquidGlass(Capsule(), GlassLevel.Control)
                        .padding(start = 6.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProjectIcon(iconUrl, size = 28.dp, color = color)
                    Spacer(Modifier.width(8.dp))
                    Text(title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        GlassIconButton(
            icon = if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (saved) "Remove from library" else "Save to library",
            iconTint = if (saved) heartTint else colors.textPrimary,
            onClick = {
                haptics.performHapticFeedback(if (saved) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                scope.launch {
                    heartScale.snapTo(0.7f)
                    heartScale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
                }
                onToggleSaved()
            },
            modifier = Modifier.graphicsLayer {
                scaleX = heartScale.value
                scaleY = heartScale.value
            },
        )
        Spacer(Modifier.width(10.dp))
        GlassIconButton(
            icon = Icons.Rounded.IosShare,
            contentDescription = "Share",
            enabled = shareUrl != null,
            onClick = {
                if (shareUrl != null) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareUrl)
                    context.startActivity(Intent.createChooser(send, null))
                }
            },
        )
    }
}

