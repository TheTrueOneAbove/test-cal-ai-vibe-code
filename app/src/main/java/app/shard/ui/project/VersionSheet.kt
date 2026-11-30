package app.shard.ui.project

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shard.data.DependencyType
import app.shard.data.ProjectPreview
import app.shard.data.ProjectVersion
import app.shard.data.VersionFileInfo
import app.shard.ui.components.LiteChip
import app.shard.ui.components.ProjectIcon
import app.shard.ui.components.SectionLabel
import app.shard.ui.components.ShardMarkdown
import app.shard.ui.components.SkeletonBlock
import app.shard.ui.components.TagPill
import app.shard.ui.glass.GlassButton
import app.shard.ui.glass.GlassSheet
import app.shard.ui.glass.glassCard
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import app.shard.util.Format
import app.shard.util.VersionComparator
import com.kyant.shapes.RoundedRectangle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VersionSheet(
    detail: VersionDetail?,
    downloadsBlocked: Boolean,
    onDismiss: () -> Unit,
    onDownload: (ProjectVersion, VersionFileInfo) -> Unit,
    onOpenProject: (ProjectPreview) -> Unit,
) {
    // Keep showing the last version while the sheet animates out.
    var last by remember { mutableStateOf(detail) }
    if (detail != null) last = detail
    val shown = last
    val colors = Shard.colors

    GlassSheet(
        visible = detail != null,
        onDismiss = onDismiss,
        header = {
            if (shown != null) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    VersionTypeBadge(shown.version.type, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(shown.version.name, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(shown.version.versionNumber, Format.date(shown.version.datePublished)).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        footer = {
            val file = shown?.version?.primaryFile
            if (shown != null && file != null) {
                val external = downloadsBlocked || file.url == null
                GlassButton(
                    text = if (external) "Download on website" else "Download · ${Format.fileSize(file.size)}",
                    onClick = { onDownload(shown.version, file) },
                    icon = if (external) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Download,
                    accent = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) {
        if (shown == null) return@GlassSheet
        val version = shown.version
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                version.loaders.forEach { TagPill(Format.tag(it), tint = colors.accentContent) }
                TagPill("${Format.compact(version.downloads)} downloads")
            }

            var allVersions by remember(version.id) { mutableStateOf(false) }
            val gameVersions = remember(version.id) { version.gameVersions.sortedWith(VersionComparator.reversed()) }
            if (gameVersions.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionLabel("Minecraft versions", Modifier.padding(start = 4.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (if (allVersions) gameVersions else gameVersions.take(12)).forEach { TagPill(it) }
                    if (gameVersions.size > 12) {
                        LiteChip(if (allVersions) "Less" else "+${gameVersions.size - 12} more", false, onClick = { allVersions = !allVersions })
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionLabel("Files", Modifier.padding(start = 4.dp, bottom = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                version.files.forEach { file ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .glassCard(colors, RoundedRectangle(18.dp))
                            .clickable { onDownload(version, file) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Description, null, tint = colors.textSecondary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.filename, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                Format.fileSize(file.size) + if (file.primary && version.files.size > 1) " · Primary" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textTertiary,
                            )
                        }
                        Icon(
                            if (downloadsBlocked || file.url == null) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.Download,
                            "Download ${file.filename}",
                            tint = colors.accentContent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            if (shown.dependencies.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionLabel("Dependencies", Modifier.padding(start = 4.dp, bottom = 8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.dependencies.forEach { info ->
                        val project = info.project
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .glassCard(colors, RoundedRectangle(18.dp))
                                .then(if (project != null) Modifier.clickable { onOpenProject(project) } else Modifier)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProjectIcon(project?.iconUrl, size = 40.dp, color = project?.color)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    project?.title ?: "Project ${info.dependency.projectId}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    info.dependency.type.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (info.dependency.type) {
                                        DependencyType.Required -> colors.accentContent
                                        DependencyType.Incompatible -> colors.danger
                                        else -> colors.textTertiary
                                    },
                                )
                            }
                            if (project != null) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.textTertiary)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionLabel("Changelog", Modifier.padding(start = 4.dp, bottom = 8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .glassCard(colors, RoundedRectangle(20.dp))
                    .padding(16.dp),
            ) {
                AnimatedContent(
                    targetState = shown.changelog to shown.loading,
                    transitionSpec = { fadeIn(Motion.enter()) togetherWith fadeOut(Motion.exit()) },
                    label = "changelog",
                ) { (changelog, loading) ->
                    when {
                        !changelog.isNullOrBlank() -> ShardMarkdown(changelog)
                        loading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(4) { i -> SkeletonBlock(Modifier.fillMaxWidth(if (i == 3) 0.5f else 1f).height(12.dp)) }
                        }
                        else -> Text("No changelog provided.", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
                    }
                }
            }
        }
    }
}
