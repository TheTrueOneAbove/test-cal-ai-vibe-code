package app.shard

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shard.ui.glass.LocalToaster
import app.shard.ui.glass.Toaster
import app.shard.ui.navigation.ShardNavHost
import app.shard.ui.theme.Shard
import app.shard.ui.theme.ShardTheme

class MainActivity : ComponentActivity() {

    /** Project slug from a modrinth.com link the app was opened with. */
    private var deepLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) deepLink = projectSlugFrom(intent)

        val container = (application as ShardApp).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            // Settings load in a few milliseconds; the window background covers that frame.
            val current = settings ?: return@setContent
            ShardTheme(current) {
                val dark = Shard.colors.isDark
                DisposableEffect(dark) {
                    val style = if (dark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                CompositionLocalProvider(LocalToaster provides remember { Toaster() }) {
                    ShardNavHost(
                        container = container,
                        settings = current,
                        deepLink = deepLink,
                        onDeepLinkHandled = { deepLink = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        projectSlugFrom(intent)?.let { deepLink = it }
    }

    private fun projectSlugFrom(intent: Intent?): String? {
        val uri = intent?.data ?: return null
        if (uri.host != "modrinth.com") return null
        val segments = uri.pathSegments
        return segments.getOrNull(1)?.takeIf { segments.firstOrNull() in LINK_TYPES && it.isNotBlank() }
    }

    private companion object {
        val LINK_TYPES = setOf("mod", "modpack", "resourcepack", "shader", "datapack", "plugin", "project")
    }
}
