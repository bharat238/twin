package com.example.twin.ui.nav

import android.os.SystemClock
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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.screens.LeaderboardsScreen
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.PremiumScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.screens.SkinsScreen
import com.example.twin.ui.screens.SplashScreen
import com.example.twin.ui.theme.LocalTwinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object Routes {
    const val SPLASH = "splash"
    const val MENU = "menu"
    const val GAME = "game"
    const val LEADERBOARD = "leaderboard"
    const val SKINS = "skins"
    const val SETTINGS = "settings"
    const val PREMIUM = "premium"
}

@Composable
fun TwinNavHost(
    container: AppContainer,
    onExitApp: () -> Unit
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()

    val settingsState by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val settingsReady = settingsState != null
    val settings = settingsState ?: GameSettings()

    val profile by container.twinRepository.observeProfile().collectAsStateWithLifecycle(PlayerProfile())
    var showDebugOverlay by rememberSaveable { mutableStateOf(false) }

    val vmFactory = remember(container) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return GameViewModel(container, extras.createSavedStateHandle()) as T
            }
        }
    }

    val canRequestAds by container.consentController.canRequestAds.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
    LaunchedEffect(canRequestAds, adFreeState.isAdFree, adFreeState.firstCheckDone) {
        if (canRequestAds && adFreeState.firstCheckDone && !adFreeState.isAdFree) {
            container.adsManager.initialize()
        }
    }

    LaunchedEffect(settings) {
        container.audioEngine.updateSettings(settings)
    }

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val shouldPlayMusic = currentRoute != null &&
        currentRoute != Routes.SPLASH &&
        currentRoute != Routes.GAME

    val currentRouteRef = remember { java.util.concurrent.atomic.AtomicReference<String?>(Routes.SPLASH) }
    currentRouteRef.set(currentRoute)
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity

    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    val route = currentRouteRef.get()
                    if (route != null && route != Routes.SPLASH && route != Routes.GAME) {
                        container.consentController.retryIfNeededOnStart(activity) {
                            currentRouteRef.get() != Routes.GAME
                        }
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    isAppResumed = true
                    scope.launch { container.billingManager.refreshEntitlements(force = false) }
                }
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
        val now = SystemClock.uptimeMillis()
        if (route == lastNavTarget && now - lastNavAtMs < 300L) return false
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

    fun clearNavDebounce() {
        lastNavTarget = ""
        lastNavAtMs = 0L
    }

    fun safePopBackStack() {
        if (navController.previousBackStackEntry == null) return
        val cur = navController.currentDestination?.route
        if (cur == Routes.MENU || cur == Routes.SPLASH) return
        if (!canDispatchNav("pop:$cur")) return
        clearNavDebounce()
        container.audioEngine.playUiTap()
        navController.popBackStack()
    }

    val animDuration = if (settings.reducedMotion) 70 else 220
    val colors = LocalTwinColors.current

    fun isFadeOnlyPair(from: String?, to: String?): Boolean {
        return from == Routes.GAME || to == Routes.GAME || from == Routes.SPLASH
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
                    consentController = container.consentController,
                    canShowFormNow = { currentRouteRef.get() != Routes.GAME },
                    onDone = {
                        scope.launch(Dispatchers.Main) {
                            navController.navigate(Routes.MENU) {
                                popUpTo(Routes.SPLASH) { inclusive = true }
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
                    onPlay = { safeNavigate(Routes.GAME) },
                    onOpenRanking = { safeNavigate(Routes.LEADERBOARD) },
                    onOpenSkins = { safeNavigate(Routes.SKINS) },
                    onOpenSettings = { safeNavigate(Routes.SETTINGS) },
                    onOpenPremium = { safeNavigate(Routes.PREMIUM) },
                    onExitApp = onExitApp
                )
                if (settingsReady && !settings.hasSeenHowTo) {
                    com.example.twin.ui.screens.HowToOverlay(
                        onDismiss = {
                            container.audioEngine.playUiTap()
                            scope.launch { container.settingsRepository.markHowToSeen() }
                        }
                    )
                }
            }

            composable(Routes.GAME) {
                val gameViewModel: GameViewModel = viewModel(factory = vmFactory)
                GameScreen(
                    viewModel = gameViewModel,
                    container = container,
                    showDebugOverlay = showDebugOverlay,
                    onOpenPremium = { safeNavigate(Routes.PREMIUM) },
                    onExitToMenu = {
                        clearNavDebounce()
                        val popped = navController.popBackStack(Routes.MENU, inclusive = false)
                        if (!popped) {
                            navController.navigate(Routes.MENU) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(Routes.LEADERBOARD) {
                LeaderboardsScreen(container = container, onBack = { safePopBackStack() })
            }

            composable(Routes.SKINS) {
                SkinsScreen(container = container, profile = profile, onBack = { safePopBackStack() })
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    settings = settings,
                    showDebugOverlay = showDebugOverlay,
                    onToggleDebugOverlay = { showDebugOverlay = !showDebugOverlay },
                    onOpenPremium = { safeNavigate(Routes.PREMIUM) },
                    onBack = { safePopBackStack() }
                )
            }

            composable(Routes.PREMIUM) {
                PremiumScreen(
                    container = container,
                    onBack = { safePopBackStack() }
                )
            }
        }
    }
}
