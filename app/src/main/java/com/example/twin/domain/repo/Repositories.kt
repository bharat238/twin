package com.example.twin.domain.repo

import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.InputMode
import kotlinx.coroutines.flow.Flow

data class RunApplyResult(
    val coinsAwarded: Int,
    val newBest: Boolean,
    val previousBest: Int
)

interface SettingsRepository {
    val settings: Flow<GameSettings>
    suspend fun update(transform: (GameSettings) -> GameSettings)
    suspend fun setInputMode(mode: InputMode)
    suspend fun markHowToSeen()
    suspend fun completeAccountOnboarding(isGuest: Boolean) {
        update { it.copy(accountOnboardingDone = true, isGuestMode = isGuest) }
    }
    suspend fun incrementSessionCount()
    suspend fun resetAll()
}

interface TwinRepository {
    fun observeProfile(): Flow<PlayerProfile>
    fun observeUnlockedIds(): Flow<Set<String>>
    fun observeBestScore(): Flow<Int>
    fun observeRecentRuns(limit: Int = 50): Flow<List<Pair<Int, Long>>>
    fun observeChallengeWins(): Flow<Int>

    suspend fun ensureInitialized()
    suspend fun applyRunSummary(summary: RunSummary): RunApplyResult
    suspend fun purchaseOrbSkin(orbId: String): Boolean
    suspend fun equipOrbSkin(orbId: String)
    suspend fun syncChallengeWinMilestone(totalWins: Int): Boolean
    suspend fun addGiftCoins(amount: Int): Int
    suspend fun restoreBestScore(cloudBest: Int) = Unit
    suspend fun getBestClaimableLegacyRun(): Pair<Int, Long>? = null
    suspend fun clearScoreAndRuns() = Unit
    suspend fun resetLocalProgress()
}
