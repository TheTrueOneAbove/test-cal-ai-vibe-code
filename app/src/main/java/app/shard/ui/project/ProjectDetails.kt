package app.shard.ui.project

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shard.data.LinkKind
import app.shard.data.ProjectDetail
import app.shard.data.Source
import app.shard.ui.components.SectionLabel
import app.shard.ui.components.TagPill
import app.shard.ui.components.rememberStillImage
import app.shard.ui.glass.glassCard
import app.shard.ui.theme.Shard
import app.shard.util.Format
import coil3.compose.AsyncImage
import com.kyant.shapes.RoundedRectangle

private val LinkKind.icon: ImageVector
    get() = when (this) {
        LinkKind.Website -> Icons.Rounded.Language
        LinkKind.Source -> Icons.Rounded.Code
        LinkKind.Issues -> Icons.Rounded.BugReport
        LinkKind.Wiki -> Icons.AutoMirrored.Rounded.MenuBook
        LinkKind.Discord -> Icons.Rounded.Forum
        LinkKind.Donate -> Icons.Rounded.VolunteerActivism
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Details(project: ProjectDetail, state: ProjectState, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    val creators = state.creators.ifEmpty { project.authors }

    Column(modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card("Links") {
            LinkRow(LinkKind.Website.icon, "View on ${project.source.label}") { runCatching { uri.openUri(project.webUrl) } }
            project.links.forEach { link ->
                LinkRow(link.kind.icon, link.label) { runCatching { uri.openUri(link.url) } }
            }
        }

        if (project.clientSide != null || project.loaders.isNotEmpty() || project.gameVersions.isNotEmpty()) {
            Card("Compatibility") {
                project.clientSide?.let { InfoRow(Icons.Rounded.Computer, "Client", Format.side(it)) }
                project.serverSide?.let { InfoRow(Icons.Rounded.Dns, "Server", Format.side(it)) }
                if (project.loaders.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        project.loaders.forEach { TagPill(Format.tag(it), tint = colors.accentContent) }
                    }
                }
                if (project.gameVersions.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Minecraft ${Format.gameVersionRange(project.gameVersions)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        project.licenseName?.let { license ->
            Card("License") {
                val url = project.licenseUrl
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(14.dp))
                        .then(if (url != null) Modifier.clickable { runCatching { uri.openUri(url) } } else Modifier)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Gavel, null, tint = colors.accentContent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(license, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    if (url != null) Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                }
            }
        }

        Card("Timeline") {
            InfoRow(null, "Published", Format.date(project.published).ifEmpty { "—" })
            InfoRow(null, "Updated", Format.date(project.updated).ifEmpty { "—" })
            InfoRow(null, "Project ID", project.id)
        }

        if (creators.isNotEmpty()) {
            Card(if (project.source == Source.Modrinth) "Creators" else "Authors") {
                creators.forEach { member ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedRectangle(14.dp))
                            .then(if (member.url != null) Modifier.clickable { runCatching { uri.openUri(member.url) } } else Modifier)
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val avatar = rememberStillImage(member.avatarUrl)
                        if (avatar != null) {
                            AsyncImage(
                                model = avatar,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(38.dp).clip(CircleShape),
                            )
                        } else {
                            Icon(Icons.Rounded.Person, null, tint = colors.textSecondary, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(member.name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            member.role?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.accentContent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = Shard.colors
    Column(
        Modifier
            .fillMaxWidth()
            .glassCard(colors, RoundedRectangle(26.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        SectionLabel(title, Modifier.padding(start = 4.dp, bottom = 6.dp))
        content()
    }
}

@Composable
private fun InfoRow(icon: ImageVector?, label: String, value: String) {
    val colors = Shard.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
    }
}
