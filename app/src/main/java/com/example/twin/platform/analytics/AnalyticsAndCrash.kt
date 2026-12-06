package com.example.twin.platform.analytics

interface Analytics {
    fun logEvent(name: String, params: Map<String, String> = emptyMap())
}

interface CrashReporter {
    fun recordNonFatal(throwable: Throwable)
}

class NoOpAnalytics : Analytics {
    override fun logEvent(name: String, params: Map<String, String>) = Unit
}

class NoOpCrashReporter : CrashReporter {
    override fun recordNonFatal(throwable: Throwable) = Unit
}
