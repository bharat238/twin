package com.example.twin.platform.billing

import com.example.twin.domain.repo.TwinRepository
import kotlinx.coroutines.delay

data class BillingProduct(
    val id: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val isConsumable: Boolean,
    val coinsGrant: Int = 0
)

sealed interface PurchaseOutcome {
    data object Success : PurchaseOutcome
    data object Cancelled : PurchaseOutcome
    data object Pending : PurchaseOutcome
    data class Error(val message: String) : PurchaseOutcome
}

interface BillingManager {
    val isRealBillingActive: Boolean
    suspend fun queryProducts(): List<BillingProduct>
    suspend fun purchase(productId: String): PurchaseOutcome
    suspend fun restorePurchases(): List<String>
}

/**
 * Safe sandbox BillingManager for previews, tests, and local Play Store-free builds.
 */
class FakeBillingManager(
    private val repository: TwinRepository
) : BillingManager {
    override val isRealBillingActive: Boolean = false

    private val catalog = listOf(
        BillingProduct("remove_ads", "Remove Ads", "Removes all interstitial & banner ads. Rewarded continues remain optional.", "$1.99", false),
        BillingProduct("starter_bundle", "Starter Bundle", "Unlocks Marigold Orbs, Matcha Lanes, Ribbon Trail + 350 Coins.", "$2.99", false),
        BillingProduct("coins_small", "250 Coins", "Optional cosmetic coins.", "$0.99", true, 250),
        BillingProduct("coins_medium", "750 Coins", "Optional cosmetic coins.", "$1.99", true, 750)
    )

    override suspend fun queryProducts(): List<BillingProduct> = catalog

    override suspend fun purchase(productId: String): PurchaseOutcome {
        val product = catalog.firstOrNull { it.id == productId }
            ?: return PurchaseOutcome.Error("Product unavailable")
        delay(180)
        repository.applyPurchaseEntitlement(product.id, product.coinsGrant)
        return PurchaseOutcome.Success
    }

    override suspend fun restorePurchases(): List<String> = emptyList()
}
