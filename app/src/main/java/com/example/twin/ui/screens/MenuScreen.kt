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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.MyRank
import com.example.twin.ui.screens.menu.NextGoalStrip
import com.example.twin.ui.screens.menu.RankHero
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
    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = CosmeticCatalog.starterIds)

    var rivalPrompt by remember { mutableStateOf<RivalPromptInfo?>(null) }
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

    LaunchedEffect(socialProfile?.uid, profile.bestScore) {
        rivalPrompt = container.socialBackend.bestFriendRival(profile.bestScore)
    }

    BackHandler {
        showExitConfirm = true
    }

    val todayDate = remember { LocalDate.now() }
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
    val modules = remember(
        profile,
        unlockedIds,
        myRank,
        signedIn,
        settings,
        rankUpdating,
        rankOffline,
        rivalPrompt
    ) {
        val nowMs = System.currentTimeMillis()
        val liveRankAtMs = if (rankOffline && settings.cachedWorldRankUpdatedAtMs > 0L) {
            settings.cachedWorldRankUpdatedAtMs
        } else {
            nowMs
        }
        buildMenuModules(
            profile = profile,
            unlockedIds = unlockedIds,
            skins = CosmeticCatalog.orbs,
            myRank = myRank,
            signedIn = signedIn,
            streak = settings.toStreakSnapshot(todayEpochDay),
            now = nowMs,
            rankAtMs = liveRankAtMs,
            cachedRank = cachedRank,
            cachedRankAtMs = settings.cachedWorldRankUpdatedAtMs,
            rankUpdating = rankUpdating,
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
            container.playGamesManager.signInInteractive(activity)
            container.playGamesManager.syncLocalBestAndLoadRank(activity, profile.bestScore, forceRefresh = true)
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

                // Hide M2 first, then M1, never clip PLAY. Scroll only as last resort.
                val showM2 = estimatedTotalHeight >= 590.dp && fontScale <= 1.31f && gapAvailable >= 190.dp
                val showM1 = estimatedTotalHeight >= 520.dp && fontScale <= 1.35f && gapAvailable >= 110.dp
                val needsScrollFallback = maxHeight < scaledCenterHeight + 16.dp

                val centerBlock: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier
                            .widthIn(max = TwinTokens.MaxContentWidth)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TwinCard(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                OrbPairBadge(orbSize = 36.dp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.tagline),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.muted
                                )
                                Spacer(Modifier.height(14.dp))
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
                                if (adFreeState.source != AdFreeSource.LIFETIME) {
                                    Spacer(Modifier.height(4.dp))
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
                            MenuActionTile(
                                label = stringResource(R.string.menu_compete),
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
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = TwinTokens.ScreenPadding),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Region A: centered above PLAY card with equal weight to Region B
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(max = TwinTokens.MaxContentWidth)
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (showM1) {
                                RankHero(
                                    state = modules.rankHero,
                                    reducedMotion = settings.reducedMotion,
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

                        // Region B: centered below tiles with equal weight to Region A
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(max = TwinTokens.MaxContentWidth)
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (showM2 && modules.hasBottomModule) {
                                NextGoalStrip(
                                    state = modules,
                                    reducedMotion = settings.reducedMotion,
                                    onOpenSkins = {
                                        container.audioEngine.playUiTap()
                                        onOpenSkins()
                                    }
                                )
                            }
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
