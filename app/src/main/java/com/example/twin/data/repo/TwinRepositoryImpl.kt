package com.example.twin.data.repo

import android.util.Log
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
import com.example.twin.engine.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

import com.example.twin.data.db.ChallengeStatsEntity
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.usecase.StreakTracker
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

class TwinRepositoryImpl(
    private val db: TwinDatabase,
    private val settingsRepository: SettingsRepository? = null,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) : TwinRepository {

    override fun observeProfile(): Flow<PlayerProfile> =
        db.profileDao().observe().map { it?.toDomain() ?: PlayerProfile() }

    override fun observeUnlockedIds(): Flow<Set<String>> =
        db.unlockDao().observeIds().map { it.toSet() }

    override fun observeBestScore(): Flow<Int> =
        db.profileDao().observeBestScore().map { clampStoredScore(it ?: 0, "observeBestScore") }

    override fun observeRecentRuns(limit: Int): Flow<List<Pair<Int, Long>>> =
        db.runDao().observeTopRuns(limit).map { rows ->
            rows.map { clampStoredScore(it.score, "observeRecentRuns") to it.timestampUtc }
        }

    override fun observeChallengeWins(): Flow<Int> =
        db.challengeStatsDao().observeWins().map { it ?: 0 }

    override suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        db.withTransaction {
            if (db.profileDao().get() == null) {
                db.profileDao().upsert(ProfileEntity())
            }
            if (db.challengeStatsDao().get() == null) {
                db.challengeStatsDao().upsert(ChallengeStatsEntity())
            }
            val now = System.currentTimeMillis()
            val starterUnlocks = CosmeticCatalog.starterIds.map { UnlockEntity(it, now) }
            db.unlockDao().insertAll(starterUnlocks)
        }
    }

    override suspend fun applyRunSummary(summary: RunSummary): RunApplyResult = withContext(Dispatchers.IO) {
        val safeScore = clampStoredScore(summary.score, "applyRunSummary")
        var recordedNewRun = false
        val applyResult = db.withTransaction {
            val profileRow = db.profileDao().get() ?: ProfileEntity()
            val previousBest = clampStoredScore(profileRow.bestScore, "profile.bestScore")
            if (db.runDao().existsById(summary.runId)) {
                return@withTransaction RunApplyResult(
                    coinsAwarded = 0,
                    newBest = false,
                    previousBest = previousBest
                )
            }
            recordedNewRun = true

            val runEntity = RunEntity(
                id = summary.runId,
                seed = summary.seed,
                score = safeScore,
                passes = summary.passes,
                nearMisses = summary.nearMisses,
                perfects = summary.perfects,
                maxSync = summary.maxSync,
                durationMs = summary.durationMs.coerceAtLeast(0L),
                continued = summary.continued,
                timestampUtc = summary.timestampUtcMs
            )
            db.runDao().insertIfAbsent(runEntity)
            db.runDao().pruneOldRuns(keep = 50)

            val newBest = safeScore > previousBest

            val coinsAwarded = if (summary.isContinuation) {
                val deltaBase = ComputeCoins.coinsDeltaForContinuation(
                    priorScore = summary.priorScoreBeforeContinue.coerceIn(0, Config.SCORE_CAP),
                    finalScore = safeScore
                )
                val bonus = if (
                    newBest &&
                    !summary.priorNewBestBonusPaid &&
                    safeScore >= com.example.twin.domain.usecase.EconomyConfig.NEW_BEST_MIN_SCORE
                ) {
                    com.example.twin.domain.usecase.EconomyConfig.NEW_BEST_BONUS_COINS
                } else {
                    0
                }
                deltaBase + bonus
            } else {
                ComputeCoins.coinsForRun(score = safeScore, isNewBest = newBest)
            }

            val updatedProfile = profileRow.copy(
                coins = saturatingAddInt(profileRow.coins.coerceAtLeast(0), coinsAwarded),
                bestScore = if (newBest) safeScore else previousBest,
                lifetimePasses = saturatingAddLong(profileRow.lifetimePasses.coerceAtLeast(0L), summary.passes.coerceAtLeast(0).toLong()),
                lifetimeRuns = if (summary.isContinuation) profileRow.lifetimeRuns else saturatingAddInt(profileRow.lifetimeRuns.coerceAtLeast(0), 1),
                lifetimeNearMisses = saturatingAddInt(profileRow.lifetimeNearMisses.coerceAtLeast(0), summary.nearMisses.coerceAtLeast(0)),
                lifetimePerfects = saturatingAddInt(profileRow.lifetimePerfects.coerceAtLeast(0), summary.perfects.coerceAtLeast(0)),
                playTimeMs = saturatingAddLong(profileRow.playTimeMs.coerceAtLeast(0L), summary.durationMs.coerceAtLeast(0L))
            )
            db.profileDao().upsert(updatedProfile)

            RunApplyResult(
                coinsAwarded = coinsAwarded,
                newBest = newBest,
                previousBest = previousBest
            )
        }
        val qualifiesForStreak = recordedNewRun &&
            !summary.isContinuation &&
            (summary.score >= 1 || summary.durationMs >= 5_000L)
        if (qualifiesForStreak && settingsRepository != null) {
            val todayEpoch = Instant.ofEpochMilli(summary.timestampUtcMs)
                .atZone(zoneIdProvider())
                .toLocalDate()
                .toEpochDay()
            settingsRepository.update { cur ->
                StreakTracker.recordRun(cur, todayEpoch)
            }
        }
        applyResult
    }

    override suspend fun purchaseOrbSkin(orbId: String): Boolean = withContext(Dispatchers.IO) {
        if (orbId == SocialConfig.RIVAL_SLAYER_ORB_ID) return@withContext false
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
        val skin = CosmeticCatalog.byId(orbId) ?: return@withContext
        db.withTransaction {
            val owned = db.unlockDao().getIds().toSet()
            if (orbId !in owned) {
                if (orbId in CosmeticCatalog.starterIds && skin.costCoins == 0) {
                    db.unlockDao().insert(UnlockEntity(orbId, System.currentTimeMillis()))
                } else {
                    return@withTransaction
                }
            }
            val profile = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(profile.copy(equippedOrbId = orbId))
        }
    }

    override suspend fun syncChallengeWinMilestone(totalWins: Int): Boolean = withContext(Dispatchers.IO) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            val cur = db.challengeStatsDao().get() ?: ChallengeStatsEntity()
            val nextWins = max(cur.wins, totalWins)
            db.challengeStatsDao().upsert(ChallengeStatsEntity(id = 1, wins = nextWins, updatedAtMs = now))
            if (nextWins >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                val owned = db.unlockDao().getIds().toSet()
                if (SocialConfig.RIVAL_SLAYER_ORB_ID !in owned) {
                    db.unlockDao().insert(UnlockEntity(SocialConfig.RIVAL_SLAYER_ORB_ID, now))
                    return@withTransaction true
                }
            }
            false
        }
    }

    override suspend fun addGiftCoins(amount: Int): Int = withContext(Dispatchers.IO) {
        val safeAmount = amount.coerceIn(0, SocialConfig.GIFT_COIN_AMOUNT)
        if (safeAmount == 0) return@withContext 0
        db.withTransaction {
            val profile = db.profileDao().get() ?: ProfileEntity()
            val updated = saturatingAddInt(profile.coins.coerceAtLeast(0), safeAmount)
            db.profileDao().upsert(profile.copy(coins = updated))
            safeAmount
        }
    }

    override suspend fun restoreBestScore(cloudBest: Int) = withContext(Dispatchers.IO) {
        val safeCloudBest = clampStoredScore(cloudBest, "restoreBestScore")
        db.withTransaction {
            val profileRow = db.profileDao().get() ?: ProfileEntity()
            val localBest = clampStoredScore(profileRow.bestScore, "profile.bestScore")
            val merged = max(localBest, safeCloudBest)
            if (merged != profileRow.bestScore) {
                db.profileDao().upsert(profileRow.copy(bestScore = merged))
            }
        }
    }

    override suspend fun getBestClaimableLegacyRun(): Pair<Int, Long>? = withContext(Dispatchers.IO) {
        db.runDao().getBestClaimableLegacyRun()?.let { it.score to it.durationMs }
    }

    override suspend fun clearScoreAndRuns() = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.runDao().clearAll()
            val profileRow = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(profileRow.copy(bestScore = 0))
        }
    }

    override suspend fun resetLocalProgress() = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.runDao().clearAll()
            db.unlockDao().clearAll()
            db.challengeStatsDao().clearAll()
            db.profileDao().upsert(ProfileEntity())
        }
        ensureInitialized()
    }

    private fun ProfileEntity.toDomain() = PlayerProfile(
        coins = coins.coerceAtLeast(0),
        bestScore = clampStoredScore(bestScore, "observeProfile"),
        lifetimePasses = lifetimePasses.coerceAtLeast(0L),
        lifetimeRuns = lifetimeRuns.coerceAtLeast(0),
        lifetimeNearMisses = lifetimeNearMisses.coerceAtLeast(0),
        lifetimePerfects = lifetimePerfects.coerceAtLeast(0),
        playTimeMs = playTimeMs.coerceAtLeast(0L),
        equippedOrbId = equippedOrbId
    )

    private fun clampStoredScore(raw: Int, source: String): Int {
        if (raw > Config.SCORE_CAP) {
            runCatching { Log.w("TwinRepo", "Clamped stored score exceeding SCORE_CAP in $source") }
            return Config.SCORE_CAP
        }
        return raw.coerceAtLeast(0)
    }

    private fun saturatingAddInt(a: Int, b: Int): Int =
        (a.toLong() + b.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private fun saturatingAddLong(a: Long, b: Long): Long {
        if (b <= 0L) return a.coerceAtLeast(0L)
        val safeA = a.coerceAtLeast(0L)
        return if (safeA > Long.MAX_VALUE - b) Long.MAX_VALUE else safeA + b
    }
}
