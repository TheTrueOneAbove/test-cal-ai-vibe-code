package app.shard.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.shard.AppContainer
import app.shard.data.AppSettings
import app.shard.ui.MainScreen
import app.shard.ui.project.GalleryScreen
import app.shard.ui.project.ProjectScreen
import app.shard.ui.project.ProjectViewModel
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class ProjectRoute(val idOrSlug: String)

@Serializable
data class GalleryRoute(val projectId: String, val index: Int)

private val slideSpring = spring(dampingRatio = 0.9f, stiffness = 380f, visibilityThreshold = IntOffset(1, 1))

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ShardNavHost(
    container: AppContainer,
    settings: AppSettings,
    deepLink: String?,
    onDeepLinkHandled: () -> Unit,
) {
    val nav = rememberNavController()

    LaunchedEffect(deepLink) {
        if (deepLink != null) {
            nav.navigate(ProjectRoute(deepLink))
            onDeepLinkHandled()
        }
    }

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavHost(
                navController = nav,
                startDestination = MainRoute,
                enterTransition = { fadeIn(tween(240)) + slideInHorizontally(slideSpring) { it / 6 } },
                exitTransition = { fadeOut(tween(200)) + scaleOut(tween(300), targetScale = 0.96f) },
                popEnterTransition = { fadeIn(tween(240)) + scaleIn(tween(300), initialScale = 0.96f) },
                popExitTransition = { fadeOut(tween(200)) + slideOutHorizontally(slideSpring) { it / 6 } },
            ) {
                composable<MainRoute> {
                    CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                        MainScreen(
                            container = container,
                            settings = settings,
                            onOpenProject = { preview ->
                                container.repository.rememberPreview(preview)
                                nav.navigateOnce(ProjectRoute(preview.slug))
                            },
                        )
                    }
                }
                composable<ProjectRoute> { entry ->
                    val route = entry.toRoute<ProjectRoute>()
                    val vm = viewModel {
                        ProjectViewModel(route.idOrSlug, container.repository, container.library, container.downloader)
                    }
                    CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                        ProjectScreen(
                            viewModel = vm,
                            onBack = dropUnlessResumed { nav.popBackStack() },
                            onOpenProject = { slug -> nav.navigateOnce(ProjectRoute(slug)) },
                            onOpenGallery = { id, index -> nav.navigateOnce(GalleryRoute(id, index)) },
                        )
                    }
                }
                composable<GalleryRoute>(
                    enterTransition = { fadeIn(tween(220)) + scaleIn(tween(320), initialScale = 0.92f) },
                    popExitTransition = { fadeOut(tween(200)) + scaleOut(tween(260), targetScale = 0.92f) },
                ) { entry ->
                    val route = entry.toRoute<GalleryRoute>()
                    GalleryScreen(
                        projectId = route.projectId,
                        startIndex = route.index,
                        repository = container.repository,
                        onBack = dropUnlessResumed { nav.popBackStack() },
                    )
                }
            }
        }
    }
}

/** Ignores taps that arrive while a transition is already running (prevents double pushes). */
private fun androidx.navigation.NavController.navigateOnce(route: Any) {
    val state = currentBackStackEntry?.lifecycle?.currentState
    if (state == null || state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) navigate(route)
}
