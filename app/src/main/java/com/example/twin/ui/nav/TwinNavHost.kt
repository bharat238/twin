package com.example.twin.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.engine.GameMode
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.screens.AboutScreen
import com.example.twin.ui.screens.AchievementsScreen
import com.example.twin.ui.screens.ConsentGateScreen
import com.example.twin.ui.screens.DailyScreen
import com.example.twin.ui.screens.HowToPlayScreen
import com.example.twin.ui.screens.LeaderboardsScreen
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.MissionsScreen
import com.example.twin.ui.screens.ModesScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.screens.ShopScreen
import com.example.twin.ui.screens.SkinsScreen
import com.example.twin.ui.screens.SplashScreen
import com.example.twin.ui.screens.StatsScreen
import com.example.twin.ui.screens.TrailScreen
import com.example.twin.ui.theme.LocalTwinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Routes {
    const val SPLASH = "splash"
    const val CONSENT = "consent"
    const val MENU = "menu"
    const val GAME = "game/{mode}/{seed}/{dailyScored}"
    const val MODES = "modes"
    const val DAILY = "daily"
    const val SKINS = "skins"
    const val SHOP = "shop"
    const val TRAIL = "trail"
    const val MISSIONS = "missions"
    const val ACHIEVEMENTS = "achievements"
    const val STATS = "stats"
    const val LEADERBOARDS = "leaderboards"
    const val SETTINGS = "settings"
    const val HOW_TO = "how_to"
    const val ABOUT = "about"

    fun game(mode: GameMode, seed: Int? = null, dailyScored: Boolean = false): String =
        "game/${mode.name}/${seed ?: -1}/$dailyScored"
}

@Composable
fun TwinNavHost(
    container: AppContainer,
    initialShortcutMode: GameMode?,
    onExitApp: () -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()

    val settingsState by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val settingsReady = settingsState != null
    val settings = settingsState ?: GameSettings()

    val profile by container.twinRepository.observeProfile().collectAsStateWithLifecycle(PlayerProfile())
    val bests by container.twinRepository.observeAllBests().collectAsStateWithLifecycle(emptyMap())
    val todayKey = remember(settings.lastPlayedDayKey) { DailySchedule.utcDayKey(container.trustedClock.nowUtcMs()) }

    var showDebugOverlay by rememberSaveable { mutableStateOf(false) }

    val vmFactory = remember(container) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return GameViewModel(container, extras.createSavedStateHandle()) as T
            }
        }
    }

    LaunchedEffect(settings.consentStatus) {
        container.latestConsentStatus = settings.consentStatus
        container.adsManager.initialize(settings.consentStatus)
    }

    LaunchedEffect(settings) {
        container.audioEngine.updateSettings(settings)
    }

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val currentGameMode = if (currentRoute == Routes.GAME) {
        currentBackStackEntry?.arguments?.getString("mode")
    } else {
        null
    }

    val shouldPlayMusic = currentRoute != null &&
        currentRoute != Routes.SPLASH &&
        currentRoute != Routes.CONSENT &&
        (currentRoute != Routes.GAME || currentGameMode == GameMode.ZEN.name)

    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isAppResumed = true
                Lifecycle.Event.ON_PAUSE -> isAppResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(shouldPlayMusic, isAppResumed) {
        if (isAppResumed && shouldPlayMusic) {
            container.audioEngine.startAmbientIfAllowed()
        } else {
            container.audioEngine.stopAmbient()
        }
    }

    var lastNavTarget by remember { mutableStateOf("") }
    var lastNavAtMs by remember { mutableLongStateOf(0L) }

    fun canDispatchNav(route: String): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (route == lastNavTarget && now - lastNavAtMs < 240L) return false
        lastNavTarget = route
        lastNavAtMs = now
        return true
    }

    fun safeNavigate(route: String) {
        val entry = navController.currentBackStackEntry
        if (entry?.destination?.route == route) return
        if (!canDispatchNav(route)) return
        container.audioEngine.playUiTap()
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun safePopBackStack() {
        if (navController.previousBackStackEntry == null) return
        val cur = navController.currentDestination?.route
        if (cur == Routes.MENU || cur == Routes.SPLASH || cur == Routes.CONSENT) return
        if (!canDispatchNav("pop:$cur")) return
        container.audioEngine.playUiTap()
        navController.popBackStack()
    }

    fun launchGame(mode: GameMode, seed: Int? = null, dailyScored: Boolean = false) {
        val dest = Routes.game(mode, seed, dailyScored)
        if (!canDispatchNav(dest)) return
        container.audioEngine.playUiTap()
        navController.navigate(dest) {
            launchSingleTop = true
        }
    }

    val animDuration = if (settings.reducedMotion) 70 else 220
    val colors = LocalTwinColors.current

    fun isFadeOnlyPair(from: String?, to: String?): Boolean {
        return from == Routes.GAME || to == Routes.GAME ||
            from == Routes.SPLASH || from == Routes.CONSENT || to == Routes.CONSENT
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NavHost(
            navController = navController,
            startDestination = Routes.SPLASH,
            enterTransition = {
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeIn(animationSpec = tween(animDuration, easing = FastOutSlowInEasing))
                } else {
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        initialOffset = { it / 6 }
                    ) + fadeIn(animationSpec = tween(animDuration, easing = FastOutSlowInEasing))
                }
            },
            exitTransition = {
                // Keep outgoing screen opaque underneath so incoming screen fades smoothly with zero white gap
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeOut(animationSpec = tween(animDuration), targetAlpha = 0.99f)
                } else {
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        targetOffset = { -it / 8 }
                    ) + fadeOut(animationSpec = tween(animDuration), targetAlpha = 0.99f)
                }
            },
            popEnterTransition = {
                // Target screen sits underneath popped screen: keep it opaque so pop-out never flashes blank background
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeIn(animationSpec = tween(animDuration), initialAlpha = 0.99f)
                } else {
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        initialOffset = { -it / 8 }
                    ) + fadeIn(animationSpec = tween(animDuration), initialAlpha = 0.99f)
                }
            },
            popExitTransition = {
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeOut(animationSpec = tween(animDuration, easing = FastOutSlowInEasing))
                } else {
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        targetOffset = { it / 5 }
                    ) + fadeOut(animationSpec = tween(animDuration, easing = FastOutSlowInEasing))
                }
            }
        ) {
        composable(Routes.SPLASH) {
            SplashScreen(
                settingsReady = settingsReady,
                consentStatus = settings.consentStatus,
                tutorialCompleted = settings.tutorialCompleted,
                onDone = { needConsent, needTutorial ->
                    val dest = when {
                        needConsent -> Routes.CONSENT
                        initialShortcutMode == GameMode.DAILY -> Routes.DAILY
                        initialShortcutMode == GameMode.CLASSIC -> Routes.game(GameMode.CLASSIC)
                        needTutorial -> Routes.game(GameMode.TUTORIAL)
                        else -> Routes.MENU
                    }
                    scope.launch(Dispatchers.Main) {
                        navController.navigate(dest) {
                            popUpTo(Routes.SPLASH) { inclusive = true }
                        }
                    }
                }
            )
        }

        composable(Routes.CONSENT) {
            ConsentGateScreen(
                onChooseConsent = { personalised ->
                    container.audioEngine.playUiTap()
                    scope.launch(Dispatchers.Main) {
                        val status = container.consentManager.resolveConsent(personalised)
                        container.latestConsentStatus = status
                        container.settingsRepository.update { it.copy(consentStatus = status) }
                        val next = when {
                            initialShortcutMode == GameMode.DAILY -> Routes.DAILY
                            initialShortcutMode == GameMode.CLASSIC -> Routes.game(GameMode.CLASSIC)
                            !settings.tutorialCompleted -> Routes.game(GameMode.TUTORIAL)
                            else -> Routes.MENU
                        }
                        withContext(Dispatchers.Main) {
                            navController.navigate(next) {
                                popUpTo(Routes.CONSENT) { inclusive = true }
                            }
                        }
                    }
                }
            )
        }

        composable(Routes.MENU) {
            MenuScreen(
                container = container,
                profile = profile,
                settings = settings,
                bestClassic = bests[GameMode.CLASSIC] ?: 0,
                onPlayClassic = { launchGame(GameMode.CLASSIC) },
                onOpenDaily = { safeNavigate(Routes.DAILY) },
                onOpenModes = { safeNavigate(Routes.MODES) },
                onOpenSkins = { safeNavigate(Routes.SKINS) },
                onOpenMissions = { safeNavigate(Routes.MISSIONS) },
                onOpenTrail = { safeNavigate(Routes.TRAIL) },
                onOpenAchievements = { safeNavigate(Routes.ACHIEVEMENTS) },
                onOpenStats = { safeNavigate(Routes.STATS) },
                onOpenLeaderboards = { safeNavigate(Routes.LEADERBOARDS) },
                onOpenShop = { safeNavigate(Routes.SHOP) },
                onOpenSettings = { safeNavigate(Routes.SETTINGS) },
                onOpenHowTo = { safeNavigate(Routes.HOW_TO) },
                onExitApp = onExitApp
            )
        }

        composable(
            route = Routes.GAME,
            arguments = listOf(
                navArgument("mode") { type = NavType.StringType },
                navArgument("seed") { type = NavType.IntType },
                navArgument("dailyScored") { type = NavType.BoolType }
            )
        ) { backStackEntry ->
            val modeName = backStackEntry.arguments?.getString("mode") ?: GameMode.CLASSIC.name
            val mode = runCatching { GameMode.valueOf(modeName) }.getOrDefault(GameMode.CLASSIC)
            val seedArg = backStackEntry.arguments?.getInt("seed") ?: -1
            val explicitSeed = if (seedArg >= 0) seedArg else null
            val dailyScored = backStackEntry.arguments?.getBoolean("dailyScored") ?: false

            val gameViewModel: GameViewModel = viewModel(factory = vmFactory)
            GameScreen(
                viewModel = gameViewModel,
                container = container,
                mode = mode,
                seed = explicitSeed,
                isDailyScored = dailyScored,
                showDebugOverlay = showDebugOverlay,
                onExitToMenu = {
                    val popped = navController.popBackStack(Routes.MENU, inclusive = false)
                    if (!popped) {
                        navController.navigate(Routes.MENU) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
                onTutorialCompleted = {
                    scope.launch(Dispatchers.Main) {
                        val hasMenu = runCatching { navController.getBackStackEntry(Routes.MENU) }.isSuccess
                        navController.navigate(Routes.game(GameMode.CLASSIC)) {
                            launchSingleTop = true
                            if (hasMenu) {
                                popUpTo(Routes.MENU) { inclusive = false }
                            } else {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                }
            )
        }

        composable(Routes.MODES) {
            ModesScreen(
                bests = bests,
                onBack = { safePopBackStack() },
                onPlayMode = { m, s -> launchGame(m, s, false) },
                onOpenDaily = { safeNavigate(Routes.DAILY) }
            )
        }

        composable(Routes.DAILY) {
            DailyScreen(
                container = container,
                dayKey = todayKey,
                profile = profile,
                clockConsistent = container.trustedClock.checkClockConsistent(),
                onBack = { safePopBackStack() },
                onPlayScored = { launchGame(GameMode.DAILY, DailySchedule.seedForDay(todayKey), true) },
                onPlayPractice = { launchGame(GameMode.DAILY, DailySchedule.seedForDay(todayKey), false) },
                onOpenLeaderboards = { safeNavigate(Routes.LEADERBOARDS) }
            )
        }

        composable(Routes.SKINS) {
            SkinsScreen(container = container, profile = profile, onBack = { safePopBackStack() })
        }
        composable(Routes.SHOP) {
            ShopScreen(container = container, profile = profile, onBack = { safePopBackStack() })
        }
        composable(Routes.TRAIL) {
            TrailScreen(container = container, profile = profile, onBack = { safePopBackStack() })
        }
        composable(Routes.MISSIONS) {
            MissionsScreen(container = container, dayKey = todayKey, profile = profile, onBack = { safePopBackStack() })
        }
        composable(Routes.ACHIEVEMENTS) {
            AchievementsScreen(container = container, onBack = { safePopBackStack() })
        }
        composable(Routes.STATS) {
            StatsScreen(container = container, onBack = { safePopBackStack() })
        }
        composable(Routes.LEADERBOARDS) {
            LeaderboardsScreen(container = container, onBack = { safePopBackStack() })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                container = container,
                settings = settings,
                showDebugOverlay = showDebugOverlay,
                onToggleDebugOverlay = { showDebugOverlay = !showDebugOverlay },
                onOpenAbout = { safeNavigate(Routes.ABOUT) },
                onBack = { safePopBackStack() }
            )
        }
        composable(Routes.HOW_TO) {
            HowToPlayScreen(
                onBack = { safePopBackStack() },
                onReplayTutorial = { launchGame(GameMode.TUTORIAL) }
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { safePopBackStack() })
        }
        }
    }
}
