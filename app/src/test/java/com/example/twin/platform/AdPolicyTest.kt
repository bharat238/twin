package com.example.twin.platform

import com.example.twin.domain.model.GameSettings
import com.example.twin.platform.ads.AdPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPolicyTest {

    private val eligibleSettings = GameSettings(
        completedRunsCount = 5,
        runsSinceLastInterstitial = 2,
        lastInterstitialMs = 10_000L
    )

    @Test
    fun `interstitial is eligible only when all 7 rules pass`() {
        assertTrue(
            AdPolicy.shouldShowInterstitial(
                settings = eligibleSettings,
                isAdFree = false,
                runDurationMs = 10_000L,
                watchedRewardedThisRun = false,
                lastBoardTouchMs = 50_000L,
                nowMs = 55_000L
            )
        )
    }

    @Test
    fun `interstitial respects each suppression rule individually`() {
        val now = 55_000L
        val lastTouch = 50_000L

        // 1. Ad-free disables interstitials
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings, isAdFree = true, 10_000L, false, lastTouch, now))

        // 2. Grace period: first 2 runs ever
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings.copy(completedRunsCount = 2), false, 10_000L, false, lastTouch, now))

        // 3. No double-ads after Rewarded Continue
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings, false, 10_000L, watchedRewardedThisRun = true, lastTouch, now))

        // 4. Short runs (< 8s) skip interstitial
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings, false, 7_999L, false, lastTouch, now))

        // 5. Run cadence (< 2 runs since last interstitial)
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings.copy(runsSinceLastInterstitial = 1), false, 10_000L, false, lastTouch, now))

        // 6. Time cooldown (< 40s since last interstitial)
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings, false, 10_000L, false, lastTouch, nowMs = 49_999L))

        // 7. Board touch grace (< 1.2s after last touch prevents accidental taps)
        assertFalse(AdPolicy.shouldShowInterstitial(eligibleSettings, false, 10_000L, false, lastBoardTouchMs = now - 1_199L, nowMs = now))
    }

    @Test
    fun `rewarded continue threshold requires score at least 8`() {
        assertEquals(8, AdPolicy.MIN_SCORE_FOR_CONTINUE)
    }
}
