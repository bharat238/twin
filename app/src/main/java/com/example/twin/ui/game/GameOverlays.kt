package com.example.twin.ui.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudStyle
import com.example.twin.engine.Config
import com.example.twin.engine.GameMode
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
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
        // Score HUD (Divider / Top / Minimal)
        val scoreText = if (uiState.mode == GameMode.ZEN) {
            val m = uiState.zenElapsedSec / 60
            val s = uiState.zenElapsedSec % 60
            "%d:%02d".format(m, s)
        } else {
            uiState.score.toString()
        }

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
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = scoreText,
                            style = MaterialTheme.typography.displayLarge.copy(fontSize = (40f * hudScale).sp),
                            color = colors.ink,
                            modifier = Modifier.testTag("hud_score")
                        )
                        if (settings.hudStyle != HudStyle.MINIMAL && uiState.mode != GameMode.ZEN && uiState.mode != GameMode.TUTORIAL) {
                            Text(
                                text = stringResource(R.string.best_label, uiState.bestScore).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }
                    }
                }

                // Sync pips (F1)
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

        // Pause button placed opposite dominant hand
        val pauseAlign = if (settings.leftHanded) Alignment.TopStart else Alignment.TopEnd
        if (uiState.mode != GameMode.TUTORIAL) {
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
        }

        // Zone change banner
        AnimatedVisibility(
            visible = uiState.zoneBannerVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp)
        ) {
            TwinChip(text = stringResource(R.string.zone_label, uiState.zoneName))
        }

        // Achievement unlock toast (live region for TalkBack)
        AnimatedVisibility(
            visible = uiState.achievementToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 136.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
        ) {
            TwinChip(
                text = uiState.achievementToast.orEmpty(),
                containerColor = colors.orbB,
                textColor = Color.White
            )
        }

        // Optional Debug Performance Overlay (Section 12)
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
    onToggleGhost: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.72f))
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
                text = "${uiState.mode.name} · ${stringResource(R.string.score_label)} ${uiState.score}",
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
            TwinToggleRow(
                title = stringResource(R.string.settings_show_ghost),
                checked = settings.showGhost,
                onCheckedChange = onToggleGhost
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
    onAgain: () -> Unit,
    onRetrySeed: () -> Unit,
    onMenu: () -> Unit,
    onShare: () -> Unit,
    onContinueAd: () -> Unit,
    onDoubleCoinsAd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val summary = uiState.lastDeathSummary
    val result = uiState.runApplyResult
    val unlocked = uiState.buttonsUnlocked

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
        TwinCard(modifier = Modifier.widthIn(max = 340.dp)) {
            val headline = if (result?.newBest == true) {
                stringResource(R.string.game_over_new_best)
            } else {
                stringResource(R.string.game_over_crossed)
            }
            Text(
                text = headline.uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = if (result?.newBest == true) colors.orbA else colors.ink,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Text(
                text = uiState.score.toString(),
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

            if (result != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    val coinsShown = if (uiState.doubleCoinsClaimed) {
                        result.coinBreakdown.totalAwarded * 2
                    } else {
                        result.coinBreakdown.totalAwarded
                    }
                    TwinChip(
                        text = stringResource(R.string.game_over_coins_earned, coinsShown),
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

            if (summary != null) {
                Spacer(Modifier.height(10.dp))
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
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = uiState.deathHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Primary CTA in thumb zone
            TwinButton(
                text = stringResource(R.string.btn_again),
                onClick = onAgain,
                enabled = unlocked,
                testTag = "gameover_again_button"
            )

            if (uiState.mode != GameMode.DAILY && uiState.mode != GameMode.PRACTICE_SEED) {
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.btn_retry_seed),
                    onClick = onRetrySeed,
                    style = TwinButtonStyle.SECONDARY,
                    enabled = unlocked,
                    testTag = "gameover_retry_seed_button"
                )
            }

            if (uiState.continueAvailable) {
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.btn_continue_ad),
                    onClick = onContinueAd,
                    style = TwinButtonStyle.SECONDARY,
                    enabled = unlocked,
                    testTag = "gameover_continue_button"
                )
            }

            if (uiState.doubleCoinsAvailable && !uiState.doubleCoinsClaimed) {
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.btn_double_coins_ad),
                    onClick = onDoubleCoinsAd,
                    style = TwinButtonStyle.GHOST,
                    enabled = unlocked
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TwinButton(
                    text = stringResource(R.string.btn_share),
                    onClick = onShare,
                    style = TwinButtonStyle.GHOST,
                    enabled = unlocked,
                    modifier = Modifier.weight(1f),
                    testTag = "gameover_share_button"
                )
                TwinButton(
                    text = stringResource(R.string.btn_menu),
                    onClick = onMenu,
                    style = TwinButtonStyle.GHOST,
                    enabled = unlocked,
                    modifier = Modifier.weight(1f),
                    testTag = "gameover_menu_button"
                )
            }
        }
    }
}

/**
 * Tiny death map showing where on the board the run ended (F4).
 */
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
    mode: GameMode,
    modifierName: String?,
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onStart
            )
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        TwinCard(modifier = Modifier.widthIn(max = 300.dp)) {
            Text(
                text = mode.name.replace('_', ' '),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            if (modifierName != null) {
                Spacer(Modifier.height(4.dp))
                TwinChip(
                    text = modifierName,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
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
