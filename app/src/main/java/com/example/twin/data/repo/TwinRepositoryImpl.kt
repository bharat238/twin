package com.example.twin.data.repo

import androidx.room.withTransaction
import com.example.twin.data.db.AchievementEntity
import com.example.twin.data.db.BestEntity
import com.example.twin.data.db.DailyEntity
import com.example.twin.data.db.MissionEntity
import com.example.twin.data.db.ProfileEntity
import com.example.twin.data.db.RunEntity
import com.example.twin.data.db.TrailClaimEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.db.UnlockEntity
import com.example.twin.domain.model.AchievementState
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.CosmeticType
import com.example.twin.domain.model.DailyRecord
import com.example.twin.domain.model.Mission
import com.example.twin.domain.model.MissionTier
import com.example.twin.domain.model.MissionType
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.model.StatsSummary
import com.example.twin.domain.repo.RunApplyResult
import com.example.twin.domain.repo.TwinRepository
import com.example.twin.domain.usecase.AchievementEvaluator
import com.example.twin.domain.usecase.CoinBreakdown
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.domain.usecase.EconomyConfig
import com.example.twin.domain.usecase.MissionGenerator
import com.example.twin.domain.usecase.TrailCatalog
import com.example.twin.engine.GameMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class TwinRepositoryImpl(
    private val db: TwinDatabase
) : TwinRepository {

    override fun observeProfile(): Flow<PlayerProfile> =
        db.profileDao().observe().map { it?.toDomain() ?: PlayerProfile() }

    override fun observeUnlockedIds(): Flow<Set<String>> =
        db.unlockDao().observeIds().map { it.toSet() }

    override fun observeMissions(dayKey: String): Flow<List<Mission>> =
        db.missionDao().observeForDay(dayKey).map { list -> list.map { it.toDomain() } }

    override fun observeAchievements(): Flow<List<AchievementState>> =
        db.achievementDao().observeAll().map { rows ->
            val byId = rows.associateBy { it.id }
            AchievementEvaluator.definitions.map { def ->
                val row = byId[def.id]
                AchievementState(
                    def = def,
                    unlocked = row != null,
                    unlockedAtMs = row?.unlockedAt ?: 0L,
                    syncedToPlayGames = row?.syncedToPlayGames ?: false
                )
            }
        }

    override fun observeDailyRecord(dayKey: String): Flow<DailyRecord?> =
        db.dailyDao().observe(dayKey).map { it?.let { d -> DailyRecord(d.dayKey, d.attemptsUsed, d.scoredResult, d.completed) } }

    override fun observeBestScore(mode: GameMode): Flow<Int> =
        db.bestDao().observeScore(mode.name).map { it ?: 0 }

    override fun observeAllBests(): Flow<Map<GameMode, Int>> =
        db.bestDao().observeAll().map { rows ->
            rows.mapNotNull { row ->
                runCatching { GameMode.valueOf(row.mode) to row.score }.getOrNull()
            }.toMap()
        }

    override fun observeClaimedTrailIndices(): Flow<Set<Int>> =
        db.trailClaimDao().observeClaimed().map { it.toSet() }

    override fun observeStats(): Flow<StatsSummary> =
        combine(
            db.profileDao().observe(),
            db.bestDao().observeAll(),
            db.runDao().observeRunStats()
        ) { profRow, bestRows, runs ->
            val profile = profRow?.toDomain() ?: PlayerProfile()
            val bestMap = bestRows.associate { it.mode to it.score }
            val avg = if (runs.isEmpty()) 0.0 else runs.map { it.score }.average()
            val perfRate = if (profile.lifetimePasses == 0L) 0.0
            else profile.lifetimePerfects.toDouble() / profile.lifetimePasses.toDouble()

            val today = LocalDate.now(ZoneOffset.UTC)
            val countsByDay = runs.groupingBy { it.dayKey }.eachCount()
            val sevenDays = (6 downTo 0).map { offset ->
                val d = today.minusDays(offset.toLong())
                val key = d.toString()
                d.dayOfWeek.name.take(3) to (countsByDay[key] ?: 0)
            }

            StatsSummary(
                gamesPlayed = profile.lifetimeRuns,
                totalPasses = profile.lifetimePasses,
                bestClassic = bestMap[GameMode.CLASSIC.name] ?: 0,
                bestDaily = bestMap[GameMode.DAILY.name] ?: 0,
                bestHardcore = bestMap[GameMode.HARDCORE.name] ?: 0,
                averageScore = avg,
                totalPlayTimeMs = profile.playTimeMs,
                perfectRate = perfRate,
                lifetimeNearMisses = profile.lifetimeNearMisses,
                sevenDayCounts = sevenDays
            )
        }

    override fun observeTopRuns(mode: GameMode, limit: Int): Flow<List<Pair<Int, Long>>> =
        db.runDao().observeTopRuns(mode.name, limit).map { rows ->
            rows.map { it.score to it.timestampUtc }
        }

    override suspend fun ensureInitialized(todayKey: String) = withContext(Dispatchers.IO) {
        db.withTransaction {
            if (db.profileDao().get() == null) {
                db.profileDao().upsert(ProfileEntity())
            }
            val now = System.currentTimeMillis()
            val starterUnlocks = CosmeticCatalog.starterIds.map { UnlockEntity(it, "starter", now) }
            db.unlockDao().insertAll(starterUnlocks)

            if (db.missionDao().getForDay(todayKey).isEmpty()) {
                val rolled = MissionGenerator.rollForDay(todayKey)
                db.missionDao().upsertAll(rolled.map { it.toEntity() })
            }
        }
    }

    override suspend fun getBestGhostBlob(mode: GameMode): ByteArray? = withContext(Dispatchers.IO) {
        val best = db.bestDao().get(mode.name) ?: return@withContext null
        db.runDao().getById(best.runId)?.ghostBlob
    }

    override suspend fun getBestGhostBlobForSeed(mode: GameMode, seed: Int): ByteArray? = withContext(Dispatchers.IO) {
        db.runDao().getBestGhostForSeed(mode.name, seed)
    }

    override suspend fun getDailyBestPracticeGhostBlob(dayKey: String): ByteArray? = withContext(Dispatchers.IO) {
        db.runDao().getBestGhostForDay(GameMode.DAILY.name, dayKey)
    }

    override suspend fun applyRunSummary(
        summary: RunSummary,
        todayKey: String,
        daysAwayBeforeRun: Long
    ): RunApplyResult = withContext(Dispatchers.IO) {
        db.withTransaction {
            val alreadyExists = db.runDao().existsById(summary.runId)
            val profileRow = db.profileDao().get() ?: ProfileEntity()
            if (alreadyExists) {
                return@withTransaction RunApplyResult(
                    coinBreakdown = CoinBreakdown(0, 0, 0, false, 1.0, 0, 0, false),
                    newBest = false,
                    previousBest = 0,
                    beatGhost = false,
                    newlyUnlockedAchievements = emptyList()
                )
            }

            val priorDaily = db.dailyDao().get(todayKey)
            val countsAsDailyScored = summary.isDailyScoredAttempt && priorDaily?.completed != true
            val effective = summary.copy(isDailyScoredAttempt = countsAsDailyScored)

            // Ensure missions exist for today
            val currentMissions = db.missionDao().getForDay(todayKey).ifEmpty {
                val rolled = MissionGenerator.rollForDay(todayKey)
                db.missionDao().upsertAll(rolled.map { it.toEntity() })
                rolled.map { it.toEntity() }
            }.map { it.toDomain() }

            val runEntity = RunEntity(
                id = effective.runId,
                mode = effective.mode.name,
                seed = effective.seed,
                score = effective.score,
                passes = effective.passes,
                nearMisses = effective.nearMisses,
                perfects = effective.perfects,
                maxSync = effective.maxSync,
                durationMs = effective.durationMs,
                continued = effective.continued,
                modifierId = effective.modifier?.id,
                timestampUtc = effective.timestampUtcMs,
                dayKey = todayKey,
                ghostBlob = effective.ghostBlob
            )
            db.runDao().insertIfAbsent(runEntity)

            val prevBestEntity = db.bestDao().get(effective.mode.name)
            val previousBest = prevBestEntity?.score ?: 0
            val eligibleForBest = !effective.continued && effective.mode != GameMode.TUTORIAL
            val newBest = eligibleForBest && effective.score > previousBest
            val beatGhost = eligibleForBest && previousBest > 0 && effective.score > previousBest

            if (newBest) {
                db.bestDao().upsert(
                    BestEntity(
                        mode = effective.mode.name,
                        score = effective.score,
                        runId = effective.runId,
                        updatedAt = effective.timestampUtcMs
                    )
                )
            }

            // Daily state + streak
            var newStreak = profileRow.dailyStreak
            var lastDailyDay = profileRow.lastDailyCompletedDay
            var graceWeek = profileRow.graceTokenWeek
            var graceUsed = profileRow.graceTokenUsed

            if (countsAsDailyScored) {
                val updatedDaily = DailyEntity(
                    dayKey = todayKey,
                    attemptsUsed = (priorDaily?.attemptsUsed ?: 0) + 1,
                    scoredResult = maxOf(priorDaily?.scoredResult ?: 0, effective.score),
                    completed = true
                )
                db.dailyDao().upsert(updatedDaily)
                val streakUpdate = DailySchedule.computeNextStreak(
                    currentStreak = profileRow.dailyStreak,
                    lastCompletedDay = profileRow.lastDailyCompletedDay,
                    graceWeek = profileRow.graceTokenWeek,
                    graceUsed = profileRow.graceTokenUsed,
                    todayKey = todayKey
                )
                newStreak = streakUpdate.newStreak
                lastDailyDay = todayKey
                graceWeek = streakUpdate.graceWeek
                graceUsed = streakUpdate.graceUsed
            }

            val earnedTodayBefore = if (profileRow.dailyCoinsDayKey == todayKey) {
                profileRow.dailyCoinsEarnedToday
            } else {
                0
            }

            val coinBreakdown = ComputeCoins.calculate(
                summary = effective,
                dailyCoinsEarnedAlready = earnedTodayBefore,
                dailyStreakAfterRun = newStreak
            )

            val updatedProfileRow = profileRow.copy(
                coins = profileRow.coins + coinBreakdown.totalAwarded,
                lifetimePasses = profileRow.lifetimePasses + effective.passes.toLong(),
                lifetimeRuns = if (effective.mode == GameMode.TUTORIAL || effective.isContinuation) {
                    profileRow.lifetimeRuns
                } else {
                    profileRow.lifetimeRuns + 1
                },
                lifetimeNearMisses = profileRow.lifetimeNearMisses + effective.nearMisses,
                lifetimePerfects = profileRow.lifetimePerfects + effective.perfects,
                playTimeMs = profileRow.playTimeMs + effective.durationMs,
                zenTimeMs = if (effective.mode == GameMode.ZEN) profileRow.zenTimeMs + effective.durationMs else profileRow.zenTimeMs,
                dailyStreak = newStreak,
                lastDailyCompletedDay = lastDailyDay,
                graceTokenWeek = graceWeek,
                graceTokenUsed = graceUsed,
                dailyCoinsDayKey = todayKey,
                dailyCoinsEarnedToday = earnedTodayBefore + coinBreakdown.totalAwarded
            )
            db.profileDao().upsert(updatedProfileRow)

            // Update missions
            val updatedMissions = MissionGenerator.applyRun(currentMissions, effective)
            db.missionDao().upsertAll(updatedMissions.map { it.toEntity() })

            // Evaluate achievements
            val unlockedCosmeticsCount = db.unlockDao().getIds().size
            val alreadyAchievements = db.achievementDao().getUnlockedIds().toSet()
            val newAchIds = AchievementEvaluator.evaluateNewUnlocks(
                summary = effective,
                profileAfterRun = updatedProfileRow.toDomain(),
                ownedCosmeticCount = unlockedCosmeticsCount,
                beatGhost = beatGhost,
                daysAwayBeforeRun = daysAwayBeforeRun,
                alreadyUnlockedIds = alreadyAchievements
            )
            if (newAchIds.isNotEmpty()) {
                val now = effective.timestampUtcMs
                db.achievementDao().insertAll(
                    newAchIds.map { AchievementEntity(it, now, syncedToPlayGames = false) }
                )
            }

            RunApplyResult(
                coinBreakdown = coinBreakdown,
                newBest = newBest,
                previousBest = previousBest,
                beatGhost = beatGhost,
                newlyUnlockedAchievements = newAchIds
            )
        }
    }

    override suspend fun claimMission(dayKey: String, slot: Int): Boolean = withContext(Dispatchers.IO) {
        db.withTransaction {
            val list = db.missionDao().getForDay(dayKey)
            val target = list.firstOrNull { it.slot == slot } ?: return@withTransaction false
            if (target.claimed || target.progress < target.target) return@withTransaction false
            val profile = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(
                profile.copy(
                    coins = profile.coins + target.rewardCoins,
                    shards = profile.shards + target.rewardShards
                )
            )
            db.missionDao().upsertAll(
                list.map { if (it.slot == slot) it.copy(claimed = true) else it }
            )
            true
        }
    }

    override suspend fun rerollMission(dayKey: String, slot: Int, payWithCoins: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val list = db.missionDao().getForDay(dayKey).map { it.toDomain() }
                val target = list.firstOrNull { it.slot == slot } ?: return@withTransaction false
                if (target.claimed || target.rerolled) return@withTransaction false
                val profile = db.profileDao().get() ?: ProfileEntity()
                if (payWithCoins) {
                    if (profile.coins < EconomyConfig.MISSION_REROLL_COINS) return@withTransaction false
                    db.profileDao().upsert(profile.copy(coins = profile.coins - EconomyConfig.MISSION_REROLL_COINS))
                }
                val otherTypes = list.filter { it.slot != slot }.map { it.type }.toSet()
                val rerolled = MissionGenerator.rerollMission(
                    current = target,
                    existingTypes = otherTypes,
                    rerollSalt = (System.currentTimeMillis() and 0x7FFFFFFFL).toInt()
                )
                db.missionDao().upsertAll(
                    list.map { if (it.slot == slot) rerolled.toEntity() else it.toEntity() }
                )
                true
            }
        }

    override suspend fun purchaseCosmetic(cosmeticId: String, useShards: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val item = CosmeticCatalog.byId(cosmeticId) ?: return@withContext false
            db.withTransaction {
                val owned = db.unlockDao().getIds().toSet()
                if (cosmeticId in owned) return@withTransaction false
                val profile = db.profileDao().get() ?: ProfileEntity()
                if (useShards) {
                    if (profile.shards < EconomyConfig.SHARDS_FOR_UNLOCK) return@withTransaction false
                    db.profileDao().upsert(profile.copy(shards = profile.shards - EconomyConfig.SHARDS_FOR_UNLOCK))
                } else {
                    if (profile.coins < item.costCoins) return@withTransaction false
                    db.profileDao().upsert(profile.copy(coins = profile.coins - item.costCoins))
                }
                db.unlockDao().insert(UnlockEntity(cosmeticId, if (useShards) "shards" else "coins", System.currentTimeMillis()))
                equipInternal(item.id, item.type)
                true
            }
        }

    override suspend fun equipCosmetic(cosmeticId: String) = withContext(Dispatchers.IO) {
        val item = CosmeticCatalog.byId(cosmeticId) ?: return@withContext
        db.withTransaction {
            val owned = db.unlockDao().getIds().toSet()
            if (cosmeticId !in owned) return@withTransaction
            equipInternal(item.id, item.type)
        }
    }

    private suspend fun equipInternal(cosmeticId: String, type: CosmeticType) {
        val profile = db.profileDao().get() ?: ProfileEntity()
        val updated = when (type) {
            CosmeticType.ORB -> profile.copy(equippedOrbId = cosmeticId)
            CosmeticType.LANE -> profile.copy(equippedLaneId = cosmeticId)
            CosmeticType.TRAIL -> profile.copy(equippedTrailId = cosmeticId)
            CosmeticType.TITLE -> profile.copy(equippedTitleId = cosmeticId)
        }
        db.profileDao().upsert(updated)
    }

    override suspend fun claimTrailMilestone(index: Int): Boolean = withContext(Dispatchers.IO) {
        val milestone = TrailCatalog.milestones.firstOrNull { it.index == index } ?: return@withContext false
        db.withTransaction {
            if (db.trailClaimDao().isClaimed(index) != null) return@withTransaction false
            val profile = db.profileDao().get() ?: ProfileEntity()
            if (profile.lifetimePasses < milestone.requiredPasses) return@withTransaction false

            db.trailClaimDao().insert(TrailClaimEntity(index, System.currentTimeMillis()))
            db.profileDao().upsert(
                profile.copy(
                    coins = profile.coins + milestone.rewardCoins,
                    shards = profile.shards + milestone.rewardShards
                )
            )
            milestone.unlockCosmeticId?.let { cid ->
                db.unlockDao().insert(UnlockEntity(cid, "trail", System.currentTimeMillis()))
            }
            true
        }
    }

    override suspend fun grantDoubleCoins(amount: Int, todayKey: String) = withContext(Dispatchers.IO) {
        if (amount <= 0) return@withContext
        db.withTransaction {
            val profile = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(profile.copy(coins = profile.coins + amount))
        }
    }

    override suspend fun applyPurchaseEntitlement(productId: String, coinsGrant: Int) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val profile = db.profileDao().get() ?: ProfileEntity()
                val now = System.currentTimeMillis()
                when (productId) {
                    "remove_ads" -> db.profileDao().upsert(profile.copy(removeAdsOwned = true))
                    "starter_bundle" -> if (!profile.starterBundleOwned) {
                        db.profileDao().upsert(
                            profile.copy(
                                starterBundleOwned = true,
                                coins = profile.coins + 350
                            )
                        )
                        db.unlockDao().insertAll(
                            listOf(
                                UnlockEntity("orb_gold", "bundle", now),
                                UnlockEntity("lane_matcha", "bundle", now),
                                UnlockEntity("trail_ribbon", "bundle", now)
                            )
                        )
                    }
                    else -> if (coinsGrant > 0) {
                        db.profileDao().upsert(profile.copy(coins = profile.coins + coinsGrant))
                    }
                }
            }
        }

    override suspend fun resetAllProgress(todayKey: String) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.runDao().clearAll()
            db.bestDao().clearAll()
            db.unlockDao().clearAll()
            db.missionDao().clearAll()
            db.achievementDao().clearAll()
            db.dailyDao().clearAll()
            db.trailClaimDao().clearAll()
            db.profileDao().upsert(ProfileEntity())
        }
        ensureInitialized(todayKey)
    }

    override suspend fun addZenTime(deltaMs: Long): List<String> = withContext(Dispatchers.IO) {
        if (deltaMs <= 0L) return@withContext emptyList<String>()
        db.withTransaction {
            val p = db.profileDao().get() ?: ProfileEntity()
            val updated = p.copy(zenTimeMs = p.zenTimeMs + deltaMs, playTimeMs = p.playTimeMs + deltaMs)
            db.profileDao().upsert(updated)
            val already = db.achievementDao().getUnlockedIds().toSet()
            if ("zen_10min" !in already && updated.zenTimeMs >= 600_000L) {
                db.achievementDao().insertAll(
                    listOf(AchievementEntity("zen_10min", System.currentTimeMillis(), syncedToPlayGames = false))
                )
                listOf("zen_10min")
            } else {
                emptyList()
            }
        }
    }

    override suspend fun exportSummaryCode(): String = withContext(Dispatchers.IO) {
        val p = db.profileDao().get() ?: ProfileEntity()
        val classic = db.bestDao().get(GameMode.CLASSIC.name)?.score ?: 0
        val hardcore = db.bestDao().get(GameMode.HARDCORE.name)?.score ?: 0
        "TWIN1|C$classic|H$hardcore|P${p.lifetimePasses}|S${p.dailyStreak}"
    }

    private fun ProfileEntity.toDomain() = PlayerProfile(
        coins = coins,
        shards = shards,
        lifetimePasses = lifetimePasses,
        lifetimeRuns = lifetimeRuns,
        lifetimeNearMisses = lifetimeNearMisses,
        lifetimePerfects = lifetimePerfects,
        playTimeMs = playTimeMs,
        zenTimeMs = zenTimeMs,
        dailyStreak = dailyStreak,
        lastDailyCompletedDay = lastDailyCompletedDay,
        graceTokenWeek = graceTokenWeek,
        graceTokenUsed = graceTokenUsed,
        dailyCoinsDayKey = dailyCoinsDayKey,
        dailyCoinsEarnedToday = dailyCoinsEarnedToday,
        equippedOrbId = equippedOrbId,
        equippedLaneId = equippedLaneId,
        equippedTrailId = equippedTrailId,
        equippedTitleId = equippedTitleId,
        removeAdsOwned = removeAdsOwned,
        starterBundleOwned = starterBundleOwned
    )

    private fun MissionEntity.toDomain() = Mission(
        dayKey = dayKey,
        slot = slot,
        tier = MissionTier.valueOf(tier),
        type = MissionType.valueOf(type),
        target = target,
        progress = progress,
        rewardCoins = rewardCoins,
        rewardShards = rewardShards,
        claimed = claimed,
        rerolled = rerolled
    )

    private fun Mission.toEntity() = MissionEntity(
        dayKey = dayKey,
        slot = slot,
        tier = tier.name,
        type = type.name,
        target = target,
        progress = progress,
        rewardCoins = rewardCoins,
        rewardShards = rewardShards,
        claimed = claimed,
        rerolled = rerolled
    )
}
