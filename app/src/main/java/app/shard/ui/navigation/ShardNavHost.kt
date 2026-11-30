package app.shard.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.shard.AppContainer
import app.shard.data.AppSettings
import app.shard.data.ProjectPreview
import app.shard.data.Source
import app.shard.ui.MainScreen
import app.shard.ui.ai.AiScreen
import app.shard.ui.ai.AiViewModel
import app.shard.ui.project.GalleryScreen
import app.shard.ui.project.ProjectScreen
import app.shard.ui.project.ProjectViewModel
import app.shard.ui.theme.Motion
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class ProjectRoute(val source: String, val idOrSlug: String)

@Serializable
data class GalleryRoute(val source: String, val projectId: String, val index: Int)

@Serializable
data object AiRoute

@Composable
fun ShardNavHost(
    container: AppContainer,
    settings: AppSettings,
    deepLink: String?,
    onDeepLinkHandled: () -> Unit,
) {
    val nav = rememberNavController()
    // Scoped to the activity so the conversation survives leaving Shard AI.
    val ai = viewModel {
        AiViewModel(
            settings = container.aiSettings,
            toolbox = container.aiToolbox,
            http = container.aiHttp,
            json = container.json,
            curseForgeConnected = { container.accounts.curseForgeKey.value != null },
        )
    }

    LaunchedEffect(deepLink) {
        if (deepLink != null) {
            nav.navigate(ProjectRoute(Source.Modrinth.id, deepLink))
            onDeepLinkHandled()
        }
    }

    fun openProject(preview: ProjectPreview) {
        container.repository.rememberPreview(preview)
        nav.navigateOnce(ProjectRoute(preview.source.id, preview.id))
    }

    fun openAi(context: ProjectPreview?) {
        ai.setContext(context)
        nav.navigateOnce(AiRoute)
    }

    NavHost(
        navController = nav,
        startDestination = MainRoute,
        // Shared-axis motion: a spring slide with a fade (springs keep a swipe's momentum and never
        // stop abruptly); no scaling of whole screens, which would be costly with live glass.
        enterTransition = { slideInHorizontally(Motion.screenSlide) { it / 6 } + fadeIn(Motion.enter(delay = 30)) },
        exitTransition = { slideOutHorizontally(Motion.screenSlide) { -it / 10 } + fadeOut(Motion.exit(Motion.SHORT)) },
        popEnterTransition = { slideInHorizontally(Motion.screenSlide) { -it / 10 } + fadeIn(Motion.enter(delay = 30)) },
        popExitTransition = { slideOutHorizontally(Motion.screenSlide) { it / 6 } + fadeOut(Motion.exit(Motion.SHORT)) },
    ) {
        composable<MainRoute> {
            MainScreen(
                container = container,
                settings = settings,
                onOpenProject = ::openProject,
                onOpenAi = { openAi(null) },
            )
        }
        composable<ProjectRoute> { entry ->
            val route = entry.toRoute<ProjectRoute>()
            val source = Source.fromId(route.source)
            val vm = viewModel {
                ProjectViewModel(source, route.idOrSlug, container.repository, container.library, container.downloader, container.accounts)
            }
            ProjectScreen(
                viewModel = vm,
                onBack = dropUnlessResumed { nav.popBackStack() },
                onOpenProject = ::openProject,
                onOpenGallery = { s, id, index -> nav.navigateOnce(GalleryRoute(s.id, id, index)) },
                onAskAi = ::openAi,
            )
        }
        composable<GalleryRoute>(
            enterTransition = { fadeIn(Motion.enter()) },
            popExitTransition = { fadeOut(Motion.exit(200)) },
        ) { entry ->
            val route = entry.toRoute<GalleryRoute>()
            GalleryScreen(
                source = Source.fromId(route.source),
                projectId = route.projectId,
                startIndex = route.index,
                repository = container.repository,
                onBack = dropUnlessResumed { nav.popBackStack() },
            )
        }
        composable<AiRoute>(
            enterTransition = { slideInVertically(Motion.screenSlide) { it / 8 } + fadeIn(Motion.enter(delay = 30)) },
            popExitTransition = { slideOutVertically(Motion.screenSlide) { it / 8 } + fadeOut(Motion.exit(Motion.SHORT)) },
        ) {
            AiScreen(
                viewModel = ai,
                onBack = dropUnlessResumed { nav.popBackStack() },
                onOpenProject = ::openProject,
            )
        }
    }
}

/** Ignores taps that arrive while a transition is already running (prevents double pushes). */
private fun NavController.navigateOnce(route: Any) {
    val state = currentBackStackEntry?.lifecycle?.currentState
    if (state == null || state.isAtLeast(Lifecycle.State.RESUMED)) navigate(route)
}
