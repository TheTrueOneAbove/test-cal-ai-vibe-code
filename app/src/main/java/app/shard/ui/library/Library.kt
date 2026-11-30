package app.shard.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.shard.data.LibraryStore
import app.shard.data.ModrinthRepository
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.SavedProject
import app.shard.data.toPreview
import app.shard.ui.components.EmptyState
import app.shard.ui.components.LiteChip
import app.shard.ui.components.ProjectCard
import app.shard.ui.components.ProjectCardSkeleton
import app.shard.ui.components.icon
import app.shard.ui.glass.LocalToaster
import app.shard.ui.navigation.SharedKeys
import app.shard.ui.navigation.sharedElement
import app.shard.ui.theme.Shard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val library: LibraryStore,
    private val repo: ModrinthRepository,
) : ViewModel() {

    val saved: StateFlow<List<SavedProject>?> =
        library.saved.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var refreshed = false

    fun remove(project: SavedProject) = viewModelScope.launch { library.remove(project.id) }

    fun restore(project: SavedProject) = viewModelScope.launch { library.save(project) }

    /** Refreshes download counts and icons of saved projects once per session. */
    fun refreshStats(list: List<SavedProject>) {
        if (refreshed || list.isEmpty()) return
        refreshed = true
        viewModelScope.launch {
            runCatching { repo.projects(list.map { it.id }) }.onSuccess { projects ->
                library.refreshFrom(projects.associate { it.id to it.toPreview(author = null) })
            }
        }
    }
}

@Composable
fun LibraryContent(
    viewModel: LibraryViewModel,
    listState: LazyListState,
    bottomPadding: Dp,
    showBanners: Boolean,
    onOpenProject: (ProjectPreview) -> Unit,
    onExplore: () -> Unit,
) {
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val colors = Shard.colors
    val toaster = LocalToaster.current
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(saved) { saved?.let(viewModel::refreshStats) }

    val list = saved
    val types = remember(list) { list.orEmpty().map { it.projectType }.distinct() }
    val visible = remember(list, typeFilter) { list.orEmpty().filter { typeFilter == null || it.projectType == typeFilter } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "title") {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
                Text("Library", style = MaterialTheme.typography.displaySmall, color = colors.textPrimary)
                Text(
                    when (val n = list?.size ?: 0) {
                        0 -> "Projects you save appear here"
                        1 -> "1 saved project"
                        else -> "$n saved projects"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textTertiary,
                )
            }
        }
        if (types.size > 1) {
            item(key = "types") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { LiteChip("All", typeFilter == null, onClick = { typeFilter = null }) }
                    items(types) { t ->
                        val type = ProjectType.fromApi(t)
                        LiteChip(type.label, typeFilter == t, onClick = { typeFilter = if (typeFilter == t) null else t }, icon = type.icon)
                    }
                }
            }
        }
        when {
            list == null -> items(2, key = { "skeleton-$it" }) {
                ProjectCardSkeleton(Modifier.padding(horizontal = 16.dp))
            }
            list.isEmpty() -> item(key = "empty") {
                EmptyState(
                    icon = Icons.Rounded.FavoriteBorder,
                    title = "Nothing saved yet",
                    message = "Tap the heart on any project to keep it here for later.",
                    actionLabel = "Explore projects",
                    onAction = onExplore,
                    modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                )
            }
            else -> items(visible, key = { it.id }) { project ->
                val preview = remember(project) { project.toPreview() }
                ProjectCard(
                    preview = preview,
                    onClick = { onOpenProject(preview) },
                    showBanner = showBanners,
                    iconModifier = Modifier.sharedElement(SharedKeys.icon(project.id)),
                    modifier = Modifier.padding(horizontal = 16.dp).animateItem(),
                    trailing = {
                        IconButton(
                            onClick = {
                                viewModel.remove(project)
                                toaster.show(
                                    "Removed ${project.title}",
                                    Icons.Rounded.FavoriteBorder,
                                    action = "Undo",
                                    onAction = { viewModel.restore(project) },
                                )
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.Favorite, "Remove from library", tint = Color(0xFFFF5A7A), modifier = Modifier.size(20.dp))
                        }
                    },
                )
            }
        }
        if (list != null && list.isNotEmpty() && visible.isEmpty()) {
            item(key = "none-of-type") {
                Box(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text("No saved projects of this type.", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
                }
            }
        }
    }
}
