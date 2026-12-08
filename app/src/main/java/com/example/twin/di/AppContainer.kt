package com.example.twin.di

import android.content.Context
import com.example.BuildConfig
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.repo.TwinRepository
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Manual dependency container for Twin's single-game architecture.
 */
class AppContainer(
    context: Context,
    val useRealAds: Boolean = BuildConfig.ENABLE_REAL_ADS,
    val useRealBilling: Boolean = BuildConfig.ENABLE_REAL_BILLING,
    val useRealPlayGames: Boolean = BuildConfig.ENABLE_REAL_PLAY_GAMES
) {
    constructor(context: Context, useRealSdks: Boolean) : this(
        context = context,
        useRealAds = useRealSdks && BuildConfig.ENABLE_REAL_ADS,
        useRealBilling = useRealSdks && BuildConfig.ENABLE_REAL_BILLING,
        useRealPlayGames = useRealSdks && BuildConfig.ENABLE_REAL_PLAY_GAMES
    )

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var lastPremiumClosedMs: Long = 0L

    val analytics: Analytics by lazy { NoOpAnalytics() }
    val crashReporter: CrashReporter by lazy { NoOpCrashReporter() }

    val database: TwinDatabase by lazy { TwinDatabase.create(appContext, crashReporter = crashReporter) }
    val settingsRepository: SettingsRepository by lazy { SettingsStore(appContext) }
    val twinRepository: TwinRepository by lazy { TwinRepositoryImpl(database) }

    val audioEngine: AudioEngine by lazy { AudioEngine(appContext, appScope) }
    val hapticsManager: HapticsManager by lazy { HapticsManager(appContext) }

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
}
