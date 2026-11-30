package app.shard.ui.discover

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.SortIndex
import app.shard.data.Source
import app.shard.ui.components.EmptyState
import app.shard.ui.components.ErrorState
import app.shard.ui.components.InlineRetry
import app.shard.ui.components.ProjectCard
import app.shard.ui.components.ProjectCardSkeleton
import app.shard.ui.components.icon
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassLevel
import app.shard.ui.glass.GlassSearchField
import app.shard.ui.glass.LiquidIndicator
import app.shard.ui.glass.liquidPill
import app.shard.ui.glass.liquidGlass
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.text.NumberFormat

/** Scrolling results. Lives inside the recorded backdrop layer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverContent(
    viewModel: DiscoverViewModel,
    listState: LazyListState,
    topPadding: Dp,
    bottomPadding: Dp,
    showBanners: Boolean,
    onOpenProject: (ProjectPreview) -> Unit,
    onConnectCurseForge: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = Shard.colors

    // Infinite scroll: ask for the next page when the last few items come into view.
    LaunchedEffect(listState, viewModel) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            (last >= info.totalItemsCount - 6) to info.totalItemsCount
        }
            .distinctUntilChanged()
            .filter { it.first }
            .collect { viewModel.loadMore() }
    }

    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::refresh,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pullState,
                isRefreshing = state.refreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = topPadding),
                containerColor = colors.glassFallback,
                color = colors.accentContent,
            )
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPadding + 4.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "summary", contentType = "summary") {
                ResultSummary(state.totalHits, state.filters.type, state.filters.sort, state.filters.source, visible = state.items.isNotEmpty())
            }
            when {
                state.needsCurseForgeKey -> item(key = "connect-cf") {
                    EmptyState(
                        icon = Icons.Rounded.Key,
                        title = "Connect CurseForge",
                        message = "CurseForge only allows apps to browse with an API key. Add yours once and Shard keeps it encrypted on this device.",
                        actionLabel = "Add API key",
                        onAction = onConnectCurseForge,
                        modifier = Modifier.animateItem(fadeInSpec = Motion.enter(), placementSpec = null, fadeOutSpec = null),
                    )
                }
                state.items.isEmpty() && state.loading -> {
                    items(4, key = { "skeleton-$it" }, contentType = { "skeleton" }) { i ->
                        ProjectCardSkeleton(showBanner = showBanners && i % 2 == 0)
                    }
                }
                state.items.isEmpty() && state.error != null -> item(key = "error") {
                    ErrorState(state.error ?: "", onRetry = viewModel::retry)
                }
                state.items.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "No results",
                        message = "Try a different search or remove some filters.",
                    )
                }
                else -> {
                    items(state.items, key = { it.key }, contentType = { "project" }) { preview ->
                        ProjectCard(
                            preview = preview,
                            onClick = { onOpenProject(preview) },
                            showBanner = showBanners,
                            // New results fade in; nothing slides around.
                            modifier = Modifier.animateItem(fadeInSpec = Motion.enter(), placementSpec = null, fadeOutSpec = null),
                        )
                    }
                    item(key = "footer", contentType = "footer") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            when {
                                state.loadingMore -> CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.5.dp,
                                    color = colors.accentContent,
                                )
                                state.pageError != null -> InlineRetry(state.pageError ?: "", onRetry = viewModel::retryPage)
                                state.endReached -> Text(
                                    "That's everything",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textTertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultSummary(total: Int, type: ProjectType, sort: SortIndex, source: Source, visible: Boolean) {
    val colors = Shard.colors
    Box(Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 6.dp)) {
        // While fading out (a new search is loading) it keeps showing the last results' summary
        // instead of flashing "0 …" for the new type.
        val text = "${NumberFormat.getIntegerInstance().format(total)} ${type.label.lowercase()} on ${source.label} · ${sort.label}"
        var shown by remember { mutableStateOf(text) }
        if (visible) shown = text
        AnimatedVisibility(visible = visible, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
            Text(
                shown,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textTertiary,
            )
        }
    }
}

/**
 * Floating glass header: search (with the platform switch), filters, and one glass bar holding
 * every project type. The type bar tucks away as you scroll down ([collapse] 0..1).
 */
@Composable
fun DiscoverHeader(
    viewModel: DiscoverViewModel,
    collapse: () -> Float,
    onOpenFilters: () -> Unit,
    onHeightChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    Column(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 8.dp)
            .onSizeChanged { with(density) { onHeightChanged(it.height.toDp()) } },
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassSearchField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                placeholder = "Search ${state.filters.type.label.lowercase()}",
                loading = state.loading && !state.refreshing && state.items.isNotEmpty(),
                onSearch = { focus.clearFocus() },
                modifier = Modifier.weight(1f),
                leading = {
                    SourceToggle(state.filters.source) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        viewModel.selectSource(if (state.filters.source == Source.Modrinth) Source.CurseForge else Source.Modrinth)
                    }
                },
            )
            Spacer(Modifier.width(10.dp))
            GlassIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = "Filters and sorting",
                onClick = {
                    focus.clearFocus()
                    onOpenFilters()
                },
                size = 50.dp,
                badge = state.filters.activeCount,
            )
        }
        Spacer(Modifier.height(10.dp))
        TypeBar(
            selected = state.filters.type,
            onSelect = {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                viewModel.selectType(it)
            },
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .graphicsLayer {
                    val c = collapse()
                    translationY = -c * size.height * 0.5f
                    alpha = 1f - c
                },
        )
        Spacer(Modifier.height(8.dp))
    }
}

/** Compact platform switch inside the search field. */
@Composable
private fun SourceToggle(source: Source, onToggle: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .height(38.dp)
            .clip(Capsule())
            .background(colors.accent.copy(alpha = if (colors.isDark) 0.2f else 0.24f))
            .clickable(role = Role.Switch, onClickLabel = "Switch platform", onClick = onToggle)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = source,
            transitionSpec = {
                (fadeIn(Motion.enter(Motion.SHORT)) + slideInVertically(Motion.enter(Motion.SHORT)) { it / 2 }) togetherWith
                    (fadeOut(Motion.exit(100)) + slideOutVertically(Motion.exit(100)) { -it / 2 })
            },
            label = "source",
        ) { s ->
            Text(
                if (s == Source.Modrinth) "Modrinth" else "CurseForge",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accentContent,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(2.dp))
        Icon(Icons.Rounded.SwapHoriz, null, tint = colors.accentContent, modifier = Modifier.size(16.dp))
    }
}

/**
 * One glass capsule with every project type. The selection is a pill that slides between types
 * like a drop of liquid (no extra glass pass).
 */
@Composable
private fun TypeBar(selected: ProjectType, onSelect: (ProjectType) -> Unit, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val types = ProjectType.entries
    val scroll = rememberScrollState()
    // Each type's horizontal bounds inside the scrolling row, in px.
    val bounds = remember { mutableStateListOf<ClosedFloatingPointRange<Float>?>().apply { repeat(types.size) { add(null) } } }
    val indicator = remember { LiquidIndicator() }
    val selectedIndex = types.indexOf(selected)
    val target = bounds.getOrNull(selectedIndex)

    LaunchedEffect(selectedIndex, target) {
        val range = target ?: return@LaunchedEffect
        launch { indicator.moveTo(range.start, range.endInclusive) }
        // Keep the selected type in view, with a little of its neighbour showing.
        val margin = range.endInclusive - range.start
        val visibleStart = scroll.value.toFloat()
        val visibleEnd = visibleStart + scroll.viewportSize
        when {
            range.start < visibleStart -> scroll.animateScrollTo((range.start - margin / 2).roundToInt().coerceAtLeast(0), Motion.glide())
            range.endInclusive > visibleEnd -> scroll.animateScrollTo((range.endInclusive - scroll.viewportSize + margin / 2).roundToInt(), Motion.glide())
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .liquidGlass(Capsule(), GlassLevel.Bar),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .horizontalScroll(scroll)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            if (target != null) {
                Box(
                    Modifier
                        .liquidPill(indicator) { 1f }
                        .fillMaxHeight()
                        .background(colors.accent.copy(alpha = 0.88f), Capsule()),
                )
            }
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                types.forEachIndexed { index, type ->
                    val isSelected = index == selectedIndex
                    val content by animateColorAsState(
                        if (isSelected) colors.onAccent else colors.textPrimary,
                        Motion.enter(Motion.SHORT, delay = 40),
                        label = "typeContent",
                    )
                    Row(
                        Modifier
                            .fillMaxHeight()
                            .onPlaced { coordinates ->
                                val x = coordinates.positionInParent().x
                                val range = x..(x + coordinates.size.width)
                                if (bounds[index] != range) bounds[index] = range
                            }
                            .clip(Capsule())
                            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(type) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(type.icon, null, tint = content, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(type.label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
                    }
                }
            }
        }
    }
}
