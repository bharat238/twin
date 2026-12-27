package com.example.twin.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import androidx.compose.ui.text.style.TextAlign
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.MyRank
import com.example.twin.ui.screens.menu.ChallengeCardState
import com.example.twin.ui.screens.menu.ChallengeFriendCard
import com.example.twin.ui.screens.menu.MenuStreakAndTipStrip
import com.example.twin.ui.screens.menu.RankHero
import com.example.twin.ui.screens.menu.buildChallengeCardState
import com.example.twin.ui.screens.menu.buildMenuModules
import com.example.twin.ui.screens.menu.toStreakSnapshot
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinTokens
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.sin

@Composable
fun MenuScreen(
    container: AppContainer,
    profile: PlayerProfile,
    settings: GameSettings,
    onPlay: () -> Unit,
    onOpenRanking: () -> Unit,
    onOpenSkins: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPremium: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenCompeteFriends: () -> Unit = onOpenRanking,
    onExitApp: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val signedIn by container.playGamesManager.signedIn.collectAsStateWithLifecycle()
    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val socialLocalState by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = SocialLocalState())
    val isGoogleLinked = !settings.isGuestMode && socialProfile != null && socialLocalState.isGoogleLinked

    var worldRank by remember { mutableStateOf<MyRank?>(null) }
    var worldRankAtMs by remember { mutableStateOf(0L) }
    var worldRankUpdating by remember { mutableStateOf(false) }
    var worldRankOffline by remember { mutableStateOf(false) }
    var collisionPrompt by remember { mutableStateOf<GoogleSignInResult.CollisionNeedsSwitch?>(null) }
    var rivalPrompt by remember { mutableStateOf<RivalPromptInfo?>(null) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showCreateProfileForChallenge by remember { mutableStateOf(false) }
    var challengeSendInFlight by remember { mutableStateOf(false) }
    var challengeOffline by remember { mutableStateOf(false) }
    var isStarted by remember { mutableStateOf(true) }
    var todayDate by remember { mutableStateOf(LocalDate.now()) }
    val snackbarHostState = remember { SnackbarHostState() }

    suspend fun refreshWorldRank() {
        if (!isGoogleLinked || !container.socialBackend.isAvailable) {
            worldRank = null
            worldRankAtMs = 0L
            worldRankUpdating = false
            worldRankOffline = false
            return
        }
        worldRankUpdating = true
        container.socialBackend.loadWorldLeaderboard(
            metric = LeaderboardMetric.ALL_TIME,
            countryCode = null,
            forceRefresh = false
        ).onSuccess { snap ->
            val rankVal = snap.myExactRank ?: snap.myRow?.rank
            if (rankVal != null && rankVal > 0) {
                worldRank = MyRank(
                    rank = rankVal.toLong(),
                    score = (snap.myRow?.score ?: profile.bestScore).toLong(),
                    totalPlayers = snap.totalRankedPlayers
                )
                worldRankAtMs = if (snap.updatedAtMs > 0L) snap.updatedAtMs else System.currentTimeMillis()
                worldRankOffline = snap.fromCache
            } else {
                worldRank = null
                worldRankAtMs = 0L
                worldRankOffline = snap.fromCache
            }
        }.onFailure {
            worldRank = null
            worldRankOffline = true
        }
        worldRankUpdating = false
    }

    var didInitialStart by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        isStarted = true
        val nowDate = LocalDate.now()
        if (nowDate != todayDate) {
            todayDate = nowDate
        }
        if (!didInitialStart) {
            didInitialStart = true
            return@LifecycleEventEffect
        }
        if (!settings.isGuestMode && container.socialBackend.isAvailable) {
            scope.launch {
                container.socialBackend.retryCloudBestRestoreIfNeeded()
                if (socialProfile != null) {
                    val (res, rival) = coroutineScope {
                        val flushDef = async { container.socialBackend.flushPendingBest() }
                        val reqDef = async { container.socialBackend.loadFriendRequests(forceRefresh = false) }
                        val chDef = async { container.socialBackend.loadIncomingChallenges(forceRefresh = false) }
                        val rivalDef = async { container.socialBackend.bestFriendRival(profile.bestScore) }
                        val rankDef = async { refreshWorldRank() }
                        flushDef.await()
                        chDef.await()
                        rankDef.await()
                        reqDef.await() to rivalDef.await()
                    }
                    challengeOffline = res.isFailure
                    rivalPrompt = rival
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val nowDate = LocalDate.now()
        if (nowDate != todayDate) {
            todayDate = nowDate
        }
        if (didInitialStart && !settings.isGuestMode && container.socialBackend.isAvailable) {
            scope.launch {
                container.socialBackend.retryCloudBestRestoreIfNeeded()
                if (socialProfile != null) {
                    val rival = coroutineScope {
                        val chDef = async { container.socialBackend.loadIncomingChallenges(forceRefresh = false) }
                        val rivalDef = async { container.socialBackend.bestFriendRival(profile.bestScore) }
                        chDef.await()
                        rivalDef.await()
                    }
                    rivalPrompt = rival
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isStarted = false }

    LaunchedEffect(Unit) {
        container.playGamesManager.refreshSignIn(activity)
    }

    LaunchedEffect(signedIn, profile.bestScore) {
        container.playGamesManager.syncLocalBestAndLoadRank(activity, profile.bestScore)
    }

    LaunchedEffect(isGoogleLinked, socialProfile?.uid, profile.bestScore) {
        refreshWorldRank()
    }

    LaunchedEffect(socialProfile?.uid, profile.bestScore) {
        if (socialProfile != null && container.socialBackend.isAvailable) {
            val (reqRes, rival) = coroutineScope {
                val reqDef = async { container.socialBackend.loadFriendRequests(forceRefresh = false) }
                val chDef = async { container.socialBackend.loadIncomingChallenges(forceRefresh = false) }
                val rivalDef = async { container.socialBackend.bestFriendRival(profile.bestScore) }
                chDef.await()
                reqDef.await() to rivalDef.await()
            }
            challengeOffline = reqRes.isFailure
            rivalPrompt = rival
        } else {
            rivalPrompt = null
            challengeOffline = false
        }
    }

    LaunchedEffect(settings.isGuestMode, socialProfile?.uid) {
        if (!settings.isGuestMode && container.socialBackend.isAvailable) {
            container.socialBackend.retryCloudBestRestoreIfNeeded()
        }
        if (!settings.isGuestMode && socialProfile != null && container.socialBackend.isAvailable) {
            container.socialBackend.flushPendingChallengeAttempts()
        }
        if (socialProfile != null && container.socialBackend.isAvailable) {
            val st = container.socialStore.current()
            val legacyRun = container.twinRepository.getBestClaimableLegacyRun()
            val preScore = st.preProfileBestScore
            val preDur = st.preProfileBestDurationMs
            val preHash = st.preProfileBestRunHash.takeIf { it.isNotBlank() }
            when {
                preScore > 0 && preScore >= (legacyRun?.first ?: 0) -> {
                    container.socialBackend.claimLocalBest(preScore, preDur, preHash)
                }
                legacyRun != null -> {
                    container.socialBackend.claimLocalBest(legacyRun.first, legacyRun.second)
                }
            }
        }
    }

    BackHandler {
        showExitConfirm = true
    }

    val effectiveBest = maxOf(profile.bestScore, socialProfile?.best ?: 0)

    fun launchChallengeSend(bestToUse: Int = effectiveBest) {
        if (challengeSendInFlight) return
        if (!container.socialBackend.isAvailable) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.social_unavailable),
                    duration = SnackbarDuration.Short
                )
            }
            return
        }
        if (socialProfile == null) {
            showCreateProfileForChallenge = true
            return
        }
        if (bestToUse < SocialConfig.CHALLENGE_MIN_SCORE) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.challenge_toast_need_score),
                    duration = SnackbarDuration.Short
                )
            }
            return
        }
        challengeSendInFlight = true
        challengeOffline = false
        scope.launch {
            val res = try {
                createOrReuseAndShareChallenge(
                    context = context,
                    socialBackend = container.socialBackend,
                    score = bestToUse
                )
            } finally {
                challengeSendInFlight = false
            }
            res.onFailure { err ->
                val reason = (err as? SocialException)?.reason
                if (reason == SocialErrorReason.RATE_LIMITED) {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.challenge_toast_rate_limit),
                        duration = SnackbarDuration.Short
                    )
                } else {
                    challengeOffline = true
                    val snack = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.menu_challenge_sub_offline),
                        actionLabel = context.getString(R.string.lb_retry),
                        duration = SnackbarDuration.Long
                    )
                    if (snack == SnackbarResult.ActionPerformed) {
                        launchChallengeSend(bestToUse)
                    }
                }
            }
        }
    }

    val todayEpochDay = todayDate.toEpochDay()
    val dayOfYear = todayDate.dayOfYear
    val cachedRank = remember(
        settings.cachedWorldRank,
        settings.cachedWorldRankScore,
        settings.cachedWorldRankTotal
    ) {
        if (settings.cachedWorldRank > 0L) {
            MyRank(
                rank = settings.cachedWorldRank,
                score = settings.cachedWorldRankScore,
                totalPlayers = settings.cachedWorldRankTotal.takeIf { it > 0L }
            )
        } else {
            null
        }
    }
    val streakSnapshot = remember(
        todayEpochDay,
        settings.lastPlayDayEpoch,
        settings.streakCount,
        settings.bestStreak,
        settings.playedDaysMask
    ) {
        settings.toStreakSnapshot(todayEpochDay)
    }
    val modules = remember(
        todayDate,
        profile.bestScore,
        worldRank,
        worldRankAtMs,
        isGoogleLinked,
        streakSnapshot,
        worldRankUpdating,
        worldRankOffline,
        rivalPrompt
    ) {
        val nowMs = System.currentTimeMillis()
        buildMenuModules(
            profile = profile,
            myRank = if (isGoogleLinked) worldRank else null,
            signedIn = isGoogleLinked,
            streak = streakSnapshot,
            now = nowMs,
            rankAtMs = if (worldRankAtMs > 0L) worldRankAtMs else nowMs,
            cachedRank = null,
            cachedRankAtMs = 0L,
            rankUpdating = isGoogleLinked && worldRankUpdating,
            rival = rivalPrompt,
            dayOfYear = dayOfYear
        )
    }

    val phaseState = if (isStarted && !settings.reducedMotion) {
        val anim = rememberInfiniteTransition(label = "menu_bg")
        anim.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(tween(4500, easing = LinearEasing), RepeatMode.Restart),
            label = "orb_drift"
        )
    } else {
        null
    }

    val triggerSignIn: () -> Unit = {
        scope.launch {
            when (val tokenOutcome = container.googleIdTokenProvider.requestGoogleIdToken(context)) {
                GoogleIdTokenOutcome.Cancelled -> Unit
                is GoogleIdTokenOutcome.Failure -> {
                    snackbarHostState.showSnackbar(
                        message = tokenOutcome.message,
                        duration = SnackbarDuration.Short
                    )
                }
                is GoogleIdTokenOutcome.Success -> {
                    container.socialBackend.signInOrLinkWithGoogle(tokenOutcome.idToken, confirmSwitch = false)
                        .onSuccess { res ->
                            when (res) {
                                is GoogleSignInResult.LinkedExistingProfile -> {
                                    container.settingsRepository.update { it.copy(isGuestMode = false) }
                                    container.audioEngine.playUnlock()
                                    refreshWorldRank()
                                }
                                is GoogleSignInResult.RestoredProfile -> {
                                    container.settingsRepository.update { it.copy(isGuestMode = false) }
                                    container.audioEngine.playUnlock()
                                    refreshWorldRank()
                                }
                                is GoogleSignInResult.CollisionNeedsSwitch -> {
                                    collisionPrompt = res
                                }
                                is GoogleSignInResult.NeedsNewProfile -> {
                                    container.settingsRepository.update { it.copy(isGuestMode = false) }
                                    onOpenProfile()
                                }
                            }
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(
                                message = err.message ?: context.getString(R.string.google_signin_failed),
                                duration = SnackbarDuration.Short
                            )
                        }
                }
            }
        }
    }

    val onChallengeCardBodyClick: (ChallengeCardState) -> Unit = { challengeCardState ->
        container.audioEngine.playUiTap()
        when (challengeCardState) {
            ChallengeCardState.NoProfile -> showCreateProfileForChallenge = true
            is ChallengeCardState.Locked -> {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.challenge_toast_need_score),
                        duration = SnackbarDuration.Short
                    )
                }
            }
            is ChallengeCardState.RequestsWaiting -> onOpenCompeteFriends()
            ChallengeCardState.Offline -> {
                if (!container.socialBackend.isAvailable) {
                    launchChallengeSend()
                } else {
                    challengeOffline = false
                    scope.launch {
                        val res = container.socialBackend.loadFriendRequests(forceRefresh = true)
                        container.socialBackend.loadIncomingChallenges(forceRefresh = true)
                        challengeOffline = res.isFailure
                        if (res.isFailure) {
                            snackbarHostState.showSnackbar(
                                message = context.getString(R.string.menu_challenge_sub_offline),
                                duration = SnackbarDuration.Short
                            )
                        }
                    }
                }
            }
            is ChallengeCardState.Ready -> launchChallengeSend()
        }
    }

    val onChallengeSendButtonClick: (ChallengeCardState) -> Unit = { challengeCardState ->
        container.audioEngine.playUiTap()
        when (challengeCardState) {
            ChallengeCardState.NoProfile -> showCreateProfileForChallenge = true
            is ChallengeCardState.Locked -> {
                scope.launch {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.challenge_toast_need_score),
                        duration = SnackbarDuration.Short
                    )
                }
            }
            else -> launchChallengeSend()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        if (!settings.reducedMotion) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(colors.laneA.copy(alpha = 0.42f), Offset.Zero, Size(size.width / 2f, size.height))
                drawRect(colors.laneB.copy(alpha = 0.42f), Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                drawLine(colors.ink.copy(alpha = 0.14f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 3f)
                val phase = phaseState?.value ?: 0f
                val u = 0.5f + 0.32f * sin(phase)
                val ax = size.width * 0.08f + (size.width * 0.34f) * u
                val bx = size.width * 0.58f + (size.width * 0.34f) * (1f - u)
                val oy = size.height * 0.84f
                drawCircle(colors.orbA.copy(alpha = 0.24f), 16.dp.toPx(), Offset(ax, oy))
                drawCircle(colors.orbB.copy(alpha = 0.24f), 16.dp.toPx(), Offset(bx, oy))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .widthIn(max = TwinTokens.MaxContentWidth)
                    .fillMaxWidth()
                    .padding(horizontal = TwinTokens.ScreenPadding, vertical = 4.dp)
            ) {
                val narrowHeader = maxWidth < 320.dp
                if (narrowHeader) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.app_name).uppercase(),
                                style = MaterialTheme.typography.headlineLarge,
                                color = colors.ink,
                                maxLines = 1
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clickable {
                                        container.audioEngine.playUiTap()
                                        onOpenProfile()
                                    }
                                    .testTag("menu_profile_avatar"),
                                contentAlignment = Alignment.Center
                            ) {
                                OrbAvatarCircle(
                                    orbId = socialProfile?.avatarOrb ?: profile.equippedOrbId,
                                    label = socialProfile?.name ?: "+",
                                    size = 36.dp,
                                    desc = socialProfile?.let {
                                        stringResource(R.string.profile_avatar_desc, it.name)
                                    } ?: stringResource(R.string.profile_avatar_desc_none)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TwinChip(
                                text = stringResource(R.string.coins_label, profile.coins),
                                containerColor = colors.laneA
                            )
                            TwinChip(
                                text = stringResource(R.string.best_label, profile.bestScore),
                                containerColor = colors.laneB
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.app_name).uppercase(),
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.ink,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable {
                                    container.audioEngine.playUiTap()
                                    onOpenProfile()
                                }
                                .testTag("menu_profile_avatar"),
                            contentAlignment = Alignment.Center
                        ) {
                            OrbAvatarCircle(
                                orbId = socialProfile?.avatarOrb ?: profile.equippedOrbId,
                                label = socialProfile?.name ?: "+",
                                size = 36.dp,
                                desc = socialProfile?.let {
                                    stringResource(R.string.profile_avatar_desc, it.name)
                                } ?: stringResource(R.string.profile_avatar_desc_none)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TwinChip(
                                text = stringResource(R.string.coins_label, profile.coins),
                                containerColor = colors.laneA
                            )
                            TwinChip(
                                text = stringResource(R.string.best_label, profile.bestScore),
                                containerColor = colors.laneB
                            )
                        }
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val fontScale = LocalDensity.current.fontScale
                val showPgsPrompt = !signedIn && !settings.playGamesAutoSignInDeclined && GamesIds.isConfigured()
                val baseCenterHeight = if (showPgsPrompt) 388.dp else 302.dp
                val scaledCenterHeight = baseCenterHeight * (1f + ((fontScale - 1f).coerceAtLeast(0f)) * 0.22f)
                val estimatedTotalHeight = maxHeight + 64.dp
                val gapAvailable = maxHeight - scaledCenterHeight

                // Hide streak/tip strip first, collapse Challenge card if ultra-short, never clip PLAY.
                val showChallengeCard = estimatedTotalHeight >= 460.dp && fontScale <= 1.35f && gapAvailable >= 80.dp
                val compactChallengeCard = estimatedTotalHeight < 550.dp || gapAvailable < 120.dp
                val showStreakOrTip = showChallengeCard &&
                    modules.hasBottomModule &&
                    maxHeight >= 550.dp &&
                    fontScale <= 1.31f &&
                    gapAvailable >= 164.dp
                val showM1 = estimatedTotalHeight >= 520.dp && fontScale <= 1.35f && gapAvailable >= 110.dp
                val needsScrollFallback = maxHeight < scaledCenterHeight + 16.dp
                val compactVertical = maxHeight < 640.dp

                val centerBlock: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .widthIn(max = TwinTokens.MaxContentWidth)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (compactVertical) 6.dp else 12.dp)
                    ) {
                        TwinCard(
                            contentPadding = PaddingValues(
                                horizontal = 16.dp,
                                vertical = if (compactVertical) 6.dp else 14.dp
                            )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                OrbPairBadge(orbSize = if (compactVertical) 24.dp else 36.dp)
                                Spacer(Modifier.height(if (compactVertical) 4.dp else 8.dp))
                                Text(
                                    text = stringResource(R.string.tagline),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.muted
                                )
                                Spacer(Modifier.height(if (compactVertical) 6.dp else 14.dp))
                                TwinButton(
                                    text = stringResource(R.string.menu_play),
                                    onClick = {
                                        container.audioEngine.playUiTap()
                                        onPlay()
                                    },
                                    minHeight = 64.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "menu_play_button"
                                )
                                PremiumChipSlot(
                                    container = container,
                                    onOpenPremium = onOpenPremium,
                                    compact = compactVertical
                                )
                            }
                        }

                        if (showPgsPrompt) {
                            TwinCard(containerColor = colors.laneB) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.lb_sign_in_prompt),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.ink,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                container.settingsRepository.update { it.copy(playGamesAutoSignInDeclined = true) }
                                            }
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.btn_close),
                                            tint = colors.ink
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                TwinButton(
                                    text = stringResource(R.string.lb_sign_in),
                                    onClick = triggerSignIn,
                                    style = TwinButtonStyle.SECONDARY,
                                    testTag = "menu_pgs_signin_button"
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompeteMenuActionTile(
                                container = container,
                                label = stringResource(R.string.menu_compete),
                                onClick = {
                                    container.audioEngine.playUiTap()
                                    onOpenRanking()
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                            MenuActionTile(
                                label = stringResource(R.string.menu_skins),
                                icon = Icons.Default.Palette,
                                onClick = {
                                    container.audioEngine.playUiTap()
                                    onOpenSkins()
                                },
                                testTag = "menu_skins_button",
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                            MenuActionTile(
                                label = stringResource(R.string.menu_settings),
                                icon = Icons.Default.Settings,
                                onClick = {
                                    container.audioEngine.playUiTap()
                                    onOpenSettings()
                                },
                                testTag = "menu_settings_button",
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            )
                        }
                    }
                }

                if (needsScrollFallback) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = maxHeight)
                            .padding(TwinTokens.ScreenPadding),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        centerBlock()
                        Spacer(Modifier.height(10.dp))
                        ChallengeCardSlot(
                            container = container,
                            hasSocialProfile = socialProfile != null,
                            myUid = socialProfile?.uid.orEmpty(),
                            challengeOffline = challengeOffline,
                            effectiveBest = effectiveBest,
                            inFlight = challengeSendInFlight,
                            compact = true,
                            onCardClick = onChallengeCardBodyClick,
                            onSendClick = onChallengeSendButtonClick,
                            onLongPress = onOpenCompeteFriends,
                            onChooseFriendClick = onOpenCompeteFriends
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = TwinTokens.ScreenPadding),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val needsBottomRoom = compactVertical && showChallengeCard && !compactChallengeCard

                        // Region A: centered above PLAY card
                        Box(
                            modifier = Modifier
                                .then(if (needsBottomRoom) Modifier.padding(top = 0.dp, bottom = 2.dp) else Modifier.weight(1f).padding(bottom = 8.dp))
                                .widthIn(max = TwinTokens.MaxContentWidth)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (showM1) {
                                RankHero(
                                    state = modules.rankHero,
                                    reducedMotion = settings.reducedMotion,
                                    compact = compactVertical,
                                    onSignInClick = triggerSignIn,
                                    onRivalClick = {
                                        container.audioEngine.playUiTap()
                                        onPlay()
                                    }
                                )
                            }
                        }

                        // Region M: PLAY card + action tiles stay centered
                        centerBlock()

                        // Region B: Challenge a Friend card + compact streak/tip strip centered below tiles
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(max = TwinTokens.MaxContentWidth)
                                .fillMaxWidth()
                                .padding(top = if (needsBottomRoom) 2.dp else 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (showChallengeCard) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ChallengeCardSlot(
                                        container = container,
                                        hasSocialProfile = socialProfile != null,
                                        myUid = socialProfile?.uid.orEmpty(),
                                        challengeOffline = challengeOffline,
                                        effectiveBest = effectiveBest,
                                        inFlight = challengeSendInFlight,
                                        compact = compactChallengeCard,
                                        onCardClick = onChallengeCardBodyClick,
                                        onSendClick = onChallengeSendButtonClick,
                                        onLongPress = onOpenCompeteFriends,
                                        onChooseFriendClick = onOpenCompeteFriends
                                    )
                                    if (showStreakOrTip) {
                                        MenuStreakAndTipStrip(state = modules)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }

    if (showCreateProfileForChallenge) {
        CreateProfileBottomSheet(
            container = container,
            onDismiss = { showCreateProfileForChallenge = false },
            onCreated = {
                showCreateProfileForChallenge = false
                val updatedBest = maxOf(profile.bestScore, container.socialBackend.profile.value?.best ?: 0)
                launchChallengeSend(updatedBest)
            }
        )
    }

    if (showExitConfirm) {
        TwinConfirmDialog(
            title = stringResource(R.string.exit_confirm_title),
            body = stringResource(R.string.exit_confirm_body),
            confirmText = stringResource(R.string.exit_confirm_yes),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showExitConfirm = false
                onExitApp()
            },
            onDismiss = { showExitConfirm = false }
        )
    }

    collisionPrompt?.let { collision ->
        GoogleCollisionSwitchDialog(
            collision = collision,
            onConfirm = {
                collisionPrompt = null
                scope.launch {
                    val tokenOutcome = container.googleIdTokenProvider.requestGoogleIdToken(context)
                    if (tokenOutcome is GoogleIdTokenOutcome.Success) {
                        container.socialBackend.signInOrLinkWithGoogle(tokenOutcome.idToken, confirmSwitch = true)
                            .onSuccess {
                                container.settingsRepository.update { it.copy(isGuestMode = false) }
                                container.audioEngine.playUnlock()
                                refreshWorldRank()
                            }
                            .onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    message = err.message ?: context.getString(R.string.google_signin_failed),
                                    duration = SnackbarDuration.Short
                                )
                            }
                    }
                }
            },
            onDismiss = { collisionPrompt = null }
        )
    }
}

@Composable
private fun MenuActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    badgeCount: Int = 0,
    badgeTestTag: String? = null
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 64.dp)
            .clip(shape)
            .background(colors.card)
            .border(2.5.dp, colors.ink, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = colors.orbA, modifier = Modifier.size(24.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
                color = colors.ink,
                maxLines = 2,
                textAlign = TextAlign.Center
            )
        }
        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 9) "9+" else badgeCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-4).dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(colors.orbB)
                    .border(1.5.dp, colors.ink, CircleShape)
                    .semantics(mergeDescendants = true) {}
                    .then(if (badgeTestTag != null) Modifier.testTag(badgeTestTag) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold),
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PremiumChipSlot(
    container: AppContainer,
    onOpenPremium: () -> Unit,
    compact: Boolean = false
) {
    val sourceFlow = remember(container) {
        container.billingManager.adFree
            .map { it.source }
            .distinctUntilChanged()
    }
    val adFreeSource by sourceFlow.collectAsStateWithLifecycle(
        initialValue = container.billingManager.adFree.value.source
    )
    if (adFreeSource != AdFreeSource.LIFETIME) {
        val colors = LocalTwinColors.current
        if (!compact) {
            Spacer(Modifier.height(4.dp))
        }
        val chipLabel = if (adFreeSource == AdFreeSource.MONTHLY) {
            stringResource(R.string.premium_upgrade_lifetime)
        } else {
            stringResource(R.string.premium_chip)
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable {
                    container.audioEngine.playUiTap()
                    onOpenPremium()
                }
                .padding(horizontal = 8.dp)
                .testTag("menu_adfree_chip"),
            contentAlignment = Alignment.Center
        ) {
            TwinChip(
                text = chipLabel,
                containerColor = colors.laneA
            )
        }
    }
}

@Composable
private fun CompeteMenuActionTile(
    container: AppContainer,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pendingRequestCount by container.socialBackend.pendingRequestCount.collectAsStateWithLifecycle()
    val incomingChallengeCount by container.socialBackend.incomingChallengeCount.collectAsStateWithLifecycle()
    MenuActionTile(
        label = label,
        icon = Icons.Default.Leaderboard,
        badgeCount = pendingRequestCount + incomingChallengeCount,
        badgeTestTag = "menu_compete_badge",
        onClick = onClick,
        testTag = "menu_ranking_button",
        modifier = modifier
    )
}

@Composable
private fun ChallengeCardSlot(
    container: AppContainer,
    hasSocialProfile: Boolean,
    myUid: String,
    challengeOffline: Boolean,
    effectiveBest: Int,
    inFlight: Boolean,
    compact: Boolean,
    onCardClick: (ChallengeCardState) -> Unit,
    onSendClick: (ChallengeCardState) -> Unit,
    onLongPress: () -> Unit,
    onChooseFriendClick: () -> Unit
) {
    val pendingRequestCount by container.socialBackend.pendingRequestCount.collectAsStateWithLifecycle()
    val pendingRequestPreviewName by container.socialBackend.pendingRequestPreviewName.collectAsStateWithLifecycle()
    val incomingChallengeCount by container.socialBackend.incomingChallengeCount.collectAsStateWithLifecycle()
    val previewNameFlow = remember(container, myUid) {
        container.socialBackend.localState
            .map { state ->
                if (myUid.isEmpty()) {
                    null
                } else {
                    val now = System.currentTimeMillis()
                    state.challengesCache.firstOrNull { ch ->
                        ch.toUid == myUid &&
                            ch.fromUid != myUid &&
                            !ch.isExpiredAt(now) &&
                            ch.status != com.example.twin.domain.social.ChallengeStatus.DONE &&
                            ch.attemptsFor(myUid).isEmpty() &&
                            ch.attemptsRemainingFor(myUid) > 0 &&
                            !ch.hasBeatenTarget(myUid)
                    }?.fromName
                }
            }
            .distinctUntilChanged()
    }
    val incomingChallengePreviewName by previewNameFlow.collectAsStateWithLifecycle(initialValue = null)
    val challengeCardState = remember(
        hasSocialProfile,
        challengeOffline,
        effectiveBest,
        pendingRequestCount,
        pendingRequestPreviewName,
        incomingChallengeCount,
        incomingChallengePreviewName
    ) {
        buildChallengeCardState(
            hasProfile = hasSocialProfile,
            isBackendAvailable = container.socialBackend.isAvailable,
            isOffline = challengeOffline,
            bestScore = effectiveBest,
            pendingRequestCount = pendingRequestCount,
            pendingRequestPreviewName = pendingRequestPreviewName,
            incomingChallengeCount = incomingChallengeCount,
            incomingChallengePreviewName = incomingChallengePreviewName
        )
    }
    ChallengeFriendCard(
        state = challengeCardState,
        inFlight = inFlight,
        compact = compact,
        onCardClick = { onCardClick(challengeCardState) },
        onSendClick = { onSendClick(challengeCardState) },
        onLongPress = onLongPress,
        onChooseFriendClick = onChooseFriendClick
    )
}
