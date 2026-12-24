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
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.PendingInvite
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.screens.AccountEntryScreen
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object Routes {
    const val SPLASH = "splash"
    const val ACCOUNT_ENTRY = "account_entry"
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

    val settingsReadyFlow = remember(container) {
        container.settingsRepository.settings
            .map { true }
            .distinctUntilChanged()
    }
    val reducedMotionFlow = remember(container) {
        container.settingsRepository.settings
            .map { it.reducedMotion }
            .distinctUntilChanged()
    }
    val settingsReady by settingsReadyFlow.collectAsStateWithLifecycle(initialValue = false)
    val reducedMotion by reducedMotionFlow.collectAsStateWithLifecycle(initialValue = false)

    var showDebugOverlay by rememberSaveable { mutableStateOf(false) }

    val vmFactory = remember(container) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                return GameViewModel(container, extras.createSavedStateHandle()) as T
            }
        }
    }

    AdsInitEffect(container = container)
    AudioSettingsEffect(container = container)

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val shouldPlayMusic = currentRoute != null &&
        currentRoute != Routes.SPLASH &&
        currentRoute != Routes.ACCOUNT_ENTRY &&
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
                    if (route != null && route != Routes.SPLASH && route != Routes.ACCOUNT_ENTRY && route != Routes.GAME) {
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

    val safeNavigate: (String) -> Unit = remember(navController, container) {
        { route ->
            val entry = navController.currentBackStackEntry
            if (entry?.destination?.route != route && canDispatchNav(route)) {
                container.audioEngine.playUiTap()
                navController.navigate(route) {
                    launchSingleTop = true
                }
            }
        }
    }

    val clearNavDebounce: () -> Unit = remember {
        {
            lastNavTarget = ""
            lastNavAtMs = 0L
        }
    }

    val safePopBackStack: () -> Unit = remember(navController, container) {
        {
            if (navController.previousBackStackEntry != null) {
                val cur = navController.currentDestination?.route
                if (cur != Routes.MENU && cur != Routes.SPLASH && cur != Routes.ACCOUNT_ENTRY && canDispatchNav("pop:$cur")) {
                    clearNavDebounce()
                    container.audioEngine.playUiTap()
                    navController.popBackStack()
                }
            }
        }
    }

    val onOpenGame: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.GAME) } }
    val onOpenCompeteWorld: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.compete(0)) } }
    val onOpenCompeteFriends: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.compete(1)) } }
    val onOpenSkins: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.SKINS) } }
    val onOpenSettings: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.SETTINGS) } }
    val onOpenPremium: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.PREMIUM) } }
    val onOpenProfile: () -> Unit = remember(safeNavigate) { { safeNavigate(Routes.PROFILE) } }
    val onOpenSquadDetail: (String) -> Unit = remember(safeNavigate) { { id -> safeNavigate(Routes.squadDetail(id)) } }
    val onOpenChallenge: (String) -> Unit = remember(safeNavigate) { { code -> safeNavigate(Routes.challenge(code)) } }
    val onToggleDebugOverlay: () -> Unit = remember { { showDebugOverlay = !showDebugOverlay } }
    val onExitToMenu: () -> Unit = remember(navController, clearNavDebounce) {
        {
            clearNavDebounce()
            val popped = navController.popBackStack(Routes.MENU, inclusive = false)
            if (!popped) {
                navController.navigate(Routes.MENU) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    DeepLinkNavigationEffect(
        container = container,
        navController = navController,
        currentRoute = currentRoute
    )

    val animDuration = if (reducedMotion) 50 else 160
    val fadeDuration = if (reducedMotion) 40 else 130
    val colors = LocalTwinColors.current

    fun isFadeOnlyPair(from: String?, to: String?): Boolean {
        return from == Routes.GAME || to == Routes.GAME || from == Routes.SPLASH || from == Routes.ACCOUNT_ENTRY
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
                    fadeIn(animationSpec = tween(fadeDuration, easing = FastOutSlowInEasing))
                } else {
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        initialOffset = { it / 7 }
                    ) + fadeIn(animationSpec = tween(animDuration, easing = FastOutSlowInEasing))
                }
            },
            exitTransition = {
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeOut(animationSpec = tween(fadeDuration, easing = FastOutSlowInEasing))
                } else {
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        targetOffset = { -it / 10 }
                    )
                }
            },
            popEnterTransition = {
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeIn(animationSpec = tween(fadeDuration, easing = FastOutSlowInEasing))
                } else {
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        initialOffset = { -it / 10 }
                    )
                }
            },
            popExitTransition = {
                if (isFadeOnlyPair(initialState.destination.route, targetState.destination.route)) {
                    fadeOut(animationSpec = tween(fadeDuration, easing = FastOutSlowInEasing))
                } else {
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(animDuration, easing = FastOutSlowInEasing),
                        targetOffset = { it / 6 }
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
                            val settings = withTimeoutOrNull(500L) {
                                container.settingsRepository.settings.first()
                            }
                            val socialState = withTimeoutOrNull(500L) {
                                container.socialBackend.localState.first()
                            }
                            val hasExistingProfile = container.socialBackend.profile.value != null ||
                                socialState?.hasProfile() == true ||
                                socialState?.isGoogleLinked == true
                            val nextRoute = if (settings?.accountOnboardingDone == true || hasExistingProfile) {
                                Routes.MENU
                            } else {
                                Routes.ACCOUNT_ENTRY
                            }
                            navController.navigate(nextRoute) {
                                popUpTo(Routes.SPLASH) { inclusive = true }
                            }
                        }
                    }
                )
            }

            composable(Routes.ACCOUNT_ENTRY) {
                AccountEntryScreen(
                    container = container,
                    onContinue = {
                        navController.navigate(Routes.MENU) {
                            popUpTo(Routes.ACCOUNT_ENTRY) { inclusive = true }
                        }
                    },
                    onExitApp = onExitApp
                )
            }

            composable(Routes.MENU) {
                val profile by container.twinRepository.observeProfile()
                    .collectAsStateWithLifecycle(initialValue = PlayerProfile())
                val settingsState by container.settingsRepository.settings
                    .collectAsStateWithLifecycle(initialValue = null)
                val menuSettings = settingsState ?: GameSettings()
                MenuScreen(
                    container = container,
                    profile = profile,
                    settings = menuSettings,
                    onPlay = onOpenGame,
                    onOpenRanking = onOpenCompeteWorld,
                    onOpenSkins = onOpenSkins,
                    onOpenSettings = onOpenSettings,
                    onOpenPremium = onOpenPremium,
                    onOpenProfile = onOpenProfile,
                    onOpenCompeteFriends = onOpenCompeteFriends,
                    onExitApp = onExitApp
                )
                if (settingsState != null && !menuSettings.hasSeenHowTo) {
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
                    onOpenPremium = onOpenPremium,
                    onExitToMenu = onExitToMenu
                )
            }

            composable(Routes.LEADERBOARD) {
                CompeteScreen(
                    container = container,
                    initialTab = 0,
                    onOpenProfile = onOpenProfile,
                    onOpenSquadDetail = onOpenSquadDetail,
                    onOpenChallenge = onOpenChallenge,
                    onStartChallengeRun = onOpenGame,
                    onBack = safePopBackStack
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
                    onOpenProfile = onOpenProfile,
                    onOpenSquadDetail = onOpenSquadDetail,
                    onOpenChallenge = onOpenChallenge,
                    onStartChallengeRun = onOpenGame,
                    onBack = safePopBackStack
                )
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    container = container,
                    onBack = safePopBackStack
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
                    onPlay = onOpenGame,
                    onBack = safePopBackStack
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
                    onStartGame = onOpenGame,
                    onBack = safePopBackStack
                )
            }

            composable(Routes.SKINS) {
                val profile by container.twinRepository.observeProfile()
                    .collectAsStateWithLifecycle(initialValue = PlayerProfile())
                SkinsScreen(container = container, profile = profile, onBack = safePopBackStack)
            }

            composable(Routes.SETTINGS) {
                val settings by container.settingsRepository.settings
                    .collectAsStateWithLifecycle(initialValue = GameSettings())
                SettingsScreen(
                    container = container,
                    settings = settings,
                    showDebugOverlay = showDebugOverlay,
                    onToggleDebugOverlay = onToggleDebugOverlay,
                    onOpenPremium = onOpenPremium,
                    onBack = safePopBackStack
                )
            }

            composable(Routes.PREMIUM) {
                PremiumScreen(
                    container = container,
                    onBack = safePopBackStack
                )
            }
        }

        NotificationExplainerSlot(
            container = container,
            currentRoute = currentRoute
        )
    }
}

@Composable
private fun AdsInitEffect(container: AppContainer) {
    val canRequestAds by container.consentController.canRequestAds.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
    LaunchedEffect(canRequestAds, adFreeState.isAdFree, adFreeState.firstCheckDone) {
        if (canRequestAds && adFreeState.firstCheckDone && !adFreeState.isAdFree) {
            container.adsManager.initialize()
        }
    }
}

@Composable
private fun AudioSettingsEffect(container: AppContainer) {
    val audioSettingsFlow = remember(container) {
        container.settingsRepository.settings
            .map { Triple(it.masterMute, it.musicVolume, it.sfxVolume) }
            .distinctUntilChanged()
    }
    val audioSettings by audioSettingsFlow.collectAsStateWithLifecycle(
        initialValue = Triple(false, 0.45f, 0.85f)
    )
    LaunchedEffect(audioSettings) {
        val (mute, musicVol, sfxVol) = audioSettings
        container.audioEngine.updateSettings(
            GameSettings(masterMute = mute, musicVolume = musicVol, sfxVolume = sfxVol)
        )
    }
}

@Composable
private fun DeepLinkNavigationEffect(
    container: AppContainer,
    navController: androidx.navigation.NavHostController,
    currentRoute: String?
) {
    val pendingInvite by container.socialBackend.pendingInvite.collectAsStateWithLifecycle()
    val pendingCompeteTab by container.pendingCompeteTab.collectAsStateWithLifecycle()
    LaunchedEffect(currentRoute, pendingInvite, pendingCompeteTab) {
        if (currentRoute == null || currentRoute == Routes.SPLASH || currentRoute == Routes.ACCOUNT_ENTRY || currentRoute == Routes.GAME) {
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
}

@Composable
private fun NotificationExplainerSlot(
    container: AppContainer,
    currentRoute: String?
) {
    if (currentRoute == null || currentRoute == Routes.SPLASH || currentRoute == Routes.ACCOUNT_ENTRY || currentRoute == Routes.GAME) {
        return
    }
    val shouldShowFlow = remember(container) {
        container.socialBackend.localState
            .map { it.hasCompletedSocialAction && !it.notificationExplainerShown }
            .distinctUntilChanged()
    }
    val shouldShow by shouldShowFlow.collectAsStateWithLifecycle(initialValue = false)
    if (shouldShow) {
        NotificationExplainerDialog(
            container = container,
            onDone = {}
        )
    }
}
