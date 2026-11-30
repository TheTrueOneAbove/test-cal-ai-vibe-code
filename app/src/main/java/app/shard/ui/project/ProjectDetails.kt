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
import app.shard.data.ProjectType
import app.shard.data.api.ModrinthApi
import app.shard.data.api.Project
import app.shard.ui.components.SectionLabel
import app.shard.ui.components.TagPill
import app.shard.ui.glass.glassCard
import app.shard.ui.theme.Shard
import app.shard.util.Format
import coil3.compose.AsyncImage
import com.kyant.shapes.RoundedRectangle

private data class LinkRow(val icon: ImageVector, val label: String, val url: String)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Details(project: Project, state: ProjectState) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    val links = buildList {
        add(LinkRow(Icons.Rounded.Language, "View on Modrinth", "${ModrinthApi.SITE_URL}/${ProjectType.fromApi(project.projectType).sitePath}/${project.slug}"))
        project.sourceUrl?.let { add(LinkRow(Icons.Rounded.Code, "Source code", it)) }
        project.issuesUrl?.let { add(LinkRow(Icons.Rounded.BugReport, "Report issues", it)) }
        project.wikiUrl?.let { add(LinkRow(Icons.AutoMirrored.Rounded.MenuBook, "Wiki", it)) }
        project.discordUrl?.let { add(LinkRow(Icons.Rounded.Forum, "Discord", it)) }
        project.donationUrls.forEach { add(LinkRow(Icons.Rounded.VolunteerActivism, "Donate · ${Format.tag(it.platform.ifBlank { it.id })}", it.url)) }
    }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card("Links") {
            links.forEachIndexed { i, link ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(14.dp))
                        .clickable { runCatching { uri.openUri(link.url) } }
                        .padding(vertical = 11.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(link.icon, null, tint = colors.accentContent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(link.label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                }
            }
        }

        Card("Compatibility") {
            InfoRow(Icons.Rounded.Computer, "Client", Format.side(project.clientSide))
            InfoRow(Icons.Rounded.Dns, "Server", Format.side(project.serverSide))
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

        project.license?.let { license ->
            Card("License") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(14.dp))
                        .then(if (license.url != null) Modifier.clickable { runCatching { uri.openUri(license.url) } } else Modifier)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Gavel, null, tint = colors.accentContent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        license.name?.takeIf { it.isNotBlank() } ?: license.id,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (license.url != null) Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                }
            }
        }

        Card("Timeline") {
            InfoRow(null, "Published", Format.date(project.published))
            InfoRow(null, "Updated", Format.date(project.updated))
            InfoRow(null, "Project ID", project.id)
        }

        if (state.members.isNotEmpty()) {
            Card("Creators") {
                state.members.forEach { member ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        val avatar = member.user.avatarUrl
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
                            Text(member.user.username, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (member.role.isNotBlank()) {
                                Text(member.role, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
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
