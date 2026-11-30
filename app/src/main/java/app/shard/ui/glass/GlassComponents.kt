package app.shard.ui.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Press state for glass, 0 at rest and 1 while held. It swells in quickly when touched and settles
 * back with a soft wobble (more of both at higher smoothness), so the value briefly leaves 0..1.
 * A tap too quick to see still gets a full swell before it settles.
 */
@Composable
fun rememberPressProgress(interaction: InteractionSource): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(interaction) {
        var animation: Job? = null
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    animation?.cancel()
                    animation = launch { progress.animateTo(1f, Motion.press()) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    animation?.cancel()
                    animation = launch {
                        if (progress.value < 0.75f) progress.animateTo(1f, Motion.tapSwell())
                        progress.animateTo(0f, Motion.release())
                    }
                }
            }
        }
    }
    return progress.asState()
}

/** Scale for glass that swells under the finger by up to [amount] (scaled by the motion setting). */
internal fun GraphicsLayerScope.swell(press: Float, amount: Float) {
    val s = 1f + amount * Motion.liquidity * press
    scaleX = s
    scaleY = s
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    tint: Color = Color.Unspecified,
    iconTint: Color = Shard.colors.textPrimary,
    badge: Int = 0,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    Box(modifier) {
        Box(
            Modifier
                .size(size)
                .liquidGlass(
                    shape = CircleShape,
                    level = GlassLevel.Control,
                    tint = tint,
                    pressProgress = { press.value },
                    layerBlock = { swell(press.value, 0.07f) },
                )
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription, tint = iconTint, modifier = Modifier.size(size * 0.48f))
        }
        AnimatedVisibility(
            visible = badge > 0,
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp),
            enter = scaleIn(Motion.pop()) + fadeIn(Motion.enter(Motion.SHORT)),
            exit = scaleOut(Motion.exit()) + fadeOut(Motion.exit()),
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .background(Shard.colors.accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    badge.coerceAtMost(9).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Shard.colors.onAccent,
                )
            }
        }
    }
}

/** Capsule glass button. With [accent] it becomes the tinted primary action. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Boolean = false,
    height: Dp = 50.dp,
    enabled: Boolean = true,
) {
    val colors = Shard.colors
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val content = if (accent) colors.onAccent else colors.textPrimary
    val disabledAlpha = animateFloatAsState(if (enabled) 1f else 0.45f, Motion.enter(Motion.SHORT), label = "buttonEnabled")
    Row(
        modifier
            .graphicsLayer { alpha = disabledAlpha.value }
            .height(height)
            .liquidGlass(
                shape = Capsule(),
                level = GlassLevel.Control,
                tint = if (accent) colors.accent.copy(alpha = 0.82f) else Color.Unspecified,
                pressProgress = { press.value },
                layerBlock = { swell(press.value, 0.035f) },
            )
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = Shard.colors
    val interaction = remember { MutableInteractionSource() }
    val press = rememberPressProgress(interaction)
    val tint by animateColorAsState(
        if (selected) colors.accent.copy(alpha = 0.85f) else colors.glassTint,
        Motion.enter(Motion.SHORT),
        label = "chipTint",
    )
    val content by animateColorAsState(
        if (selected) colors.onAccent else colors.textPrimary,
        Motion.enter(Motion.SHORT),
        label = "chipContent",
    )
    Row(
        modifier
            .height(38.dp)
            .liquidGlass(
                shape = Capsule(),
                level = GlassLevel.Control,
                tint = tint,
                pressProgress = { press.value },
                shadow = false,
                layerBlock = { swell(press.value, 0.06f) },
            )
            .clickable(interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    onSearch: () -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = Shard.colors
    Row(
        modifier
            .height(50.dp)
            .liquidGlass(Capsule(), GlassLevel.Bar)
            .padding(start = if (leading != null) 6.dp else 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.accentContent,
                    trackColor = Color.Transparent,
                )
            } else {
                Icon(Icons.Rounded.Search, null, tint = colors.textSecondary, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary),
            cursorBrush = SolidColor(colors.accentContent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary, maxLines = 1)
                    }
                    inner()
                }
            },
        )
        AnimatedVisibility(
            visible = value.isNotEmpty(),
            enter = scaleIn(Motion.pop()) + fadeIn(Motion.enter(Motion.SHORT)),
            exit = scaleOut(Motion.exit()) + fadeOut(Motion.exit()),
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(22.dp)
                        .background(colors.textTertiary.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "Clear search", tint = colors.textPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Stable
data class TabItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon)

/**
 * Floating liquid glass tab bar. The selection springs between tabs, stretching with its speed;
 * while it travels or is touched it becomes a refracting glass lens that swells, and it can be
 * dragged across the bar.
 */
@Composable
fun GlassTabBar(
    items: List<TabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onReselect: (Int) -> Unit = {},
) {
    val colors = Shard.colors
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tabWidth = 78.dp
    val barHeight = 64.dp
    val inset = 4.dp
    val tabWidthPx = with(density) { tabWidth.toPx() }
    val last = items.lastIndex.toFloat()

    val position = remember { Animatable(selectedIndex.toFloat()) }
    val press = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    val highlighted by remember { derivedStateOf { position.value.roundToInt().coerceIn(0, items.lastIndex) } }

    LaunchedEffect(selectedIndex) {
        if (dragging || position.value == selectedIndex.toFloat()) return@LaunchedEffect
        // On a tap the lens lifts off, glides over and settles back down (after a drag it is
        // already lifted and just settles).
        if (abs(press.value) < 0.05f) {
            launch {
                press.animateTo(0.65f, Motion.tapSwell())
                press.animateTo(0f, Motion.release())
            }
        }
        position.animateTo(selectedIndex.toFloat(), Motion.glide())
    }
    LaunchedEffect(highlighted) {
        if (dragging) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    fun release() {
        dragging = false
        val target = position.value.roundToInt().coerceIn(0, items.lastIndex)
        scope.launch { press.animateTo(0f, Motion.release()) }
        scope.launch { position.animateTo(target.toFloat(), Motion.glide()) }
        if (target != selectedIndex) onSelect(target)
    }

    Box(modifier.height(barHeight).width(tabWidth * items.size + inset * 2)) {
        Box(Modifier.matchParentSize().liquidGlass(Capsule(), GlassLevel.Bar))
        // At rest the selection is a flat tinted pill (no extra blur pass); while touched it becomes
        // a refracting glass lens that swells and can be dragged across the bar.
        val lensActive by remember { derivedStateOf { dragging || abs(press.value) > 0.02f || abs(position.velocity) > 0.05f } }
        val indicatorTint = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.28f)
        Box(
            Modifier
                .offset { IntOffset((position.value * tabWidthPx).roundToInt(), 0) }
                .padding(inset)
                .size(tabWidth, barHeight - inset * 2)
                .then(
                    if (lensActive) {
                        Modifier.liquidGlass(
                            shape = Capsule(),
                            level = GlassLevel.Control,
                            tint = indicatorTint,
                            pressProgress = { press.value },
                            shadow = false,
                            layerBlock = { indicatorTransform(position.velocity, press.value) },
                        )
                    } else {
                        Modifier
                            .graphicsLayer { indicatorTransform(position.velocity, press.value) }
                            .background(indicatorTint, Capsule())
                    },
                ),
        )
        Row(
            Modifier
                .matchParentSize()
                .padding(inset)
                .pointerInput(items.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            dragging = true
                            scope.launch { press.animateTo(1f, Motion.press()) }
                            scope.launch {
                                position.animateTo((start.x / tabWidthPx - 0.5f).coerceIn(0f, last), Motion.press())
                            }
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            scope.launch { position.snapTo((position.value + delta / tabWidthPx).coerceIn(0f, last)) }
                        },
                        onDragEnd = { release() },
                        onDragCancel = { release() },
                    )
                },
        ) {
            items.forEachIndexed { index, item ->
                val active = highlighted == index
                val tint by animateColorAsState(
                    if (active) colors.accentContent else colors.textSecondary,
                    Motion.enter(Motion.SHORT),
                    label = "tabTint",
                )
                val iconScale = remember { Animatable(1f) }
                LaunchedEffect(active) {
                    if (active) {
                        iconScale.snapTo(0.86f)
                        iconScale.animateTo(1f, Motion.pop())
                    }
                }
                Column(
                    Modifier
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(Capsule())
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (index != selectedIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(index)
                            } else {
                                onReselect(index)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        if (active) item.selectedIcon else item.icon,
                        null,
                        tint = tint,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                scaleX = iconScale.value
                                scaleY = iconScale.value
                            },
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Stretch along the direction of travel (velocity in tabs per second), plus swell while pressed. */
private fun GraphicsLayerScope.indicatorTransform(velocity: Float, press: Float) {
    val liquidity = Motion.liquidity
    val stretch = (abs(velocity) * 0.04f * liquidity).coerceAtMost(0.12f + 0.1f * liquidity)
    val s = 1f + 0.12f * liquidity * press
    scaleX = s * (1f + stretch)
    scaleY = s * (1f - stretch * 0.3f)
}

/**
 * In-window glass bottom sheet (a dialog window could not sample the screen behind it).
 * Drag the header down, tap the scrim, or press back to dismiss.
 */
@Composable
fun GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Shard.colors
    val scope = rememberCoroutineScope()
    val hidden = remember { Animatable(1f) }
    var rendered by remember { mutableStateOf(visible) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LaunchedEffect(visible) {
        if (visible) {
            rendered = true
            hidden.animateTo(0f, Motion.panel())
        } else {
            hidden.animateTo(1f, Motion.exit(Motion.MEDIUM - 40))
            rendered = false
        }
    }
    BackHandler(enabled = visible, onBack = onDismiss)
    if (!rendered) return

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - hidden.value).coerceIn(0f, 1f) }
                .background(colors.scrim)
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val maxSheet = maxHeight * 0.88f
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = bottomInset + 10.dp)
                    .onSizeChanged { sheetHeight = it.height }
                    .offset { IntOffset(0, (hidden.value * (sheetHeight + bottomInset.roundToPx() + 40)).roundToInt()) }
                    .heightIn(max = maxSheet)
                    .liquidGlass(RoundedRectangle(34.dp), GlassLevel.Panel)
                    .pointerInput(Unit) { detectTapGestures { /* swallow taps so the scrim doesn't dismiss */ } },
            ) {
              // Controls inside the sheet must not sample the screen behind it (they'd punch "holes"
              // through the frosted panel), so they get the lightweight glass instead.
              CompositionLocalProvider(LocalGlassBackdrop provides null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                if (sheetHeight > 0) {
                                    scope.launch { hidden.snapTo((hidden.value + delta / sheetHeight).coerceIn(0f, 1f)) }
                                }
                            },
                            onDragStopped = { velocity ->
                                if (hidden.value > 0.25f || velocity > 1400f) {
                                    onDismiss()
                                } else if (sheetHeight > 0) {
                                    // Carry the fling into the spring so the sheet doesn't stop dead.
                                    hidden.animateTo(0f, Motion.panel(), initialVelocity = velocity / sheetHeight)
                                }
                            },
                        ),
                ) {
                    Box(
                        Modifier
                            .padding(top = 10.dp, bottom = 6.dp)
                            .align(Alignment.CenterHorizontally)
                            .size(width = 38.dp, height = 5.dp)
                            .background(colors.textTertiary.copy(alpha = 0.55f), Capsule()),
                    )
                    header()
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = if (footer == null) 18.dp else 8.dp),
                    content = content,
                )
                if (footer != null) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 4.dp), content = footer)
                }
              }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Toasts
// ---------------------------------------------------------------------------------------------

@Stable
class Toaster {
    data class Toast(val id: Long, val message: String, val icon: ImageVector?, val action: String?, val onAction: (() -> Unit)?)

    var current by mutableStateOf<Toast?>(null)
        private set
    private var counter = 0L

    fun show(message: String, icon: ImageVector? = null, action: String? = null, onAction: (() -> Unit)? = null) {
        current = Toast(++counter, message, icon, action, onAction)
    }

    fun dismiss(id: Long) {
        if (current?.id == id) current = null
    }
}

val LocalToaster = staticCompositionLocalOf { Toaster() }

@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val toaster = LocalToaster.current
    val toast = toaster.current
    var last by remember { mutableStateOf(toast) }
    if (toast != null) last = toast
    LaunchedEffect(toast?.id) {
        if (toast != null) {
            delay(if (toast.action != null) 4200 else 2600)
            toaster.dismiss(toast.id)
        }
    }
    AnimatedVisibility(
        visible = toast != null,
        modifier = modifier,
        enter = fadeIn(Motion.enter(Motion.SHORT)) + scaleIn(Motion.pop(), initialScale = 0.8f) +
            slideInVertically(Motion.offset) { it / 2 },
        exit = fadeOut(Motion.exit()) + scaleOut(Motion.exit(), targetScale = 0.9f),
    ) {
        val shown = last ?: return@AnimatedVisibility
        val colors = Shard.colors
        Row(
            Modifier
                .padding(horizontal = 24.dp)
                .heightIn(min = 48.dp)
                .liquidGlass(Capsule(), GlassLevel.Bar, tint = colors.glassTintStrong)
                .padding(start = 18.dp, end = if (shown.action != null) 6.dp else 18.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shown.icon != null) {
                Icon(shown.icon, null, tint = colors.accentContent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(
                shown.message,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (shown.action != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(Capsule())
                        .clickable {
                            shown.onAction?.invoke()
                            toaster.dismiss(shown.id)
                        }
                        .background(colors.accent.copy(alpha = 0.2f))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text(shown.action, style = MaterialTheme.typography.labelLarge, color = colors.accentContent)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// In-content controls (cheap glass, safe inside the recorded layer)
// ---------------------------------------------------------------------------------------------

/** Segmented control with a liquid sliding pill. */
@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
) {
    val colors = Shard.colors
    val haptics = LocalHapticFeedback.current
    val indicator = remember { LiquidIndicator() }
    LaunchedEffect(selectedIndex) {
        indicator.moveTo(selectedIndex.toFloat(), selectedIndex + 1f)
    }
    BoxWithConstraints(
        modifier
            .height(height)
            .glassCard(colors, Capsule())
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / options.size
        Box(
            Modifier
                .liquidPill(indicator) { segmentWidth.toPx() }
                .fillMaxHeight()
                .shadow(if (colors.isDark) 0.dp else 3.dp, Capsule())
                .background(
                    if (colors.isDark) colors.accent.copy(alpha = 0.24f) else Color.White,
                    Capsule(),
                ),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val tint by animateColorAsState(
                    if (selected) colors.textPrimary else colors.textSecondary,
                    label = "segmentTint",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(Capsule())
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** iOS-style switch with a springy thumb. */
@Composable
fun GlassSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = Shard.colors
    val haptics = LocalHapticFeedback.current
    val progress = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { progress.animateTo(if (checked) 1f else 0f, Motion.glide()) }
    val track by animateColorAsState(
        if (checked) colors.accent else colors.textTertiary.copy(alpha = 0.35f),
        Motion.enter(Motion.SHORT),
        label = "switchTrack",
    )
    Box(
        modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(Capsule())
            .background(track)
            .clickable(role = Role.Switch) {
                haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                onCheckedChange(!checked)
            }
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset { IntOffset((20.dp.toPx() * progress.value).roundToInt(), 0) }
                .size(26.dp)
                .graphicsLayer {
                    // The thumb stretches like a drop of liquid while it moves.
                    val stretch = (abs(progress.velocity) * 0.035f * Motion.liquidity).coerceAtMost(0.35f)
                    scaleX = 1f + stretch
                    scaleY = 1f - stretch * 0.25f
                }
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}
