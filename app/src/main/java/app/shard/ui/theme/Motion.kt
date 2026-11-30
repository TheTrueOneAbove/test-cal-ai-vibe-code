package app.shard.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import app.shard.data.AppSettings
import kotlin.math.roundToInt

/**
 * One motion language for the whole app, tuned by the "Animation smoothness" setting.
 *
 * At 0 (Snappy) everything is quick and firm. Towards 1 (Fluid) springs get softer and slower,
 * glass swells and wobbles a little when touched, indicators stretch as they travel, and fades
 * take longer. [smoothness] is snapshot state that the theme keeps in sync with the setting, so
 * every spec below follows a change immediately, including ones read outside composition.
 */
object Motion {
    /** 0 = snappy … 1 = fluid. */
    var smoothness by mutableFloatStateOf(AppSettings.DEFAULT_SMOOTHNESS)

    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    const val SHORT = 150
    const val MEDIUM = 280
    const val LONG = 420

    private fun mix(snappy: Float, fluid: Float): Float = snappy + (fluid - snappy) * smoothness.coerceIn(0f, 1f)

    /** A nominal duration (ms) stretched or shortened for the current smoothness. */
    fun duration(base: Int): Int = (base * mix(0.7f, 1.6f)).roundToInt()

    /** How strongly glass deforms (stretch with speed, swell on touch); 1 is the base amount. */
    val liquidity: Float get() = mix(0.5f, 1.5f)

    /** Content appearing (fades, items arriving). */
    fun <T> enter(duration: Int = MEDIUM, delay: Int = 0): FiniteAnimationSpec<T> =
        tween(duration(duration), delayMillis = duration(delay), easing = EmphasizedDecelerate)

    /** Content leaving: always brief, so new content is never kept waiting. */
    fun <T> exit(duration: Int = SHORT): FiniteAnimationSpec<T> =
        tween((duration * mix(0.8f, 1.25f)).roundToInt(), easing = EmphasizedAccelerate)

    /** Finger down on glass: quick, with a hint of overshoot so it swells like liquid. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.9f, 0.55f), stiffness = mix(1700f, 650f))

    /** A tap too quick to see still swells the glass this fast before it settles. */
    fun <T> tapSwell(): FiniteAnimationSpec<T> = tween(duration(85), easing = EmphasizedDecelerate)

    /** Finger up: glass settles back with a soft wobble. */
    fun <T> release(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.85f, 0.4f), stiffness = mix(950f, 260f))

    /** Things that slide between places (tab lens, switch thumbs, segment pills). */
    fun <T> glide(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.92f, 0.68f), stiffness = mix(950f, 250f))

    /** The leading edge of a liquid indicator: moves first. */
    fun <T> lead(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.9f, 0.7f), stiffness = mix(1100f, 380f))

    /** The trailing edge of a liquid indicator: catches up, so the pill stretches on the way. */
    fun <T> trail(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.95f, 0.82f), stiffness = mix(850f, 150f))

    /** Sheets and panels: settle softly, with the slightest overshoot when fluid. */
    fun <T> panel(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(1f, 0.82f), stiffness = mix(800f, 200f))

    /** Small things popping in (badges, toasts, buttons appearing). */
    fun <T> pop(): FiniteAnimationSpec<T> = spring(dampingRatio = mix(0.85f, 0.55f), stiffness = mix(1000f, 320f))

    /** Whole screens sliding: critically damped so content never bounces past its place. */
    val screenSlide: FiniteAnimationSpec<IntOffset>
        get() = spring(dampingRatio = 1f, stiffness = mix(1200f, 240f), visibilityThreshold = IntOffset.VisibilityThreshold)

    /** Small things sliding into place (toasts, list items moving). */
    val offset: FiniteAnimationSpec<IntOffset>
        get() = spring(dampingRatio = mix(1f, 0.78f), stiffness = mix(1200f, 300f), visibilityThreshold = IntOffset.VisibilityThreshold)

    /** Label for a smoothness value, as shown in Settings. */
    fun label(smoothness: Float): String = when {
        smoothness < 0.2f -> "Snappy"
        smoothness < 0.45f -> "Balanced"
        smoothness < 0.75f -> "Smooth"
        else -> "Fluid"
    }
}
