package com.example.twin.di

import android.content.Context
import android.os.Build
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
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var lastPremiumClosedMs: Long = 0L

    val database: TwinDatabase by lazy { TwinDatabase.create(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsStore(appContext) }
    val twinRepository: TwinRepository by lazy { TwinRepositoryImpl(database) }

    val audioEngine: AudioEngine by lazy { AudioEngine(appContext, appScope) }
    val hapticsManager: HapticsManager by lazy { HapticsManager(appContext) }

    val billingManager: BillingManager by lazy {
        if (BuildConfig.ENABLE_REAL_BILLING && !isRobolectric) {
            RealBillingManager(appContext, database, settingsRepository, appScope)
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
        if (BuildConfig.ENABLE_REAL_ADS && !isRobolectric) RealConsentController(appContext) else FakeConsentController()
    }
    val adsManager: AdsManager by lazy {
        if (BuildConfig.ENABLE_REAL_ADS && !isRobolectric) {
            RealAdsManager(appContext, isAdFreeProvider = { billingManager.adFree.value.isAdFree })
        } else {
            FakeAdsManager()
        }
    }
    val playGamesManager: PlayGamesManager by lazy {
        if (BuildConfig.ENABLE_REAL_PLAY_GAMES && !isRobolectric) {
            RealPlayGamesManager(appContext, settingsRepository)
        } else {
            FakePlayGamesManager(settingsRepository = settingsRepository)
        }
    }

    val analytics: Analytics by lazy { NoOpAnalytics() }
    val crashReporter: CrashReporter by lazy { NoOpCrashReporter() }
}
