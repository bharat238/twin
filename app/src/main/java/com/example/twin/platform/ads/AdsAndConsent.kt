package com.example.twin.platform.ads

import android.app.Activity
import android.content.Context
import com.example.BuildConfig
import com.example.twin.domain.model.GameSettings
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.analytics.NoOpCrashReporter
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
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
import kotlinx.coroutines.launch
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
        lastPremiumClosedMs: Long = 0L,
        billingFirstCheckDone: Boolean = true
    ): Boolean {
        if (isAdFree || !billingFirstCheckDone) return false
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

interface UmpBridge {
    fun canRequestAds(): Boolean
    fun isPrivacyOptionsRequired(): Boolean
    suspend fun requestConsentInfoUpdate(activity: Activity): Boolean
    suspend fun loadAndShowConsentFormIfRequired(activity: Activity)
    suspend fun showPrivacyOptionsForm(activity: Activity)
}

class AndroidUmpBridge(context: Context) : UmpBridge {
    private val appContext = context.applicationContext

    override fun canRequestAds(): Boolean =
        runCatching {
            UserMessagingPlatform.getConsentInformation(appContext).canRequestAds()
        }.getOrDefault(false)

    override fun isPrivacyOptionsRequired(): Boolean =
        runCatching {
            UserMessagingPlatform.getConsentInformation(appContext).privacyOptionsRequirementStatus ==
                ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        }.getOrDefault(false)

    override suspend fun requestConsentInfoUpdate(activity: Activity): Boolean =
        withContext(Dispatchers.Main) {
            val consentInfo = UserMessagingPlatform.getConsentInformation(appContext)
            val params = ConsentRequestParameters.Builder().build()
            val done = CompletableDeferred<Boolean>()
            consentInfo.requestConsentInfoUpdate(
                activity,
                params,
                { if (!done.isCompleted) done.complete(true) },
                { if (!done.isCompleted) done.complete(false) }
            )
            done.await()
        }

    override suspend fun loadAndShowConsentFormIfRequired(activity: Activity) {
        withContext(Dispatchers.Main) {
            val done = CompletableDeferred<Unit>()
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                if (!done.isCompleted) done.complete(Unit)
            }
            done.await()
        }
    }

    override suspend fun showPrivacyOptionsForm(activity: Activity) {
        withContext(Dispatchers.Main) {
            val done = CompletableDeferred<Unit>()
            UserMessagingPlatform.showPrivacyOptionsForm(activity) {
                if (!done.isCompleted) done.complete(Unit)
            }
            done.await()
        }
    }
}

interface ConsentController {
    val canRequestAds: StateFlow<Boolean>
    val privacyOptionsRequired: StateFlow<Boolean>
    suspend fun gatherConsent(activity: Activity?)
    fun startGatherConsent(activity: Activity?, canShowFormNow: () -> Boolean = { true }): kotlinx.coroutines.Job
    fun retryIfNeededOnStart(activity: Activity?, canShowFormNow: () -> Boolean = { true })
    suspend fun showPrivacyOptions(activity: Activity?)
}

class RealConsentController(
    context: Context,
    private val appScope: kotlinx.coroutines.CoroutineScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate),
    private val umpBridge: UmpBridge = AndroidUmpBridge(context),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val useRealAds: Boolean = BuildConfig.ENABLE_REAL_ADS
) : ConsentController {
    private val _canRequestAds = MutableStateFlow(false)
    override val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    override val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    private val isGatherRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    private val isFormShowing = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var activeGatherJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var infoUpdateSucceeded: Boolean = false

    @Volatile
    private var lastRetryAttemptMs: Long = Long.MIN_VALUE

    override fun startGatherConsent(
        activity: Activity?,
        canShowFormNow: () -> Boolean
    ): kotlinx.coroutines.Job {
        val existing = activeGatherJob
        if (isGatherRunning.get() && existing != null && existing.isActive) {
            return existing
        }
        if (!isGatherRunning.compareAndSet(false, true)) {
            return activeGatherJob ?: kotlinx.coroutines.Job().apply { complete() }
        }
        val job = appScope.launch {
            try {
                runGatherFlow(activity, canShowFormNow)
            } finally {
                isGatherRunning.set(false)
            }
        }
        activeGatherJob = job
        return job
    }

    override suspend fun gatherConsent(activity: Activity?) {
        startGatherConsent(activity).join()
    }

    override fun retryIfNeededOnStart(activity: Activity?, canShowFormNow: () -> Boolean) {
        if (!useRealAds || activity == null) return
        if (infoUpdateSucceeded) return
        if (isGatherRunning.get() || isFormShowing.get()) return
        if (!canShowFormNow()) return
        val now = nowMs()
        if (lastRetryAttemptMs != Long.MIN_VALUE && (now - lastRetryAttemptMs) < RETRY_COOLDOWN_MS) {
            return
        }
        startGatherConsent(activity, canShowFormNow)
    }

    private suspend fun runGatherFlow(
        activity: Activity?,
        canShowFormNow: () -> Boolean
    ) {
        if (activity == null || !useRealAds) {
            _canRequestAds.value = true
            return
        }
        lastRetryAttemptMs = nowMs()
        refreshStoredConsentFlags()

        // Time-limit ONLY requestConsentInfoUpdate (3s). Never time-limit the form itself.
        val updateSucceeded = withTimeoutOrNull(INFO_UPDATE_TIMEOUT_MS) {
            runCatching { umpBridge.requestConsentInfoUpdate(activity) }.getOrDefault(false)
        } == true

        // Re-read stored state even when info update failed or timed out.
        refreshStoredConsentFlags()

        if (!updateSucceeded) {
            infoUpdateSucceeded = false
            return
        }

        infoUpdateSucceeded = true
        if (!canShowFormNow()) return
        if (!isFormShowing.compareAndSet(false, true)) return
        try {
            runCatching {
                umpBridge.loadAndShowConsentFormIfRequired(activity)
            }
        } finally {
            isFormShowing.set(false)
        }
        refreshStoredConsentFlags()
    }

    private fun refreshStoredConsentFlags() {
        runCatching {
            _canRequestAds.value = umpBridge.canRequestAds()
            _privacyOptionsRequired.value = umpBridge.isPrivacyOptionsRequired()
        }
    }

    override suspend fun showPrivacyOptions(activity: Activity?) {
        if (activity == null || !useRealAds) return
        if (!isFormShowing.compareAndSet(false, true)) return
        try {
            runCatching {
                umpBridge.showPrivacyOptionsForm(activity)
            }
            refreshStoredConsentFlags()
        } finally {
            isFormShowing.set(false)
        }
    }

    companion object {
        const val INFO_UPDATE_TIMEOUT_MS = 3_000L
        const val RETRY_COOLDOWN_MS = 60_000L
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

    override fun startGatherConsent(
        activity: Activity?,
        canShowFormNow: () -> Boolean
    ): kotlinx.coroutines.Job {
        _canRequestAds.value = true
        return kotlinx.coroutines.Job().apply { complete() }
    }

    override fun retryIfNeededOnStart(activity: Activity?, canShowFormNow: () -> Boolean) = Unit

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
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val useRealAds: Boolean = BuildConfig.ENABLE_REAL_ADS,
    private val crashReporter: CrashReporter = NoOpCrashReporter()
) : AdsManager {
    private val appContext = context.applicationContext

    override val isRealSdkActive: Boolean = useRealAds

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
        if (!useRealAds || _isInitialized.value || isAdFreeProvider()) return
        runCatching {
            MobileAds.setRequestConfiguration(AdRequestConfigFactory.build13PlusConfig())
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
        if (!useRealAds || isAdFreeProvider() || !_isInitialized.value || loadingInterstitial) return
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
                        runCatching {
                            crashReporter.recordNonFatal(
                                IllegalStateException("ad_interstitial_load_failed: code=${error.code}, domain=${error.domain}")
                            )
                        }
                    }
                }
            )
        }.onFailure { t ->
            loadingInterstitial = false
            runCatching { crashReporter.recordNonFatal(t) }
        }
    }

    override fun preloadRewarded() {
        val now = nowMs()
        if (!useRealAds || isAdFreeProvider() || !_isInitialized.value || loadingRewarded) return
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
                        runCatching {
                            crashReporter.recordNonFatal(
                                IllegalStateException("ad_rewarded_load_failed: code=${error.code}, domain=${error.domain}")
                            )
                        }
                    }
                }
            )
        }.onFailure { t ->
            loadingRewarded = false
            runCatching { crashReporter.recordNonFatal(t) }
        }
    }

    override suspend fun showInterstitial(activity: Activity?): Boolean {
        if (!useRealAds || isAdFreeProvider() || activity == null) return false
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
                        runCatching {
                            crashReporter.recordNonFatal(
                                IllegalStateException("ad_interstitial_show_failed: code=${error.code}, domain=${error.domain}")
                            )
                        }
                        if (!shown.isCompleted) shown.complete(false)
                    }
                }
                runCatching {
                    ad.show(activity)
                }.onFailure { t ->
                    preloadInterstitial()
                    runCatching { crashReporter.recordNonFatal(t) }
                    if (!shown.isCompleted) shown.complete(false)
                }
                shown.await()
            } ?: false
        }
    }

    override suspend fun showRewarded(activity: Activity?, rewardLabel: String): Boolean {
        if (!useRealAds || isAdFreeProvider() || activity == null) return false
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
                        runCatching {
                            crashReporter.recordNonFatal(
                                IllegalStateException("ad_rewarded_show_failed: code=${error.code}, domain=${error.domain}")
                            )
                        }
                        if (!finished.isCompleted) finished.complete(false)
                    }
                }
                runCatching {
                    ad.show(activity) {
                        earned = true
                    }
                }.onFailure { t ->
                    preloadRewarded()
                    runCatching { crashReporter.recordNonFatal(t) }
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

object AdRequestConfigFactory {
    fun build13PlusConfig(): RequestConfiguration =
        RequestConfiguration.Builder()
            .setTagForChildDirectedTreatment(RequestConfiguration.TAG_FOR_CHILD_DIRECTED_TREATMENT_FALSE)
            .setTagForUnderAgeOfConsent(RequestConfiguration.TAG_FOR_UNDER_AGE_OF_CONSENT_FALSE)
            .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_T)
            .build()
}
