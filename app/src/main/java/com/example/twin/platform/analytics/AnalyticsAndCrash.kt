package com.example.twin.platform.analytics

import com.example.twin.domain.model.ConsentStatus

interface Analytics {
    fun logEvent(name: String, params: Map<String, String> = emptyMap())
}

interface CrashReporter {
    fun recordNonFatal(throwable: Throwable)
}

class ConsentGatedNoOpAnalytics(
    private val consentProvider: () -> ConsentStatus
) : Analytics {
    override fun logEvent(name: String, params: Map<String, String>) {
        if (consentProvider() == ConsentStatus.UNKNOWN) return
        // No-op in offline v1.0; hook Firebase Analytics here when enabled.
    }
}

class NoOpCrashReporter : CrashReporter {
    override fun recordNonFatal(throwable: Throwable) {
        // No-op in offline v1.0; hook Firebase Crashlytics here when enabled.
    }
}
