package com.example.twin.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.billing.BillingIds
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

@Composable
fun PremiumScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
    val products by container.billingManager.products.collectAsStateWithLifecycle()
    val isLoading by container.billingManager.isLoading.collectAsStateWithLifecycle()
    val statusMessage by container.billingManager.statusMessage.collectAsStateWithLifecycle()
    val celebration by container.billingManager.justPurchasedCelebration.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        container.billingManager.clearStatusMessage()
        container.billingManager.refreshEntitlements(force = false)
    }

    DisposableEffect(Unit) {
        onDispose {
            container.lastPremiumClosedMs = System.currentTimeMillis()
            container.billingManager.consumeCelebration()
        }
    }

    val monthly = products.firstOrNull { it.productId == BillingIds.AD_FREE_MONTHLY }
    val lifetime = products.firstOrNull { it.productId == BillingIds.AD_FREE_LIFETIME }
    val packageName = BuildConfig.APPLICATION_ID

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
            modifier = Modifier
                .widthIn(max = TwinTokens.MaxContentWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.premium_title), onBack = onBack)

            AnimatedVisibility(
                visible = adFreeState.isAdFree,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TwinCard(
                    containerColor = colors.laneA,
                    modifier = Modifier.testTag("premium_thank_you_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OrbPairBadge(orbSize = 24.dp)
                        Text(
                            text = stringResource(R.string.premium_thank_you_title).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.premium_thank_you_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    if (celebration) {
                        Spacer(Modifier.height(6.dp))
                        TwinChip(
                            text = if (adFreeState.source == AdFreeSource.LIFETIME) "Lifetime Unlocked" else "Monthly Active",
                            containerColor = colors.laneB
                        )
                    }
                }
            }

            TwinCard {
                Text(
                    text = stringResource(R.string.premium_subtitle),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
                Spacer(Modifier.height(10.dp))
                val benefits = listOf(
                    R.string.premium_benefit_no_interstitial,
                    R.string.premium_benefit_no_banner,
                    R.string.premium_benefit_free_continue,
                    R.string.premium_benefit_support
                )
                benefits.forEach { resId ->
                    Row(
                        modifier = Modifier.padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = colors.orbA,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(resId),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                    }
                }
            }

            if (statusMessage != null) {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = Modifier.testTag("premium_status_banner")
                ) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                }
            }

            if (adFreeState.source != AdFreeSource.LIFETIME) {
                // Lifetime offer card
                TwinCard(
                    containerColor = colors.card,
                    modifier = Modifier.testTag("premium_lifetime_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.premium_lifetime_title).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        TwinChip(
                            text = stringResource(R.string.premium_best_value),
                            containerColor = colors.laneA
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.premium_lifetime_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = lifetime?.formattedPrice?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.premium_price_unavailable),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.orbA,
                        modifier = Modifier.testTag("premium_lifetime_price")
                    )
                    Spacer(Modifier.height(10.dp))
                    val buyLabel = if (adFreeState.source == AdFreeSource.MONTHLY) {
                        stringResource(R.string.premium_upgrade_lifetime)
                    } else {
                        stringResource(R.string.premium_btn_buy)
                    }
                    TwinButton(
                        text = buyLabel,
                        onClick = {
                            container.audioEngine.playUiTap()
                            scope.launch {
                                container.billingManager.launchPurchase(activity, BillingIds.AD_FREE_LIFETIME)
                            }
                        },
                        enabled = !isLoading,
                        testTag = "premium_buy_lifetime_button"
                    )
                }

                // Monthly subscription card
                TwinCard(
                    containerColor = colors.card,
                    modifier = Modifier.testTag("premium_monthly_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.premium_monthly_title).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        if (adFreeState.source == AdFreeSource.MONTHLY) {
                            TwinChip(
                                text = stringResource(R.string.premium_btn_owned),
                                containerColor = colors.laneB
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.premium_monthly_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted
                    )
                    Spacer(Modifier.height(8.dp))
                    val monthlyPriceText = monthly?.formattedPrice?.takeIf { it.isNotBlank() }
                        ?.let { "$it / mo" }
                        ?: stringResource(R.string.premium_price_unavailable)
                    Text(
                        text = monthlyPriceText,
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.orbB,
                        modifier = Modifier.testTag("premium_monthly_price")
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.premium_monthly_disclosure),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bg)
                            .border(1.5.dp, colors.ink.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("premium_monthly_disclosure")
                    )
                    Spacer(Modifier.height(10.dp))
                    val monthlyActive = adFreeState.source == AdFreeSource.MONTHLY
                    TwinButton(
                        text = if (monthlyActive) stringResource(R.string.premium_btn_owned) else stringResource(R.string.premium_btn_buy),
                        onClick = {
                            container.audioEngine.playUiTap()
                            scope.launch {
                                container.billingManager.launchPurchase(activity, BillingIds.AD_FREE_MONTHLY)
                            }
                        },
                        style = TwinButtonStyle.SECONDARY,
                        enabled = !monthlyActive && !isLoading,
                        testTag = "premium_buy_monthly_button"
                    )
                }
            }

            if (isLoading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = colors.orbA)
                }
            }

            TwinCard {
                TwinButton(
                    text = stringResource(R.string.premium_btn_restore),
                    onClick = {
                        container.audioEngine.playUiTap()
                        scope.launch { container.billingManager.restore() }
                    },
                    style = TwinButtonStyle.GHOST,
                    enabled = !isLoading,
                    testTag = "premium_restore_button"
                )
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.premium_btn_manage_sub),
                    onClick = {
                        container.audioEngine.playUiTap()
                        val url = "https://play.google.com/store/account/subscriptions?sku=${BillingIds.AD_FREE_MONTHLY}&package=$packageName"
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        runCatching { context.startActivity(intent) }
                    },
                    style = TwinButtonStyle.GHOST,
                    testTag = "premium_manage_sub_button"
                )
            }
        }
    }
}
