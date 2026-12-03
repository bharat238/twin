package com.example.twin.ui.game

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.engine.GameMode
import com.example.twin.engine.Phase
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GameScreen(
    viewModel: GameViewModel,
    container: AppContainer,
    mode: GameMode,
    seed: Int?,
    isDailyScored: Boolean,
    showDebugOverlay: Boolean,
    onExitToMenu: () -> Unit,
    onTutorialCompleted: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var showLeaveDialog by remember { mutableStateOf(false) }
    var tutorialDoneDispatched by remember(mode, seed) { mutableStateOf(false) }
    var exitActionInFlight by remember(mode, seed, uiState.phase) { mutableStateOf(false) }

    LaunchedEffect(mode, seed, isDailyScored) {
        viewModel.initSession(mode, seed, isDailyScored)
    }

    LaunchedEffect(uiState.tutorialCompletedNow) {
        if (uiState.tutorialCompletedNow && !tutorialDoneDispatched) {
            tutorialDoneDispatched = true
            onTutorialCompleted()
        }
    }

    // Auto-pause on lifecycle ON_PAUSE / background / screen lock (D08)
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

    // Keep screen on & request highest refresh rate while PLAYING (Section 12)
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
                        lp.preferredDisplayModeId = bestMode.modeId
                        window.attributes = lp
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

    // Back gesture contract (Section 11)
    BackHandler {
        when (uiState.phase) {
            Phase.PLAYING, Phase.COUNTDOWN -> viewModel.pauseGame()
            Phase.PAUSED -> showLeaveDialog = true
            Phase.READY, Phase.DEAD -> {
                if (!exitActionInFlight) {
                    exitActionInFlight = true
                    viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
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
        // Full-screen edge-to-edge responsive gameplay board
        BoardCanvas(
            viewModel = viewModel,
            settings = settings,
            profile = profile,
            showDebugOverlay = showDebugOverlay,
            modifier = Modifier.fillMaxSize()
        )

        // Foreground HUD & overlays kept safely inside system bars and display cutouts
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Tap during death slow-motion skips straight to Game Over card (F4)
            if (uiState.phase == Phase.DEAD && !uiState.showGameOverCard) {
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

            if (uiState.phase == Phase.PLAYING || uiState.phase == Phase.COUNTDOWN) {
                GameHud(
                    uiState = uiState,
                    settings = settings,
                    showDebugOverlay = showDebugOverlay,
                    onPauseClick = { viewModel.pauseGame() }
                )
            }

            if (uiState.mode == GameMode.TUTORIAL) {
                TutorialBannerOverlay(
                    step = uiState.tutorialStep,
                    bounceHint = uiState.tutorialBounceHint,
                    waitingToStart = uiState.phase == Phase.READY,
                    finished = uiState.tutorialFinished,
                    onSkip = {
                        if (!tutorialDoneDispatched) {
                            tutorialDoneDispatched = true
                            container.audioEngine.playUiTap()
                            scope.launch(Dispatchers.Main) {
                                container.settingsRepository.markTutorialCompleted()
                                withContext(Dispatchers.Main) {
                                    onTutorialCompleted()
                                }
                            }
                        }
                    }
                )
            }

            if (uiState.phase == Phase.READY && uiState.mode != GameMode.TUTORIAL) {
                ReadyOverlay(
                    mode = uiState.mode,
                    modifierName = uiState.dailyModifier?.id,
                    onStart = {
                        container.audioEngine.playUiTap()
                        viewModel.startIfReady()
                    }
                )
            }

            if (uiState.phase == Phase.COUNTDOWN && uiState.countdownNumber > 0) {
                CountdownOverlay(number = uiState.countdownNumber)
            }

            if (uiState.phase == Phase.PAUSED && !uiState.tutorialFinished) {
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
                    onToggleGhost = { ghost ->
                        scope.launch { container.settingsRepository.update { it.copy(showGhost = ghost) } }
                    }
                )
            }

            if (uiState.phase == Phase.DEAD && uiState.showGameOverCard) {
                GameOverOverlay(
                    uiState = uiState,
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
                    onRetrySeed = {
                        if (!exitActionInFlight) {
                            exitActionInFlight = true
                            container.audioEngine.playUiTap()
                            viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                                exitActionInFlight = false
                                viewModel.retrySameSeed()
                            }
                        }
                    },
                    onMenu = {
                        if (!exitActionInFlight) {
                            exitActionInFlight = true
                            container.audioEngine.playUiTap()
                            viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                                onExitToMenu()
                            }
                        }
                    },
                    onShare = {
                        container.audioEngine.playUiTap()
                        viewModel.shareLastRun()
                    },
                    onContinueAd = {
                        container.audioEngine.playUiTap()
                        viewModel.requestContinueWithAd()
                    },
                    onDoubleCoinsAd = {
                        container.audioEngine.playUiTap()
                        viewModel.requestDoubleCoinsWithAd()
                    }
                )
            }

            if (uiState.showRelativeModeOffer) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bg.copy(alpha = 0.72f))
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TwinCard(modifier = Modifier.widthIn(max = 320.dp)) {
                        Text(
                            text = stringResource(R.string.relative_prompt_title).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.relative_prompt_body),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.muted
                        )
                        Spacer(Modifier.height(14.dp))
                        TwinButton(
                            text = stringResource(R.string.relative_prompt_switch),
                            onClick = { viewModel.acceptRelativeModeOffer(true) }
                        )
                        Spacer(Modifier.height(8.dp))
                        TwinButton(
                            text = stringResource(R.string.relative_prompt_keep),
                            onClick = { viewModel.acceptRelativeModeOffer(false) },
                            style = TwinButtonStyle.GHOST
                        )
                    }
                }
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
                onExitToMenu()
            },
            onDismiss = { showLeaveDialog = false }
        )
    }
}

@Composable
private fun TutorialBannerOverlay(
    step: Int,
    bounceHint: Boolean,
    waitingToStart: Boolean,
    finished: Boolean,
    onSkip: () -> Unit
) {
    val colors = LocalTwinColors.current
    val msg = when {
        finished -> stringResource(R.string.tutorial_done)
        bounceHint -> stringResource(R.string.tutorial_bounce)
        step == 1 -> stringResource(R.string.tutorial_step1)
        step == 2 -> stringResource(R.string.tutorial_step2)
        else -> stringResource(R.string.tutorial_step3)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        TwinCard(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 360.dp)
        ) {
            Text(
                text = stringResource(R.string.tutorial_title).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.orbA
            )
            Spacer(Modifier.height(4.dp))
            Text(text = msg, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            if (waitingToStart) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.touch_to_start),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB
                )
            }
            Spacer(Modifier.height(10.dp))
            TwinButton(
                text = stringResource(R.string.btn_skip),
                onClick = onSkip,
                style = TwinButtonStyle.GHOST,
                testTag = "tutorial_skip_button",
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
