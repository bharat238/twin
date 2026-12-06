package com.example

import android.app.Application
import android.os.Build
import com.example.twin.di.AppContainer
import com.google.android.gms.games.PlayGamesSdk
import kotlinx.coroutines.launch

class TwinApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (BuildConfig.ENABLE_REAL_PLAY_GAMES && !Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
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
