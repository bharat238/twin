package com.example

import android.app.Application
import com.example.twin.di.AppContainer
import com.example.twin.domain.usecase.DailySchedule
import kotlinx.coroutines.launch

class TwinApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.audioEngine.initializeAsync()
        container.appScope.launch {
            val today = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
            container.twinRepository.ensureInitialized(today)
            container.settingsRepository.incrementSessionCount()
        }
    }
}
