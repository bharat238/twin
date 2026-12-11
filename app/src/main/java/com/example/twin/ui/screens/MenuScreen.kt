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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.games.GamesIds
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinTokens
import kotlinx.coroutines.launch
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
    onExitApp: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val signedIn by container.playGamesManager.signedIn.collectAsStateWithLifecycle()
    val myRank by container.playGamesManager.myRank.collectAsStateWithLifecycle()
    val rankUpdating by container.playGamesManager.rankUpdating.collectAsStateWithLifecycle()
    val rankOffline by container.playGamesManager.rankOffline.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()

    var showExitConfirm by remember { mutableStateOf(false) }
    var isStarted by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { isStarted = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isStarted = false }

    LaunchedEffect(Unit) {
        container.playGamesManager.refreshSignIn(activity)
    }

    LaunchedEffect(signedIn, profile.bestScore) {
        container.playGamesManager.syncLocalBestAndLoadRank(activity, profile.bestScore)
    }

    BackHandler {
        showExitConfirm = true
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
            Row(
                modifier = Modifier
                    .widthIn(max = TwinTokens.MaxContentWidth)
                    .fillMaxWidth()
                    .padding(horizontal = TwinTokens.ScreenPadding, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.app_name).uppercase(),
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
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

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(horizontal = TwinTokens.ScreenPadding, vertical = TwinTokens.ScreenPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = TwinTokens.MaxContentWidth)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        TwinCard {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                OrbPairBadge(orbSize = 36.dp)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.tagline),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.muted
                                )
                                Spacer(Modifier.height(18.dp))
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
                                val rank = myRank
                                val isStaleMismatch = rank != null && profile.bestScore.toLong() > rank.score
                                if (rankUpdating || (signedIn && isStaleMismatch && !rankOffline)) {
                                    Spacer(Modifier.height(12.dp))
                                    Box(modifier = Modifier.testTag("menu_rank_updating")) {
                                        TwinChip(
                                            text = stringResource(R.string.lb_rank_updating),
                                            containerColor = colors.laneB
                                        )
                                    }
                                } else if (rank != null) {
                                    Spacer(Modifier.height(12.dp))
                                    val total = rank.totalPlayers
                                    val pct = if (total != null && total >= rank.rank) {
                                        com.example.twin.platform.games.RankMath.topPercent(rank.rank, total)
                                    } else null
                                    TwinChip(
                                        text = if (pct != null) {
                                            stringResource(R.string.lb_world_rank_pct, rank.rank, pct)
                                        } else {
                                            stringResource(R.string.lb_world_rank, rank.rank)
                                        },
                                        containerColor = colors.laneB
                                    )
                                    if (rankOffline) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = stringResource(R.string.lb_rank_offline),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.testTag("menu_rank_offline")
                                        )
                                    }
                                }
                                if (adFreeState.source != AdFreeSource.LIFETIME) {
                                    Spacer(Modifier.height(6.dp))
                                    val chipLabel = if (adFreeState.source == AdFreeSource.MONTHLY) {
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
                        }

                        if (!signedIn && !settings.playGamesAutoSignInDeclined && GamesIds.isConfigured()) {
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
                                    onClick = {
                                        scope.launch {
                                            container.playGamesManager.signInInteractive(activity)
                                            container.playGamesManager.loadMyRank(activity, forceRefresh = true)
                                        }
                                    },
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
                            MenuActionTile(
                                label = stringResource(R.string.menu_ranking),
                                icon = Icons.Default.Leaderboard,
                                onClick = {
                                    container.audioEngine.playUiTap()
                                    onOpenRanking()
                                },
                                testTag = "menu_ranking_button",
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
            }
        }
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
}

@Composable
private fun MenuActionTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 76.dp)
            .clip(shape)
            .background(colors.card)
            .border(2.5.dp, colors.ink, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = colors.orbA, modifier = Modifier.size(24.dp))
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
