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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.OrbSkin
import com.example.twin.domain.model.OrbTrailStyle
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.SocialConfig
import com.example.twin.ui.theme.BoardPalettes
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.LockedBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinSliderRow
import com.example.twin.ui.theme.TwinToggleRow
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch
import kotlin.math.sin

private data class QuickColorCombo(
    val label: String,
    val orbAHex: Long,
    val orbBHex: Long,
    val rainbow: Boolean = false
)

private val QUICK_COLOR_COMBOS = listOf(
    QuickColorCombo("B & W", 0xFF101319, 0xFFF8FAFC, rainbow = false),
    QuickColorCombo("VIBGYOR", 0xFF8F00FF, 0xFFFF6D00, rainbow = true),
    QuickColorCombo("NEON", 0xFFFF00A8, 0xFF00F0FF, rainbow = false),
    QuickColorCombo("SUNSET", 0xFFFF4D6D, 0xFFFFBE0B, rainbow = false),
    QuickColorCombo("AURORA", 0xFF00E5A3, 0xFF7B2CBF, rainbow = false),
    QuickColorCombo("ICE/FIRE", 0xFFFF3B1F, 0xFF00D4FF, rainbow = false)
)

@Composable
fun SkinsScreen(
    container: AppContainer,
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val unlockedIds by container.twinRepository.observeUnlockedIds()
        .collectAsStateWithLifecycle(initialValue = CosmeticCatalog.starterIds)
    val challengeWins by container.twinRepository.observeChallengeWins()
        .collectAsStateWithLifecycle(initialValue = 0)
    val settings by container.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = GameSettings())
    var confirmBuySkin by remember { mutableStateOf<OrbSkin?>(null) }
    var shortfallSkin by remember { mutableStateOf<OrbSkin?>(null) }
    var studioExpanded by rememberSaveable { mutableStateOf(false) }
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

    val equippedSkin = remember(profile.equippedOrbId) {
        CosmeticCatalog.byId(profile.equippedOrbId) ?: CosmeticCatalog.orbs.first()
    }
    val previewPal = remember(
        profile.equippedOrbId,
        colors.isDark,
        settings.customSkinEnabled,
        settings.customOrbAHex,
        settings.customOrbBHex
    ) {
        BoardPalettes.basePalette(
            orbId = profile.equippedOrbId,
            darkTheme = colors.isDark,
            colorBlindMode = false,
            customEnabled = settings.customSkinEnabled,
            customOrbAHex = settings.customOrbAHex,
            customOrbBHex = settings.customOrbBHex
        )
    }
    val previewRainbow = remember(settings.customSkinEnabled, settings.customRainbowMode, equippedSkin) {
        (settings.customSkinEnabled && settings.customRainbowMode) ||
            (!settings.customSkinEnabled && equippedSkin.isRainbow)
    }
    val previewMultiHexes = remember(settings.customSkinEnabled, settings.customRainbowMode, equippedSkin) {
        when {
            settings.customSkinEnabled && settings.customRainbowMode -> CosmeticCatalog.vibgyorHexes
            !settings.customSkinEnabled && equippedSkin.paletteColors.size >= 3 -> equippedSkin.paletteColors
            else -> emptyList()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val contentMaxW = (maxWidth - TwinTokens.ScreenPadding * 2).coerceAtMost(TwinTokens.MaxContentWidth)
        val cols = if (contentMaxW < 330.dp) 2 else 3
        val rows = remember(cols) { CosmeticCatalog.orbs.chunked(cols) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("skins_list"),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            item(key = "skins_topbar", contentType = "topbar") {
                Box(modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()) {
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
                }
            }

            item(key = "skins_preview_canvas", contentType = "preview") {
                TwinCard(
                    modifier = Modifier
                        .widthIn(max = TwinTokens.MaxContentWidth)
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(108.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(2.dp, colors.ink, RoundedCornerShape(12.dp))
                    ) {
                        drawRect(previewPal.laneA, Offset.Zero, Size(size.width / 2f, size.height))
                        drawRect(previewPal.laneB, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                        drawLine(previewPal.bar, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 4f)
                        val previewPhase = previewPhaseState?.value ?: 0f
                        val spectrumPhase = (previewPhase / 6.28318f).coerceIn(0f, 1f)
                        val u = 0.5f + 0.35f * sin(previewPhase)
                        val ax = 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * u
                        val bx = size.width / 2f + 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * (1f - u)
                        val oy = size.height * 0.64f
                        val orbACol = if (previewRainbow) BoardPalettes.vibgyorColor(spectrumPhase) else previewPal.orbA
                        val orbBCol = if (previewRainbow) BoardPalettes.vibgyorColor(spectrumPhase + 0.5f) else previewPal.orbB

                        // Draw animated multi-color / VIBGYOR preview trail dots behind orbs
                        val trailDots = 5
                        for (t in trailDots downTo 1) {
                            val tf = t / trailDots.toFloat()
                            val alpha = 0.42f * (1f - tf * 0.72f)
                            val tu = 0.5f + 0.35f * sin(previewPhase - tf * 0.65f)
                            val tax = 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * tu
                            val tbx = size.width / 2f + 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * (1f - tu)
                            val toy = oy - t * 9.dp.toPx()
                            val tcA = if (previewMultiHexes.size >= 3) {
                                BoardPalettes.multiColorAt(previewMultiHexes, spectrumPhase + tf * 0.7f)
                            } else orbACol
                            val tcB = if (previewMultiHexes.size >= 3) {
                                BoardPalettes.multiColorAt(previewMultiHexes, spectrumPhase + 0.5f + tf * 0.7f)
                            } else orbBCol
                            drawCircle(tcA.copy(alpha = alpha), (11f - tf * 4f).dp.toPx(), Offset(tax, toy))
                            drawCircle(tcB.copy(alpha = alpha), (11f - tf * 4f).dp.toPx(), Offset(tbx, toy))
                        }

                        drawCircle(orbACol, 12.dp.toPx(), Offset(ax, oy))
                        drawCircle(previewPal.bar, 12.dp.toPx(), Offset(ax, oy), style = Stroke(3f))
                        drawCircle(orbBCol, 12.dp.toPx(), Offset(bx, oy))
                        drawCircle(previewPal.bar, 12.dp.toPx(), Offset(bx, oy), style = Stroke(3f))
                    }
                }
            }

            item(key = "skins_color_studio", contentType = "studio") {
                Box(
                    modifier = Modifier
                        .widthIn(max = TwinTokens.MaxContentWidth)
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    CustomColorStudioCard(
                        settings = settings,
                        equippedSkin = equippedSkin,
                        expanded = studioExpanded,
                        onToggleExpanded = { studioExpanded = !studioExpanded },
                        onUpdateSettings = { transform ->
                            scope.launch { container.settingsRepository.update(transform) }
                        },
                        onPlayTap = { container.audioEngine.playUiTap() }
                    )
                }
            }

            shortfallSkin?.let { locked ->
                item(key = "skins_shortfall", contentType = "banner") {
                    val need = (locked.costCoins - profile.coins).coerceAtLeast(1)
                    TwinCard(
                        containerColor = colors.laneB,
                        modifier = Modifier
                            .widthIn(max = TwinTokens.MaxContentWidth)
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    ) {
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
            }

            itemsIndexed(
                items = rows,
                key = { _, rowItems -> "skin_row_${rowItems.first().id}" },
                contentType = { _, _ -> "skin_row" }
            ) { rowIdx, rowItems ->
                Row(
                    modifier = Modifier
                        .widthIn(max = TwinTokens.MaxContentWidth)
                        .fillMaxWidth()
                        .padding(top = if (rowIdx == 0) 12.dp else 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { skin ->
                        val owned = skin.id in unlockedIds || skin.costCoins == 0
                        val equipped = !settings.customSkinEnabled && skin.id == profile.equippedOrbId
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
                                    scope.launch {
                                        container.settingsRepository.update {
                                            it.copy(customSkinEnabled = false)
                                        }
                                        if (skin.id != profile.equippedOrbId) {
                                            container.twinRepository.equipOrbSkin(skin.id)
                                            container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                                        }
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

            item(key = "rival_slayer", contentType = "rival_card") {
                val rivalSkin = CosmeticCatalog.rivalSlayerReward
                val rivalUnlocked = rivalSkin.id in unlockedIds
                val rivalEquipped = !settings.customSkinEnabled && profile.equippedOrbId == rivalSkin.id
                TwinCard(
                    containerColor = if (rivalEquipped) colors.laneA else colors.card,
                    modifier = Modifier
                        .widthIn(max = TwinTokens.MaxContentWidth)
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clickable(enabled = rivalUnlocked && !rivalEquipped) {
                            container.audioEngine.playUiTap()
                            scope.launch {
                                container.settingsRepository.update { it.copy(customSkinEnabled = false) }
                                container.twinRepository.equipOrbSkin(rivalSkin.id)
                                container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                            }
                        }
                        .testTag("skin_card_${rivalSkin.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SkinPreviewOrbPair(skin = rivalSkin, outlineColor = colors.ink)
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
                            val chipBg = if (rivalEquipped) colors.orbA else colors.laneB
                            TwinChip(
                                text = if (rivalEquipped) {
                                    stringResource(R.string.btn_equipped)
                                } else {
                                    stringResource(R.string.btn_equip)
                                },
                                containerColor = chipBg,
                                textColor = if (rivalEquipped) Color.White else colors.ink
                            )
                        }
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
                        container.settingsRepository.update { it.copy(customSkinEnabled = false) }
                        container.audioEngine.playUnlock()
                        container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                    }
                }
            },
            onDismiss = { confirmBuySkin = null }
        )
    }
}

@Composable
private fun CustomColorStudioCard(
    settings: GameSettings,
    equippedSkin: OrbSkin,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onUpdateSettings: ((GameSettings) -> GameSettings) -> Unit,
    onPlayTap: () -> Unit
) {
    val colors = LocalTwinColors.current

    TwinCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("skins_color_studio_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable {
                    onPlayTap()
                    onToggleExpanded()
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.skins_studio_title).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
                Text(
                    text = stringResource(R.string.skins_studio_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted
                )
            }
            TwinChip(
                text = if (expanded) "HIDE" else "CUSTOMIZE",
                containerColor = if (settings.customSkinEnabled) colors.orbB else colors.laneB,
                textColor = if (settings.customSkinEnabled) Color.White else colors.ink
            )
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            TwinToggleRow(
                title = stringResource(R.string.skins_studio_enable),
                checked = settings.customSkinEnabled,
                onCheckedChange = { enabled ->
                    onPlayTap()
                    onUpdateSettings { it.copy(customSkinEnabled = enabled) }
                },
                testTag = "skins_custom_toggle"
            )

            TwinToggleRow(
                title = stringResource(R.string.skins_studio_rainbow),
                subtitle = stringResource(R.string.skins_studio_rainbow_sub),
                checked = settings.customSkinEnabled && settings.customRainbowMode,
                onCheckedChange = { enabled ->
                    onPlayTap()
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = if (enabled) true else it.customSkinEnabled,
                            customRainbowMode = enabled
                        )
                    }
                },
                testTag = "skins_rainbow_toggle"
            )

            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.skins_studio_presets).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QUICK_COLOR_COMBOS.forEach { combo ->
                    val comboShape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(comboShape)
                            .background(colors.bg)
                            .border(2.dp, colors.ink, comboShape)
                            .clickable(role = Role.Button) {
                                onPlayTap()
                                onUpdateSettings {
                                    it.copy(
                                        customSkinEnabled = true,
                                        customOrbAHex = combo.orbAHex,
                                        customOrbBHex = combo.orbBHex,
                                        customRainbowMode = combo.rainbow
                                    )
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("skins_combo_${combo.label}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (combo.rainbow) {
                                            Brush.sweepGradient(CosmeticCatalog.vibgyorHexes.map { Color(it) })
                                        } else {
                                            Brush.linearGradient(listOf(Color(combo.orbAHex), Color(combo.orbBHex)))
                                        }
                                    )
                                    .border(1.dp, colors.ink, CircleShape)
                            )
                            Text(
                                text = combo.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.ink,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            ColorSwatchRow(
                label = stringResource(R.string.skins_studio_orb_a),
                selectedHex = settings.customOrbAHex,
                onSelectHex = { hex ->
                    onPlayTap()
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = true,
                            customRainbowMode = false,
                            customOrbAHex = hex
                        )
                    }
                },
                tagPrefix = "swatch_a"
            )
            TwinSliderRow(
                title = "${stringResource(R.string.skins_studio_orb_a)} · ${stringResource(R.string.skins_studio_hue)}",
                valueLabel = { "${it.toInt()}°" },
                value = hueOf(Color(settings.customOrbAHex)),
                valueRange = 0f..360f,
                onValueChangeFinished = { hue ->
                    val hex = hslToArgbHex(hue, 0.92f, 0.56f)
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = true,
                            customRainbowMode = false,
                            customOrbAHex = hex
                        )
                    }
                }
            )

            Spacer(Modifier.height(6.dp))
            ColorSwatchRow(
                label = stringResource(R.string.skins_studio_orb_b),
                selectedHex = settings.customOrbBHex,
                onSelectHex = { hex ->
                    onPlayTap()
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = true,
                            customRainbowMode = false,
                            customOrbBHex = hex
                        )
                    }
                },
                tagPrefix = "swatch_b"
            )
            TwinSliderRow(
                title = "${stringResource(R.string.skins_studio_orb_b)} · ${stringResource(R.string.skins_studio_hue)}",
                valueLabel = { "${it.toInt()}°" },
                value = hueOf(Color(settings.customOrbBHex)),
                valueRange = 0f..360f,
                onValueChangeFinished = { hue ->
                    val hex = hslToArgbHex(hue, 0.92f, 0.56f)
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = true,
                            customRainbowMode = false,
                            customOrbBHex = hex
                        )
                    }
                }
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.skins_studio_trail).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
            Spacer(Modifier.height(6.dp))
            TwinSegmentedControl(
                options = listOf(
                    OrbTrailStyle.DOTS to "DOTS",
                    OrbTrailStyle.RIBBON to "RIBBON",
                    OrbTrailStyle.RINGS to "RINGS"
                ),
                selected = settings.customTrailStyle,
                onSelect = { style ->
                    onPlayTap()
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = true,
                            customTrailStyle = style
                        )
                    }
                }
            )

            Spacer(Modifier.height(10.dp))
            TwinButton(
                text = stringResource(R.string.skins_studio_reset),
                onClick = {
                    onPlayTap()
                    onUpdateSettings {
                        it.copy(
                            customSkinEnabled = false,
                            customRainbowMode = false,
                            customOrbAHex = equippedSkin.primaryHex,
                            customOrbBHex = equippedSkin.secondaryHex,
                            customTrailStyle = equippedSkin.trailStyle
                        )
                    }
                },
                style = TwinButtonStyle.GHOST,
                minHeight = 48.dp,
                testTag = "skins_studio_reset_button"
            )
        }
    }
}

@Composable
private fun ColorSwatchRow(
    label: String,
    selectedHex: Long,
    onSelectHex: (Long) -> Unit,
    tagPrefix: String
) {
    val colors = LocalTwinColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CosmeticCatalog.customSwatches.forEach { (name, hex) ->
                val selected = hex == selectedHex
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(if (selected) 36.dp else 32.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(
                            width = if (selected) 3.dp else 1.5.dp,
                            color = if (selected) colors.ink else colors.muted,
                            shape = CircleShape
                        )
                        .semantics { contentDescription = "$label $name" }
                        .testTag("${tagPrefix}_${name.lowercase()}")
                        .clickable(role = Role.Button) { onSelectHex(hex) }
                )
            }
        }
    }
}

@Composable
private fun SkinPreviewOrbPair(skin: OrbSkin, outlineColor: Color) {
    Canvas(modifier = Modifier.size(width = 52.dp, height = 30.dp)) {
        val r = 10.dp.toPx()
        val cy = size.height / 2f
        val leftCenter = Offset(15.dp.toPx(), cy)
        val rightCenter = Offset(37.dp.toPx(), cy)
        if (skin.isRainbow || skin.paletteColors.size >= 3) {
            val stopColors = skin.paletteColors.map { Color(it) }
            val sweep = 360f / stopColors.size
            stopColors.forEachIndexed { idx, c ->
                drawArc(
                    color = c,
                    startAngle = -90f + idx * sweep,
                    sweepAngle = sweep + 1f,
                    useCenter = true,
                    topLeft = Offset(leftCenter.x - r, leftCenter.y - r),
                    size = Size(r * 2f, r * 2f)
                )
            }
            val rev = stopColors.reversed()
            rev.forEachIndexed { idx, c ->
                drawArc(
                    color = c,
                    startAngle = -90f + idx * sweep,
                    sweepAngle = sweep + 1f,
                    useCenter = true,
                    topLeft = Offset(rightCenter.x - r, rightCenter.y - r),
                    size = Size(r * 2f, r * 2f)
                )
            }
        } else {
            drawCircle(Color(skin.primaryHex), r, leftCenter)
            drawCircle(Color(skin.secondaryHex), r, rightCenter)
        }
        drawCircle(outlineColor, r, leftCenter, style = Stroke(2.dp.toPx()))
        drawCircle(outlineColor, r, rightCenter, style = Stroke(2.dp.toPx()))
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
        else -> colors.card
    }
    val borderWidth = if (equipped) 3.dp else 2.dp
    val statusText = when {
        equipped -> stringResource(R.string.btn_equipped).uppercase()
        owned -> stringResource(R.string.btn_equip).uppercase()
        else -> stringResource(R.string.btn_buy_coins, skin.costCoins).uppercase()
    }
    val badgeBg = when {
        equipped -> colors.orbA
        owned -> colors.laneB
        canAfford -> colors.orbB
        else -> if (colors.isDark) TwinTokens.DarkDisabledBg else TwinTokens.LightDisabledBg
    }
    val badgeFg = when {
        equipped || (!owned && canAfford) -> Color.White
        owned -> colors.ink
        else -> if (colors.isDark) TwinTokens.DarkDisabledFg else TwinTokens.LightDisabledFg
    }

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 132.dp)
            .clip(shape)
            .background(bg)
            .border(borderWidth, if (equipped) colors.ink else colors.ink.copy(alpha = 0.72f), shape)
            .clickable(onClick = onTap)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .alpha(if (!owned && !canAfford) 0.78f else 1f)
            .testTag("skin_card_${skin.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        SkinPreviewOrbPair(skin = skin, outlineColor = colors.ink)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = skin.name,
                style = MaterialTheme.typography.labelLarge,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            when {
                skin.isRainbow -> {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "RAINBOW",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
                skin.paletteColors.size >= 3 -> {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "MULTI",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
                skin.colorBlindSafe -> {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "CB SAFE",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(badgeBg)
                .border(1.5.dp, colors.ink, RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = badgeFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun hueOf(color: Color): Float {
    val hsv = FloatArray(3)
    val argb = android.graphics.Color.argb(
        255,
        (color.red * 255f).toInt().coerceIn(0, 255),
        (color.green * 255f).toInt().coerceIn(0, 255),
        (color.blue * 255f).toInt().coerceIn(0, 255)
    )
    android.graphics.Color.colorToHSV(argb, hsv)
    return hsv[0]
}

private fun hslToArgbHex(hue: Float, sat: Float, light: Float): Long {
    val h = ((hue % 360f) + 360f) % 360f
    val c = (1f - kotlin.math.abs(2f * light - 1f)) * sat
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = light - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
    return (0xFF000000L) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
}
