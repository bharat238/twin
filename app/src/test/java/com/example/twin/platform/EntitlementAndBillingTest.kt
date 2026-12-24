package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.EntitlementEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.InputMode
import com.example.twin.platform.ads.AdPolicy
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.billing.BillingIds
import com.example.twin.platform.billing.BillingOfferSelector
import com.example.twin.platform.billing.EntitlementPolicy
import com.example.twin.platform.billing.FakeBillingManager
import com.example.twin.platform.billing.PricingPhaseInfo
import com.example.twin.platform.billing.PurchaseResult
import com.example.twin.platform.billing.RealBillingManager
import com.example.twin.platform.billing.SubscriptionOfferInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EntitlementAndBillingTest {

    private class InMemorySettingsRepository : SettingsRepository {
        private val state = MutableStateFlow(GameSettings())
        override val settings: Flow<GameSettings> = state
        override suspend fun update(transform: (GameSettings) -> GameSettings) {
            state.update(transform)
        }
        override suspend fun setInputMode(mode: InputMode) = update { it.copy(inputMode = mode) }
        override suspend fun markHowToSeen() = update { it.copy(hasSeenHowTo = true) }
        override suspend fun incrementSessionCount() = update { it.copy(sessionCount = it.sessionCount + 1) }
        override suspend fun resetAll() { state.value = GameSettings() }
    }

    private lateinit var context: Context
    private lateinit var db: TwinDatabase
    private lateinit var settingsStore: InMemorySettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = InMemorySettingsRepository()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `pending purchase never unlocks ad free or acknowledges`() = runBlocking {
        var now = 1_000_000L
        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })
        billing.nextPurchaseOutcome = PurchaseResult.Pending

        val result = billing.launchPurchase(null, BillingIds.AD_FREE_MONTHLY)
        assertEquals(PurchaseResult.Pending, result)
        assertFalse(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.NONE, billing.adFree.value.source)
        assertEquals(0, billing.acknowledgeCount)

        val rows = db.entitlementDao().getAll()
        assertEquals(1, rows.size)
        assertEquals("PENDING", rows.first().state)
        assertFalse(rows.first().acknowledged)
    }

    @Test
    fun `monthly then lifetime upgrade acknowledges idempotently and lifetime wins`() = runBlocking {
        var now = 2_000_000L
        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })

        // Purchase monthly -> unlocks and acknowledges once
        val rMonthly = billing.launchPurchase(null, BillingIds.AD_FREE_MONTHLY)
        assertEquals(PurchaseResult.Success, rMonthly)
        assertTrue(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.MONTHLY, billing.adFree.value.source)
        assertEquals(1, billing.acknowledgeCount)

        // Second click on monthly -> AlreadyOwned, no extra acknowledge
        val rDup = billing.launchPurchase(null, BillingIds.AD_FREE_MONTHLY)
        assertEquals(PurchaseResult.AlreadyOwned, rDup)
        assertEquals(1, billing.acknowledgeCount)

        // Restore twice stays idempotent
        assertTrue(billing.restore())
        assertTrue(billing.restore())
        assertEquals(1, billing.acknowledgeCount)

        // Upgrade to Lifetime -> LIFETIME beats MONTHLY
        val rLifetime = billing.launchPurchase(null, BillingIds.AD_FREE_LIFETIME)
        assertEquals(PurchaseResult.Success, rLifetime)
        assertTrue(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.LIFETIME, billing.adFree.value.source)
        assertEquals(2, billing.acknowledgeCount)

        // Even if monthly is later cancelled/revoked, LIFETIME keeps ad-free
        billing.revokeProduct(BillingIds.AD_FREE_MONTHLY)
        assertTrue(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.LIFETIME, billing.adFree.value.source)
    }

    @Test
    fun `refund revokes access and clears cached state`() = runBlocking {
        var now = 5_000_000L
        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })

        billing.launchPurchase(null, BillingIds.AD_FREE_LIFETIME)
        assertTrue(billing.adFree.value.isAdFree)

        now += 10_000L
        billing.revokeProduct(BillingIds.AD_FREE_LIFETIME)
        assertFalse(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.NONE, billing.adFree.value.source)
        assertEquals("NONE", settingsStore.settings.first().adFreeSource)
        assertEquals("REVOKED", db.entitlementDao().getAll().first { it.productId == BillingIds.AD_FREE_LIFETIME }.state)
    }

    @Test
    fun `offline grace allows monthly for 3 days and lifetime permanently`() = runBlocking {
        val verifiedAt = 10_000_000L
        // Monthly offline within 3 days -> still active
        val withinGrace = EntitlementPolicy.resolveOfflineFallback(
            cachedSource = AdFreeSource.MONTHLY.name,
            lastVerifiedAtMs = verifiedAt,
            nowMs = verifiedAt + BillingIds.OFFLINE_MONTHLY_GRACE_MS - 1_000L
        )
        assertTrue(withinGrace.isAdFree)
        assertEquals(AdFreeSource.MONTHLY, withinGrace.source)

        // Monthly offline past 3 days -> expires until next Play Billing check
        val expiredGrace = EntitlementPolicy.resolveOfflineFallback(
            cachedSource = AdFreeSource.MONTHLY.name,
            lastVerifiedAtMs = verifiedAt,
            nowMs = verifiedAt + BillingIds.OFFLINE_MONTHLY_GRACE_MS + 1_000L
        )
        assertFalse(expiredGrace.isAdFree)
        assertEquals(AdFreeSource.NONE, expiredGrace.source)

        // Lifetime offline past 30 days -> always active
        val lifetimeOffline = EntitlementPolicy.resolveOfflineFallback(
            cachedSource = AdFreeSource.LIFETIME.name,
            lastVerifiedAtMs = verifiedAt,
            nowMs = verifiedAt + BillingIds.OFFLINE_MONTHLY_GRACE_MS * 10L
        )
        assertTrue(lifetimeOffline.isAdFree)
        assertEquals(AdFreeSource.LIFETIME, lifetimeOffline.source)

        // RealBillingManager loads cached offline entitlement cleanly under Robolectric
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        settingsStore.update {
            it.copy(
                adFreeSource = AdFreeSource.LIFETIME.name,
                adFreeLastVerifiedAtMs = verifiedAt
            )
        }
        val realBilling = RealBillingManager(context, db, settingsStore, scope, useRealBilling = false)
        realBilling.connect()
        assertTrue(realBilling.adFree.value.isAdFree)
        assertEquals(AdFreeSource.LIFETIME, realBilling.adFree.value.source)
        scope.cancel()
    }

    @Test
    fun `ad free and recent premium exit suppress interstitials`() {
        val settings = GameSettings(
            completedRunsCount = 10,
            runsSinceLastInterstitial = 3,
            lastInterstitialMs = 1_000L
        )
        val now = 100_000L
        // Normal eligible case passes
        assertTrue(
            AdPolicy.shouldShowInterstitial(
                settings = settings,
                isAdFree = false,
                runDurationMs = 12_000L,
                watchedRewardedThisRun = false,
                lastBoardTouchMs = 90_000L,
                nowMs = now,
                lastPremiumClosedMs = 0L
            )
        )
        // Ad-free suppresses interstitial
        assertFalse(
            AdPolicy.shouldShowInterstitial(
                settings = settings,
                isAdFree = true,
                runDurationMs = 12_000L,
                watchedRewardedThisRun = false,
                lastBoardTouchMs = 90_000L,
                nowMs = now
            )
        )
        // Recent PremiumScreen close suppresses interstitial
        assertFalse(
            AdPolicy.shouldShowInterstitial(
                settings = settings,
                isAdFree = false,
                runDurationMs = 12_000L,
                watchedRewardedThisRun = false,
                lastBoardTouchMs = 90_000L,
                nowMs = now,
                lastPremiumClosedMs = now - 5_000L
            )
        )
    }

    @Test
    fun `firstCheckDone suppresses ads during slow query on stale monthly and releases after check or timeout`() = runBlocking {
        val verifiedAt = 1_000_000L
        val now = verifiedAt + BillingIds.OFFLINE_MONTHLY_GRACE_MS + 5_000L
        settingsStore.update {
            it.copy(
                adFreeSource = AdFreeSource.MONTHLY.name,
                adFreeLastVerifiedAtMs = verifiedAt
            )
        }
        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })
        // Pre-check offline cache loads expired monthly -> isAdFree=false, firstCheckDone=false
        billing.refreshFromOfflineCache()
        assertFalse(billing.adFree.value.isAdFree)
        assertFalse(billing.adFree.value.firstCheckDone)

        val eligibleSettings = GameSettings(
            completedRunsCount = 5,
            runsSinceLastInterstitial = 3,
            lastInterstitialMs = 1_000L
        )
        assertFalse(
            AdPolicy.shouldShowInterstitial(
                settings = eligibleSettings,
                isAdFree = billing.adFree.value.isAdFree,
                runDurationMs = 12_000L,
                watchedRewardedThisRun = false,
                lastBoardTouchMs = 90_000L,
                nowMs = 100_000L,
                billingFirstCheckDone = billing.adFree.value.firstCheckDone
            )
        )

        // Timeout fires while slow connect is still pending -> firstCheckDone becomes true
        billing.connectTimeoutMs = 60L
        billing.simulatedConnectDelayMs = 250L
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Unconfined)
            .let { scope ->
                val j = scope.launch { billing.connect() }
                kotlinx.coroutines.withTimeout(5_000L) {
                    while (!billing.adFree.value.firstCheckDone) kotlinx.coroutines.delay(5L)
                }
                assertTrue("Timeout safety net must flip firstCheckDone", billing.adFree.value.firstCheckDone)
                assertFalse(billing.adFree.value.isAdFree)
                assertTrue(
                    AdPolicy.shouldShowInterstitial(
                        settings = eligibleSettings,
                        isAdFree = billing.adFree.value.isAdFree,
                        runDurationMs = 12_000L,
                        watchedRewardedThisRun = false,
                        lastBoardTouchMs = 90_000L,
                        nowMs = 100_000L,
                        billingFirstCheckDone = billing.adFree.value.firstCheckDone
                    )
                )
                j.join()
                scope.cancel()
            }

        // Fast query returning not-owned also marks firstCheckDone=true and allows ads
        val billing2 = FakeBillingManager(db, settingsStore, nowMs = { now })
        billing2.connect()
        assertTrue(billing2.adFree.value.firstCheckDone)
        assertFalse(billing2.adFree.value.isAdFree)
    }

    @Test
    fun `incremental monthly purchase preserves stored lifetime entitlement`() = runBlocking {
        val now = 20_000_000L
        db.entitlementDao().upsert(
            EntitlementEntity(
                productId = BillingIds.AD_FREE_LIFETIME,
                state = "PURCHASED",
                purchaseTimeMs = now - 5_000L,
                lastSeenMs = now - 5_000L,
                purchaseTokenHash = "tok-life",
                acknowledged = true
            )
        )
        val stored = db.entitlementDao().getAll()
        val resolved = EntitlementPolicy.resolveIncrementalWithStored(
            callbackPurchasedIds = setOf(BillingIds.AD_FREE_MONTHLY),
            storedRows = stored,
            nowMs = now
        )
        assertTrue(resolved.isAdFree)
        assertEquals(AdFreeSource.LIFETIME, resolved.source)

        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })
        billing.launchPurchase(null, BillingIds.AD_FREE_LIFETIME)
        assertEquals(AdFreeSource.LIFETIME, billing.adFree.value.source)
        billing.launchPurchase(null, BillingIds.AD_FREE_MONTHLY)
        assertEquals(AdFreeSource.LIFETIME, billing.adFree.value.source)
        assertEquals(AdFreeSource.LIFETIME.name, settingsStore.settings.first().adFreeSource)
    }

    @Test
    fun `refunding lifetime while monthly remains active falls back cleanly to monthly`() = runBlocking {
        var now = 30_000_000L
        val billing = FakeBillingManager(db, settingsStore, nowMs = { now })
        billing.launchPurchase(null, BillingIds.AD_FREE_MONTHLY)
        billing.launchPurchase(null, BillingIds.AD_FREE_LIFETIME)
        assertEquals(AdFreeSource.LIFETIME, billing.adFree.value.source)

        now += 10_000L
        billing.revokeProduct(BillingIds.AD_FREE_LIFETIME)
        assertTrue(billing.adFree.value.isAdFree)
        assertEquals(AdFreeSource.MONTHLY, billing.adFree.value.source)
        assertEquals(AdFreeSource.MONTHLY.name, settingsStore.settings.first().adFreeSource)
    }

    @Test
    fun `monthly offer selection skips free trial phase and uses recurring price`() {
        val trialOnlyOffers = listOf(
            SubscriptionOfferInfo(
                basePlanId = BillingIds.MONTHLY_BASE_PLAN,
                offerId = "free-7d-trial",
                offerToken = "tok-trial",
                pricingPhases = listOf(
                    PricingPhaseInfo(formattedPrice = "Free", priceAmountMicros = 0L, recurrenceMode = 2, billingCycleCount = 1),
                    PricingPhaseInfo(formattedPrice = "$0.99", priceAmountMicros = 990_000L, recurrenceMode = 1, billingCycleCount = 0)
                )
            )
        )
        val pickedTrial = BillingOfferSelector.selectMonthlyOffer(trialOnlyOffers)
        assertEquals("tok-trial", pickedTrial?.offerToken)
        assertEquals("$0.99", BillingOfferSelector.recurringFormattedPrice(pickedTrial))

        val mixedOffers = listOf(
            trialOnlyOffers.first(),
            SubscriptionOfferInfo(
                basePlanId = BillingIds.MONTHLY_BASE_PLAN,
                offerId = null,
                offerToken = "tok-base-monthly",
                pricingPhases = listOf(
                    PricingPhaseInfo(formattedPrice = "$0.99", priceAmountMicros = 990_000L, recurrenceMode = 1, billingCycleCount = 0)
                )
            )
        )
        val pickedBase = BillingOfferSelector.selectMonthlyOffer(mixedOffers)
        assertEquals("tok-base-monthly", pickedBase?.offerToken)
        assertEquals("$0.99", BillingOfferSelector.recurringFormattedPrice(pickedBase))
    }
}
