package com.example.twin.di

import android.content.Context
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.ConsentStatus
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.repo.TwinRepository
import com.example.twin.platform.ads.AdsManager
import com.example.twin.platform.ads.ConsentManager
import com.example.twin.platform.ads.FakeAdsManager
import com.example.twin.platform.ads.FakeConsentManager
import com.example.twin.platform.analytics.Analytics
import com.example.twin.platform.analytics.ConsentGatedNoOpAnalytics
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.analytics.NoOpCrashReporter
import com.example.twin.platform.audio.AudioEngine
import com.example.twin.platform.billing.BillingManager
import com.example.twin.platform.billing.FakeBillingManager
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.PlayGamesManager
import com.example.twin.platform.haptics.HapticsManager
import com.example.twin.platform.notify.ReminderScheduler
import com.example.twin.platform.review.FakeReviewManager
import com.example.twin.platform.review.ReviewManager
import com.example.twin.platform.share.ShareManager
import com.example.twin.platform.time.TrustedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container (Section 11). Chooses Safe Fakes unless real SDK flags
 * are configured in BuildConfig.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: TwinDatabase by lazy { TwinDatabase.create(appContext) }
    val settingsRepository: SettingsRepository by lazy { SettingsStore(appContext) }
    val twinRepository: TwinRepository by lazy { TwinRepositoryImpl(database) }

    val audioEngine: AudioEngine by lazy { AudioEngine(appContext, appScope) }
    val hapticsManager: HapticsManager by lazy { HapticsManager(appContext) }
    val trustedClock: TrustedClock by lazy { TrustedClock() }
    val shareManager: ShareManager by lazy { ShareManager(appContext) }
    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(appContext) }

    val consentManager: ConsentManager by lazy { FakeConsentManager() }
    val adsManager: AdsManager by lazy { FakeAdsManager() }
    val billingManager: BillingManager by lazy { FakeBillingManager(twinRepository) }
    val playGamesManager: PlayGamesManager by lazy { FakePlayGamesManager() }
    val reviewManager: ReviewManager by lazy { FakeReviewManager() }

    @Volatile var latestConsentStatus: ConsentStatus = ConsentStatus.UNKNOWN
    val analytics: Analytics by lazy { ConsentGatedNoOpAnalytics { latestConsentStatus } }
    val crashReporter: CrashReporter by lazy { NoOpCrashReporter() }
}
