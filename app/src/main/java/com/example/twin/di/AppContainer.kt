package com.example.twin.di

import android.content.Context
import com.example.BuildConfig
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.repo.TwinRepository
import com.example.twin.domain.repo.WalletSyncBridge
import com.example.twin.platform.ads.AdsManager
import com.example.twin.platform.ads.ConsentController
import com.example.twin.platform.ads.FakeAdsManager
import com.example.twin.platform.ads.FakeConsentController
import com.example.twin.platform.ads.RealAdsManager
import com.example.twin.platform.ads.RealConsentController
import com.example.twin.platform.analytics.Analytics
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.analytics.NoOpAnalytics
import com.example.twin.platform.analytics.NoOpCrashReporter
import com.example.twin.platform.audio.AudioEngine
import com.example.twin.platform.billing.BillingManager
import com.example.twin.platform.billing.FakeBillingManager
import com.example.twin.platform.billing.RealBillingManager
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.PlayGamesManager
import com.example.twin.platform.games.RealPlayGamesManager
import com.example.twin.platform.haptics.HapticsManager
import com.example.twin.data.prefs.SocialIdentityStore
import com.example.twin.data.prefs.SocialStore
import com.example.twin.platform.notifications.ReminderScheduler
import com.example.twin.platform.notifications.TwinReminderPolicy
import com.example.twin.platform.social.CredentialManagerGoogleIdTokenProvider
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FirebaseSocialBackend
import com.example.twin.platform.social.GoogleIdTokenProvider
import com.example.twin.platform.social.SocialBackend
import com.example.twin.platform.social.UnavailableSocialBackend
import com.example.twin.ui.debug.DefaultDeveloperTools
import com.example.twin.ui.debug.DeveloperTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Manual dependency container for Twin's single-game architecture.
 */
class AppContainer(
    context: Context,
    val useRealAds: Boolean = BuildConfig.ENABLE_REAL_ADS,
    val useRealBilling: Boolean = BuildConfig.ENABLE_REAL_BILLING,
    val useRealPlayGames: Boolean = BuildConfig.ENABLE_REAL_PLAY_GAMES,
    val useRealSocial: Boolean = BuildConfig.HAS_GOOGLE_SERVICES_JSON && BuildConfig.ENABLE_REAL_SOCIAL,
    val isReleaseBuild: Boolean = !BuildConfig.DEBUG,
    val developerTools: DeveloperTools = DefaultDeveloperTools
) {
    constructor(context: Context, useRealSdks: Boolean) : this(
        context = context,
        useRealAds = useRealSdks && BuildConfig.ENABLE_REAL_ADS,
        useRealBilling = useRealSdks && BuildConfig.ENABLE_REAL_BILLING,
        useRealPlayGames = useRealSdks && BuildConfig.ENABLE_REAL_PLAY_GAMES,
        useRealSocial = useRealSdks && BuildConfig.HAS_GOOGLE_SERVICES_JSON && BuildConfig.ENABLE_REAL_SOCIAL,
        isReleaseBuild = !BuildConfig.DEBUG,
        developerTools = DefaultDeveloperTools
    )

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var lastPremiumClosedMs: Long = 0L

    private val _pendingCompeteTab = MutableStateFlow<String?>(null)
    val pendingCompeteTab: StateFlow<String?> = _pendingCompeteTab.asStateFlow()

    fun setPendingCompeteTab(tab: String?) {
        _pendingCompeteTab.value = tab
    }

    val analytics: Analytics by lazy { NoOpAnalytics() }
    val crashReporter: CrashReporter by lazy { NoOpCrashReporter() }

    val database: TwinDatabase by lazy { TwinDatabase.create(appContext, crashReporter = crashReporter) }
    val settingsRepository: SettingsRepository by lazy { SettingsStore(appContext) }
    val twinRepository: TwinRepository by lazy { TwinRepositoryImpl(database, settingsRepository) }
    val socialStore: SocialStore by lazy { SocialIdentityStore(appContext) }

    val audioEngine: AudioEngine by lazy { AudioEngine(appContext, appScope) }
    val hapticsManager: HapticsManager by lazy { HapticsManager(appContext) }

    @Volatile
    var googleIdTokenProvider: GoogleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()

    val socialBackend: SocialBackend by lazy {
        val milestoneHook: suspend (Int) -> Boolean = { wins ->
            twinRepository.syncChallengeWinMilestone(wins)
        }
        val restoreBestHook: suspend (Int) -> Unit = { cloudBest ->
            twinRepository.restoreBestScore(cloudBest)
        }
        val clearLocalScoreHook: suspend () -> Unit = {
            twinRepository.clearScoreAndRuns()
        }
        val walletBridge = twinRepository as? WalletSyncBridge
        when {
            useRealSocial -> FirebaseSocialBackend(
                context = appContext,
                store = socialStore,
                crashReporter = crashReporter,
                onChallengeWinMilestone = milestoneHook,
                onCloudBestRestored = restoreBestHook,
                onLocalIdentityCleared = clearLocalScoreHook,
                walletSyncBridge = walletBridge
            )
            isReleaseBuild -> UnavailableSocialBackend(store = socialStore)
            else -> FakeSocialBackend(
                store = socialStore,
                onChallengeWinMilestone = milestoneHook,
                onCloudBestRestored = restoreBestHook,
                onLocalIdentityCleared = clearLocalScoreHook,
                walletSyncBridge = walletBridge
            )
        }
    }

    val billingManager: BillingManager by lazy {
        if (useRealBilling) {
            RealBillingManager(
                appContext,
                database,
                settingsRepository,
                appScope,
                useRealBilling = true,
                crashReporter = crashReporter
            )
        } else {
            FakeBillingManager(database, settingsRepository)
        }
    }

    val isAdFree: StateFlow<Boolean> by lazy {
        billingManager.adFree
            .map { it.isAdFree }
            .stateIn(appScope, SharingStarted.Eagerly, billingManager.adFree.value.isAdFree)
    }

    val consentController: ConsentController by lazy {
        if (useRealAds) {
            RealConsentController(appContext, appScope = appScope, useRealAds = true)
        } else {
            FakeConsentController()
        }
    }
    val adsManager: AdsManager by lazy {
        if (useRealAds) {
            RealAdsManager(
                appContext,
                isAdFreeProvider = { billingManager.adFree.value.isAdFree },
                useRealAds = true,
                crashReporter = crashReporter
            )
        } else {
            FakeAdsManager()
        }
    }
    val playGamesManager: PlayGamesManager by lazy {
        if (useRealPlayGames) {
            RealPlayGamesManager(
                appContext,
                settingsRepository,
                useRealPlayGames = true,
                crashReporter = crashReporter
            )
        } else {
            FakePlayGamesManager(settingsRepository = settingsRepository)
        }
    }

    suspend fun recordAppOpenedToday() {
        val now = System.currentTimeMillis()
        val today = TwinReminderPolicy.localDayKey(now)
        socialStore.update { cur ->
            cur.copy(
                lastAppOpenedDayIst = today,
                lastAppOpenedMs = now
            )
        }
    }

    suspend fun recordOpenedFromNotification() {
        socialStore.update { cur ->
            cur.copy(
                lastNotificationOpenedConfirmed = true,
                ignoredNotificationsStreak = 0
            )
        }
    }

    fun syncReminderSchedule(enabled: Boolean) {
        ReminderScheduler.scheduleOrCancel(appContext, enabled)
    }
}
