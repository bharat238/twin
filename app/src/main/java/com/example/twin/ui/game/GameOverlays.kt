package com.example.twin.ui.game

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.twin.platform.share.ShareCardLauncher
import com.example.twin.platform.share.ShareCardSpec
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudStyle
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config
import com.example.twin.engine.EndReason
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSliderRow
import com.example.twin.ui.theme.TwinToggleRow

@Composable
fun GameHud(
    uiState: GameUiState,
    settings: GameSettings,
    showDebugOverlay: Boolean,
    onPauseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val hudScale = settings.hudScale.factor

    Box(modifier = modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
        val scoreAlignment = when (settings.hudStyle) {
            HudStyle.DIVIDER -> Alignment.TopCenter
            HudStyle.TOP -> Alignment.TopStart
            HudStyle.MINIMAL -> Alignment.TopCenter
        }

        Box(
            modifier = Modifier
                .align(scoreAlignment)
                .padding(top = 2.dp)
                .alpha(settings.hudOpacity)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val plateColor = colors.card.copy(alpha = 0.88f)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (settings.hudStyle == HudStyle.MINIMAL) Color.Transparent else plateColor)
                        .then(
                            if (settings.hudStyle == HudStyle.MINIMAL) Modifier
                            else Modifier.border(2.dp, colors.ink, RoundedCornerShape(14.dp))
                        )
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val liveBest = maxOf(uiState.bestScore, uiState.score)
                    val isBeatingPriorBest = uiState.bestScore > 0 && uiState.score > uiState.bestScore
                    val bestPulseScale = remember { Animatable(1f) }
                    LaunchedEffect(uiState.score, isBeatingPriorBest, settings.reducedMotion) {
                        if (isBeatingPriorBest && !settings.reducedMotion) {
                            bestPulseScale.snapTo(1f)
                            bestPulseScale.animateTo(1.12f, tween(durationMillis = 75))
                            bestPulseScale.animateTo(1f, tween(durationMillis = 75))
                        } else {
                            bestPulseScale.snapTo(1f)
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = uiState.score.toString(),
                            style = MaterialTheme.typography.displayLarge.copy(fontSize = (40f * hudScale).sp),
                            color = colors.ink,
                            modifier = Modifier.testTag("hud_score")
                        )
                        if (settings.hudStyle != HudStyle.MINIMAL || liveBest > uiState.bestScore) {
                            Text(
                                text = if (isBeatingPriorBest) {
                                    stringResource(R.string.new_best_label, liveBest).uppercase()
                                } else {
                                    stringResource(R.string.best_label, liveBest).uppercase()
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isBeatingPriorBest) colors.orbA else colors.muted,
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = bestPulseScale.value
                                        scaleY = bestPulseScale.value
                                    }
                                    .testTag("hud_best")
                            )
                        }
                    }
                }

                if (uiState.activeChallengeOpponentName != null && uiState.activeChallengeTargetScore != null) {
                    Spacer(Modifier.height(6.dp))
                    TwinChip(
                        text = stringResource(
                            R.string.challenge_hud_target,
                            uiState.activeChallengeOpponentName,
                            uiState.activeChallengeTargetScore
                        ),
                        containerColor = if (uiState.challengeBeatenThisRun) colors.laneA else colors.laneB,
                        modifier = Modifier.testTag("hud_challenge_target")
                    )
                } else if (settings.hudStyle != HudStyle.MINIMAL &&
                    uiState.rivalTargetName != null &&
                    uiState.rivalTargetScore != null
                ) {
                    Spacer(Modifier.height(6.dp))
                    TwinChip(
                        text = if (uiState.rivalBeatenThisRun) {
                            stringResource(R.string.rival_hud_passed, uiState.rivalTargetName.uppercase())
                        } else {
                            stringResource(
                                R.string.rival_hud_target,
                                uiState.rivalTargetName.uppercase(),
                                uiState.rivalTargetScore
                            )
                        },
                        containerColor = if (uiState.rivalBeatenThisRun) colors.laneA else colors.card.copy(alpha = 0.88f),
                        modifier = Modifier.testTag("hud_rival_target")
                    )
                }

                if (uiState.syncLevel > 0 && settings.hudStyle != HudStyle.MINIMAL) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (lvl in 1..Config.SYNC_LEVELS) {
                            val lit = lvl <= uiState.syncLevel
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(if (lit) colors.orbA else colors.card.copy(alpha = 0.6f))
                                    .border(1.5.dp, colors.ink, CircleShape)
                            )
                        }
                    }
                }
            }
        }

        val pauseAlign = if (settings.leftHanded) Alignment.TopStart else Alignment.TopEnd
        IconButton(
            onClick = onPauseClick,
            modifier = Modifier
                .align(pauseAlign)
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.card.copy(alpha = 0.9f))
                .border(2.dp, colors.ink, CircleShape)
                .testTag("pause_button")
        ) {
            Icon(
                imageVector = Icons.Default.Pause,
                contentDescription = stringResource(R.string.paused_title),
                tint = colors.ink
            )
        }

        AnimatedVisibility(
            visible = uiState.zoneBannerVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp)
        ) {
            TwinChip(text = stringResource(R.string.zone_label, uiState.zoneName))
        }

        val milestoneLabel = uiState.milestoneBannerRes?.let { res ->
            val arg = uiState.milestoneBannerArg
            if (arg != null) stringResource(res, arg) else stringResource(res)
        } ?: uiState.milestoneBannerText
        AnimatedVisibility(
            visible = milestoneLabel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 136.dp)
        ) {
            milestoneLabel?.let { label ->
                TwinChip(
                    text = label,
                    containerColor = colors.laneA,
                    modifier = Modifier.testTag("hud_milestone_banner")
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.calloutText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center).padding(bottom = 84.dp)
        ) {
            uiState.calloutText?.let { callout ->
                TwinChip(text = callout, containerColor = colors.laneB)
            }
        }

        if (showDebugOverlay) {
            TwinChip(
                text = "${uiState.fpsEstimate} FPS · %.1f ms".format(uiState.frameTimeMs),
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

@Composable
fun CountdownOverlay(number: Int, modifier: Modifier = Modifier) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = number.toString(),
            style = MaterialTheme.typography.displayLarge.copy(fontSize = 84.sp),
            color = colors.ink,
            modifier = Modifier.testTag("countdown_text")
        )
    }
}

@Composable
fun PauseOverlay(
    uiState: GameUiState,
    settings: GameSettings,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onMenu: () -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onSensitivityChanged: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        TwinCard(modifier = Modifier.widthIn(max = 320.dp)) {
            Text(
                text = stringResource(R.string.paused_title).uppercase(),
                style = MaterialTheme.typography.headlineLarge,
                color = colors.ink,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${stringResource(R.string.score_label)} ${uiState.score}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(14.dp))

            TwinToggleRow(
                title = stringResource(R.string.settings_mute),
                checked = settings.masterMute,
                onCheckedChange = onToggleMute
            )
            TwinToggleRow(
                title = stringResource(R.string.settings_haptics),
                checked = settings.hapticIntensity != HapticIntensity.OFF,
                onCheckedChange = onToggleHaptics
            )
            TwinSliderRow(
                title = stringResource(R.string.settings_sensitivity),
                valueLabel = { v -> "%.2fx".format(v) },
                value = settings.sensitivity,
                valueRange = 0.6f..2.0f,
                onValueChangeFinished = onSensitivityChanged
            )

            Spacer(Modifier.height(14.dp))
            TwinButton(
                text = stringResource(R.string.btn_resume),
                onClick = onResume,
                testTag = "pause_resume_button"
            )
            Spacer(Modifier.height(10.dp))
            TwinButton(
                text = stringResource(R.string.btn_restart),
                onClick = onRestart,
                style = TwinButtonStyle.SECONDARY,
                testTag = "pause_restart_button"
            )
            Spacer(Modifier.height(10.dp))
            TwinButton(
                text = stringResource(R.string.btn_menu),
                onClick = onMenu,
                style = TwinButtonStyle.GHOST,
                testTag = "pause_menu_button"
            )
        }
    }
}

@Composable
fun GameOverOverlay(
    uiState: GameUiState,
    reducedMotion: Boolean,
    isAdFree: Boolean,
    onAgain: () -> Unit,
    onMenu: () -> Unit,
    onContinueAd: () -> Unit,
    onChallengeFriend: (Int) -> Unit = {},
    onRetryChallenge: (String) -> Unit = {},
    onRematchChallenge: (String) -> Unit = {},
    onRetryPendingChallengeSync: () -> Unit = {},
    onSendDirectBragChallenge: (uid: String, name: String, score: Int) -> Unit = { _, _, _ -> },
    onOpenPremium: () -> Unit = {},
    onDismissMilestoneUpsell: () -> Unit = {},
    hasPendingInvite: Boolean = false,
    challengeCreateInFlight: Boolean = false,
    challengeActionFeedback: String? = null,
    challengeActionError: String? = null,
    showAddChallengerPrompt: Boolean = false,
    challengerPromptName: String? = null,
    challengerPromptSent: Boolean = false,
    onAddChallengerFriend: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val summary = uiState.lastDeathSummary
    val result = uiState.runApplyResult
    val unlocked = uiState.buttonsUnlocked
    val displayScore by animateIntAsState(
        targetValue = uiState.score,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 420),
        label = "score_countup"
    )

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(colors.bg.copy(alpha = 0.72f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            TwinCard(modifier = Modifier.widthIn(max = 340.dp)) {
            val isMastered = uiState.endReason == EndReason.MASTERED || summary?.mastered == true
            val headline = when {
                isMastered -> stringResource(R.string.game_over_mastered)
                result?.newBest == true -> stringResource(R.string.game_over_new_best)
                else -> stringResource(R.string.game_over_crossed)
            }
            Text(
                text = if (isMastered) headline else headline.uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = if (isMastered || result?.newBest == true) colors.orbA else colors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("gameover_headline")
            )

            Text(
                text = displayScore.toString(),
                style = MaterialTheme.typography.displayLarge,
                color = colors.ink,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .semantics { liveRegion = LiveRegionMode.Assertive }
                    .testTag("gameover_score")
            )
            Text(
                text = stringResource(R.string.best_label, uiState.bestScore).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            if (isMastered && summary != null && summary.durationMs > 0L) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.game_over_time_taken, WeekClock.formatDurationMs(summary.durationMs)),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.orbB,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("gameover_mastered_time")
                )
            }

            if (result != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    TwinChip(
                        text = stringResource(R.string.game_over_coins_earned, result.coinsAwarded),
                        containerColor = colors.laneA
                    )
                    if (summary != null && summary.maxSync >= 1) {
                        TwinChip(
                            text = stringResource(R.string.game_over_max_sync, summary.maxSync),
                            containerColor = colors.laneB
                        )
                    }
                }
            }

            if (hasPendingInvite) {
                Spacer(Modifier.height(8.dp))
                TwinChip(
                    text = stringResource(R.string.invite_waiting_chip),
                    containerColor = colors.laneB,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clickable(enabled = unlocked, onClick = onMenu)
                        .testTag("gameover_invite_waiting_chip")
                )
            }

            val rankAfter = uiState.worldRankAfterRun
            if (rankAfter != null || uiState.savedOfflineForSync) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (rankAfter != null) {
                        TwinChip(
                            text = stringResource(R.string.gameover_rank_chip, rankAfter.rank),
                            containerColor = colors.laneB
                        )
                        val total = rankAfter.totalPlayers
                        val topPct = com.example.twin.platform.games.RankMath.topPercent(rankAfter.rank, total)
                        if (total != null && topPct != null) {
                            Text(
                                text = stringResource(
                                    R.string.lb_of_total_top_pct,
                                    java.text.NumberFormat.getIntegerInstance().format(total),
                                    topPct
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted,
                                modifier = Modifier.testTag("gameover_rank_percent")
                            )
                        }
                        val delta = uiState.rankDeltaPlaces
                        if (delta != null && delta > 0L) {
                            Text(
                                text = stringResource(R.string.gameover_rank_up, delta),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.orbA
                            )
                        } else {
                            val pts = uiState.pointsToNextRank
                            val nextRank = uiState.nextRankNumber
                            if (pts != null && nextRank != null) {
                                Text(
                                    text = stringResource(R.string.gameover_next_rank, pts, nextRank),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted
                                )
                            }
                        }
                    } else if (uiState.savedOfflineForSync) {
                        TwinChip(
                            text = stringResource(R.string.lb_saved_offline),
                            containerColor = colors.bg
                        )
                    }
                }
            }

            val chOut = uiState.challengeOutcome
            if (chOut != null) {
                Spacer(Modifier.height(10.dp))
                val chBanner = when {
                    chOut.won -> stringResource(
                        R.string.challenge_result_win,
                        chOut.scoreAchieved,
                        chOut.opponentName,
                        chOut.targetScore
                    )
                    chOut.attemptsLeft > 0 -> stringResource(
                        R.string.challenge_result_short,
                        (chOut.targetScore - chOut.scoreAchieved + 1).coerceAtLeast(1),
                        chOut.attemptsLeft
                    )
                    else -> stringResource(
                        R.string.challenge_result_lost,
                        chOut.scoreAchieved,
                        chOut.opponentName,
                        chOut.targetScore
                    )
                }
                TwinChip(
                    text = chBanner,
                    containerColor = if (chOut.won) colors.laneA else colors.laneB,
                    modifier = Modifier.testTag("gameover_challenge_result")
                )
                if (chOut.rivalSlayerJustUnlocked) {
                    Spacer(Modifier.height(6.dp))
                    TwinChip(
                        text = stringResource(R.string.rival_slayer_unlocked),
                        containerColor = colors.orbA,
                        textColor = Color.White,
                        modifier = Modifier.testTag("gameover_rival_slayer_unlocked")
                    )
                }
                if (showAddChallengerPrompt && challengerPromptName != null) {
                    Spacer(Modifier.height(6.dp))
                    if (challengerPromptSent) {
                        Text(
                            text = stringResource(R.string.friend_request_sent, challengerPromptName),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.orbB,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gameover_add_challenger_sent")
                        )
                    } else {
                        TwinButton(
                            text = stringResource(R.string.challenge_add_challenger_prompt, challengerPromptName),
                            onClick = onAddChallengerFriend,
                            style = TwinButtonStyle.GHOST,
                            enabled = unlocked,
                            minHeight = 48.dp,
                            testTag = "gameover_add_challenger_button"
                        )
                    }
                }
            } else if (uiState.challengeRecordFailed) {
                Spacer(Modifier.height(10.dp))
                TwinChip(
                    text = stringResource(R.string.challenge_sync_failed),
                    containerColor = colors.laneB,
                    modifier = Modifier.testTag("gameover_challenge_sync_failed")
                )
            }

            uiState.passedSquadRival?.let { rival ->
                Spacer(Modifier.height(6.dp))
                val bannerText = if (rival.isFriend && rival.squadName == "Friends") {
                    stringResource(
                        R.string.gameover_passed_friend_rival,
                        rival.passedName,
                        rival.passedScore
                    )
                } else {
                    stringResource(
                        R.string.gameover_passed_squad_rival,
                        rival.passedName,
                        rival.placesGained,
                        rival.squadName
                    )
                }
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("gameover_passed_squad_rival")
                )
                if (rival.isFriend &&
                    rival.passedUid != null &&
                    chOut == null &&
                    !uiState.challengeRecordFailed &&
                    uiState.score >= com.example.twin.domain.social.SocialConfig.CHALLENGE_MIN_SCORE
                ) {
                    Spacer(Modifier.height(6.dp))
                    TwinButton(
                        text = stringResource(R.string.gameover_brag_challenge_btn, rival.passedName, uiState.score),
                        onClick = { onSendDirectBragChallenge(rival.passedUid, rival.passedName, uiState.score) },
                        style = TwinButtonStyle.SECONDARY,
                        enabled = unlocked && !challengeCreateInFlight,
                        testTag = "gameover_brag_challenge_button"
                    )
                }
            }

            if (summary != null) {
                Spacer(Modifier.height(10.dp))
                if (isMastered) {
                    Text(
                        text = "${stringResource(R.string.game_over_near_misses, summary.nearMisses)} · ${stringResource(R.string.game_over_perfects, summary.perfects)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DeathMapMini(
                            deathLane = summary.deathLane,
                            deathX = summary.deathX,
                            modifier = Modifier.size(width = 64.dp, height = 84.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stringResource(R.string.game_over_near_misses, summary.nearMisses)} · ${stringResource(R.string.game_over_perfects, summary.perfects)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink
                            )
                            if (uiState.deathHint.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = uiState.deathHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.muted
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.showFirstDeathTip) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tip: Watch one orb cleanly — its twin mirrors across the center line.",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(14.dp))

            if (chOut == null && uiState.challengeRecordFailed) {
                TwinButton(
                    text = stringResource(R.string.challenge_retry_sync_btn),
                    onClick = onRetryPendingChallengeSync,
                    enabled = unlocked && !uiState.challengeRetryInFlight,
                    testTag = "gameover_challenge_retry_sync"
                )
                Spacer(Modifier.height(8.dp))
            } else if (chOut != null && !chOut.won && chOut.attemptsLeft > 0) {
                TwinButton(
                    text = "Try Challenge Again (${chOut.attemptsLeft} left)",
                    onClick = { onRetryChallenge(chOut.challengeId) },
                    enabled = unlocked,
                    testTag = "gameover_retry_challenge_button"
                )
                Spacer(Modifier.height(8.dp))
            } else if (chOut != null && (chOut.won || chOut.attemptsLeft == 0)) {
                TwinButton(
                    text = stringResource(R.string.challenge_rematch),
                    onClick = { onRematchChallenge(chOut.challengeId) },
                    enabled = unlocked,
                    style = TwinButtonStyle.SECONDARY,
                    testTag = "gameover_rematch_button"
                )
                Spacer(Modifier.height(8.dp))
            }

            TwinButton(
                text = stringResource(R.string.btn_again),
                onClick = onAgain,
                enabled = unlocked,
                style = if (chOut != null && !chOut.won && chOut.attemptsLeft > 0) TwinButtonStyle.SECONDARY else TwinButtonStyle.PRIMARY,
                testTag = "gameover_again_button"
            )

            if (uiState.continueAvailable) {
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(if (isAdFree) R.string.btn_continue_free else R.string.btn_continue_ad),
                    onClick = onContinueAd,
                    style = TwinButtonStyle.SECONDARY,
                    enabled = unlocked,
                    testTag = "gameover_continue_button"
                )
            }

            if (uiState.score >= com.example.twin.domain.social.SocialConfig.CHALLENGE_MIN_SCORE &&
                chOut == null &&
                !uiState.challengeRecordFailed
            ) {
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.challenge_btn_friend),
                    onClick = { onChallengeFriend(uiState.score) },
                    style = TwinButtonStyle.SECONDARY,
                    enabled = unlocked && !challengeCreateInFlight,
                    testTag = "gameover_challenge_friend_button"
                )
            }

            if (challengeActionFeedback != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = challengeActionFeedback,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("gameover_challenge_feedback")
                )
            }

            if (challengeActionError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = challengeActionError,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbA,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("gameover_challenge_error")
                )
            }

            if (uiState.rewardedUnavailable) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.ad_rewarded_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().testTag("gameover_reward_status")
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TwinButton(
                    text = stringResource(R.string.btn_menu),
                    onClick = onMenu,
                    style = TwinButtonStyle.GHOST,
                    enabled = unlocked,
                    modifier = Modifier.weight(1f),
                    testTag = "gameover_menu_button"
                )
                TwinButton(
                    text = stringResource(R.string.btn_share),
                    onClick = {
                        val shareText = context.getString(R.string.share_message, uiState.score)
                        val title = context.getString(R.string.share_chooser_title)
                        ShareCardLauncher.share(
                            context = context,
                            spec = ShareCardSpec.ScoreCard(
                                score = uiState.score,
                                bestScore = maxOf(uiState.bestScore, uiState.score)
                            ),
                            message = shareText,
                            chooserTitle = title
                        )
                    },
                    style = TwinButtonStyle.GHOST,
                    enabled = unlocked,
                    modifier = Modifier.weight(1f),
                    testTag = "gameover_share_button"
                )
            }

            if (!isAdFree && uiState.showGameOverUpsell) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.premium_upsell_gameover),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = unlocked, onClick = onOpenPremium)
                        .padding(vertical = 8.dp)
                        .testTag("gameover_adfree_link")
                )
            }
            }
        }
    }

    if (!isAdFree && uiState.showMilestoneUpsellCard) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg.copy(alpha = 0.85f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(24.dp)
                .testTag("gameover_milestone_upsell_card"),
            contentAlignment = Alignment.Center
        ) {
            TwinCard(modifier = Modifier.widthIn(max = 320.dp)) {
                Text(
                    text = stringResource(R.string.premium_title).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.premium_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                TwinButton(
                    text = stringResource(R.string.settings_remove_ads),
                    onClick = onOpenPremium,
                    testTag = "milestone_upsell_go_button"
                )
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.premium_not_now),
                    onClick = onDismissMilestoneUpsell,
                    style = TwinButtonStyle.GHOST,
                    testTag = "milestone_upsell_dismiss_button"
                )
            }
        }
    }
}

@Composable
fun DeathMapMini(
    deathLane: Int,
    deathX: Double,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .border(2.dp, colors.ink, RoundedCornerShape(10.dp))
    ) {
        drawRect(colors.laneA, Offset.Zero, Size(size.width / 2f, size.height))
        drawRect(colors.laneB, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
        drawLine(colors.ink, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), strokeWidth = 2f)

        val normX = (deathX / Config.W).toFloat().coerceIn(0.06f, 0.94f)
        val markerY = size.height * 0.85f
        val marker = Offset(size.width * normX, markerY)
        val orbColor = if (deathLane == 0) colors.orbA else colors.orbB
        drawCircle(orbColor, radius = 6.dp.toPx(), center = marker)
        drawCircle(colors.ink, radius = 6.dp.toPx(), center = marker, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
fun ReadyOverlay(
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        TwinCard(modifier = Modifier.widthIn(max = 300.dp)) {
            Text(
                text = stringResource(R.string.app_name).uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.touch_to_start),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            TwinButton(
                text = stringResource(R.string.btn_start),
                onClick = onStart,
                testTag = "ready_start_button"
            )
        }
    }
}
