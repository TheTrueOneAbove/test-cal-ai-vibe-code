package app.shard.ui.discover

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.SortIndex
import app.shard.data.toPreview
import app.shard.ui.components.EmptyState
import app.shard.ui.components.ErrorState
import app.shard.ui.components.InlineRetry
import app.shard.ui.components.ProjectCard
import app.shard.ui.components.ProjectCardSkeleton
import app.shard.ui.components.icon
import app.shard.ui.glass.GlassChip
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassSearchField
import app.shard.ui.navigation.SharedKeys
import app.shard.ui.navigation.sharedElement
import app.shard.ui.theme.Shard
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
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
                ResultSummary(
                    total = state.totalHits,
                    type = state.filters.type,
                    sort = state.filters.sort,
                    visible = state.items.isNotEmpty(),
                )
            }
            when {
                state.items.isEmpty() && state.loading -> {
                    items(4, key = { "skeleton-$it" }, contentType = { "skeleton" }) { i ->
                        ProjectCardSkeleton(showBanner = showBanners && i % 2 == 0)
                    }
                }
                state.items.isEmpty() && state.error != null -> item(key = "error") {
                    ErrorState(state.error ?: "", onRetry = viewModel::retry, modifier = Modifier.animateItem())
                }
                state.items.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = "No results",
                        message = "Try a different search or remove some filters.",
                        modifier = Modifier.animateItem(),
                    )
                }
                else -> {
                    items(state.items, key = { it.projectId }, contentType = { "project" }) { hit ->
                        val preview = remember(hit) { hit.toPreview() }
                        ProjectCard(
                            preview = preview,
                            onClick = { onOpenProject(preview) },
                            categories = hit.displayCategories,
                            updated = hit.dateModified,
                            showBanner = showBanners,
                            iconModifier = Modifier.sharedElement(SharedKeys.icon(hit.projectId)),
                            modifier = Modifier.animateItem(),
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
private fun ResultSummary(total: Int, type: ProjectType, sort: SortIndex, visible: Boolean) {
    val colors = Shard.colors
    Box(Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 6.dp)) {
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            val count = remember(total) { NumberFormat.getIntegerInstance().format(total) }
            Text(
                "$count ${type.label.lowercase()} · ${sort.label}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textTertiary,
            )
        }
    }
}

/**
 * Floating glass header: search field, filter button and project-type chips. The chip row tucks
 * away as you scroll down ([collapse] 0..1) and returns when scrolling up.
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
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val c = collapse()
                    translationY = -c * size.height * 0.6f
                    alpha = 1f - c
                },
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ProjectType.entries, key = { it.name }) { type ->
                GlassChip(
                    label = type.label,
                    selected = state.filters.type == type,
                    onClick = { viewModel.selectType(type) },
                    icon = type.icon,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
