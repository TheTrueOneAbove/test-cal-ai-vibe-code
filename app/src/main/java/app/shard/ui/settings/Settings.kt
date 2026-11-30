package app.shard.ui.settings

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shard.BuildConfig
import app.shard.data.Accent
import app.shard.data.AppSettings
import app.shard.data.GlassStyle
import app.shard.data.ModrinthAccount
import app.shard.data.ThemeMode
import app.shard.data.api.ModrinthApi
import app.shard.ui.components.SectionLabel
import app.shard.ui.glass.GlassLevel
import app.shard.ui.glass.GlassSegmented
import app.shard.ui.glass.GlassSwitch
import app.shard.ui.glass.LocalGlassBackdrop
import app.shard.ui.glass.glassCard
import app.shard.ui.glass.glassEnabled
import app.shard.ui.glass.liquidGlass
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle

@Composable
fun SettingsContent(
    settings: AppSettings,
    listState: LazyListState,
    bottomPadding: Dp,
    onThemeMode: (ThemeMode) -> Unit,
    onAccent: (Accent) -> Unit,
    onGlass: (GlassStyle) -> Unit,
    onShowBanners: (Boolean) -> Unit,
    modrinthAccount: ModrinthAccount?,
    curseForgeConnected: Boolean,
    aiSummary: String?,
    onOpenModrinth: () -> Unit,
    onOpenCurseForge: () -> Unit,
    onOpenAi: () -> Unit,
) {
    val colors = Shard.colors
    val uri = LocalUriHandler.current
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title") {
            Text(
                "Settings",
                style = MaterialTheme.typography.displaySmall,
                color = colors.textPrimary,
                modifier = Modifier.statusBarsPadding().padding(start = 4.dp, top = 18.dp),
            )
        }
        item(key = "accounts") {
            Group("Accounts") {
                AccountRow(
                    icon = Icons.Rounded.AccountCircle,
                    title = "Modrinth",
                    subtitle = modrinthAccount?.let { "Signed in as ${it.username}" } ?: "Sign in to follow projects",
                    active = modrinthAccount != null,
                    onClick = onOpenModrinth,
                )
                AccountRow(
                    icon = Icons.Rounded.Key,
                    title = "CurseForge",
                    subtitle = if (curseForgeConnected) "Connected with an API key" else "Add an API key to browse CurseForge",
                    active = curseForgeConnected,
                    onClick = onOpenCurseForge,
                )
                AccountRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Shard AI",
                    subtitle = aiSummary ?: "Use any AI provider's API key",
                    active = aiSummary != null,
                    onClick = onOpenAi,
                )
            }
        }
        item(key = "glass") {
            Group("Liquid glass") {
                GlassPreview()
                Spacer(Modifier.height(14.dp))
                GlassSegmented(
                    options = GlassStyle.entries.map { it.label },
                    selectedIndex = settings.glass.ordinal,
                    onSelect = { onGlass(GlassStyle.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text(settings.glass.description, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, modifier = Modifier.padding(horizontal = 4.dp))
                val note = when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> "Blur needs Android 12 or newer; this device shows tinted panels."
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && settings.glass == GlassStyle.Liquid -> "Lens refraction needs Android 13 or newer; this device shows frosted glass."
                    else -> null
                }
                if (note != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(note, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        item(key = "appearance") {
            Group("Appearance") {
                Text("Theme", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                GlassSegmented(
                    options = ThemeMode.entries.map { it.label },
                    selectedIndex = settings.themeMode.ordinal,
                    onSelect = { onThemeMode(ThemeMode.entries[it]) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(18.dp))
                Text("Accent", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Accent.entries.forEach { accent ->
                        AccentDot(accent, selected = accent == settings.accent, onClick = { onAccent(accent) })
                    }
                }
            }
        }
        item(key = "browsing") {
            Group("Browsing") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gallery banners", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                        Text("Show a screenshot on result cards", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                    }
                    GlassSwitch(settings.showBanners, onShowBanners)
                }
            }
        }
        item(key = "about") {
            Group("About") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
                    Text("Version", style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary, modifier = Modifier.weight(1f))
                    Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedRectangle(14.dp))
                        .clickable { runCatching { uri.openUri(ModrinthApi.SITE_URL) } }
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Browse modrinth.com", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Shard is an unofficial client for the public Modrinth and CurseForge APIs and is not affiliated with or endorsed by Modrinth or CurseForge. Project data, images and files belong to their respective authors.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = Shard.colors
    Column {
        SectionLabel(title, Modifier.padding(start = 8.dp, bottom = 8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .glassCard(colors, RoundedRectangle(28.dp))
                .padding(14.dp),
            content = content,
        )
    }
}

@Composable
private fun AccountRow(icon: ImageVector, title: String, subtitle: String, active: Boolean, onClick: () -> Unit) {
    val colors = Shard.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedRectangle(12.dp))
                .background(if (active) colors.accent.copy(alpha = 0.22f) else colors.textPrimary.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (active) colors.accentContent else colors.textSecondary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.textTertiary)
    }
}

@Composable
private fun AccentDot(accent: Accent, selected: Boolean, onClick: () -> Unit) {
    val colors = Shard.colors
    val haptics = LocalHapticFeedback.current
    val ring by animateDpAsState(if (selected) 3.dp else 0.dp, Motion.glide(), label = "ring")
    val color = Color(accent.argb)
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .border(ring, colors.textPrimary.copy(alpha = 0.85f), CircleShape)
                .padding(5.dp)
                .background(color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Rounded.Check, accent.label, tint = colors.onAccent, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * A tiny live demo: a drifting block pattern recorded into its own backdrop, with a glass capsule
 * refracting it. Reflects the selected style immediately.
 */
@Composable
private fun GlassPreview() {
    val colors = Shard.colors
    val backdrop = rememberLayerBackdrop()
    val transition = rememberInfiniteTransition(label = "preview")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "drift",
    )
    val palette = listOf(colors.accent, colors.blobB, colors.blobC, colors.textPrimary.copy(alpha = 0.85f))
    Box(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedRectangle(22.dp)),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .then(if (glassEnabled()) Modifier.layerBackdrop(backdrop) else Modifier),
        ) {
            drawRect(colors.wallpaperBottom)
            val cell = 34.dp.toPx()
            val shift = drift * cell * 2f
            var row = 0
            var y = -cell * 2 + shift
            while (y < size.height + cell) {
                var x = -cell * 2 + shift * 0.5f + (if (row % 2 == 0) 0f else cell / 2f)
                var col = 0
                while (x < size.width + cell) {
                    val c = palette[(row * 3 + col) % palette.size]
                    drawRoundRect(
                        color = c.copy(alpha = if ((row + col) % 3 == 0) 0.95f else 0.55f),
                        topLeft = Offset(x + 3f, y + 3f),
                        size = Size(cell - 6f, cell - 6f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
                    )
                    x += cell
                    col++
                }
                y += cell
                row++
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides if (glassEnabled()) backdrop else null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(width = 210.dp, height = 64.dp)
                    .liquidGlass(Capsule(), GlassLevel.Bar),
                contentAlignment = Alignment.Center,
            ) {
                Text(Shard.glassStyle.label + " glass", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
            }
        }
    }
}

