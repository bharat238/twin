package com.example.twin.data.repo

import androidx.room.withTransaction
import com.example.twin.data.db.ProfileEntity
import com.example.twin.data.db.RunEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.db.UnlockEntity
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.RunApplyResult
import com.example.twin.domain.repo.TwinRepository
import com.example.twin.domain.usecase.ComputeCoins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class TwinRepositoryImpl(
    private val db: TwinDatabase
) : TwinRepository {

    override fun observeProfile(): Flow<PlayerProfile> =
        db.profileDao().observe().map { it?.toDomain() ?: PlayerProfile() }

    override fun observeUnlockedIds(): Flow<Set<String>> =
        db.unlockDao().observeIds().map { it.toSet() }

    override fun observeBestScore(): Flow<Int> =
        db.profileDao().observeBestScore().map { it ?: 0 }

    override fun observeRecentRuns(limit: Int): Flow<List<Pair<Int, Long>>> =
        db.runDao().observeTopRuns(limit).map { rows ->
            rows.map { it.score to it.timestampUtc }
        }

    override suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        db.withTransaction {
            if (db.profileDao().get() == null) {
                db.profileDao().upsert(ProfileEntity())
            }
            val now = System.currentTimeMillis()
            val starterUnlocks = CosmeticCatalog.starterIds.map { UnlockEntity(it, now) }
            db.unlockDao().insertAll(starterUnlocks)
        }
    }

    override suspend fun applyRunSummary(summary: RunSummary): RunApplyResult = withContext(Dispatchers.IO) {
        db.withTransaction {
            val profileRow = db.profileDao().get() ?: ProfileEntity()
            if (db.runDao().existsById(summary.runId)) {
                return@withTransaction RunApplyResult(
                    coinsAwarded = 0,
                    newBest = false,
                    previousBest = profileRow.bestScore
                )
            }

            val runEntity = RunEntity(
                id = summary.runId,
                seed = summary.seed,
                score = summary.score,
                passes = summary.passes,
                nearMisses = summary.nearMisses,
                perfects = summary.perfects,
                maxSync = summary.maxSync,
                durationMs = summary.durationMs,
                continued = summary.continued,
                timestampUtc = summary.timestampUtcMs
            )
            db.runDao().insertIfAbsent(runEntity)
            db.runDao().pruneOldRuns(keep = 50)

            val previousBest = profileRow.bestScore
            val newBest = summary.score > previousBest

            val coinsAwarded = if (summary.isContinuation) {
                val deltaBase = ComputeCoins.coinsDeltaForContinuation(
                    priorScore = summary.priorScoreBeforeContinue,
                    finalScore = summary.score
                )
                val bonus = if (
                    newBest &&
                    !summary.priorNewBestBonusPaid &&
                    summary.score >= com.example.twin.domain.usecase.EconomyConfig.NEW_BEST_MIN_SCORE
                ) {
                    com.example.twin.domain.usecase.EconomyConfig.NEW_BEST_BONUS_COINS
                } else {
                    0
                }
                deltaBase + bonus
            } else {
                ComputeCoins.coinsForRun(score = summary.score, isNewBest = newBest)
            }

            val updatedProfile = profileRow.copy(
                coins = profileRow.coins + coinsAwarded,
                bestScore = if (newBest) summary.score else profileRow.bestScore,
                lifetimePasses = profileRow.lifetimePasses + summary.passes.toLong(),
                lifetimeRuns = if (summary.isContinuation) profileRow.lifetimeRuns else profileRow.lifetimeRuns + 1,
                lifetimeNearMisses = profileRow.lifetimeNearMisses + summary.nearMisses,
                lifetimePerfects = profileRow.lifetimePerfects + summary.perfects,
                playTimeMs = profileRow.playTimeMs + summary.durationMs
            )
            db.profileDao().upsert(updatedProfile)

            RunApplyResult(
                coinsAwarded = coinsAwarded,
                newBest = newBest,
                previousBest = previousBest
            )
        }
    }

    override suspend fun purchaseOrbSkin(orbId: String): Boolean = withContext(Dispatchers.IO) {
        val skin = CosmeticCatalog.byId(orbId) ?: return@withContext false
        db.withTransaction {
            val owned = db.unlockDao().getIds().toSet()
            if (orbId in owned) return@withTransaction false
            val profile = db.profileDao().get() ?: ProfileEntity()
            if (profile.coins < skin.costCoins) return@withTransaction false
            db.profileDao().upsert(
                profile.copy(
                    coins = profile.coins - skin.costCoins,
                    equippedOrbId = skin.id
                )
            )
            db.unlockDao().insert(UnlockEntity(skin.id, System.currentTimeMillis()))
            true
        }
    }

    override suspend fun equipOrbSkin(orbId: String) = withContext(Dispatchers.IO) {
        CosmeticCatalog.byId(orbId) ?: return@withContext
        db.withTransaction {
            val owned = db.unlockDao().getIds().toSet()
            if (orbId !in owned) return@withTransaction
            val profile = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(profile.copy(equippedOrbId = orbId))
        }
    }

    override suspend fun resetLocalProgress() = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.runDao().clearAll()
            db.unlockDao().clearAll()
            db.profileDao().upsert(ProfileEntity())
        }
        ensureInitialized()
    }

    private fun ProfileEntity.toDomain() = PlayerProfile(
        coins = coins,
        bestScore = bestScore,
        lifetimePasses = lifetimePasses,
        lifetimeRuns = lifetimeRuns,
        lifetimeNearMisses = lifetimeNearMisses,
        lifetimePerfects = lifetimePerfects,
        playTimeMs = playTimeMs,
        equippedOrbId = equippedOrbId
    )
}
