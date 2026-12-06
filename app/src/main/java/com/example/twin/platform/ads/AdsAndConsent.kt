package com.example.twin.platform.ads

import android.app.Activity
import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.twin.domain.model.GameSettings
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Single source of truth for ad frequency & eligibility rules.
 */
object AdPolicy {
    const val MIN_RUNS_EVER_BEFORE_INTERSTITIAL = 2
    const val MIN_RUNS_BETWEEN_INTERSTITIALS = 2
    const val MIN_SECONDS_BETWEEN_INTERSTITIALS = 40L
    const val MIN_RUN_DURATION_MS_FOR_INTERSTITIAL = 8_000L
    const val MIN_BOARD_TOUCH_GRACE_MS = 1_200L
    const val MIN_PREMIUM_CLOSE_GRACE_MS = 10_000L
    const val MIN_SCORE_FOR_CONTINUE = 8

    fun shouldShowInterstitial(
        settings: GameSettings,
        isAdFree: Boolean,
        runDurationMs: Long,
        watchedRewardedThisRun: Boolean,
        lastBoardTouchMs: Long,
        nowMs: Long,
        lastPremiumClosedMs: Long = 0L
    ): Boolean {
        if (isAdFree) return false
        if (settings.completedRunsCount <= MIN_RUNS_EVER_BEFORE_INTERSTITIAL) return false
        if (watchedRewardedThisRun) return false
        if (runDurationMs < MIN_RUN_DURATION_MS_FOR_INTERSTITIAL) return false
        if (settings.runsSinceLastInterstitial < MIN_RUNS_BETWEEN_INTERSTITIALS) return false
        if (nowMs - settings.lastInterstitialMs < MIN_SECONDS_BETWEEN_INTERSTITIALS * 1000L) return false
        if (nowMs - lastBoardTouchMs < MIN_BOARD_TOUCH_GRACE_MS) return false
        if (lastPremiumClosedMs > 0L && nowMs >= lastPremiumClosedMs && nowMs - lastPremiumClosedMs < MIN_PREMIUM_CLOSE_GRACE_MS) return false
        return true
    }
}

interface ConsentController {
    val canRequestAds: StateFlow<Boolean>
    val privacyOptionsRequired: StateFlow<Boolean>
    suspend fun gatherConsent(activity: Activity?)
    suspend fun showPrivacyOptions(activity: Activity?)
}

class RealConsentController(context: Context) : ConsentController {
    private val appContext = context.applicationContext
    private val _canRequestAds = MutableStateFlow(false)
    override val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    override val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    override suspend fun gatherConsent(activity: Activity?) {
        if (activity == null || Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
            _canRequestAds.value = true
            return
        }
        withContext(Dispatchers.Main) {
            withTimeoutOrNull(3_000L) {
                runCatching {
                    val consentInfo = UserMessagingPlatform.getConsentInformation(appContext)
                    _canRequestAds.value = consentInfo.canRequestAds()
                    val params = ConsentRequestParameters.Builder().build()

                    val updateDone = CompletableDeferred<Unit>()
                    consentInfo.requestConsentInfoUpdate(
                        activity,
                        params,
                        { updateDone.complete(Unit) },
                        { updateDone.complete(Unit) }
                    )
                    updateDone.await()

                    val formDone = CompletableDeferred<Unit>()
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                        formDone.complete(Unit)
                    }
                    formDone.await()

                    _canRequestAds.value = consentInfo.canRequestAds()
                    _privacyOptionsRequired.value =
                        consentInfo.privacyOptionsRequirementStatus ==
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                }
            }
            runCatching {
                val consentInfo = UserMessagingPlatform.getConsentInformation(appContext)
                _canRequestAds.value = consentInfo.canRequestAds()
                _privacyOptionsRequired.value =
                    consentInfo.privacyOptionsRequirementStatus ==
                    ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
            }
        }
    }

    override suspend fun showPrivacyOptions(activity: Activity?) {
        if (activity == null) return
        withContext(Dispatchers.Main) {
            withTimeoutOrNull(10_000L) {
                runCatching {
                    val done = CompletableDeferred<Unit>()
                    UserMessagingPlatform.showPrivacyOptionsForm(activity) {
                        done.complete(Unit)
                    }
                    done.await()
                    val consentInfo = UserMessagingPlatform.getConsentInformation(appContext)
                    _canRequestAds.value = consentInfo.canRequestAds()
                    _privacyOptionsRequired.value =
                        consentInfo.privacyOptionsRequirementStatus ==
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                }
            }
        }
    }
}

class FakeConsentController(
    initialPrivacyRequired: Boolean = false
) : ConsentController {
    private val _canRequestAds = MutableStateFlow(true)
    override val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(initialPrivacyRequired)
    override val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    override suspend fun gatherConsent(activity: Activity?) {
        _canRequestAds.value = true
    }

    override suspend fun showPrivacyOptions(activity: Activity?) = Unit
}

interface AdsManager {
    val isRealSdkActive: Boolean
    val isInitialized: StateFlow<Boolean>
    fun initialize()
    fun preloadInterstitial()
    fun preloadRewarded()
    suspend fun showInterstitial(activity: Activity?): Boolean
    suspend fun showRewarded(activity: Activity?, rewardLabel: String): Boolean
}

class RealAdsManager(
    context: Context,
    private val isAdFreeProvider: () -> Boolean = { false },
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : AdsManager {
    private val appContext = context.applicationContext
    private val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    override val isRealSdkActive: Boolean = !isRobolectric

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private var interstitialAd: InterstitialAd? = null
    private var interstitialLoadedAtMs: Long = 0L
    private var loadingInterstitial = false
    private var interstitialBackoffSec = 2L
    private var nextInterstitialRetryMs = 0L

    private var rewardedAd: RewardedAd? = null
    private var rewardedLoadedAtMs: Long = 0L
    private var loadingRewarded = false
    private var rewardedBackoffSec = 2L
    private var nextRewardedRetryMs = 0L

    override fun initialize() {
        if (isRobolectric || _isInitialized.value || isAdFreeProvider()) return
        runCatching {
            MobileAds.initialize(appContext) {
                _isInitialized.value = true
                if (!isAdFreeProvider()) {
                    preloadInterstitial()
                    preloadRewarded()
                }
            }
        }
    }

    override fun preloadInterstitial() {
        val now = nowMs()
        if (isRobolectric || isAdFreeProvider() || !_isInitialized.value || loadingInterstitial) return
        if (interstitialAd != null && now - interstitialLoadedAtMs < 55L * 60_000L) return
        if (now < nextInterstitialRetryMs) return
        interstitialAd = null
        loadingInterstitial = true
        runCatching {
            InterstitialAd.load(
                appContext,
                BuildConfig.AD_INTERSTITIAL_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                        interstitialLoadedAtMs = nowMs()
                        interstitialBackoffSec = 2L
                        nextInterstitialRetryMs = 0L
                        loadingInterstitial = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                        loadingInterstitial = false
                        nextInterstitialRetryMs = nowMs() + interstitialBackoffSec * 1000L
                        interstitialBackoffSec = (interstitialBackoffSec * 2L).coerceAtMost(60L)
                    }
                }
            )
        }.onFailure {
            loadingInterstitial = false
        }
    }

    override fun preloadRewarded() {
        val now = nowMs()
        if (isRobolectric || isAdFreeProvider() || !_isInitialized.value || loadingRewarded) return
        if (rewardedAd != null && now - rewardedLoadedAtMs < 55L * 60_000L) return
        if (now < nextRewardedRetryMs) return
        rewardedAd = null
        loadingRewarded = true
        runCatching {
            RewardedAd.load(
                appContext,
                BuildConfig.AD_REWARDED_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                        rewardedLoadedAtMs = nowMs()
                        rewardedBackoffSec = 2L
                        nextRewardedRetryMs = 0L
                        loadingRewarded = false
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedAd = null
                        loadingRewarded = false
                        nextRewardedRetryMs = nowMs() + rewardedBackoffSec * 1000L
                        rewardedBackoffSec = (rewardedBackoffSec * 2L).coerceAtMost(60L)
                    }
                }
            )
        }.onFailure {
            loadingRewarded = false
        }
    }

    override suspend fun showInterstitial(activity: Activity?): Boolean {
        if (isRobolectric || isAdFreeProvider() || activity == null) return false
        val ad = interstitialAd
        if (ad == null || nowMs() - interstitialLoadedAtMs >= 55L * 60_000L) {
            interstitialAd = null
            preloadInterstitial()
            return false
        }
        interstitialAd = null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(20_000L) {
                val shown = CompletableDeferred<Boolean>()
                ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                    override fun onAdDismissedFullScreenContent() {
                        preloadInterstitial()
                        if (!shown.isCompleted) shown.complete(true)
                    }

                    override fun onAdFailedToShowFullScreenContent(error: AdError) {
                        preloadInterstitial()
                        if (!shown.isCompleted) shown.complete(false)
                    }
                }
                runCatching {
                    ad.show(activity)
                }.onFailure {
                    preloadInterstitial()
                    if (!shown.isCompleted) shown.complete(false)
                }
                shown.await()
            } ?: false
        }
    }

    override suspend fun showRewarded(activity: Activity?, rewardLabel: String): Boolean {
        if (isRobolectric || isAdFreeProvider() || activity == null) return false
        val ad = rewardedAd
        if (ad == null || nowMs() - rewardedLoadedAtMs >= 55L * 60_000L) {
            rewardedAd = null
            preloadRewarded()
            return false
        }
        rewardedAd = null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(45_000L) {
                val finished = CompletableDeferred<Boolean>()
                var earned = false
                ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                    override fun onAdDismissedFullScreenContent() {
                        preloadRewarded()
                        if (!finished.isCompleted) finished.complete(earned)
                    }

                    override fun onAdFailedToShowFullScreenContent(error: AdError) {
                        preloadRewarded()
                        if (!finished.isCompleted) finished.complete(false)
                    }
                }
                runCatching {
                    ad.show(activity) {
                        earned = true
                    }
                }.onFailure {
                    preloadRewarded()
                    if (!finished.isCompleted) finished.complete(false)
                }
                finished.await()
            } ?: false
        }
    }
}

class FakeAdsManager(
    var shouldSucceedInterstitial: Boolean = false,
    var shouldSucceedRewarded: Boolean = true
) : AdsManager {
    override val isRealSdkActive: Boolean = false
    private val _isInitialized = MutableStateFlow(true)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    var interstitialShowCount: Int = 0
    var rewardedShowCount: Int = 0

    override fun initialize() {
        _isInitialized.value = true
    }

    override fun preloadInterstitial() = Unit

    override fun preloadRewarded() = Unit

    override suspend fun showInterstitial(activity: Activity?): Boolean {
        if (shouldSucceedInterstitial) {
            interstitialShowCount++
            return true
        }
        return false
    }

    override suspend fun showRewarded(activity: Activity?, rewardLabel: String): Boolean {
        delay(80)
        return if (shouldSucceedRewarded) {
            rewardedShowCount++
            true
        } else {
            false
        }
    }
}
