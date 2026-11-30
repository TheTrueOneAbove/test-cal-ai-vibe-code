package app.shard.ui.discover

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.Source
import app.shard.ui.components.InlineRetry
import app.shard.ui.components.LiteChip
import app.shard.ui.components.SectionLabel
import app.shard.ui.components.SkeletonBlock
import app.shard.ui.components.icon
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.GlassSheet
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import app.shard.util.Format
import com.kyant.shapes.Capsule

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    visible: Boolean,
    viewModel: DiscoverViewModel,
    curseForgeConnected: Boolean,
    onConnectCurseForge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val options by viewModel.options.collectAsStateWithLifecycle()
    val colors = Shard.colors

    // Edits are drafted and only applied with "Show results".
    var draft by remember { mutableStateOf(state.filters) }
    var showAllVersions by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) draft = state.filters
    }
    LaunchedEffect(visible, draft.source, draft.type, curseForgeConnected) {
        if (visible && (draft.source == Source.Modrinth || curseForgeConnected)) {
            viewModel.loadFilterOptions(draft.source, draft.type)
        }
    }

    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        header = {
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Filters", style = MaterialTheme.typography.headlineSmall, color = colors.textPrimary, modifier = Modifier.weight(1f))
                if (draft.activeCount > 0 || draft.sort != draft.source.defaultSort) {
                    Text(
                        "Reset",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accentContent,
                        modifier = Modifier
                            .clip(Capsule())
                            .clickable { draft = SearchFilters(source = draft.source, type = draft.type) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        },
        footer = {
            GlassButton(
                text = if (draft == state.filters) "Done" else "Show results",
                onClick = {
                    viewModel.applyFilters(draft)
                    onDismiss()
                },
                accent = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Column(Modifier.padding(horizontal = 20.dp).animateContentSize(Motion.enter())) {
            Section("Platform") {
                Source.entries.forEach { source ->
                    LiteChip(source.label, draft.source == source, onClick = { draft = draft.withSource(source) })
                }
            }
            Section("Project type") {
                ProjectType.entries.forEach { type ->
                    LiteChip(type.label, draft.type == type, onClick = { draft = draft.withType(type) }, icon = type.icon)
                }
            }
            Section("Sort by") {
                draft.source.sorts.forEach { sort ->
                    LiteChip(sort.label, draft.sort == sort, onClick = { draft = draft.copy(sort = sort) })
                }
            }
            val loaders = draft.type.loadersFor(draft.source)
            if (loaders.isNotEmpty()) {
                Section("Loader") {
                    loaders.forEach { loader ->
                        LiteChip(Format.tag(loader), loader in draft.loaders, onClick = {
                            draft = draft.copy(loaders = draft.loaders.toggle(loader))
                        })
                    }
                }
            }
            val optionsMatch = options.source == draft.source && options.type == draft.type
            when {
                draft.source == Source.CurseForge && !curseForgeConnected -> {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Connect CurseForge to browse it and filter by version and category.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    LiteChip("Add API key", selected = true, onClick = onConnectCurseForge)
                }
                !optionsMatch || options.loading -> {
                    Spacer(Modifier.height(18.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(10) { SkeletonBlock(Modifier.size(width = (60 + (it * 23) % 50).dp, height = 36.dp), corner = 18.dp) }
                    }
                }
                else -> {
                    if (options.gameVersions.isNotEmpty()) {
                        val versions = if (showAllVersions) options.gameVersions else options.gameVersions.take(16)
                        Section("Game version") {
                            versions.forEach { v ->
                                LiteChip(v, v in draft.gameVersions, onClick = {
                                    draft = draft.copy(gameVersions = draft.gameVersions.toggle(v))
                                })
                            }
                            if (options.gameVersions.size > 16) {
                                LiteChip(if (showAllVersions) "Show fewer" else "All versions…", false, onClick = { showAllVersions = !showAllVersions })
                            }
                        }
                    }
                    if (options.error != null) {
                        Spacer(Modifier.height(18.dp))
                        InlineRetry(options.error ?: "", onRetry = { viewModel.loadFilterOptions(draft.source, draft.type, force = true) })
                    }
                    options.grouped.forEach { (group, items) ->
                        Section(Format.tag(group)) {
                            items.forEach { option ->
                                LiteChip(option.label, option.id in draft.categories, onClick = {
                                    draft = draft.copy(categories = draft.categories.toggle(option.id))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(18.dp))
    SectionLabel(title, Modifier.padding(start = 4.dp, bottom = 10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

private fun Set<String>.toggle(value: String): Set<String> = if (value in this) this - value else this + value
