package com.example.twin.ui.nav

import android.net.Uri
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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.PendingInvite
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.screens.ChallengeScreen
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.NotificationExplainerDialog
import com.example.twin.ui.screens.PremiumScreen
import com.example.twin.ui.screens.ProfileScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.screens.SkinsScreen
import com.example.twin.ui.screens.SplashScreen
import com.example.twin.ui.screens.SquadDetailScreen
import com.example.twin.ui.theme.LocalTwinColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object Routes {
    const val SPLASH = "splash"
    const val MENU = "menu"
    const val GAME = "game"
    const val LEADERBOARD = "leaderboard"
    const val COMPETE = "compete"
    const val COMPETE_PATTERN = "compete?tab={tab}&friend={friend}&squad={squad}"
    const val PROFILE = "profile"
    const val SQUAD_DETAIL = "squad/{squadId}"
    const val CHALLENGE = "challenge/{code}"
    const val SKINS = "skins"
    const val SETTINGS = "settings"
    const val PREMIUM = "premium"

    fun compete(
        tab: Int = 0,
        friendCode: String? = null,
        squadCode: String? = null
    ): String {
        val f = Uri.encode(friendCode.orEmpty())
        val s = Uri.encode(squadCode.orEmpty())
        return "compete?tab=$tab&friend=$f&squad=$s"
    }

    fun squadDetail(squadId: String): String = "squad/${Uri.encode(squadId)}"
    fun challenge(code: String): String = "challenge/${Uri.encode(code)}"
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
    val socialLocal by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = SocialLocalState())
    val pendingInvite by container.socialBackend.pendingInvite.collectAsStateWithLifecycle()
    val pendingCompeteTab by container.pendingCompeteTab.collectAsStateWithLifecycle()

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

    // Deep links & deferred notification navigation once Splash finishes (never interrupt live GAME)
    LaunchedEffect(currentRoute, pendingInvite, pendingCompeteTab) {
        if (currentRoute == null || currentRoute == Routes.SPLASH || currentRoute == Routes.GAME) {
            return@LaunchedEffect
        }
        val invite = pendingInvite
        if (invite != null) {
            container.socialBackend.clearPendingInvite()
            when (invite) {
                is PendingInvite.Friend -> navController.navigate(
                    Routes.compete(tab = 1, friendCode = invite.code)
                ) { launchSingleTop = true }
                is PendingInvite.Squad -> navController.navigate(
                    Routes.compete(tab = 2, squadCode = invite.code)
                ) { launchSingleTop = true }
                is PendingInvite.Challenge -> navController.navigate(
                    Routes.challenge(invite.code)
                ) { launchSingleTop = true }
            }
            return@LaunchedEffect
        }
        val tab = pendingCompeteTab
        if (tab != null) {
            container.setPendingCompeteTab(null)
            val idx = when (tab.lowercase()) {
                "friends" -> 1
                "squads" -> 2
                else -> 0
            }
            navController.navigate(Routes.compete(tab = idx)) { launchSingleTop = true }
        }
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
                    onOpenRanking = { safeNavigate(Routes.compete(0)) },
                    onOpenSkins = { safeNavigate(Routes.SKINS) },
                    onOpenSettings = { safeNavigate(Routes.SETTINGS) },
                    onOpenPremium = { safeNavigate(Routes.PREMIUM) },
                    onOpenProfile = { safeNavigate(Routes.PROFILE) },
                    onOpenCompeteFriends = { safeNavigate(Routes.compete(1)) },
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
                CompeteScreen(
                    container = container,
                    initialTab = 0,
                    onOpenProfile = { safeNavigate(Routes.PROFILE) },
                    onOpenSquadDetail = { id -> safeNavigate(Routes.squadDetail(id)) },
                    onOpenChallenge = { code -> safeNavigate(Routes.challenge(code)) },
                    onStartChallengeRun = { safeNavigate(Routes.GAME) },
                    onBack = { safePopBackStack() }
                )
            }

            composable(
                route = Routes.COMPETE_PATTERN,
                arguments = listOf(
                    navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("friend") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("squad") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                val tab = entry.arguments?.getInt("tab") ?: 0
                val friend = entry.arguments?.getString("friend")?.takeIf { it.isNotBlank() }
                val squad = entry.arguments?.getString("squad")?.takeIf { it.isNotBlank() }
                CompeteScreen(
                    container = container,
                    initialTab = tab,
                    initialFriendCode = friend,
                    initialSquadCode = squad,
                    onOpenProfile = { safeNavigate(Routes.PROFILE) },
                    onOpenSquadDetail = { id -> safeNavigate(Routes.squadDetail(id)) },
                    onOpenChallenge = { code -> safeNavigate(Routes.challenge(code)) },
                    onStartChallengeRun = { safeNavigate(Routes.GAME) },
                    onBack = { safePopBackStack() }
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    container = container,
                    onBack = { safePopBackStack() }
                )
            }

            composable(
                route = Routes.SQUAD_DETAIL,
                arguments = listOf(navArgument("squadId") { type = NavType.StringType })
            ) { entry ->
                val squadId = entry.arguments?.getString("squadId").orEmpty()
                SquadDetailScreen(
                    container = container,
                    squadId = squadId,
                    onPlay = { safeNavigate(Routes.GAME) },
                    onBack = { safePopBackStack() }
                )
            }

            composable(
                route = Routes.CHALLENGE,
                arguments = listOf(navArgument("code") { type = NavType.StringType })
            ) { entry ->
                val code = entry.arguments?.getString("code").orEmpty()
                ChallengeScreen(
                    container = container,
                    challengeCode = code,
                    onStartGame = { safeNavigate(Routes.GAME) },
                    onBack = { safePopBackStack() }
                )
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

        if (
            socialLocal.hasCompletedSocialAction &&
            !socialLocal.notificationExplainerShown &&
            currentRoute != null &&
            currentRoute != Routes.SPLASH &&
            currentRoute != Routes.GAME
        ) {
            NotificationExplainerDialog(
                container = container,
                onDone = {}
            )
        }
    }
}
