package com.example

import android.app.Application
import com.example.twin.di.AppContainer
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
        container.audioEngine.initializeAsync()
        container.appScope.launch {
            container.twinRepository.ensureInitialized()
            container.settingsRepository.incrementSessionCount()
            container.billingManager.connect()
        }
    }
}
