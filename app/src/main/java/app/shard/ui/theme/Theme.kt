package app.shard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.shard.data.Accent
import app.shard.data.AppSettings
import app.shard.data.GlassStyle
import app.shard.data.ThemeMode

@Immutable
data class ShardColors(
    val isDark: Boolean,
    val accent: Color,
    /** Accent tuned for text/icons on the current background. */
    val accentContent: Color,
    val onAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    /** Tint laid over blurred glass chrome (bars, buttons). */
    val glassTint: Color,
    /** Heavier tint for large glass panels such as sheets. */
    val glassTintStrong: Color,
    /** Used instead of glass when blur is unavailable or disabled. */
    val glassFallback: Color,
    val cardFillTop: Color,
    val cardFillBottom: Color,
    val rimLight: Color,
    val rimShade: Color,
    val wallpaperTop: Color,
    val wallpaperBottom: Color,
    val blobA: Color,
    val blobB: Color,
    val blobC: Color,
    val scrim: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
)

/** Rotates hue and adjusts saturation/value of a color. */
fun Color.shift(hueDegrees: Float = 0f, saturation: Float? = null, value: Float? = null): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[0] = (hsv[0] + hueDegrees + 360f) % 360f
    if (saturation != null) hsv[1] = saturation.coerceIn(0f, 1f)
    if (value != null) hsv[2] = value.coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor((alpha * 255).toInt(), hsv))
}

/** Makes project brand colors (often dull or very dark) usable as a glowing tint. */
fun vividTint(rgb: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rgb or 0xFF000000.toInt(), hsv)
    hsv[1] = hsv[1].coerceAtLeast(0.45f)
    hsv[2] = hsv[2].coerceAtLeast(0.78f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

fun shardColors(accentArgb: Long, dark: Boolean, amoled: Boolean = false): ShardColors {
    val accent = Color(accentArgb)
    if (amoled) return amoledColors(accent)
    return if (dark) {
        ShardColors(
            isDark = true,
            accent = accent,
            accentContent = accent,
            onAccent = Color(0xFF04120B),
            textPrimary = Color(0xFFF5F7FB),
            textSecondary = Color(0xFFB4BCCB),
            textTertiary = Color(0xFF7D879A),
            glassTint = Color(0xFF0C1322).copy(alpha = 0.30f),
            glassTintStrong = Color(0xFF0C1322).copy(alpha = 0.58f),
            glassFallback = Color(0xFF151D2E).copy(alpha = 0.94f),
            cardFillTop = Color.White.copy(alpha = 0.085f),
            cardFillBottom = Color.White.copy(alpha = 0.035f),
            rimLight = Color.White.copy(alpha = 0.22f),
            rimShade = Color.White.copy(alpha = 0.04f),
            wallpaperTop = Color(0xFF060A13),
            wallpaperBottom = Color(0xFF0A1122),
            blobA = accent,
            blobB = accent.shift(hueDegrees = 48f),
            blobC = accent.shift(hueDegrees = -96f),
            scrim = Color.Black.copy(alpha = 0.42f),
            success = Color(0xFF34E39A),
            warning = Color(0xFFFFC857),
            danger = Color(0xFFFF6B6B),
        )
    } else {
        ShardColors(
            isDark = false,
            accent = accent,
            accentContent = lerp(accent, Color.Black, 0.38f),
            onAccent = Color(0xFF04120B),
            textPrimary = Color(0xFF0B1220),
            textSecondary = Color(0xFF465266),
            textTertiary = Color(0xFF6B778C),
            glassTint = Color.White.copy(alpha = 0.40f),
            glassTintStrong = Color.White.copy(alpha = 0.68f),
            glassFallback = Color.White.copy(alpha = 0.94f),
            cardFillTop = Color.White.copy(alpha = 0.66f),
            cardFillBottom = Color.White.copy(alpha = 0.42f),
            rimLight = Color.White.copy(alpha = 0.95f),
            rimShade = Color(0xFF0B1220).copy(alpha = 0.07f),
            wallpaperTop = Color(0xFFF2F5FA),
            wallpaperBottom = Color(0xFFE5EBF4),
            blobA = accent,
            blobB = accent.shift(hueDegrees = 48f),
            blobC = accent.shift(hueDegrees = -96f),
            scrim = Color(0xFF0B1220).copy(alpha = 0.22f),
            success = Color(0xFF0E9F5F),
            warning = Color(0xFFB7791F),
            danger = Color(0xFFD64545),
        )
    }
}

/** Pure black: lit pixels only where there is content, with a faint glow under the status bar. */
private fun amoledColors(accent: Color) = ShardColors(
    isDark = true,
    accent = accent,
    accentContent = accent,
    onAccent = Color(0xFF04120B),
    textPrimary = Color(0xFFF2F4F8),
    textSecondary = Color(0xFFA9B0BC),
    textTertiary = Color(0xFF737B88),
    glassTint = Color.Black.copy(alpha = 0.45f),
    glassTintStrong = Color.Black.copy(alpha = 0.72f),
    glassFallback = Color(0xFF0B0B0D).copy(alpha = 0.96f),
    cardFillTop = Color.White.copy(alpha = 0.06f),
    cardFillBottom = Color.White.copy(alpha = 0.025f),
    rimLight = Color.White.copy(alpha = 0.16f),
    rimShade = Color.White.copy(alpha = 0.03f),
    wallpaperTop = Color.Black,
    wallpaperBottom = Color.Black,
    blobA = accent.copy(alpha = 0.55f),
    blobB = Color.Transparent,
    blobC = Color.Transparent,
    scrim = Color.Black.copy(alpha = 0.6f),
    success = Color(0xFF34E39A),
    warning = Color(0xFFFFC857),
    danger = Color(0xFFFF6B6B),
)

val LocalShardColors = staticCompositionLocalOf { shardColors(Accent.Emerald.argb, dark = true) }
val LocalGlassStyle = staticCompositionLocalOf { GlassStyle.Liquid }

object Shard {
    val colors: ShardColors
        @Composable @ReadOnlyComposable get() = LocalShardColors.current
    val glassStyle: GlassStyle
        @Composable @ReadOnlyComposable get() = LocalGlassStyle.current
}

private val BaseTypography = Typography()

private val ShardTypography = Typography(
    displaySmall = BaseTypography.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
    headlineMedium = BaseTypography.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = BaseTypography.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = (-0.1).sp),
    titleSmall = BaseTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
    bodySmall = BaseTypography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelMedium = BaseTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelSmall = BaseTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
)

@Composable
fun isDarkTheme(settings: AppSettings): Boolean = when (settings.themeMode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark, ThemeMode.Amoled -> true
}

@Composable
fun ShardTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = isDarkTheme(settings)
    val amoled = settings.themeMode == ThemeMode.Amoled
    val colors = remember(settings.accent, dark, amoled) { shardColors(settings.accent.argb, dark, amoled) }
    val scheme = remember(colors) {
        if (dark) {
            darkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                secondary = colors.blobB,
                background = colors.wallpaperTop,
                onBackground = colors.textPrimary,
                surface = colors.wallpaperBottom,
                onSurface = colors.textPrimary,
                onSurfaceVariant = colors.textSecondary,
                outlineVariant = Color.White.copy(alpha = 0.12f),
                secondaryContainer = colors.accent.copy(alpha = 0.22f),
                onSecondaryContainer = colors.textPrimary,
            )
        } else {
            lightColorScheme(
                primary = colors.accentContent,
                onPrimary = Color.White,
                secondary = colors.blobB,
                background = colors.wallpaperTop,
                onBackground = colors.textPrimary,
                surface = colors.wallpaperBottom,
                onSurface = colors.textPrimary,
                onSurfaceVariant = colors.textSecondary,
                outlineVariant = Color.Black.copy(alpha = 0.10f),
                secondaryContainer = colors.accent.copy(alpha = 0.25f),
                onSecondaryContainer = colors.textPrimary,
            )
        }
    }
    // Motion specs read this directly, so animations everywhere follow the setting at once.
    SideEffect { Motion.smoothness = settings.smoothness }
    CompositionLocalProvider(
        LocalShardColors provides colors,
        LocalGlassStyle provides settings.glass,
    ) {
        MaterialTheme(colorScheme = scheme, typography = ShardTypography, content = content)
    }
}

/** Convenience for text styles that should use the theme's primary text color. */
val TextStyle.bold: TextStyle get() = copy(fontWeight = FontWeight.Bold)
