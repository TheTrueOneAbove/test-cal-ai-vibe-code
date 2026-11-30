package app.shard.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/**
 * One motion language for the whole app: emphasized easing curves for screen-level movement,
 * critically damped springs for touch feedback (no wobble), and short fades for content.
 */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    const val SHORT = 150
    const val MEDIUM = 280
    const val LONG = 420

    /** Content appearing (fade in, items arriving). */
    fun <T> enter(duration: Int = MEDIUM, delay: Int = 0): FiniteAnimationSpec<T> =
        tween(duration, delayMillis = delay, easing = EmphasizedDecelerate)

    /** Content leaving. */
    fun <T> exit(duration: Int = SHORT): FiniteAnimationSpec<T> = tween(duration, easing = EmphasizedAccelerate)

    /** Touch feedback: quick, settles without overshoot. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1400f)

    /** Things that follow the finger or slide between positions (tab indicator, segments). */
    fun <T> glide(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.9f, stiffness = 520f)

    /** Panels and sheets. */
    fun <T> panel(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)

    val screenSlide: FiniteAnimationSpec<IntOffset> = tween(LONG, easing = Emphasized)
}
