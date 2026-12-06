package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.domain.model.GameSettings
import com.example.twin.platform.ads.AdPolicy
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.platform.billing.BillingIds
import com.example.twin.platform.billing.EntitlementPolicy
import com.example.twin.platform.billing.FakeBillingManager
import com.example.twin.platform.billing.PurchaseResult
import com.example.twin.platform.billing.RealBillingManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

    private lateinit var context: Context
    private lateinit var db: TwinDatabase
    private lateinit var settingsStore: SettingsStore

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        settingsStore.resetAll()
    }

    @After
    fun tearDown() = runBlocking {
        settingsStore.resetAll()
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
        val realBilling = RealBillingManager(context, db, settingsStore, scope)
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
}
