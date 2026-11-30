package app.shard.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import app.shard.ui.theme.Motion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A selection pill whose two edges spring separately: the leading edge sets off first and the
 * trailing edge catches up, so the pill stretches as it travels and settles round, like a drop of
 * liquid. How much it stretches follows the smoothness setting.
 */
@Stable
class LiquidIndicator {
    val start = Animatable(0f)
    val end = Animatable(0f)
    private var placed = false

    /** Moves the pill to [targetStart]..[targetEnd]; the first call jumps there. */
    suspend fun moveTo(targetStart: Float, targetEnd: Float) {
        if (!placed) {
            placed = true
            start.snapTo(targetStart)
            end.snapTo(targetEnd)
            return
        }
        coroutineScope {
            val forward = targetEnd >= end.value
            launch { start.animateTo(targetStart, if (forward) Motion.trail() else Motion.lead()) }
            launch { end.animateTo(targetEnd, if (forward) Motion.lead() else Motion.trail()) }
        }
    }
}

/**
 * Sizes and places this element as [indicator]'s pill along the x axis. [unit] gives the size of
 * one indicator unit in pixels. Reads the animation during layout only, so it never recomposes.
 */
fun Modifier.liquidPill(indicator: LiquidIndicator, unit: Density.() -> Float): Modifier = layout { measurable, constraints ->
    val scale = unit()
    val startPx = indicator.start.value * scale
    val width = ((indicator.end.value - indicator.start.value) * scale).roundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(
        Constraints(minWidth = width, maxWidth = width, minHeight = constraints.minHeight, maxHeight = constraints.maxHeight),
    )
    layout(placeable.width, placeable.height) { placeable.place(startPx.roundToInt(), 0) }
}
