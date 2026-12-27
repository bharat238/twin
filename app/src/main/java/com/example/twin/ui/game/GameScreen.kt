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
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.engine.Phase
import com.example.twin.ui.screens.CreateProfileBottomSheet
import com.example.twin.ui.screens.createOrReuseAndShareChallenge
import com.example.twin.ui.screens.shareChallengeRecord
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
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var showLeaveDialog by remember { mutableStateOf(false) }
    var exitingToMenu by remember { mutableStateOf(false) }
    var exitActionInFlight by remember(uiState.phase) { mutableStateOf(false) }
    var pendingChallengeScore by remember { mutableStateOf<Int?>(null) }
    var challengeCreateInFlight by remember { mutableStateOf(false) }
    var challengeActionFeedback by remember(uiState.lastDeathSummary?.runId) { mutableStateOf<String?>(null) }
    var challengeActionError by remember(uiState.lastDeathSummary?.runId) { mutableStateOf<String?>(null) }
    var challengerPromptSentForId by remember(uiState.challengeOutcome?.challengeId) { mutableStateOf(false) }

    fun createAndShareChallenge(score: Int) {
        if (challengeCreateInFlight) return
        challengeCreateInFlight = true
        challengeActionFeedback = null
        challengeActionError = null
        scope.launch {
            val res = try {
                createOrReuseAndShareChallenge(
                    context = context,
                    socialBackend = container.socialBackend,
                    score = score
                )
            } finally {
                challengeCreateInFlight = false
            }
            res.onFailure { err ->
                val reason = (err as? SocialException)?.reason
                challengeActionError = if (reason == SocialErrorReason.RATE_LIMITED) {
                    context.getString(R.string.challenge_toast_rate_limit)
                } else {
                    err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                }
            }
        }
    }

    var pendingReplaceChallenge by remember { mutableStateOf<Triple<String, String, Pair<Int, Int>>?>(null) }

    fun executeDirectBragChallenge(targetUid: String, targetName: String, score: Int, replaceExisting: Boolean) {
        if (challengeCreateInFlight) return
        challengeCreateInFlight = true
        challengeActionFeedback = null
        challengeActionError = null
        scope.launch {
            val res = try {
                container.socialBackend.createChallenge(
                    score = score,
                    toUid = targetUid,
                    replaceExisting = replaceExisting
                )
            } finally {
                challengeCreateInFlight = false
            }
            res.onSuccess {
                challengeActionFeedback = context.getString(R.string.challenge_sent_to, targetName)
            }.onFailure { err ->
                val reason = (err as? SocialException)?.reason
                when (reason) {
                    SocialErrorReason.FRIEND_REQUIRED -> createAndShareChallenge(score)
                    SocialErrorReason.RATE_LIMITED -> challengeActionError = context.getString(R.string.challenge_toast_rate_limit)
                    else -> challengeActionError = err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                }
            }
        }
    }

    fun sendDirectBragChallenge(targetUid: String, targetName: String, score: Int) {
        if (challengeCreateInFlight) return
        scope.launch {
            val existing = container.socialBackend.findActiveChallengeForFriend(targetUid)
            if (existing != null && score > existing.targetScore) {
                pendingReplaceChallenge = Triple(targetUid, targetName, existing.targetScore to score)
            } else {
                executeDirectBragChallenge(targetUid, targetName, score, replaceExisting = false)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.initSession()
    }

    LaunchedEffect(uiState.phase, uiState.runApplyResult) {
        if (uiState.phase == Phase.DEAD && uiState.runApplyResult != null) {
            viewModel.syncLeaderboardAfterRun(activity)
        }
    }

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

    val keepScreenOn = uiState.phase == Phase.PLAYING || uiState.phase == Phase.COUNTDOWN
    val preferredHighRefreshModeId = remember(activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                activity?.display?.supportedModes?.maxByOrNull { it.refreshRate }?.modeId
            }.getOrNull()
        } else {
            null
        }
    }

    DisposableEffect(keepScreenOn, activity, preferredHighRefreshModeId) {
        val window = activity?.window
        if (window != null) {
            if (keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (preferredHighRefreshModeId != null) {
                    val lp = window.attributes
                    if (lp.preferredDisplayModeId != preferredHighRefreshModeId) {
                        lp.preferredDisplayModeId = preferredHighRefreshModeId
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

    BackHandler {
        when (uiState.phase) {
            Phase.PLAYING, Phase.COUNTDOWN -> viewModel.pauseGame()
            Phase.PAUSED -> showLeaveDialog = true
            Phase.READY -> {
                if (!exitActionInFlight) {
                    exitActionInFlight = true
                    exitingToMenu = true
                    viewModel.clearChallengeOnExit()
                    onExitToMenu()
                }
            }
            Phase.DEAD -> {
                if (!exitActionInFlight) {
                    exitActionInFlight = true
                    if (uiState.showGameOverCard) {
                        viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                            exitingToMenu = true
                            viewModel.clearChallengeOnExit()
                            onExitToMenu()
                        }
                    } else {
                        exitingToMenu = true
                        viewModel.clearChallengeOnExit()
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
                            viewModel.clearChallengeOnExit()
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
                GameOverOverlaySlot(
                    uiState = uiState,
                    reducedMotion = settings.reducedMotion,
                    container = container,
                    challengeCreateInFlight = challengeCreateInFlight,
                    challengeActionFeedback = challengeActionFeedback,
                    challengeActionError = challengeActionError,
                    challengerPromptSentForId = challengerPromptSentForId,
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
                                viewModel.clearChallengeOnExit()
                                onExitToMenu()
                            }
                        }
                    },
                    onContinueAd = {
                        container.audioEngine.playUiTap()
                        viewModel.requestContinueWithAd(activity)
                    },
                    onChallengeFriend = { score ->
                        container.audioEngine.playUiTap()
                        if (container.socialBackend.profile.value == null) {
                            pendingChallengeScore = score
                        } else {
                            createAndShareChallenge(score)
                        }
                    },
                    onRetryChallenge = { chId ->
                        if (!exitActionInFlight) {
                            exitActionInFlight = true
                            container.audioEngine.playUiTap()
                            viewModel.maybeShowInterstitialBeforeExitOrRetry(activity) {
                                exitActionInFlight = false
                                viewModel.retryChallengeRun(chId)
                            }
                        }
                    },
                    onRematchChallenge = { chId ->
                        container.audioEngine.playUiTap()
                        challengeActionFeedback = null
                        challengeActionError = null
                        scope.launch {
                            val rec = container.socialBackend.loadMyChallenges(forceRefresh = false)
                                .getOrNull()?.firstOrNull { it.id == chId }
                            if (rec != null) {
                                container.socialBackend.createRematch(rec)
                                    .onSuccess { rematch ->
                                        if (rematch.toUid != null) {
                                            val oppName = rec.fromName.takeIf { rec.fromUid == rematch.toUid }
                                                ?: rec.toName
                                                ?: "Friend"
                                            challengeActionFeedback = context.getString(R.string.challenge_sent_to, oppName)
                                        } else {
                                            shareChallengeRecord(context, rematch)
                                        }
                                    }
                                    .onFailure { err ->
                                        challengeActionError = err.message
                                    }
                            }
                        }
                    },
                    onRetryPendingChallengeSync = {
                        container.audioEngine.playUiTap()
                        viewModel.retryPendingChallengeRecord()
                    },
                    onSendDirectBragChallenge = { targetUid, targetName, score ->
                        container.audioEngine.playUiTap()
                        sendDirectBragChallenge(targetUid, targetName, score)
                    },
                    onOpenPremium = {
                        container.audioEngine.playUiTap()
                        viewModel.dismissMilestoneUpsell()
                        onOpenPremium()
                    },
                    onDismissMilestoneUpsell = { viewModel.dismissMilestoneUpsell() },
                    onAddChallengerFriend = { target ->
                        scope.launch {
                            container.socialBackend.sendFriendRequest(target, FriendRequestSource.CHALLENGE)
                                .onSuccess { challengerPromptSentForId = true }
                                .onFailure { err -> challengeActionError = err.message }
                        }
                    }
                )
            }
        }
    }

    if (pendingChallengeScore != null) {
        CreateProfileBottomSheet(
            container = container,
            onDismiss = { pendingChallengeScore = null },
            onCreated = {
                val score = pendingChallengeScore
                pendingChallengeScore = null
                if (score != null) createAndShareChallenge(score)
            }
        )
    }

    if (showLeaveDialog) {
        val inChallengeRun = uiState.activeChallengeOpponentName != null ||
            container.socialBackend.activeChallenge.value != null
        TwinConfirmDialog(
            title = stringResource(R.string.leave_run_title),
            body = stringResource(
                if (inChallengeRun) R.string.leave_run_challenge_body else R.string.leave_run_body
            ),
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showLeaveDialog = false
                exitingToMenu = true
                viewModel.clearChallengeOnExit()
                onExitToMenu()
            },
            onDismiss = { showLeaveDialog = false }
        )
    }

    pendingReplaceChallenge?.let { (targetUid, targetName, targets) ->
        val (oldTarget, newTarget) = targets
        TwinConfirmDialog(
            title = stringResource(R.string.challenge_replace_title),
            body = stringResource(R.string.challenge_replace_body, targetName, oldTarget, newTarget),
            confirmText = stringResource(R.string.challenge_replace_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                pendingReplaceChallenge = null
                executeDirectBragChallenge(targetUid, targetName, newTarget, replaceExisting = true)
            },
            onDismiss = { pendingReplaceChallenge = null }
        )
    }
}

@Composable
private fun GameOverOverlaySlot(
    uiState: GameUiState,
    reducedMotion: Boolean,
    container: AppContainer,
    challengeCreateInFlight: Boolean,
    challengeActionFeedback: String?,
    challengeActionError: String?,
    challengerPromptSentForId: Boolean,
    onAgain: () -> Unit,
    onMenu: () -> Unit,
    onContinueAd: () -> Unit,
    onChallengeFriend: (Int) -> Unit,
    onRetryChallenge: (String) -> Unit,
    onRematchChallenge: (String) -> Unit,
    onRetryPendingChallengeSync: () -> Unit,
    onSendDirectBragChallenge: (String, String, Int) -> Unit,
    onOpenPremium: () -> Unit,
    onDismissMilestoneUpsell: () -> Unit,
    onAddChallengerFriend: (String) -> Unit
) {
    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val pendingInvite by container.socialBackend.pendingInvite.collectAsStateWithLifecycle()
    val localState by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = SocialLocalState())
    val outgoingPendingUids by container.socialBackend.outgoingPendingUids.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()

    val chOut = uiState.challengeOutcome
    val oppUid = chOut?.opponentUid
    val showAddPrompt = oppUid != null &&
        oppUid != socialProfile?.uid &&
        oppUid !in localState.friendUids &&
        oppUid !in localState.blockedUids &&
        oppUid !in outgoingPendingUids

    GameOverOverlay(
        uiState = uiState,
        reducedMotion = reducedMotion,
        isAdFree = adFreeState.isAdFree,
        onAgain = onAgain,
        onMenu = onMenu,
        onContinueAd = onContinueAd,
        onChallengeFriend = onChallengeFriend,
        onRetryChallenge = onRetryChallenge,
        onRematchChallenge = onRematchChallenge,
        onRetryPendingChallengeSync = onRetryPendingChallengeSync,
        onSendDirectBragChallenge = onSendDirectBragChallenge,
        onOpenPremium = onOpenPremium,
        onDismissMilestoneUpsell = onDismissMilestoneUpsell,
        hasPendingInvite = pendingInvite != null,
        challengeCreateInFlight = challengeCreateInFlight,
        challengeActionFeedback = challengeActionFeedback,
        challengeActionError = challengeActionError,
        showAddChallengerPrompt = showAddPrompt || challengerPromptSentForId,
        challengerPromptName = chOut?.opponentName,
        challengerPromptSent = challengerPromptSentForId,
        onAddChallengerFriend = {
            val target = oppUid ?: return@GameOverOverlay
            onAddChallengerFriend(target)
        }
    )
}
