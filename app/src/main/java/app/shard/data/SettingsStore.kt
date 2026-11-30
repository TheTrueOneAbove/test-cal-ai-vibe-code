package app.shard.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
    /** True black backgrounds for OLED screens. */
    Amoled("AMOLED"),
}

enum class GlassStyle(val label: String, val description: String) {
    Liquid("Liquid", "Blur, refraction and specular highlights"),
    Frosted("Frosted", "Blurred glass without lens refraction"),
    Solid("Solid", "Tinted panels, lightest on battery"),
}

enum class Accent(val label: String, val argb: Long) {
    Emerald("Emerald", 0xFF34E39A),
    Ocean("Ocean", 0xFF4FC3F7),
    Violet("Violet", 0xFFA78BFA),
    Sunset("Sunset", 0xFFFF9F5A),
    Rose("Rose", 0xFFFF6FAE),
}

@Immutable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val accent: Accent = Accent.Emerald,
    val glass: GlassStyle = GlassStyle.Liquid,
    val showBanners: Boolean = true,
    /** Animation feel: 0 = snappy … 1 = fluid. */
    val smoothness: Float = DEFAULT_SMOOTHNESS,
) {
    companion object {
        const val DEFAULT_SMOOTHNESS = 0.6f
    }
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {

    private val store = context.applicationContext.settingsDataStore

    private object Keys {
        val theme = stringPreferencesKey("theme_mode")
        val accent = stringPreferencesKey("accent")
        val glass = stringPreferencesKey("glass_style")
        val banners = booleanPreferencesKey("show_banners")
        val smoothness = floatPreferencesKey("animation_smoothness")
    }

    val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            themeMode = enumOrDefault(prefs[Keys.theme], ThemeMode.System),
            accent = enumOrDefault(prefs[Keys.accent], Accent.Emerald),
            glass = enumOrDefault(prefs[Keys.glass], GlassStyle.Liquid),
            showBanners = prefs[Keys.banners] ?: true,
            smoothness = (prefs[Keys.smoothness] ?: AppSettings.DEFAULT_SMOOTHNESS).coerceIn(0f, 1f),
        )
    }.distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) = store.edit { it[Keys.theme] = mode.name }
    suspend fun setAccent(accent: Accent) = store.edit { it[Keys.accent] = accent.name }
    suspend fun setGlass(style: GlassStyle) = store.edit { it[Keys.glass] = style.name }
    suspend fun setShowBanners(show: Boolean) = store.edit { it[Keys.banners] = show }
    suspend fun setSmoothness(value: Float) = store.edit { it[Keys.smoothness] = value.coerceIn(0f, 1f) }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
