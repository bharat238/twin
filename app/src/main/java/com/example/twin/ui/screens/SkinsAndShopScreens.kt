package com.example.twin.ui.screens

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.OrbSkin
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.SocialConfig
import com.example.twin.ui.theme.BoardPalettes
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.LockedBadge
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
fun SkinsScreen(
    container: AppContainer,
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = setOf("orb_classic"))
    val challengeWins by container.twinRepository.observeChallengeWins()
        .collectAsStateWithLifecycle(initialValue = 0)
    var confirmBuySkin by remember { mutableStateOf<OrbSkin?>(null) }
    var shortfallSkin by remember { mutableStateOf<OrbSkin?>(null) }
    var isStarted by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { isStarted = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isStarted = false }

    val previewPhaseState = if (isStarted) {
        val anim = rememberInfiniteTransition(label = "skins_preview")
        anim.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
            label = "preview"
        )
    } else {
        null
    }

    val previewPal = remember(profile.equippedOrbId, colors.isDark) {
        BoardPalettes.basePalette(profile.equippedOrbId, colors.isDark, colorBlindMode = false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(TwinTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(
                title = stringResource(R.string.skins_title),
                onBack = onBack,
                trailing = {
                    TwinChip(
                        text = stringResource(R.string.coins_label, profile.coins),
                        containerColor = colors.laneA
                    )
                }
            )

            TwinCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(2.dp, colors.ink, RoundedCornerShape(12.dp))
                ) {
                    drawRect(previewPal.laneA, Offset.Zero, Size(size.width / 2f, size.height))
                    drawRect(previewPal.laneB, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                    drawLine(previewPal.bar, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 4f)
                    val previewPhase = previewPhaseState?.value ?: 0f
                    val u = 0.5f + 0.35f * sin(previewPhase)
                    val ax = 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * u
                    val bx = size.width / 2f + 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * (1f - u)
                    val oy = size.height * 0.66f
                    drawCircle(previewPal.orbA, 12.dp.toPx(), Offset(ax, oy))
                    drawCircle(previewPal.bar, 12.dp.toPx(), Offset(ax, oy), style = Stroke(3f))
                    drawCircle(previewPal.orbB, 12.dp.toPx(), Offset(bx, oy))
                    drawCircle(previewPal.bar, 12.dp.toPx(), Offset(bx, oy), style = Stroke(3f))
                }
            }

            shortfallSkin?.let { locked ->
                val need = (locked.costCoins - profile.coins).coerceAtLeast(1)
                TwinCard(containerColor = colors.laneB) {
                    Text(
                        text = "${locked.name.uppercase()} · ${stringResource(R.string.skins_need_more_coins, need)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                        modifier = Modifier.testTag("skins_shortfall_banner")
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.skins_earn_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val cols = if (maxWidth < 330.dp) 2 else 3
                val rows = CosmeticCatalog.orbs.chunked(cols)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { skin ->
                                val owned = skin.id in unlockedIds
                                val equipped = skin.id == profile.equippedOrbId
                                val canAfford = profile.coins >= skin.costCoins
                                OrbSkinGridCard(
                                    skin = skin,
                                    owned = owned,
                                    equipped = equipped,
                                    canAfford = canAfford,
                                    onTap = {
                                        container.audioEngine.playUiTap()
                                        if (owned) {
                                            shortfallSkin = null
                                            if (!equipped) {
                                                scope.launch { container.twinRepository.equipOrbSkin(skin.id) }
                                            }
                                        } else if (canAfford) {
                                            shortfallSkin = null
                                            confirmBuySkin = skin
                                        } else {
                                            shortfallSkin = skin
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(cols - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            val rivalSkin = CosmeticCatalog.rivalSlayerReward
            val rivalUnlocked = rivalSkin.id in unlockedIds
            val rivalEquipped = profile.equippedOrbId == rivalSkin.id
            TwinCard(
                containerColor = if (rivalEquipped) colors.laneA else colors.card,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = rivalUnlocked && !rivalEquipped) {
                        container.audioEngine.playUiTap()
                        scope.launch { container.twinRepository.equipOrbSkin(rivalSkin.id) }
                    }
                    .testTag("skin_card_${rivalSkin.id}")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Canvas(modifier = Modifier.size(width = 50.dp, height = 28.dp)) {
                        val r = 10.dp.toPx()
                        drawCircle(Color(rivalSkin.primaryHex), r, Offset(15.dp.toPx(), size.height / 2f))
                        drawCircle(colors.ink, r, Offset(15.dp.toPx(), size.height / 2f), style = Stroke(2.dp.toPx()))
                        drawCircle(Color(rivalSkin.secondaryHex), r, Offset(35.dp.toPx(), size.height / 2f))
                        drawCircle(colors.ink, r, Offset(35.dp.toPx(), size.height / 2f), style = Stroke(2.dp.toPx()))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.rival_slayer_title).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink
                        )
                        Text(
                            text = stringResource(
                                R.string.rival_slayer_unlock_req,
                                challengeWins.coerceAtMost(SocialConfig.CHALLENGE_WIN_MILESTONE)
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    if (!rivalUnlocked) {
                        LockedBadge(text = "${challengeWins.coerceAtMost(SocialConfig.CHALLENGE_WIN_MILESTONE)}/${SocialConfig.CHALLENGE_WIN_MILESTONE}")
                    } else {
                        TwinChip(
                            text = if (rivalEquipped) {
                                stringResource(R.string.btn_equipped)
                            } else {
                                stringResource(R.string.btn_equip)
                            },
                            containerColor = if (rivalEquipped) colors.orbA else colors.laneB,
                            textColor = if (rivalEquipped) Color.White else colors.ink
                        )
                    }
                }
            }
        }
    }

    confirmBuySkin?.let { target ->
        TwinConfirmDialog(
            title = "Unlock ${target.name}?",
            body = "Buy and equip ${target.name} for ${target.costCoins} coins?",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                confirmBuySkin = null
                scope.launch {
                    if (container.twinRepository.purchaseOrbSkin(target.id)) {
                        container.audioEngine.playUnlock()
                    }
                }
            },
            onDismiss = { confirmBuySkin = null }
        )
    }
}

@Composable
private fun OrbSkinGridCard(
    skin: OrbSkin,
    owned: Boolean,
    equipped: Boolean,
    canAfford: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(16.dp)
    val bg = when {
        equipped -> colors.laneA
        owned -> colors.card
        else -> colors.card.copy(alpha = 0.86f)
    }
    val borderWidth = if (equipped) 3.dp else 2.dp
    val statusText = when {
        equipped -> stringResource(R.string.btn_equipped).uppercase()
        owned -> stringResource(R.string.btn_equip).uppercase()
        else -> stringResource(R.string.btn_buy_coins, skin.costCoins).uppercase()
    }

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 128.dp)
            .clip(shape)
            .background(bg)
            .border(borderWidth, if (equipped) colors.ink else colors.ink.copy(alpha = 0.72f), shape)
            .clickable(onClick = onTap)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .alpha(if (!owned && !canAfford) 0.72f else 1f)
            .testTag("skin_card_${skin.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Canvas(modifier = Modifier.size(width = 50.dp, height = 28.dp)) {
            val r = 10.dp.toPx()
            drawCircle(Color(skin.primaryHex), r, Offset(15.dp.toPx(), size.height / 2f))
            drawCircle(colors.ink, r, Offset(15.dp.toPx(), size.height / 2f), style = Stroke(2.dp.toPx()))
            drawCircle(Color(skin.secondaryHex), r, Offset(35.dp.toPx(), size.height / 2f))
            drawCircle(colors.ink, r, Offset(35.dp.toPx(), size.height / 2f), style = Stroke(2.dp.toPx()))
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = skin.name,
                style = MaterialTheme.typography.labelLarge,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (skin.colorBlindSafe) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "CB SAFE",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(
                    when {
                        equipped -> colors.orbA
                        owned -> colors.laneB
                        canAfford -> colors.orbB
                        else -> colors.bg
                    }
                )
                .border(1.5.dp, colors.ink, RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (equipped || (!owned && canAfford)) Color.White else colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
