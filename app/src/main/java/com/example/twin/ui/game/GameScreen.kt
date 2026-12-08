package com.example.twin.ui.game

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.engine.Phase
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinConfirmDialog
import kotlinx.coroutines.launch

@Composable
fun GameScreen(
    viewModel: GameViewModel,
    container: AppContainer,
    showDebugOverlay: Boolean,
    onOpenPremium: () -> Unit,
    onExitToMenu: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
    val isAdFree = adFreeState.isAdFree
    val canRequestAds by container.consentController.canRequestAds.collectAsStateWithLifecycle()
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var showLeaveDialog by remember { mutableStateOf(false) }
    var exitingToMenu by remember { mutableStateOf(false) }
    var exitActionInFlight by remember(uiState.phase) { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.initSession()
    }

    LaunchedEffect(uiState.phase, uiState.runApplyResult) {
        if (uiState.phase == Phase.DEAD && uiState.runApplyResult != null) {
            viewModel.syncLeaderboardAfterRun(activity)
        }
    }

    // Auto-pause on lifecycle ON_PAUSE / background / screen lock
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.pauseGame()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Keep screen on & request highest refresh rate while PLAYING
    DisposableEffect(uiState.phase, activity) {
        val window = activity?.window
        if (window != null) {
            if (uiState.phase == Phase.PLAYING) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bestMode = runCatching {
                        activity.display?.supportedModes?.maxByOrNull { it.refreshRate }
                    }.getOrNull()
                    if (bestMode != null) {
                        val lp = window.attributes
                        if (lp.preferredDisplayModeId != bestMode.modeId) {
                            lp.preferredDisplayModeId = bestMode.modeId
                            window.attributes = lp
                        }
                    }
                }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Back gesture contract
    BackHandler {
        when (uiState.phase) {
            Phase.PLAYING, Phase.COUNTDOWN -> viewModel.pauseGame()
            Phase.PAUSED -> showLeaveDialog = true
            Phase.READY -> {
                if (!exitActionInFlight) {
                    exitActionInFlight = true
                    exitingToMenu = true
                    onExitToMenu()
                }
            }
            Phase.DEAD -> {
                if (!exitActionInFlight) {
                    exitActionInFlight = true
                    if (uiState.showGameOverCard) {
                        viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                            exitingToMenu = true
                            onExitToMenu()
                        }
                    } else {
                        exitingToMenu = true
                        onExitToMenu()
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        BoardCanvas(
            viewModel = viewModel,
            settings = settings,
            profile = profile,
            showDebugOverlay = showDebugOverlay,
            inputEnabled = !exitingToMenu,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            if (!exitingToMenu && uiState.phase == Phase.DEAD && !uiState.showGameOverCard) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { viewModel.skipSlowMoToCard() }
                        )
                )
            }

            if (!exitingToMenu && (uiState.phase == Phase.PLAYING || uiState.phase == Phase.COUNTDOWN || uiState.phase == Phase.READY)) {
                GameHud(
                    uiState = uiState,
                    settings = settings,
                    showDebugOverlay = showDebugOverlay,
                    onPauseClick = {
                        if (uiState.phase == Phase.READY) {
                            exitingToMenu = true
                            onExitToMenu()
                        } else {
                            viewModel.pauseGame()
                        }
                    }
                )
            }

            if (!exitingToMenu && uiState.phase == Phase.READY) {
                ReadyOverlay(
                    onStart = {
                        container.audioEngine.playUiTap()
                        viewModel.startIfReady()
                    }
                )
            }

            if (!exitingToMenu && uiState.phase == Phase.COUNTDOWN && uiState.countdownNumber > 0) {
                CountdownOverlay(number = uiState.countdownNumber)
            }

            if (!exitingToMenu && uiState.phase == Phase.PAUSED) {
                PauseOverlay(
                    uiState = uiState,
                    settings = settings,
                    onResume = {
                        container.audioEngine.playUiTap()
                        viewModel.resumeGame()
                    },
                    onRestart = {
                        container.audioEngine.playUiTap()
                        viewModel.restartRun()
                    },
                    onMenu = {
                        container.audioEngine.playUiTap()
                        showLeaveDialog = true
                    },
                    onToggleMute = { mute ->
                        scope.launch { container.settingsRepository.update { it.copy(masterMute = mute) } }
                    },
                    onToggleHaptics = { on ->
                        scope.launch {
                            container.settingsRepository.update {
                                it.copy(hapticIntensity = if (on) HapticIntensity.STANDARD else HapticIntensity.OFF)
                            }
                        }
                    },
                    onSensitivityChanged = { v ->
                        scope.launch { container.settingsRepository.update { it.copy(sensitivity = v) } }
                    }
                )
            }

            if (!exitingToMenu && uiState.phase == Phase.DEAD && uiState.showGameOverCard) {
                GameOverOverlay(
                    uiState = uiState,
                    reducedMotion = settings.reducedMotion,
                    isAdFree = isAdFree,
                    canRequestAds = canRequestAds,
                    billingFirstCheckDone = adFreeState.firstCheckDone,
                    onAgain = {
                        if (!exitActionInFlight) {
                            exitActionInFlight = true
                            container.audioEngine.playUiTap()
                            viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                                exitActionInFlight = false
                                viewModel.restartRun()
                            }
                        }
                    },
                    onMenu = {
                        if (!exitActionInFlight) {
                            exitActionInFlight = true
                            container.audioEngine.playUiTap()
                            viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                                exitingToMenu = true
                                onExitToMenu()
                            }
                        }
                    },
                    onContinueAd = {
                        container.audioEngine.playUiTap()
                        viewModel.requestContinueWithAd(activity)
                    },
                    onOpenPremium = {
                        container.audioEngine.playUiTap()
                        viewModel.dismissMilestoneUpsell()
                        onOpenPremium()
                    },
                    onDismissMilestoneUpsell = { viewModel.dismissMilestoneUpsell() }
                )
            }
        }
    }

    if (showLeaveDialog) {
        TwinConfirmDialog(
            title = stringResource(R.string.leave_run_title),
            body = stringResource(R.string.leave_run_body),
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showLeaveDialog = false
                exitingToMenu = true
                onExitToMenu()
            },
            onDismiss = { showLeaveDialog = false }
        )
    }
}
