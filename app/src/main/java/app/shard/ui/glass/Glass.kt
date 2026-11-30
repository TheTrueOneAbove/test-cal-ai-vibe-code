package app.shard.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shard.data.GlassStyle
import app.shard.ui.theme.Shard
import app.shard.ui.theme.ShardColors
import app.shard.ui.theme.shift
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.shadow.Shadow as GlassShadow

/**
 * The backdrop that floating glass may sample. Only chrome drawn *above* the recorded content
 * (bars, buttons, sheets) gets one; content inside the recorded layer sees null and falls back to
 * lightweight glass, which also prevents a layer from sampling itself.
 */
val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Presets for how strongly a piece of glass blurs and bends what is behind it. */
enum class GlassLevel(
    val blur: Dp,
    val refractionHeight: Dp,
    val refractionAmount: Dp,
    val shadowRadius: Dp,
) {
    /** Buttons, chips, small pills. */
    Control(blur = 3.dp, refractionHeight = 12.dp, refractionAmount = 20.dp, shadowRadius = 14.dp),
    /** Tab bar, search bar, toolbars. */
    Bar(blur = 6.dp, refractionHeight = 20.dp, refractionAmount = 32.dp, shadowRadius = 22.dp),
    /** Sheets and large panels that carry text. */
    Panel(blur = 18.dp, refractionHeight = 28.dp, refractionAmount = 56.dp, shadowRadius = 32.dp),
}

/** True when real backdrop glass is drawn for floating chrome on this device and setting. */
@Composable
fun glassEnabled(): Boolean = Shard.glassStyle != GlassStyle.Solid && isRenderEffectSupported()

/**
 * Liquid glass surface: vibrancy + blur + lens refraction of whatever is behind it, a specular rim
 * highlight and a soft shadow. Degrades to a tinted panel when no backdrop is available.
 *
 * @param pressProgress 0..1, brightens the surface and bends light harder while pressed.
 * @param layerBlock transforms (scale, translation) that the sampled backdrop compensates for.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    level: GlassLevel = GlassLevel.Bar,
    tint: Color = Color.Unspecified,
    pressProgress: () -> Float = NoPress,
    shadow: Boolean = true,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val backdrop = LocalGlassBackdrop.current
    val style = Shard.glassStyle
    val colors = Shard.colors
    val surface = when {
        tint.isSpecified -> tint
        level == GlassLevel.Panel -> colors.glassTintStrong
        else -> colors.glassTint
    }

    if (backdrop == null || style == GlassStyle.Solid || !isRenderEffectSupported()) {
        val fill = if (tint.isSpecified) tint.compositeOver(colors.glassFallback) else colors.glassFallback
        return this
            .then(if (layerBlock != null) Modifier.graphicsLayer(layerBlock) else Modifier)
            .then(
                if (shadow) Modifier.shadow(level.shadowRadius / 3, shape, ambientColor = ShadowTint, spotColor = ShadowTint)
                else Modifier,
            )
            .clip(shape)
            .background(fill)
            .border(1.dp, Brush.verticalGradient(listOf(colors.rimLight, colors.rimShade)), shape)
            .drawWithContent {
                drawContent()
                drawPressGlow(pressProgress())
            }
    }

    val refract = style == GlassStyle.Liquid
    val blurScale = if (refract) 1f else 1.8f
    val dark = colors.isDark
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur((level.blur * blurScale).toPx())
            if (refract) {
                lens(
                    refractionHeight = level.refractionHeight.toPx(),
                    refractionAmount = (level.refractionAmount * (1f + 0.6f * pressProgress())).toPx(),
                    depthEffect = level != GlassLevel.Control,
                )
            }
        },
        highlight = { if (dark) Highlight.Default else Highlight.Default.copy(alpha = 0.9f) },
        shadow = if (shadow) {
            { GlassShadow(radius = level.shadowRadius, color = Color.Black.copy(alpha = if (dark) 0.30f else 0.12f)) }
        } else {
            null
        },
        layerBlock = layerBlock,
        onDrawSurface = {
            drawRect(surface)
            drawPressGlow(pressProgress())
        },
    )
}

private val NoPress: () -> Float = { 0f }
private val ShadowTint = Color.Black.copy(alpha = 0.35f)

private fun DrawScope.drawPressGlow(progress: Float) {
    if (progress > 0.001f) drawRect(Color.White.copy(alpha = 0.12f * progress.coerceAtMost(1f)))
}

/**
 * Cheap glass for surfaces that live *inside* scrolling content (cards, rows). It sits on the
 * colorful wallpaper, so a translucent gradient fill plus a lit rim reads as glass without the
 * cost of a blur pass per card.
 */
fun Modifier.glassCard(colors: ShardColors, shape: Shape, tint: Color = Color.Unspecified): Modifier = this
    .then(
        if (colors.isDark) Modifier
        else Modifier.shadow(8.dp, shape, ambientColor = LightCardShadow, spotColor = LightCardShadow),
    )
    .clip(shape)
    .background(
        if (tint.isSpecified) {
            Brush.verticalGradient(listOf(tint.copy(alpha = tint.alpha * 1.2f).compositeOver(colors.cardFillTop), tint.compositeOver(colors.cardFillBottom)))
        } else {
            Brush.verticalGradient(listOf(colors.cardFillTop, colors.cardFillBottom))
        },
    )
    .border(1.dp, Brush.verticalGradient(listOf(colors.rimLight, colors.rimShade)), shape)

private val LightCardShadow = Color(0xFF1B2A4A).copy(alpha = 0.10f)

/** Soft, glowing gradient wallpaper. Glass needs something colorful behind it to come alive. */
@Composable
fun Wallpaper(modifier: Modifier = Modifier, tint: Color? = null) {
    val c = Shard.colors
    val spec = tween<Color>(durationMillis = 700)
    val a by animateColorAsState(tint ?: c.blobA, spec, label = "blobA")
    val b by animateColorAsState(tint?.shift(hueDegrees = 42f) ?: c.blobB, spec, label = "blobB")
    val d by animateColorAsState(tint?.shift(hueDegrees = -90f) ?: c.blobC, spec, label = "blobC")
    val dark = c.isDark
    Spacer(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val base = Brush.verticalGradient(listOf(c.wallpaperTop, c.wallpaperBottom))
                val w = size.width
                val h = size.height
                onDrawBehind {
                    drawRect(base)
                    blob(a, Offset(w * 0.08f, h * 0.02f), w * 1.05f, if (dark) 0.40f else 0.42f)
                    blob(b, Offset(w * 1.02f, h * 0.45f), w * 0.95f, if (dark) 0.26f else 0.30f)
                    blob(d, Offset(w * 0.10f, h * 0.96f), w * 1.00f, if (dark) 0.24f else 0.26f)
                }
            },
    )
}

private fun DrawScope.blob(color: Color, center: Offset, radius: Float, alpha: Float) {
    if (color.alpha == 0f) return
    val a = color.alpha * alpha
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = a),
            0.45f to color.copy(alpha = a * 0.45f),
            1f to Color.Transparent,
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}

/**
 * Screen container for liquid glass. [content] (and the wallpaper) are recorded into a backdrop
 * layer; [overlay] is drawn on top and may use [liquidGlass] to sample that layer in real time.
 */
@Composable
fun GlassScaffold(
    modifier: Modifier = Modifier,
    wallpaperTint: Color? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val glass = glassEnabled()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (glass) Modifier.layerBackdrop(backdrop) else Modifier)) {
            Wallpaper(tint = wallpaperTint)
            CompositionLocalProvider(LocalGlassBackdrop provides null) { content() }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides if (glass) backdrop else null) {
            StatusBarFade(Modifier.align(Alignment.TopCenter))
            overlay()
        }
    }
}

/** Fades content scrolling under the status bar so system icons stay legible. */
@Composable
fun StatusBarFade(modifier: Modifier = Modifier) {
    val c = Shard.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        modifier
            .fillMaxWidth()
            .height(top + 20.dp)
            .background(Brush.verticalGradient(listOf(c.wallpaperTop.copy(alpha = 0.86f), Color.Transparent))),
    )
}
