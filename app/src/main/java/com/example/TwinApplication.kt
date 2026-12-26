package com.example

import android.app.Application
import com.example.twin.di.AppContainer
import com.example.twin.platform.notifications.TwinNotificationHelper
import com.example.twin.platform.social.InstallReferrerHelper
import com.google.android.gms.games.PlayGamesSdk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

open class TwinApplication : Application() {
    lateinit var container: AppContainer
        private set

    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        if (container.useRealPlayGames) {
            // Play Games v2 SDK registers ActivityLifecycleCallbacks and expects main-thread init in Application.onCreate.
            runCatching { PlayGamesSdk.initialize(this) }
        }
        val appContext = this@TwinApplication
        container.ioScope.launch {
            container.audioEngine.initializeAsync()
        }
        container.ioScope.launch {
            container.twinRepository.ensureInitialized()
            container.settingsRepository.incrementSessionCount()
        }
        container.ioScope.launch {
            container.billingManager.connect()
        }
        container.ioScope.launch {
            TwinNotificationHelper.ensureChannels(appContext)
            val socialState = container.socialStore.current()
            container.syncReminderSchedule(socialState.notificationsEnabled)
        }
        container.ioScope.launch {
            val isGuest = runCatching {
                container.settingsRepository.settings.first().isGuestMode
            }.getOrDefault(false)
            val preState = container.socialStore.current()
            val trueGuest = isGuest && !preState.hasProfile() && !preState.isGoogleLinked
            if (!trueGuest) {
                container.socialBackend.restoreLocalSession()
            }
            container.recordAppOpenedToday()

            val socialState = container.socialStore.current()
            if (!trueGuest && socialState.hasProfile()) {
                container.socialBackend.flushPendingBest()
                if (socialState.canSyncWallet()) {
                    runCatching { container.socialBackend.syncWallet() }
                }
            }
            if (!socialState.installReferrerChecked) {
                container.socialStore.update { it.copy(installReferrerChecked = true) }
                val ref = runCatching { InstallReferrerHelper.fetchInstallReferrerOnce(appContext) }.getOrNull()
                if (!ref.isNullOrBlank()) {
                    container.socialBackend.queuePendingInvite(ref)
                }
            }
        }
    }
}
