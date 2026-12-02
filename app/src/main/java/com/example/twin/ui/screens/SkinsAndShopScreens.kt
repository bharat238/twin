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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.CosmeticItem
import com.example.twin.domain.model.CosmeticType
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.usecase.EconomyConfig
import com.example.twin.platform.billing.BillingProduct
import com.example.twin.platform.billing.PurchaseOutcome
import com.example.twin.ui.theme.BoardPalettes
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSegmentedControl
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
        .collectAsStateWithLifecycle(initialValue = emptySet())
    var selectedTab by remember { mutableStateOf(CosmeticType.ORB) }
    var isStarted by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { isStarted = true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isStarted = false }

    val items = remember(selectedTab) {
        when (selectedTab) {
            CosmeticType.ORB -> CosmeticCatalog.orbs
            CosmeticType.LANE -> CosmeticCatalog.lanes
            CosmeticType.TRAIL -> CosmeticCatalog.trails
            CosmeticType.TITLE -> CosmeticCatalog.titles
        }
    }

    val previewPhase = if (isStarted) {
        val anim = rememberInfiniteTransition(label = "skins_preview")
        val value by anim.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
            label = "preview"
        )
        value
    } else {
        0f
    }
    val previewPal = remember(profile.equippedOrbId, profile.equippedLaneId, colors.isDark) {
        BoardPalettes.basePalette(profile.equippedOrbId, profile.equippedLaneId, colors.isDark, false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TwinChip(text = stringResource(R.string.coins_label, profile.coins), containerColor = colors.laneA)
                        TwinChip(text = stringResource(R.string.shards_label, profile.shards), containerColor = colors.laneB)
                    }
                }
            )

            // Live animated mini-board preview
            TwinCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(2.dp, colors.ink, RoundedCornerShape(12.dp))
                ) {
                    drawRect(previewPal.laneA, Offset.Zero, Size(size.width / 2f, size.height))
                    drawRect(previewPal.laneB, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                    drawLine(previewPal.bar, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 4f)
                    val u = 0.5f + 0.35f * sin(previewPhase)
                    val ax = 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * u
                    val bx = size.width / 2f + 20.dp.toPx() + (size.width / 2f - 40.dp.toPx()) * (1f - u)
                    val oy = size.height * 0.68f
                    drawCircle(previewPal.orbA, 12.dp.toPx(), Offset(ax, oy))
                    drawCircle(previewPal.bar, 12.dp.toPx(), Offset(ax, oy), style = Stroke(3f))
                    drawCircle(previewPal.orbB, 12.dp.toPx(), Offset(bx, oy))
                    drawCircle(previewPal.bar, 12.dp.toPx(), Offset(bx, oy), style = Stroke(3f))
                }
            }

            TwinSegmentedControl(
                options = listOf(
                    CosmeticType.ORB to stringResource(R.string.tab_orbs),
                    CosmeticType.LANE to stringResource(R.string.tab_lanes),
                    CosmeticType.TRAIL to stringResource(R.string.tab_trails),
                    CosmeticType.TITLE to stringResource(R.string.tab_titles)
                ),
                selected = selectedTab,
                onSelect = { selectedTab = it }
            )

            items.forEach { item ->
                CosmeticRowCard(
                    item = item,
                    owned = item.id in unlockedIds,
                    equipped = item.id == profile.equippedOrbId ||
                        item.id == profile.equippedLaneId ||
                        item.id == profile.equippedTrailId ||
                        item.id == profile.equippedTitleId,
                    canAffordCoins = profile.coins >= item.costCoins,
                    canAffordShards = profile.shards >= EconomyConfig.SHARDS_FOR_UNLOCK,
                    onEquip = { scope.launch { container.twinRepository.equipCosmetic(item.id) } },
                    onBuyCoins = {
                        scope.launch {
                            if (container.twinRepository.purchaseCosmetic(item.id, useShards = false)) {
                                container.audioEngine.playUnlock()
                            }
                        }
                    },
                    onBuyShards = {
                        scope.launch {
                            if (container.twinRepository.purchaseCosmetic(item.id, useShards = true)) {
                                container.audioEngine.playUnlock()
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun CosmeticRowCard(
    item: CosmeticItem,
    owned: Boolean,
    equipped: Boolean,
    canAffordCoins: Boolean,
    canAffordShards: Boolean,
    onEquip: () -> Unit,
    onBuyCoins: () -> Unit,
    onBuyShards: () -> Unit
) {
    val colors = LocalTwinColors.current
    TwinCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = item.name.uppercase(), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                if (item.colorBlindSafe) {
                    Spacer(Modifier.height(4.dp))
                    TwinChip(text = stringResource(R.string.badge_colorblind), containerColor = colors.laneB)
                }
            }
            if (owned) {
                TwinButton(
                    text = stringResource(if (equipped) R.string.btn_equipped else R.string.btn_equip),
                    onClick = onEquip,
                    enabled = !equipped,
                    style = if (equipped) TwinButtonStyle.GHOST else TwinButtonStyle.SECONDARY,
                    modifier = Modifier.widthIn(min = 110.dp, max = 130.dp)
                )
            } else {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TwinButton(
                        text = stringResource(R.string.btn_buy_coins, item.costCoins),
                        onClick = onBuyCoins,
                        enabled = canAffordCoins,
                        modifier = Modifier.widthIn(min = 128.dp, max = 150.dp)
                    )
                    if (canAffordShards) {
                        TwinButton(
                            text = stringResource(R.string.btn_unlock_shards, EconomyConfig.SHARDS_FOR_UNLOCK),
                            onClick = onBuyShards,
                            style = TwinButtonStyle.GHOST,
                            modifier = Modifier.widthIn(min = 128.dp, max = 150.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ShopScreen(
    container: AppContainer,
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    var products by remember { mutableStateOf<List<BillingProduct>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        products = container.billingManager.queryProducts()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.shop_title), onBack = onBack)

            TwinCard(containerColor = colors.laneA) {
                Text(
                    text = stringResource(R.string.shop_disclaimer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink
                )
            }

            if (statusMessage != null) {
                TwinChip(text = statusMessage.orEmpty(), containerColor = colors.laneB)
            }

            products.forEach { prod ->
                val isOwned = (prod.id == "remove_ads" && profile.removeAdsOwned) ||
                    (prod.id == "starter_bundle" && profile.starterBundleOwned)
                TwinCard {
                    Text(text = prod.title.uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                    Spacer(Modifier.height(4.dp))
                    Text(text = prod.description, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = if (isOwned) stringResource(R.string.shop_owned) else prod.formattedPrice,
                        onClick = {
                            scope.launch {
                                val res = container.billingManager.purchase(prod.id)
                                statusMessage = when (res) {
                                    is PurchaseOutcome.Success -> "Unlocked ${prod.title}"
                                    is PurchaseOutcome.Cancelled -> "Purchase cancelled"
                                    is PurchaseOutcome.Pending -> "Purchase pending"
                                    is PurchaseOutcome.Error -> res.message
                                }
                            }
                        },
                        enabled = !isOwned
                    )
                }
            }

            TwinButton(
                text = stringResource(R.string.shop_restore),
                onClick = {
                    scope.launch {
                        container.billingManager.restorePurchases()
                        statusMessage = "Purchases checked"
                    }
                },
                style = TwinButtonStyle.GHOST
            )
        }
    }
}
