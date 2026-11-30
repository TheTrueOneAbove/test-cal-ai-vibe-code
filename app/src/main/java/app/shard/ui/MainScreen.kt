package app.shard.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.shard.AppContainer
import app.shard.data.AppSettings
import app.shard.data.ProjectPreview
import app.shard.ui.accounts.CurseForgeKeySheet
import app.shard.ui.accounts.ModrinthSignInSheet
import app.shard.ui.discover.DiscoverContent
import app.shard.ui.discover.DiscoverHeader
import app.shard.ui.discover.DiscoverViewModel
import app.shard.ui.discover.FilterSheet
import app.shard.ui.glass.GlassIconButton
import app.shard.ui.glass.GlassScaffold
import app.shard.ui.glass.GlassTabBar
import app.shard.ui.glass.TabItem
import app.shard.ui.glass.ToastHost
import app.shard.ui.library.LibraryContent
import app.shard.ui.library.LibraryViewModel
import app.shard.ui.settings.SettingsContent
import app.shard.ui.theme.Motion
import app.shard.ui.theme.Shard
import kotlinx.coroutines.launch

private val Tabs = listOf(
    TabItem("Discover", Icons.Outlined.Explore, Icons.Rounded.Explore),
    TabItem("Library", Icons.Outlined.FavoriteBorder, Icons.Rounded.Favorite),
    TabItem("Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

/** Tab container. All three tabs share one glass backdrop so the tab bar refracts whichever is shown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    container: AppContainer,
    settings: AppSettings,
    onOpenProject: (ProjectPreview) -> Unit,
    onOpenAi: () -> Unit,
) {
    val discover = viewModel { DiscoverViewModel(container.repository, container.accounts.curseForgeKey) }
    val library = viewModel { LibraryViewModel(container.library, container.repository, container.accounts) }
    val modrinthAccount by container.accounts.modrinth.collectAsStateWithLifecycle()
    val curseForgeKey by container.accounts.curseForgeKey.collectAsStateWithLifecycle()
    val aiConfig by container.aiSettings.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var modrinthSheet by rememberSaveable { mutableStateOf(false) }
    var curseForgeSheet by rememberSaveable { mutableStateOf(false) }
    val discoverList = rememberLazyListState()
    val libraryList = rememberLazyListState()
    val settingsList = rememberLazyListState()
    var headerHeight by remember { mutableStateOf(150.dp) }

    // The type bar tucks away when scrolling down and returns when scrolling up.
    val collapseRange = with(density) { 56.dp.toPx() }
    var collapsePx by remember { mutableFloatStateOf(0f) }
    val nearTop by remember { derivedStateOf { discoverList.firstVisibleItemIndex == 0 && discoverList.firstVisibleItemScrollOffset < 48 } }
    val typeBarCollapse: () -> Float = { if (nearTop) 0f else collapsePx / collapseRange }
    val collapseOnScroll = remember(collapseRange) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                collapsePx = (collapsePx - available.y).coerceIn(0f, collapseRange)
                return Offset.Zero
            }

            // When scrolling stops, the type bar finishes showing or hiding instead of staying half faded.
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val target = if (collapsePx > collapseRange / 2) collapseRange else 0f
                if (collapsePx != target) {
                    animate(collapsePx, target, animationSpec = Motion.panel()) { value, _ ->
                        collapsePx = value.coerceIn(0f, collapseRange)
                    }
                }
                return Velocity.Zero
            }
        }
    }

    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 104.dp
    val imeVisible = WindowInsets.isImeVisible
    val anySheet = filtersOpen || modrinthSheet || curseForgeSheet

    BackHandler(enabled = tab != 0 && !anySheet) { tab = 0 }

    GlassScaffold(
        overlay = {
            AnimatedVisibility(
                visible = tab == 0,
                enter = fadeIn(Motion.enter()) + slideInVertically(Motion.offset) { -it / 6 },
                exit = fadeOut(Motion.exit()) + slideOutVertically(Motion.offset) { -it / 8 },
            ) {
                DiscoverHeader(
                    viewModel = discover,
                    collapse = typeBarCollapse,
                    onOpenFilters = { filtersOpen = true },
                    onHeightChanged = { headerHeight = it },
                )
            }
            AnimatedVisibility(
                visible = !imeVisible,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp),
                enter = slideInVertically(Motion.offset) { it * 2 } + fadeIn(Motion.enter()),
                exit = slideOutVertically(Motion.exit(200)) { it * 2 } + fadeOut(Motion.exit()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassTabBar(
                        items = Tabs,
                        selectedIndex = tab,
                        onSelect = { tab = it },
                        onReselect = { index ->
                            scope.launch {
                                when (index) {
                                    0 -> discoverList.animateScrollToItem(0)
                                    1 -> libraryList.animateScrollToItem(0)
                                    else -> settingsList.animateScrollToItem(0)
                                }
                            }
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    GlassIconButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = "Shard AI",
                        onClick = onOpenAi,
                        size = 58.dp,
                        iconTint = Shard.colors.accentContent,
                    )
                }
            }
            ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 92.dp))
            FilterSheet(
                visible = filtersOpen,
                viewModel = discover,
                curseForgeConnected = curseForgeKey != null,
                onConnectCurseForge = {
                    filtersOpen = false
                    curseForgeSheet = true
                },
                onDismiss = { filtersOpen = false },
            )
            ModrinthSignInSheet(
                visible = modrinthSheet,
                account = modrinthAccount,
                accounts = container.accounts,
                onDismiss = { modrinthSheet = false },
            )
            CurseForgeKeySheet(
                visible = curseForgeSheet,
                connected = curseForgeKey != null,
                accounts = container.accounts,
                onDismiss = { curseForgeSheet = false },
            )
        },
    ) {
        AnimatedContent(
            targetState = tab,
            // Fade-through: the old tab fades out quickly, the new one fades and settles in just after.
            transitionSpec = {
                (fadeIn(Motion.enter(delay = 70)) + scaleIn(Motion.panel(), initialScale = 0.97f)) togetherWith
                    fadeOut(Motion.exit(110))
            },
            label = "tabs",
        ) { current ->
            when (current) {
                0 -> Box(Modifier.fillMaxSize().nestedScroll(collapseOnScroll)) {
                    DiscoverContent(
                        viewModel = discover,
                        listState = discoverList,
                        topPadding = headerHeight,
                        bottomPadding = bottomPadding,
                        showBanners = settings.showBanners,
                        onOpenProject = onOpenProject,
                        onConnectCurseForge = { curseForgeSheet = true },
                    )
                }
                1 -> LibraryContent(
                    viewModel = library,
                    listState = libraryList,
                    bottomPadding = bottomPadding,
                    showBanners = settings.showBanners,
                    onOpenProject = onOpenProject,
                    onExplore = { tab = 0 },
                )
                else -> SettingsContent(
                    settings = settings,
                    listState = settingsList,
                    bottomPadding = bottomPadding,
                    onThemeMode = { scope.launch { container.settings.setThemeMode(it) } },
                    onAccent = { scope.launch { container.settings.setAccent(it) } },
                    onGlass = { scope.launch { container.settings.setGlass(it) } },
                    onShowBanners = { scope.launch { container.settings.setShowBanners(it) } },
                    onSmoothness = { scope.launch { container.settings.setSmoothness(it) } },
                    modrinthAccount = modrinthAccount,
                    curseForgeConnected = curseForgeKey != null,
                    aiSummary = aiConfig?.let { "${it.provider.label} · ${it.model}" },
                    onOpenModrinth = { modrinthSheet = true },
                    onOpenCurseForge = { curseForgeSheet = true },
                    onOpenAi = onOpenAi,
                )
            }
        }
    }
}
