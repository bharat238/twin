package com.example.twin.platform.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.example.twin.data.db.EntitlementEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.analytics.NoOpCrashReporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import kotlin.coroutines.resume

object BillingIds {
    const val AD_FREE_MONTHLY = "ad_free_monthly"
    const val AD_FREE_LIFETIME = "ad_free_lifetime"
    const val MONTHLY_BASE_PLAN = "monthly"
    const val OFFLINE_MONTHLY_GRACE_MS = 3L * 24L * 60L * 60L * 1000L
    const val REFRESH_THROTTLE_MS = 60_000L
    const val FIRST_CHECK_TIMEOUT_MS = 5_000L
}

enum class AdFreeSource { NONE, MONTHLY, LIFETIME }

data class AdFreeState(
    val isAdFree: Boolean = false,
    val source: AdFreeSource = AdFreeSource.NONE,
    val lastVerifiedAtMs: Long = 0L,
    val firstCheckDone: Boolean = false
)

data class PremiumProduct(
    val productId: String,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val isSubscription: Boolean,
    val offerToken: String? = null,
    val isLoaded: Boolean = false
)

sealed class PurchaseResult {
    data object Success : PurchaseResult()
    data object Pending : PurchaseResult()
    data object Cancelled : PurchaseResult()
    data object AlreadyOwned : PurchaseResult()
    data class Error(val message: String) : PurchaseResult()
}

object EntitlementPolicy {
    fun resolveOfflineFallback(
        cachedSource: String,
        lastVerifiedAtMs: Long,
        nowMs: Long,
        firstCheckDone: Boolean = false
    ): AdFreeState {
        return when (cachedSource) {
            AdFreeSource.LIFETIME.name -> AdFreeState(
                isAdFree = true,
                source = AdFreeSource.LIFETIME,
                lastVerifiedAtMs = lastVerifiedAtMs,
                firstCheckDone = firstCheckDone
            )
            AdFreeSource.MONTHLY.name -> {
                val withinGrace = lastVerifiedAtMs > 0L &&
                    nowMs >= lastVerifiedAtMs &&
                    (nowMs - lastVerifiedAtMs) <= BillingIds.OFFLINE_MONTHLY_GRACE_MS
                if (withinGrace) {
                    AdFreeState(
                        isAdFree = true,
                        source = AdFreeSource.MONTHLY,
                        lastVerifiedAtMs = lastVerifiedAtMs,
                        firstCheckDone = firstCheckDone
                    )
                } else {
                    AdFreeState(
                        isAdFree = false,
                        source = AdFreeSource.NONE,
                        lastVerifiedAtMs = lastVerifiedAtMs,
                        firstCheckDone = firstCheckDone
                    )
                }
            }
            else -> AdFreeState(
                isAdFree = false,
                source = AdFreeSource.NONE,
                lastVerifiedAtMs = lastVerifiedAtMs,
                firstCheckDone = firstCheckDone
            )
        }
    }

    fun resolveFromPurchases(
        hasLifetime: Boolean,
        hasMonthly: Boolean,
        nowMs: Long,
        firstCheckDone: Boolean = true
    ): AdFreeState {
        return when {
            hasLifetime -> AdFreeState(
                isAdFree = true,
                source = AdFreeSource.LIFETIME,
                lastVerifiedAtMs = nowMs,
                firstCheckDone = firstCheckDone
            )
            hasMonthly -> AdFreeState(
                isAdFree = true,
                source = AdFreeSource.MONTHLY,
                lastVerifiedAtMs = nowMs,
                firstCheckDone = firstCheckDone
            )
            else -> AdFreeState(
                isAdFree = false,
                source = AdFreeSource.NONE,
                lastVerifiedAtMs = nowMs,
                firstCheckDone = firstCheckDone
            )
        }
    }

    fun resolveIncrementalWithStored(
        callbackPurchasedIds: Set<String>,
        storedRows: List<EntitlementEntity>,
        nowMs: Long
    ): AdFreeState {
        val hasLifetime = (BillingIds.AD_FREE_LIFETIME in callbackPurchasedIds) ||
            storedRows.any { it.productId == BillingIds.AD_FREE_LIFETIME && it.state == "PURCHASED" }
        val hasMonthly = (BillingIds.AD_FREE_MONTHLY in callbackPurchasedIds) ||
            storedRows.any { it.productId == BillingIds.AD_FREE_MONTHLY && it.state == "PURCHASED" }
        return resolveFromPurchases(
            hasLifetime = hasLifetime,
            hasMonthly = hasMonthly,
            nowMs = nowMs,
            firstCheckDone = true
        )
    }

    fun sha256Short(token: String): String {
        if (token.isBlank()) return ""
        val bytes = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}

data class PricingPhaseInfo(
    val formattedPrice: String,
    val priceAmountMicros: Long,
    val recurrenceMode: Int,
    val billingCycleCount: Int
)

data class SubscriptionOfferInfo(
    val basePlanId: String?,
    val offerId: String?,
    val offerToken: String,
    val pricingPhases: List<PricingPhaseInfo>
)

object BillingOfferSelector {
    fun selectMonthlyOffer(offers: List<SubscriptionOfferInfo>): SubscriptionOfferInfo? {
        if (offers.isEmpty()) return null
        val matchingBase = offers.filter { it.basePlanId == BillingIds.MONTHLY_BASE_PLAN }
            .ifEmpty { offers }
        return matchingBase.firstOrNull { offer ->
            offer.offerId.isNullOrBlank() && offer.pricingPhases.isNotEmpty()
        } ?: matchingBase.firstOrNull { offer ->
            offer.pricingPhases.isNotEmpty() && offer.pricingPhases.all { it.priceAmountMicros > 0L }
        } ?: matchingBase.firstOrNull { offer ->
            offer.pricingPhases.isNotEmpty()
        } ?: matchingBase.firstOrNull()
    }

    fun recurringFormattedPrice(offer: SubscriptionOfferInfo?): String {
        val phases = offer?.pricingPhases.orEmpty()
        if (phases.isEmpty()) return ""
        return phases.lastOrNull { it.priceAmountMicros > 0L }?.formattedPrice
            ?: phases.lastOrNull()?.formattedPrice
            ?: ""
    }
}

interface BillingManager {
    val adFree: StateFlow<AdFreeState>
    val products: StateFlow<List<PremiumProduct>>
    val isLoading: StateFlow<Boolean>
    val statusMessage: StateFlow<String?>
    val justPurchasedCelebration: StateFlow<Boolean>

    fun clearStatusMessage()
    fun consumeCelebration()
    suspend fun connect()
    suspend fun launchPurchase(activity: Activity?, productId: String): PurchaseResult
    suspend fun refreshEntitlements(force: Boolean = false)
    suspend fun restore(): Boolean
}

/**
 * Google Play Billing Library 9.1.0 implementation.
 *
 * Security note (v1): Client-side Play Billing acknowledgement + queryPurchasesAsync is sufficient
 * to launch cleanly without a custom backend. Optional later hardening: verify purchase tokens
 * server-side via the Google Play Developer API and Real-time Developer Notifications (RTDN).
 */
class RealBillingManager(
    context: Context,
    private val database: TwinDatabase,
    private val settingsRepository: SettingsRepository,
    private val appScope: CoroutineScope,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val useRealBilling: Boolean = com.example.BuildConfig.ENABLE_REAL_BILLING,
    private val crashReporter: CrashReporter = NoOpCrashReporter()
) : BillingManager {

    private val appContext = context.applicationContext

    private val _adFree = MutableStateFlow(AdFreeState())
    override val adFree: StateFlow<AdFreeState> = _adFree.asStateFlow()

    private val _products = MutableStateFlow<List<PremiumProduct>>(emptyList())
    override val products: StateFlow<List<PremiumProduct>> = _products.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    override val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _justPurchasedCelebration = MutableStateFlow(false)
    override val justPurchasedCelebration: StateFlow<Boolean> = _justPurchasedCelebration.asStateFlow()

    private val refreshMutex = Mutex()
    private val connectMutex = Mutex()
    private var lastQueryMs: Long = 0L
    private var lastConnectFailureMs: Long = 0L
    private var cachedProductDetails: Map<String, ProductDetails> = emptyMap()
    private var cachedMonthlyOfferToken: String? = null
    private var activePurchaseDeferred: CompletableDeferred<PurchaseResult>? = null

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val deferred = activePurchaseDeferred
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                appScope.launch {
                    val result = handleUpdatedPurchases(purchases.orEmpty())
                    if (deferred != null && !deferred.isCompleted) {
                        deferred.complete(result)
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                if (deferred != null && !deferred.isCompleted) {
                    deferred.complete(PurchaseResult.Cancelled)
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                appScope.launch {
                    refreshEntitlements(force = true)
                    if (deferred != null && !deferred.isCompleted) {
                        deferred.complete(PurchaseResult.AlreadyOwned)
                    }
                }
            }
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR,
            BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> {
                val msg = "Google Play Billing unavailable right now. Please try again."
                _statusMessage.value = msg
                runCatching {
                    crashReporter.recordNonFatal(
                        IllegalStateException("billing_update_unavailable: code=${billingResult.responseCode}")
                    )
                }
                if (deferred != null && !deferred.isCompleted) {
                    deferred.complete(PurchaseResult.Error(msg))
                }
            }
            else -> {
                val msg = "Purchase could not be completed (${billingResult.responseCode})."
                _statusMessage.value = msg
                runCatching {
                    crashReporter.recordNonFatal(
                        IllegalStateException("billing_update_error: code=${billingResult.responseCode}")
                    )
                }
                if (deferred != null && !deferred.isCompleted) {
                    deferred.complete(PurchaseResult.Error(msg))
                }
            }
        }
    }

    private val billingClient: BillingClient? by lazy {
        if (!useRealBilling) null
        else BillingClient.newBuilder(appContext)
            .setListener(purchasesUpdatedListener)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build()
            )
            .enableAutoServiceReconnection()
            .build()
    }

    override fun clearStatusMessage() {
        _statusMessage.value = null
    }

    override fun consumeCelebration() {
        _justPurchasedCelebration.value = false
    }

    override suspend fun connect() {
        loadOfflineCacheIntoState()
        if (!useRealBilling) {
            _adFree.value = _adFree.value.copy(firstCheckDone = true)
            return
        }
        val timeoutJob = appScope.launch {
            kotlinx.coroutines.delay(BillingIds.FIRST_CHECK_TIMEOUT_MS)
            if (!_adFree.value.firstCheckDone) {
                _adFree.value = _adFree.value.copy(firstCheckDone = true)
            }
        }
        try {
            val client = billingClient ?: return
            val connected = ensureConnected(client)
            if (!connected) return
            queryCatalog(client)
            refreshEntitlements(force = true)
        } finally {
            timeoutJob.cancel()
            if (!_adFree.value.firstCheckDone) {
                _adFree.value = _adFree.value.copy(firstCheckDone = true)
            }
        }
    }

    private suspend fun loadOfflineCacheIntoState() {
        runCatching {
            val s = settingsRepository.settings.first()
            val alreadyChecked = _adFree.value.firstCheckDone
            _adFree.value = EntitlementPolicy.resolveOfflineFallback(
                cachedSource = s.adFreeSource,
                lastVerifiedAtMs = s.adFreeLastVerifiedAtMs,
                nowMs = nowMs(),
                firstCheckDone = alreadyChecked
            )
        }
    }

    private suspend fun ensureConnected(client: BillingClient): Boolean = connectMutex.withLock {
        if (client.isReady) return true
        val ok = withTimeoutOrNull(10_000L) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (cont.isActive) {
                            cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        // Auto service reconnection is enabled; avoid busy retries.
                    }
                })
            }
        } ?: false
        if (ok) {
            lastConnectFailureMs = 0L
        } else {
            lastConnectFailureMs = nowMs()
            runCatching {
                crashReporter.recordNonFatal(IllegalStateException("billing_connect_failed"))
            }
        }
        ok
    }

    private suspend fun queryCatalog(client: BillingClient) {
        if (!client.isReady) return
        val inAppParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(BillingIds.AD_FREE_LIFETIME)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()

        val subsParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(BillingIds.AD_FREE_MONTHLY)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                )
            )
            .build()

        val inAppDetails = queryProductDetailsList(client, inAppParams)
        val subsDetails = queryProductDetailsList(client, subsParams)
        val combined = (inAppDetails + subsDetails).associateBy { it.productId }
        cachedProductDetails = combined

        val out = ArrayList<PremiumProduct>(2)
        combined[BillingIds.AD_FREE_MONTHLY]?.let { sub ->
            val offerInfos = sub.subscriptionOfferDetails.orEmpty().map { it.toOfferInfo() }
            val offer = BillingOfferSelector.selectMonthlyOffer(offerInfos)
            cachedMonthlyOfferToken = offer?.offerToken
            val price = BillingOfferSelector.recurringFormattedPrice(offer)
            out.add(
                PremiumProduct(
                    productId = sub.productId,
                    title = sub.name,
                    description = sub.description,
                    formattedPrice = price,
                    isSubscription = true,
                    offerToken = offer?.offerToken,
                    isLoaded = price.isNotBlank() && offer != null
                )
            )
        }
        combined[BillingIds.AD_FREE_LIFETIME]?.let { oneTime ->
            val price = oneTime.oneTimePurchaseOfferDetails?.formattedPrice
                ?: oneTime.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
                ?: ""
            out.add(
                PremiumProduct(
                    productId = oneTime.productId,
                    title = oneTime.name,
                    description = oneTime.description,
                    formattedPrice = price,
                    isSubscription = false,
                    offerToken = null,
                    isLoaded = price.isNotBlank()
                )
            )
        }
        if (out.isNotEmpty()) {
            _products.value = out
        }
    }

    private suspend fun queryProductDetailsList(
        client: BillingClient,
        params: QueryProductDetailsParams
    ): List<ProductDetails> {
        return withTimeoutOrNull(10_000L) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                client.queryProductDetailsAsync(params) { result, detailsResult ->
                    if (cont.isActive) {
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            cont.resume(detailsResult.productDetailsList)
                        } else {
                            cont.resume(emptyList())
                        }
                    }
                }
            }
        } ?: emptyList()
    }

    override suspend fun launchPurchase(activity: Activity?, productId: String): PurchaseResult {
        if (!useRealBilling || activity == null) {
            val msg = "Purchases require an active Google Play environment."
            _statusMessage.value = msg
            return PurchaseResult.Error(msg)
        }
        val client = billingClient ?: return PurchaseResult.Error("Billing unavailable.")
        _isLoading.value = true
        return try {
            if (!ensureConnected(client)) {
                val msg = "Unable to reach Google Play. Check your connection and try again."
                _statusMessage.value = msg
                return PurchaseResult.Error(msg)
            }
            if (cachedProductDetails[productId] == null) {
                queryCatalog(client)
            }
            val details = cachedProductDetails[productId]
            if (details == null) {
                val msg = "Product not available yet. Try again shortly."
                _statusMessage.value = msg
                return PurchaseResult.Error(msg)
            }

            val pdParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
            if (details.productType == BillingClient.ProductType.SUBS) {
                val offerInfos = details.subscriptionOfferDetails.orEmpty().map { it.toOfferInfo() }
                val token = BillingOfferSelector.selectMonthlyOffer(offerInfos)?.offerToken
                    ?: cachedMonthlyOfferToken
                if (token == null) {
                    val msg = "Subscription offer not available."
                    _statusMessage.value = msg
                    return PurchaseResult.Error(msg)
                }
                pdParamsBuilder.setOfferToken(token)
            }

            val flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(pdParamsBuilder.build()))
                .build()

            val deferred = CompletableDeferred<PurchaseResult>()
            activePurchaseDeferred = deferred
            val launchResult = withContext(Dispatchers.Main) {
                client.launchBillingFlow(activity, flowParams)
            }
            if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
                activePurchaseDeferred = null
                if (launchResult.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                    refreshEntitlements(force = true)
                    return PurchaseResult.AlreadyOwned
                }
                val msg = "Unable to open Google Play checkout (${launchResult.responseCode})."
                _statusMessage.value = msg
                return PurchaseResult.Error(msg)
            }

            withTimeoutOrNull(120_000L) { deferred.await() }
                ?: PurchaseResult.Cancelled
        } finally {
            _isLoading.value = false
            activePurchaseDeferred = null
        }
    }

    override suspend fun refreshEntitlements(force: Boolean) {
        refreshMutex.withLock {
            val now = nowMs()
            if (!force && lastQueryMs > 0L && (now - lastQueryMs) < BillingIds.REFRESH_THROTTLE_MS) {
                return
            }
            if (!force && lastConnectFailureMs > 0L && (now - lastConnectFailureMs) < BillingIds.REFRESH_THROTTLE_MS) {
                return
            }
            loadOfflineCacheIntoState()
            if (!useRealBilling) return
            val client = billingClient ?: return
            if (!ensureConnected(client)) return
            if (cachedProductDetails.isEmpty()) {
                queryCatalog(client)
            }

            val inApp = queryPurchases(client, BillingClient.ProductType.INAPP)
            val subs = queryPurchases(client, BillingClient.ProductType.SUBS)
            if (inApp == null || subs == null) {
                // Keep offline cache on partial/failed query
                runCatching {
                    crashReporter.recordNonFatal(IllegalStateException("billing_query_purchases_failed"))
                }
                return
            }
            lastQueryMs = now
            reconcilePurchases(inApp + subs, client, celebrateNewPurchase = false)
        }
    }

    override suspend fun restore(): Boolean {
        _isLoading.value = true
        return try {
            refreshEntitlements(force = true)
            if (_adFree.value.isAdFree) {
                _statusMessage.value = "Ad-Free entitlement restored."
                true
            } else {
                _statusMessage.value = "No active Ad-Free purchases found on this Google account."
                false
            }
        } finally {
            _isLoading.value = false
        }
    }

    private suspend fun queryPurchases(client: BillingClient, productType: String): List<Purchase>? {
        val params = QueryPurchasesParams.newBuilder().setProductType(productType).build()
        return withTimeoutOrNull(10_000L) {
            kotlinx.coroutines.suspendCancellableCoroutine { cont ->
                client.queryPurchasesAsync(params) { result, list ->
                    if (cont.isActive) {
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            cont.resume(list)
                        } else {
                            cont.resume(null)
                        }
                    }
                }
            }
        }
    }

    private suspend fun handleUpdatedPurchases(purchases: List<Purchase>): PurchaseResult {
        val client = billingClient
        val hadPending = purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        val wasAdFree = _adFree.value.isAdFree
        reconcilePurchases(purchases, client, celebrateNewPurchase = true)
        if (client != null && client.isReady) {
            refreshEntitlements(force = true)
        }
        return when {
            _adFree.value.isAdFree && !wasAdFree -> PurchaseResult.Success
            _adFree.value.isAdFree -> PurchaseResult.Success
            hadPending -> {
                _statusMessage.value = "Payment pending, ads will be removed when it completes."
                PurchaseResult.Pending
            }
            else -> PurchaseResult.Error("Purchase not active yet.")
        }
    }

    private suspend fun reconcilePurchases(
        purchases: List<Purchase>,
        client: BillingClient?,
        celebrateNewPurchase: Boolean
    ) {
        val now = nowMs()
        val wasAdFree = _adFree.value.isAdFree
        var hasLifetime = false
        var hasMonthly = false
        val seenProducts = HashSet<String>(2)

        for (purchase in purchases) {
            val isPurchased = purchase.purchaseState == Purchase.PurchaseState.PURCHASED
            val isPending = purchase.purchaseState == Purchase.PurchaseState.PENDING
            var acked = purchase.isAcknowledged

            // Grant & acknowledge strictly when PURCHASED (never PENDING)
            if (isPurchased && !acked && client != null && client.isReady) {
                val ackParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()
                val ackResult = withTimeoutOrNull(10_000L) {
                    kotlinx.coroutines.suspendCancellableCoroutine<BillingResult> { cont ->
                        client.acknowledgePurchase(ackParams) { br ->
                            if (cont.isActive) cont.resume(br)
                        }
                    }
                }
                if (ackResult?.responseCode == BillingClient.BillingResponseCode.OK) {
                    acked = true
                }
            }

            for (productId in purchase.products) {
                if (productId != BillingIds.AD_FREE_LIFETIME && productId != BillingIds.AD_FREE_MONTHLY) continue
                seenProducts.add(productId)
                val stateLabel = when {
                    isPurchased -> "PURCHASED"
                    isPending -> "PENDING"
                    else -> "UNSPECIFIED"
                }
                if (isPurchased) {
                    if (productId == BillingIds.AD_FREE_LIFETIME) hasLifetime = true
                    if (productId == BillingIds.AD_FREE_MONTHLY) hasMonthly = true
                }
                withContext(Dispatchers.IO) {
                    database.entitlementDao().upsert(
                        EntitlementEntity(
                            productId = productId,
                            state = stateLabel,
                            purchaseTimeMs = purchase.purchaseTime,
                            lastSeenMs = now,
                            purchaseTokenHash = EntitlementPolicy.sha256Short(purchase.purchaseToken),
                            acknowledged = acked
                        )
                    )
                }
            }
        }

        val existingRows = withContext(Dispatchers.IO) { database.entitlementDao().getAll() }
        // If reconciling full purchase list (not just incremental delta callback), mark absent items revoked
        if (!celebrateNewPurchase) {
            for (row in existingRows) {
                if (row.productId !in seenProducts && row.state != "REVOKED") {
                    withContext(Dispatchers.IO) {
                        database.entitlementDao().upsert(row.copy(state = "REVOKED", lastSeenMs = now))
                    }
                }
            }
        }

        val resolved = if (celebrateNewPurchase) {
            val callbackPurchased = buildSet {
                if (hasLifetime) add(BillingIds.AD_FREE_LIFETIME)
                if (hasMonthly) add(BillingIds.AD_FREE_MONTHLY)
            }
            EntitlementPolicy.resolveIncrementalWithStored(
                callbackPurchasedIds = callbackPurchased,
                storedRows = existingRows,
                nowMs = now
            )
        } else {
            EntitlementPolicy.resolveFromPurchases(
                hasLifetime = hasLifetime,
                hasMonthly = hasMonthly,
                nowMs = now,
                firstCheckDone = true
            )
        }
        _adFree.value = resolved
        settingsRepository.update {
            it.copy(
                adFreeSource = resolved.source.name,
                adFreeLastVerifiedAtMs = resolved.lastVerifiedAtMs
            )
        }
        if (celebrateNewPurchase && !wasAdFree && resolved.isAdFree) {
            _justPurchasedCelebration.value = true
        }
    }

    private fun ProductDetails.SubscriptionOfferDetails.toOfferInfo(): SubscriptionOfferInfo =
        SubscriptionOfferInfo(
            basePlanId = basePlanId,
            offerId = offerId,
            offerToken = offerToken,
            pricingPhases = pricingPhases.pricingPhaseList.map { phase ->
                PricingPhaseInfo(
                    formattedPrice = phase.formattedPrice,
                    priceAmountMicros = phase.priceAmountMicros,
                    recurrenceMode = phase.recurrenceMode,
                    billingCycleCount = phase.billingCycleCount
                )
            }
        )
}

/**
 * Deterministic in-memory + Room/DataStore-backed fake for JVM/Robolectric tests.
 */
class FakeBillingManager(
    private val database: TwinDatabase,
    private val settingsRepository: SettingsRepository,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    monthlyPriceForTest: String = "$0.99",
    lifetimePriceForTest: String = "$3.99"
) : BillingManager {

    private val _adFree = MutableStateFlow(AdFreeState())
    override val adFree: StateFlow<AdFreeState> = _adFree.asStateFlow()

    private val _products = MutableStateFlow(
        listOf(
            PremiumProduct(
                productId = BillingIds.AD_FREE_MONTHLY,
                title = "Monthly Ad-Free",
                description = "Cancel anytime in Play Store",
                formattedPrice = monthlyPriceForTest,
                isSubscription = true,
                offerToken = "fake-monthly-offer",
                isLoaded = monthlyPriceForTest.isNotBlank()
            ),
            PremiumProduct(
                productId = BillingIds.AD_FREE_LIFETIME,
                title = "Lifetime Ad-Free",
                description = "Pay once, never see ads again",
                formattedPrice = lifetimePriceForTest,
                isSubscription = false,
                offerToken = null,
                isLoaded = lifetimePriceForTest.isNotBlank()
            )
        )
    )
    override val products: StateFlow<List<PremiumProduct>> = _products.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    override val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    override val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _justPurchasedCelebration = MutableStateFlow(false)
    override val justPurchasedCelebration: StateFlow<Boolean> = _justPurchasedCelebration.asStateFlow()

    var isOffline: Boolean = false
    var nextPurchaseOutcome: PurchaseResult = PurchaseResult.Success
    var simulatedConnectDelayMs: Long = 0L
    var connectTimeoutMs: Long = BillingIds.FIRST_CHECK_TIMEOUT_MS
    private var lastQueryMs: Long = 0L
    private val activeOwned = LinkedHashMap<String, EntitlementEntity>()

    var acknowledgeCount: Int = 0
        private set
    var restoreCallCount: Int = 0
        private set

    override fun clearStatusMessage() {
        _statusMessage.value = null
    }

    override fun consumeCelebration() {
        _justPurchasedCelebration.value = false
    }

    fun setProductsForTest(products: List<PremiumProduct>) {
        _products.value = products
    }

    override suspend fun connect() {
        refreshFromOfflineCache()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
        val timeoutJob = scope.launch {
            kotlinx.coroutines.delay(connectTimeoutMs)
            if (!_adFree.value.firstCheckDone) {
                _adFree.value = _adFree.value.copy(firstCheckDone = true)
            }
        }
        try {
            if (simulatedConnectDelayMs > 0L) {
                kotlinx.coroutines.delay(simulatedConnectDelayMs)
            }
            if (!isOffline) {
                refreshEntitlements(force = true)
            }
        } finally {
            timeoutJob.cancel()
            _adFree.value = _adFree.value.copy(firstCheckDone = true)
        }
    }

    suspend fun refreshFromOfflineCache() {
        val s = settingsRepository.settings.first()
        _adFree.value = EntitlementPolicy.resolveOfflineFallback(
            cachedSource = s.adFreeSource,
            lastVerifiedAtMs = s.adFreeLastVerifiedAtMs,
            nowMs = nowMs(),
            firstCheckDone = _adFree.value.firstCheckDone
        )
    }

    override suspend fun launchPurchase(activity: Activity?, productId: String): PurchaseResult {
        if (isOffline) {
            val msg = "Connect to Google Play to purchase."
            _statusMessage.value = msg
            return PurchaseResult.Error(msg)
        }
        return when (val outcome = nextPurchaseOutcome) {
            PurchaseResult.Success -> {
                val alreadyPurchased = activeOwned[productId]?.state == "PURCHASED"
                if (alreadyPurchased) {
                    refreshEntitlements(force = true)
                    PurchaseResult.AlreadyOwned
                } else {
                    grantPurchase(productId, token = "tok-$productId")
                    PurchaseResult.Success
                }
            }
            PurchaseResult.Pending -> {
                simulatePending(productId)
                _statusMessage.value = "Payment pending, ads will be removed when it completes."
                PurchaseResult.Pending
            }
            PurchaseResult.Cancelled -> PurchaseResult.Cancelled
            PurchaseResult.AlreadyOwned -> {
                refreshEntitlements(force = true)
                PurchaseResult.AlreadyOwned
            }
            is PurchaseResult.Error -> {
                _statusMessage.value = outcome.message
                outcome
            }
        }
    }

    suspend fun grantPurchase(productId: String, token: String = "tok-$productId", celebrate: Boolean = true) {
        val now = nowMs()
        val existing = activeOwned[productId]
        val acked = if (existing?.acknowledged == true && existing.state == "PURCHASED") {
            true
        } else {
            acknowledgeCount++
            true
        }
        val entity = EntitlementEntity(
            productId = productId,
            state = "PURCHASED",
            purchaseTimeMs = existing?.purchaseTimeMs ?: now,
            lastSeenMs = now,
            purchaseTokenHash = EntitlementPolicy.sha256Short(token),
            acknowledged = acked
        )
        activeOwned[productId] = entity
        withContext(Dispatchers.IO) { database.entitlementDao().upsert(entity) }
        recomputeFromActive(now, celebrate)
    }

    suspend fun simulatePending(productId: String) {
        val now = nowMs()
        val entity = EntitlementEntity(
            productId = productId,
            state = "PENDING",
            purchaseTimeMs = now,
            lastSeenMs = now,
            purchaseTokenHash = EntitlementPolicy.sha256Short("pending-$productId"),
            acknowledged = false
        )
        activeOwned[productId] = entity
        withContext(Dispatchers.IO) { database.entitlementDao().upsert(entity) }
        recomputeFromActive(now, celebrate = false)
    }

    suspend fun revokeProduct(productId: String) {
        val now = nowMs()
        val existing = activeOwned.remove(productId)
        if (existing != null) {
            withContext(Dispatchers.IO) {
                database.entitlementDao().upsert(existing.copy(state = "REVOKED", lastSeenMs = now))
            }
        }
        recomputeFromActive(now, celebrate = false)
    }

    override suspend fun refreshEntitlements(force: Boolean) {
        val now = nowMs()
        if (!force && lastQueryMs > 0L && (now - lastQueryMs) < BillingIds.REFRESH_THROTTLE_MS) {
            return
        }
        if (isOffline) {
            refreshFromOfflineCache()
            return
        }
        lastQueryMs = now
        recomputeFromActive(now, celebrate = false)
    }

    override suspend fun restore(): Boolean {
        restoreCallCount++
        refreshEntitlements(force = true)
        return _adFree.value.isAdFree
    }

    private suspend fun recomputeFromActive(now: Long, celebrate: Boolean) {
        val wasAdFree = _adFree.value.isAdFree
        val hasLifetime = activeOwned[BillingIds.AD_FREE_LIFETIME]?.state == "PURCHASED"
        val hasMonthly = activeOwned[BillingIds.AD_FREE_MONTHLY]?.state == "PURCHASED"
        val resolved = EntitlementPolicy.resolveFromPurchases(
            hasLifetime = hasLifetime,
            hasMonthly = hasMonthly,
            nowMs = now,
            firstCheckDone = true
        )
        _adFree.value = resolved
        settingsRepository.update {
            it.copy(
                adFreeSource = resolved.source.name,
                adFreeLastVerifiedAtMs = resolved.lastVerifiedAtMs
            )
        }
        if (celebrate && !wasAdFree && resolved.isAdFree) {
            _justPurchasedCelebration.value = true
        }
    }
}
