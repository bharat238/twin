package com.example.twin.ui.screens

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinTokens
import kotlinx.coroutines.delay
import kotlin.math.sin

@Composable
fun MenuScreen(
    container: AppContainer,
    profile: PlayerProfile,
    settings: GameSettings,
    bestClassic: Int,
    onPlayClassic: () -> Unit,
    onOpenDaily: () -> Unit,
    onOpenModes: () -> Unit,
    onOpenSkins: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenTrail: () -> Unit,
    onOpenAchievements: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenLeaderboards: () -> Unit,
    onOpenShop: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHowTo: () -> Unit,
    onExitApp: () -> Unit
) {
    val colors = LocalTwinColors.current
    var showExitConfirm by remember { mutableStateOf(false) }
    var isStarted by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { isStarted = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isStarted = false }

    var countdownSec by remember {
        mutableLongStateOf(DailySchedule.secondsUntilUtcMidnight(container.trustedClock.nowUtcMs()))
    }

    LaunchedEffect(isStarted) {
        if (!isStarted) return@LaunchedEffect
        countdownSec = DailySchedule.secondsUntilUtcMidnight(container.trustedClock.nowUtcMs())
        while (true) {
            delay(1000L)
            countdownSec = DailySchedule.secondsUntilUtcMidnight(container.trustedClock.nowUtcMs())
        }
    }

    BackHandler {
        showExitConfirm = true
    }

    val todayKey = remember(countdownSec / 60L) {
        DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
    }
    val dailyMod = remember(todayKey) { DailySchedule.modifierForDay(todayKey) }
    val equippedTitle = CosmeticCatalog.byId(profile.equippedTitleId)?.name ?: "Split Thumb"

    val phase = if (isStarted && !settings.reducedMotion) {
        val anim = rememberInfiniteTransition(label = "menu_bg")
        val animatedPhase by anim.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(tween(4500, easing = LinearEasing), RepeatMode.Restart),
            label = "orb_drift"
        )
        animatedPhase
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        // Subtle dual-lane drifting background
        if (!settings.reducedMotion) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(colors.laneA.copy(alpha = 0.42f), Offset.Zero, Size(size.width / 2f, size.height))
                drawRect(colors.laneB.copy(alpha = 0.42f), Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                drawLine(colors.ink.copy(alpha = 0.14f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 3f)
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
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header row: Brand + Coins + Best
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name).uppercase(),
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = equippedTitle.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TwinChip(
                            text = stringResource(R.string.coins_label, profile.coins),
                            containerColor = colors.laneA
                        )
                        TwinChip(
                            text = stringResource(R.string.best_label, bestClassic),
                            containerColor = colors.laneB
                        )
                    }
                }

                // Primary hero card with Play Classic CTA visible above fold
                TwinCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OrbPairBadge()
                        Text(
                            text = stringResource(R.string.tagline),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    TwinButton(
                        text = stringResource(R.string.menu_play_classic),
                        onClick = {
                            container.audioEngine.playUiTap()
                            onPlayClassic()
                        },
                        testTag = "menu_play_classic_button"
                    )
                }

                // Daily Challenge card
                val hrs = countdownSec / 3600L
                val mins = (countdownSec % 3600L) / 60L
                TwinCard(containerColor = colors.laneB.copy(alpha = if (colors.isDark) 0.55f else 0.72f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.menu_daily_title).uppercase(),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.ink
                            )
                            Text(
                                text = stringResource(R.string.daily_modifier, dailyMod.id),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink.copy(alpha = 0.8f)
                            )
                            Text(
                                text = stringResource(R.string.menu_daily_reset, "%02dh %02dm".format(hrs, mins)),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }
                        TwinButton(
                            text = stringResource(R.string.btn_play),
                            onClick = {
                                container.audioEngine.playUiTap()
                                onOpenDaily()
                            },
                            style = TwinButtonStyle.SECONDARY,
                            modifier = Modifier.widthIn(min = 104.dp, max = 120.dp),
                            testTag = "menu_daily_button"
                        )
                    }
                }

                // Tile navigation grid
                val tiles = listOf(
                    Triple(stringResource(R.string.menu_modes), Icons.Default.Gamepad, onOpenModes),
                    Triple(stringResource(R.string.menu_skins), Icons.Default.Palette, onOpenSkins),
                    Triple(stringResource(R.string.menu_missions), Icons.Default.Flag, onOpenMissions),
                    Triple(stringResource(R.string.menu_trail), Icons.Default.Route, onOpenTrail),
                    Triple(stringResource(R.string.menu_achievements), Icons.Default.EmojiEvents, onOpenAchievements),
                    Triple(stringResource(R.string.menu_stats), Icons.Default.BarChart, onOpenStats),
                    Triple(stringResource(R.string.menu_leaderboards), Icons.Default.Leaderboard, onOpenLeaderboards),
                    Triple(stringResource(R.string.menu_shop), Icons.Default.ShoppingBag, onOpenShop),
                    Triple(stringResource(R.string.menu_settings), Icons.Default.Settings, onOpenSettings),
                    Triple(stringResource(R.string.menu_how_to), Icons.AutoMirrored.Filled.HelpOutline, onOpenHowTo)
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    tiles.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { (label, icon, action) ->
                                MenuTile(
                                    label = label,
                                    icon = icon,
                                    onClick = {
                                        container.audioEngine.playUiTap()
                                        action()
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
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
private fun MenuTile(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .clip(shape)
            .background(colors.card)
            .border(2.5.dp, colors.ink, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("menu_tile_${label.lowercase().replace(' ', '_')}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = colors.orbA, modifier = Modifier.size(22.dp))
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
