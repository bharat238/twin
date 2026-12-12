package com.example

import android.app.Application
import com.example.twin.di.AppContainer
import com.example.twin.platform.notifications.TwinNotificationHelper
import com.example.twin.platform.social.InstallReferrerHelper
import com.google.android.gms.games.PlayGamesSdk
import kotlinx.coroutines.launch

open class TwinApplication : Application() {
    lateinit var container: AppContainer
        private set

    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        if (container.useRealPlayGames) {
            runCatching { PlayGamesSdk.initialize(this) }
        }
        TwinNotificationHelper.ensureChannels(this)
        container.audioEngine.initializeAsync()
        container.appScope.launch {
            container.twinRepository.ensureInitialized()
            container.settingsRepository.incrementSessionCount()
            container.billingManager.connect()
            container.socialBackend.restoreLocalSession()
            container.recordAppOpenedToday()

            val socialState = container.socialStore.current()
            if (!socialState.installReferrerChecked) {
                container.socialStore.update { it.copy(installReferrerChecked = true) }
                val ref = runCatching { InstallReferrerHelper.fetchInstallReferrerOnce(this@TwinApplication) }.getOrNull()
                if (!ref.isNullOrBlank()) {
                    container.socialBackend.queuePendingInvite(ref)
                }
            }
            if (socialState.hasProfile()) {
                container.socialBackend.flushPendingBest()
            }
            container.syncReminderSchedule(socialState.notificationsEnabled)
        }
    }
}
