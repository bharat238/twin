package com.example.twin.platform.review

import android.app.Activity
import com.example.twin.domain.model.GameSettings

object ReviewPolicy {
    const val MIN_SESSIONS = 5
    const val COOLDOWN_DAYS_MS = 30L * 24L * 3600L * 1000L

    fun isEligible(
        settings: GameSettings,
        newBestJustSet: Boolean,
        nowMs: Long
    ): Boolean {
        if (!newBestJustSet) return false
        if (settings.sessionCount < MIN_SESSIONS) return false
        if (nowMs - settings.lastReviewPromptMs < COOLDOWN_DAYS_MS) return false
        return true
    }
}

interface ReviewManager {
    suspend fun requestReviewIfEligible(activity: Activity?): Boolean
}

class FakeReviewManager : ReviewManager {
    override suspend fun requestReviewIfEligible(activity: Activity?): Boolean = false
}
