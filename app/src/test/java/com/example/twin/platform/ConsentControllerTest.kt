package com.example.twin.platform

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.twin.platform.ads.RealConsentController
import com.example.twin.platform.ads.UmpBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConsentControllerTest {

    private class FakeUmpBridge : UmpBridge {
        var storedCanRequestAds: Boolean = false
        var storedPrivacyRequired: Boolean = false
        var infoUpdateShouldSucceed: Boolean = true
        var infoUpdateCallCount: Int = 0
        var infoUpdateDelayMs: Long = 0L
        var showFormCallCount: Int = 0
        var formGate: CompletableDeferred<Unit>? = null

        override fun canRequestAds(): Boolean = storedCanRequestAds
        override fun isPrivacyOptionsRequired(): Boolean = storedPrivacyRequired

        override suspend fun requestConsentInfoUpdate(activity: Activity): Boolean {
            infoUpdateCallCount++
            if (infoUpdateDelayMs > 0L) delay(infoUpdateDelayMs)
            return infoUpdateShouldSucceed
        }

        override suspend fun loadAndShowConsentFormIfRequired(activity: Activity) {
            showFormCallCount++
            formGate?.await()
        }

        override suspend fun showPrivacyOptionsForm(activity: Activity) = Unit
    }

    @Test
    fun `form answering after splash timeout is not cancelled and updates canRequestAds`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        val bridge = FakeUmpBridge().apply {
            storedCanRequestAds = false
            storedPrivacyRequired = false
            infoUpdateShouldSucceed = true
            formGate = CompletableDeferred()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = RealConsentController(
                context = ctx,
                appScope = scope,
                umpBridge = bridge,
                useRealAds = true
            )

            val job = controller.startGatherConsent(activity) { true }
            // Simulate Splash moving on after short wait while form remains open
            withTimeoutOrNull(100L) { job.join() }

            assertTrue("Consent job in appScope must keep running after splash timeout", job.isActive)
            assertFalse(controller.canRequestAds.value)
            assertEquals(1, bridge.showFormCallCount)

            // User eventually accepts EEA/UK consent form
            bridge.storedCanRequestAds = true
            bridge.storedPrivacyRequired = true
            bridge.formGate!!.complete(Unit)
            job.join()

            assertTrue(controller.canRequestAds.value)
            assertTrue(controller.privacyOptionsRequired.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `failed info update reads stored consent and retries on ON_START with 60s throttle`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        var now = 100_000L
        val bridge = FakeUmpBridge().apply {
            storedCanRequestAds = true // e.g. returning non-EEA user offline
            infoUpdateShouldSucceed = false
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = RealConsentController(
                context = ctx,
                appScope = scope,
                umpBridge = bridge,
                nowMs = { now },
                useRealAds = true
            )

            controller.gatherConsent(activity)
            assertEquals(1, bridge.infoUpdateCallCount)
            assertEquals(0, bridge.showFormCallCount)
            assertTrue("Stored consent flag must be read after failed update", controller.canRequestAds.value)

            // Within 60s cooldown -> ON_START retry is throttled
            now += 30_000L
            controller.retryIfNeededOnStart(activity) { true }
            assertEquals(1, bridge.infoUpdateCallCount)

            // Past 60s cooldown -> ON_START retries and succeeds
            now += 35_000L
            bridge.infoUpdateShouldSucceed = true
            controller.retryIfNeededOnStart(activity) { true }
            kotlinx.coroutines.withTimeout(5_000L) {
                while (bridge.infoUpdateCallCount < 2 || bridge.showFormCallCount < 1) delay(5L)
            }
            assertEquals(2, bridge.infoUpdateCallCount)
            assertEquals(1, bridge.showFormCallCount)

            // Subsequent ON_START no longer retries once info update succeeded
            now += 120_000L
            controller.retryIfNeededOnStart(activity) { true }
            delay(25)
            assertEquals(2, bridge.infoUpdateCallCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `form never opens during gameplay and never opens twice concurrently`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        val bridge = FakeUmpBridge().apply {
            infoUpdateShouldSucceed = true
            formGate = CompletableDeferred()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = RealConsentController(
                context = ctx,
                appScope = scope,
                umpBridge = bridge,
                useRealAds = true
            )

            // During active gameplay (canShowFormNow = false), form must not show
            controller.startGatherConsent(activity) { false }.join()
            assertEquals(0, bridge.showFormCallCount)

            // Outside gameplay, starting twice concurrently opens at most one form
            val first = controller.startGatherConsent(activity) { true }
            val second = controller.startGatherConsent(activity) { true }
            controller.retryIfNeededOnStart(activity) { true }
            assertEquals(1, bridge.showFormCallCount)
            bridge.formGate!!.complete(Unit)
            first.join()
            second.join()
        } finally {
            scope.cancel()
        }
    }
}
