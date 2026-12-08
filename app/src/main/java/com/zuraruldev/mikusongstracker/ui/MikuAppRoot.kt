package com.zuraruldev.mikusongstracker.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.zuraruldev.mikusongstracker.di.AppContainer
import com.zuraruldev.mikusongstracker.ui.components.TimePeriod
import com.zuraruldev.mikusongstracker.ui.components.isReducedMotionEnabled
import com.zuraruldev.mikusongstracker.ui.home.HomeScreen
import com.zuraruldev.mikusongstracker.ui.home.HomeViewModel
import com.zuraruldev.mikusongstracker.ui.settings.SettingsScreen
import com.zuraruldev.mikusongstracker.ui.settings.SettingsViewModel
import com.zuraruldev.mikusongstracker.ui.stats.AppBreakdownScreen
import com.zuraruldev.mikusongstracker.ui.stats.RankedListScreen
import com.zuraruldev.mikusongstracker.ui.stats.RankedListViewModel
import com.zuraruldev.mikusongstracker.ui.stats.RankingMode
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import com.zuraruldev.mikusongstracker.ui.wrapped.WrappedLockedPlayerCard
import com.zuraruldev.mikusongstracker.ui.wrapped.WrappedPosterScreen
import com.zuraruldev.mikusongstracker.ui.wrapped.WrappedStoryScreen
import com.zuraruldev.mikusongstracker.ui.wrapped.WrappedTabScreen
import com.zuraruldev.mikusongstracker.ui.wrapped.WrappedViewModel
import com.zuraruldev.mikusongstracker.ui.years.YearsScreen
import com.zuraruldev.mikusongstracker.ui.years.YearsViewModel

/**
 * Navigation routes and parameterized route builders for the MikuSongsTracker navigation graph.
 */
object Routes {
    const val HOME = "home"
    const val WRAPPED = "wrapped"
    const val YEARS = "years"
    const val SETTINGS = "settings"

    const val TOP_SONGS = "top_songs/{year}/{period}?app={app}"
    const val TOP_ARTISTS_ALBUMS = "top_artists_albums/{year}/{period}?app={app}"
    const val BY_APP = "by_app/{year}/{period}"
    const val WRAPPED_PLAYER = "wrapped_player/{year}?poster={poster}"

    val TOP_LEVEL_ROUTES: Set<String> = setOf(HOME, WRAPPED, YEARS, SETTINGS)

    fun topSongs(year: Int, period: TimePeriod, appPackage: String? = null): String =
        if (appPackage.isNullOrBlank()) {
            "top_songs/$year/${period.name}"
        } else {
            "top_songs/$year/${period.name}?app=${Uri.encode(appPackage)}"
        }

    fun topArtistsAlbums(year: Int, period: TimePeriod, appPackage: String? = null): String =
        if (appPackage.isNullOrBlank()) {
            "top_artists_albums/$year/${period.name}"
        } else {
            "top_artists_albums/$year/${period.name}?app=${Uri.encode(appPackage)}"
        }

    fun byApp(year: Int, period: TimePeriod): String = "by_app/$year/${period.name}"

    fun wrappedPlayer(year: Int, startOnPoster: Boolean = false): String =
        if (startOnPoster) {
            "wrapped_player/$year?poster=true"
        } else {
            "wrapped_player/$year"
        }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val BOTTOM_NAV_TABS = listOf(
    BottomNavTab(Routes.HOME, "Home", Icons.Rounded.Home),
    BottomNavTab(Routes.WRAPPED, "Wrapped", Icons.Rounded.AutoStories),
    BottomNavTab(Routes.YEARS, "Years", Icons.Rounded.CalendarMonth),
    BottomNavTab(Routes.SETTINGS, "Settings", Icons.Rounded.Settings),
)

private val TOP_LEVEL_ROUTES = Routes.TOP_LEVEL_ROUTES

/**
 * Root Compose navigation shell hosting the 4-tab bottom navigation bar and root-scoped [HomeViewModel].
 */
@Composable
fun MikuAppRoot(
    appContainer: AppContainer,
    pendingTabRoute: String? = null,
    onPendingTabConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            container = appContainer,
            context = context,
        ),
    )
    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(pendingTabRoute) {
        val target = pendingTabRoute ?: return@LaunchedEffect
        if (target in TOP_LEVEL_ROUTES) {
            runCatching { navigateToTopLevelTab(navController, target) }
        }
        onPendingTabConsumed()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in TOP_LEVEL_ROUTES

    Scaffold(
        containerColor = MikuColors.Background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (showBottomBar) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MikuColors.SecondaryContainer.copy(alpha = 0.65f),
                    )
                    NavigationBar(
                        containerColor = MikuColors.Card,
                        tonalElevation = 0.dp,
                    ) {
                        BOTTOM_NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTopLevelTab(navController, tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MikuColors.OnPrimaryContainer,
                                    selectedTextColor = MikuColors.Primary,
                                    indicatorColor = MikuColors.PrimaryContainer,
                                    unselectedIconColor = MikuColors.OnSurfaceVariant,
                                    unselectedTextColor = MikuColors.OnSurfaceVariant,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = homeViewModel,
                    onOpenTopSongs = { year, period ->
                        navController.navigate(Routes.topSongs(year, period))
                    },
                    onOpenTopArtistsAlbums = { year, period ->
                        navController.navigate(Routes.topArtistsAlbums(year, period))
                    },
                    onOpenByApp = { year, period ->
                        navController.navigate(Routes.byApp(year, period))
                    },
                    onOpenWrapped = { year, unlocked ->
                        if (unlocked) {
                            navController.navigate(Routes.wrappedPlayer(year))
                        } else {
                            navigateToTopLevelTab(navController, Routes.WRAPPED)
                        }
                    },
                    onOpenSettings = {
                        navigateToTopLevelTab(navController, Routes.SETTINGS)
                    },
                )
            }

            composable(Routes.WRAPPED) {
                val wrappedTabViewModel: WrappedViewModel = viewModel(
                    factory = WrappedViewModel.factory(container = appContainer),
                )
                WrappedTabScreen(
                    viewModel = wrappedTabViewModel,
                    onOpenWrapped = { targetYear, startOnPoster ->
                        navController.navigate(Routes.wrappedPlayer(targetYear, startOnPoster))
                    },
                )
            }

            composable(Routes.YEARS) {
                val yearsViewModel: YearsViewModel = viewModel(
                    factory = YearsViewModel.factory(container = appContainer),
                )
                YearsScreen(
                    viewModel = yearsViewModel,
                    onBrowseYear = { year ->
                        homeViewModel.selectYear(year)
                        navigateToTopLevelTab(navController, Routes.HOME)
                    },
                    onOpenWrapped = { year ->
                        navController.navigate(Routes.wrappedPlayer(year))
                    },
                )
            }

            composable(Routes.SETTINGS) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.factory(
                        container = appContainer,
                        context = context,
                    ),
                )
                SettingsScreen(viewModel = settingsViewModel)
            }

            composable(
                route = Routes.TOP_SONGS,
                arguments = listOf(
                    navArgument("year") { type = NavType.IntType },
                    navArgument("period") { type = NavType.StringType },
                    navArgument("app") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val year = entry.arguments?.getInt("year") ?: homeUiState.selectedYear
                val period = parseTimePeriod(entry.arguments?.getString("period"))
                val app = decodeAppQueryParam(entry.arguments?.getString("app"))
                val rankedViewModel: RankedListViewModel = viewModel(
                    factory = RankedListViewModel.factory(
                        container = appContainer,
                        year = year,
                        period = period,
                        mode = RankingMode.SONGS,
                        appPackage = app,
                    ),
                )
                RankedListScreen(
                    viewModel = rankedViewModel,
                    allowArtistsAlbumsSwitch = false,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.TOP_ARTISTS_ALBUMS,
                arguments = listOf(
                    navArgument("year") { type = NavType.IntType },
                    navArgument("period") { type = NavType.StringType },
                    navArgument("app") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { entry ->
                val year = entry.arguments?.getInt("year") ?: homeUiState.selectedYear
                val period = parseTimePeriod(entry.arguments?.getString("period"))
                val app = decodeAppQueryParam(entry.arguments?.getString("app"))
                val rankedViewModel: RankedListViewModel = viewModel(
                    factory = RankedListViewModel.factory(
                        container = appContainer,
                        year = year,
                        period = period,
                        mode = RankingMode.ARTISTS,
                        appPackage = app,
                    ),
                )
                RankedListScreen(
                    viewModel = rankedViewModel,
                    allowArtistsAlbumsSwitch = true,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.BY_APP,
                arguments = listOf(
                    navArgument("year") { type = NavType.IntType },
                    navArgument("period") { type = NavType.StringType },
                ),
            ) { entry ->
                val year = entry.arguments?.getInt("year") ?: homeUiState.selectedYear
                val period = parseTimePeriod(entry.arguments?.getString("period"))
                val breakdownViewModel: RankedListViewModel = viewModel(
                    factory = RankedListViewModel.factory(
                        container = appContainer,
                        year = year,
                        period = period,
                        mode = RankingMode.SONGS,
                    ),
                )
                AppBreakdownScreen(
                    viewModel = breakdownViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenAppSongs = { targetYear, targetPeriod, appPackage ->
                        navController.navigate(Routes.topSongs(targetYear, targetPeriod, appPackage))
                    },
                )
            }

            composable(
                route = Routes.WRAPPED_PLAYER,
                arguments = listOf(
                    navArgument("year") { type = NavType.IntType },
                    navArgument("poster") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { entry ->
                val year = entry.arguments?.getInt("year") ?: homeUiState.selectedYear
                val startOnPoster = entry.arguments?.getBoolean("poster") ?: false
                val playerViewModel: WrappedViewModel = viewModel(
                    factory = WrappedViewModel.factory(
                        container = appContainer,
                        year = year,
                    ),
                )
                val playerUiState by playerViewModel.uiState.collectAsStateWithLifecycle()

                if (!playerUiState.hasResolvedLockState) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MikuColors.Background),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = MikuColors.Primary)
                    }
                } else if (!playerUiState.isActiveYearUnlocked) {
                    WrappedLockedPlayerCard(
                        year = year,
                        daysUntilUnlock = playerUiState.daysUntilActiveUnlock,
                        onBack = { navController.popBackStack() },
                    )
                } else {
                    var showPoster by rememberSaveable(year, startOnPoster) {
                        mutableStateOf(startOnPoster)
                    }
                    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }
                    AnimatedContent(
                        targetState = showPoster,
                        transitionSpec = {
                            if (reducedMotion) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                fadeIn() togetherWith fadeOut()
                            }
                        },
                        label = "wrapped_story_to_poster",
                    ) { onPoster ->
                        if (onPoster) {
                            WrappedPosterScreen(
                                uiState = playerUiState,
                                events = playerViewModel.events,
                                onBack = { navController.popBackStack() },
                                onReplayStory = { showPoster = false },
                                onSavePoster = playerViewModel::savePoster,
                                onSharePoster = playerViewModel::sharePoster,
                                onRetry = playerViewModel::retryLoad,
                            )
                        } else {
                            WrappedStoryScreen(
                                uiState = playerUiState,
                                onClose = { navController.popBackStack() },
                                onOpenPoster = { showPoster = true },
                                onRetry = playerViewModel::retryLoad,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun navigateToTopLevelTab(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

private fun parseTimePeriod(raw: String?): TimePeriod =
    raw?.let { token -> runCatching { TimePeriod.valueOf(token) }.getOrNull() } ?: TimePeriod.YEAR

private fun decodeAppQueryParam(raw: String?): String? =
    raw?.let { encoded ->
        runCatching { Uri.decode(encoded) }.getOrDefault(encoded)
    }?.takeIf { it.isNotBlank() }
