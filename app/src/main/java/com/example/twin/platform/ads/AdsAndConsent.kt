package com.example.twin.platform.ads

import com.example.twin.domain.model.ConsentStatus
import com.example.twin.domain.model.GameSettings
import com.example.twin.engine.GameMode
import kotlinx.coroutines.delay

/**
 * Single source of truth for ad frequency & eligibility rules (Section 18, 19).
 */
object AdPolicy {
    const val MIN_SESSIONS_FOR_INTERSTITIAL = 4
    const val MIN_RUNS_BETWEEN_INTERSTITIALS = 3
    const val MIN_SECONDS_BETWEEN_INTERSTITIALS = 90L
    const val MIN_RUN_DURATION_MS_FOR_INTERSTITIAL = 10_000L
    const val MIN_SCORE_FOR_CONTINUE = 8

    fun shouldShowInterstitial(
        settings: GameSettings,
        removeAdsOwned: Boolean,
        mode: GameMode,
        runDurationMs: Long,
        watchedRewardedThisRun: Boolean,
        nowMs: Long
    ): Boolean {
        if (removeAdsOwned) return false
        if (settings.consentStatus == ConsentStatus.UNKNOWN) return false
        if (settings.sessionCount < MIN_SESSIONS_FOR_INTERSTITIAL) return false
        if (mode == GameMode.DAILY || mode == GameMode.ZEN || mode == GameMode.TUTORIAL) return false
        if (watchedRewardedThisRun) return false
        if (runDurationMs <= MIN_RUN_DURATION_MS_FOR_INTERSTITIAL) return false
        if (settings.runsSinceLastInterstitial < MIN_RUNS_BETWEEN_INTERSTITIALS) return false
        if (nowMs - settings.lastInterstitialMs < MIN_SECONDS_BETWEEN_INTERSTITIALS * 1000L) return false
        return true
    }
}

interface ConsentManager {
    val privacyOptionsRequired: Boolean
    suspend fun resolveConsent(personalised: Boolean): ConsentStatus
}

class FakeConsentManager : ConsentManager {
    override val privacyOptionsRequired: Boolean = true
    override suspend fun resolveConsent(personalised: Boolean): ConsentStatus =
        if (personalised) ConsentStatus.PERSONALISED else ConsentStatus.NON_PERSONALISED
}

interface AdsManager {
    val isRealSdkActive: Boolean
    fun initialize(consentStatus: ConsentStatus)
    suspend fun showInterstitial(): Boolean
    suspend fun showRewarded(rewardLabel: String): Boolean
}

/**
 * Safe sandbox/offline AdsManager implementation used until AdMob IDs & SDK are wired.
 */
class FakeAdsManager : AdsManager {
    override val isRealSdkActive: Boolean = false

    override fun initialize(consentStatus: ConsentStatus) {
        // No-op in fake implementation
    }

    override suspend fun showInterstitial(): Boolean {
        return false
    }

    override suspend fun showRewarded(rewardLabel: String): Boolean {
        delay(220)
        return true
    }
}
