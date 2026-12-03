package com.example.twin.domain.repo

import com.example.twin.domain.model.AchievementState
import com.example.twin.domain.model.DailyRecord
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.Mission
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.model.StatsSummary
import com.example.twin.domain.usecase.CoinBreakdown
import com.example.twin.engine.GameMode
import com.example.twin.engine.InputMode
import kotlinx.coroutines.flow.Flow

data class RunApplyResult(
    val coinBreakdown: CoinBreakdown,
    val newBest: Boolean,
    val previousBest: Int,
    val beatGhost: Boolean,
    val newlyUnlockedAchievements: List<String>
)

interface SettingsRepository {
    val settings: Flow<GameSettings>
    suspend fun update(transform: (GameSettings) -> GameSettings)
    suspend fun setInputMode(mode: InputMode)
    suspend fun markTutorialCompleted()
    suspend fun incrementSessionCount()
    suspend fun resetAll()
}

interface TwinRepository {
    fun observeProfile(): Flow<PlayerProfile>
    fun observeUnlockedIds(): Flow<Set<String>>
    fun observeMissions(dayKey: String): Flow<List<Mission>>
    fun observeAchievements(): Flow<List<AchievementState>>
    fun observeDailyRecord(dayKey: String): Flow<DailyRecord?>
    fun observeBestScore(mode: GameMode): Flow<Int>
    fun observeAllBests(): Flow<Map<GameMode, Int>>
    fun observeClaimedTrailIndices(): Flow<Set<Int>>
    fun observeStats(): Flow<StatsSummary>
    fun observeTopRuns(mode: GameMode, limit: Int): Flow<List<Pair<Int, Long>>>

    suspend fun ensureInitialized(todayKey: String)
    suspend fun getBestGhostBlob(mode: GameMode): ByteArray?
    suspend fun getBestGhostBlobForSeed(mode: GameMode, seed: Int): ByteArray?
    suspend fun getDailyBestPracticeGhostBlob(dayKey: String): ByteArray?
    suspend fun applyRunSummary(
        summary: RunSummary,
        todayKey: String,
        daysAwayBeforeRun: Long
    ): RunApplyResult

    suspend fun claimMission(dayKey: String, slot: Int): Boolean
    suspend fun rerollMission(dayKey: String, slot: Int, payWithCoins: Boolean): Boolean
    suspend fun purchaseCosmetic(cosmeticId: String, useShards: Boolean): Boolean
    suspend fun equipCosmetic(cosmeticId: String)
    suspend fun claimTrailMilestone(index: Int): Boolean
    suspend fun grantDoubleCoins(amount: Int, todayKey: String)
    suspend fun applyPurchaseEntitlement(productId: String, coinsGrant: Int = 0)
    suspend fun resetAllProgress(todayKey: String)
    suspend fun addZenTime(deltaMs: Long): List<String>
    suspend fun exportSummaryCode(): String
}
