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
import com.example.twin.data.db.WalletPendingBatchEntity
import com.example.twin.data.db.WalletPendingCosmeticsEntity
import com.example.twin.data.db.WalletSyncEntity
import com.example.twin.domain.repo.CloudWalletSnapshot
import com.example.twin.domain.repo.LocalWalletSnapshot
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.repo.WALLET_COINS_MAX
import com.example.twin.domain.repo.WALLET_MAX_SKINS
import com.example.twin.domain.repo.WALLET_SKIN_ID_MAX_LEN
import com.example.twin.domain.repo.WalletCoinBatch
import com.example.twin.domain.repo.WalletSyncBridge
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.usecase.StreakTracker
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.max

class TwinRepositoryImpl(
    private val db: TwinDatabase,
    private val settingsRepository: SettingsRepository? = null,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) : TwinRepository, WalletSyncBridge {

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
            getOrCreateWalletSyncLocked()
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

            applyCoinDeltaLocked(
                profileRow = profileRow,
                delta = coinsAwarded,
                bestScore = if (newBest) safeScore else previousBest,
                lifetimePasses = saturatingAddLong(profileRow.lifetimePasses.coerceAtLeast(0L), summary.passes.coerceAtLeast(0).toLong()),
                lifetimeRuns = if (summary.isContinuation) profileRow.lifetimeRuns else saturatingAddInt(profileRow.lifetimeRuns.coerceAtLeast(0), 1),
                lifetimeNearMisses = saturatingAddInt(profileRow.lifetimeNearMisses.coerceAtLeast(0), summary.nearMisses.coerceAtLeast(0)),
                lifetimePerfects = saturatingAddInt(profileRow.lifetimePerfects.coerceAtLeast(0), summary.perfects.coerceAtLeast(0)),
                playTimeMs = saturatingAddLong(profileRow.playTimeMs.coerceAtLeast(0L), summary.durationMs.coerceAtLeast(0L))
            )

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
            applyCoinDeltaLocked(
                profileRow = profile,
                delta = -skin.costCoins,
                equippedOrbId = skin.id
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
            val changed = profile.equippedOrbId != orbId
            db.profileDao().upsert(profile.copy(equippedOrbId = orbId))
            if (changed) {
                val ws = getOrCreateWalletSyncLocked()
                db.walletSyncDao().upsert(ws.copy(equippedDirty = true))
            }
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
            val before = profile.coins.coerceIn(0, WALLET_COINS_MAX)
            val updated = applyCoinDeltaLocked(profileRow = profile, delta = safeAmount)
            (updated.coins - before).coerceAtLeast(0)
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
            val ws = getOrCreateWalletSyncLocked()
            db.runDao().clearAll()
            db.unlockDao().clearAll()
            db.challengeStatsDao().clearAll()
            db.profileDao().upsert(ProfileEntity())
            db.walletSyncDao().upsert(
                ws.copy(
                    pendingCoinDelta = 0L,
                    equippedDirty = false
                )
            )
        }
        ensureInitialized()
    }

    // --- WalletSyncBridge ---

    override suspend fun prepareSyncBatch(uid: String): LocalWalletSnapshot = withContext(Dispatchers.IO) {
        require(uid.isNotBlank()) { "uid must not be blank for wallet sync" }
        db.withTransaction {
            val ws = getOrCreateWalletSyncLocked()
            val profile = db.profileDao().get() ?: ProfileEntity()
            val parkedCosmetics = db.walletPendingCosmeticsDao().get(uid)
            val parkedOwned = parseSkinIdsCsv(parkedCosmetics?.ownedSkinIdsCsv.orEmpty())
            val owned = (db.unlockDao().getIds().toSet() + parkedOwned + CosmeticCatalog.starterIds)
                .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                .take(WALLET_MAX_SKINS)
                .toSet()

            val oldestExisting = db.walletPendingBatchDao().getOldest(uid)
            val batch = if (oldestExisting != null) {
                WalletCoinBatch(
                    uid = oldestExisting.uid,
                    deviceId = oldestExisting.deviceId,
                    seq = oldestExisting.seq,
                    delta = oldestExisting.delta
                )
            } else if (ws.pendingCoinDelta != 0L && (ws.ownerUid.isBlank() || ws.ownerUid == uid)) {
                val nextSeq = ws.lastSyncedSeq + 1L
                val created = WalletPendingBatchEntity(
                    uid = uid,
                    deviceId = ws.deviceId,
                    seq = nextSeq,
                    delta = ws.pendingCoinDelta
                )
                db.walletPendingBatchDao().upsert(created)
                db.walletSyncDao().upsert(
                    ws.copy(
                        ownerUid = uid,
                        pendingCoinDelta = 0L,
                        lastSyncedSeq = nextSeq
                    )
                )
                WalletCoinBatch(uid = uid, deviceId = ws.deviceId, seq = nextSeq, delta = created.delta)
            } else {
                null
            }

            val latestWs = db.walletSyncDao().get() ?: ws
            val useParkedEquip = !latestWs.equippedDirty &&
                parkedCosmetics?.equippedDirty == true &&
                parkedCosmetics.equippedOrbId in owned
            val safeEquipped = if (useParkedEquip) {
                parkedCosmetics!!.equippedOrbId
            } else {
                profile.equippedOrbId
                    .takeIf { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN && it in owned }
                    ?: "orb_classic"
            }

            LocalWalletSnapshot(
                deviceId = latestWs.deviceId,
                coins = profile.coins.coerceIn(0, WALLET_COINS_MAX),
                ownedSkinIds = owned,
                equippedOrbId = safeEquipped,
                equippedDirty = latestWs.equippedDirty || useParkedEquip,
                pendingBatch = batch
            )
        }
    }

    override suspend fun applySyncResult(
        uid: String,
        appliedBatchSeq: Long?,
        cloud: CloudWalletSnapshot,
        syncedEquippedOrbId: String
    ) = withContext(Dispatchers.IO) {
        db.withTransaction {
            if (appliedBatchSeq != null) {
                db.walletPendingBatchDao().delete(uid, appliedBatchSeq)
            }
            db.walletPendingCosmeticsDao().delete(uid)
            val remainingBatchDelta = db.walletPendingBatchDao().sumDeltaForUid(uid) ?: 0L
            val ws = getOrCreateWalletSyncLocked()
            val unfrozenOwnDelta = if (ws.ownerUid.isBlank() || ws.ownerUid == uid) ws.pendingCoinDelta else 0L
            val totalUnappliedDelta = remainingBatchDelta + unfrozenOwnDelta

            val profile = db.profileDao().get() ?: ProfileEntity()
            val localUnlocks = db.unlockDao().getIds().toSet()
            val mergedUnlocks = (localUnlocks + cloud.ownedSkinIds + CosmeticCatalog.starterIds)
                .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                .take(WALLET_MAX_SKINS)
                .toSet()

            val missing = mergedUnlocks - localUnlocks
            if (missing.isNotEmpty()) {
                val now = System.currentTimeMillis()
                db.unlockDao().insertAll(missing.map { UnlockEntity(it, now) })
            }

            val stillEquippedDirty = ws.equippedDirty && profile.equippedOrbId != syncedEquippedOrbId
            val nextEquipped = when {
                stillEquippedDirty && profile.equippedOrbId in mergedUnlocks -> profile.equippedOrbId
                cloud.equippedOrbId in mergedUnlocks -> cloud.equippedOrbId
                profile.equippedOrbId in mergedUnlocks -> profile.equippedOrbId
                else -> "orb_classic"
            }
            val nextCoins = (cloud.coins.toLong() + totalUnappliedDelta)
                .coerceIn(0L, WALLET_COINS_MAX.toLong())
                .toInt()

            db.profileDao().upsert(
                profile.copy(
                    coins = nextCoins,
                    equippedOrbId = nextEquipped
                )
            )
            db.walletSyncDao().upsert(
                ws.copy(
                    ownerUid = uid,
                    equippedDirty = stillEquippedDirty
                )
            )
        }
    }

    override suspend fun parkPendingBatchForSignOut(uid: String) = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext
        db.withTransaction {
            val ws = getOrCreateWalletSyncLocked()
            if (ws.ownerUid.isBlank() || ws.ownerUid == uid) {
                if (ws.pendingCoinDelta != 0L) {
                    val nextSeq = ws.lastSyncedSeq + 1L
                    db.walletPendingBatchDao().upsert(
                        WalletPendingBatchEntity(
                            uid = uid,
                            deviceId = ws.deviceId,
                            seq = nextSeq,
                            delta = ws.pendingCoinDelta
                        )
                    )
                    db.walletSyncDao().upsert(
                        ws.copy(
                            ownerUid = uid,
                            pendingCoinDelta = 0L,
                            lastSyncedSeq = nextSeq
                        )
                    )
                }
                val nonStarterLocalOwned = db.unlockDao().getIds().toSet() - CosmeticCatalog.starterIds
                val existingParked = db.walletPendingCosmeticsDao().get(uid)
                val existingParkedOwned = parseSkinIdsCsv(existingParked?.ownedSkinIdsCsv.orEmpty())
                val mergedOwned = (existingParkedOwned + nonStarterLocalOwned)
                    .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                    .take(WALLET_MAX_SKINS)
                    .toSet()
                val allValidOwned = mergedOwned + CosmeticCatalog.starterIds
                val profile = db.profileDao().get() ?: ProfileEntity()
                val nextEquippedOrbId = when {
                    ws.equippedDirty && profile.equippedOrbId in allValidOwned -> profile.equippedOrbId
                    existingParked?.equippedDirty == true && existingParked.equippedOrbId in allValidOwned -> {
                        existingParked.equippedOrbId
                    }
                    else -> ""
                }
                val nextEquippedDirty = nextEquippedOrbId.isNotBlank()
                if (mergedOwned.isNotEmpty() || nextEquippedDirty) {
                    db.walletPendingCosmeticsDao().upsert(
                        WalletPendingCosmeticsEntity(
                            uid = uid,
                            ownedSkinIdsCsv = mergedOwned.joinToString(","),
                            equippedOrbId = nextEquippedOrbId,
                            equippedDirty = nextEquippedDirty
                        )
                    )
                }
            }
        }
    }

    override suspend fun clearWalletForSignOut() = withContext(Dispatchers.IO) {
        db.withTransaction {
            val ws = getOrCreateWalletSyncLocked()
            db.unlockDao().clearAll()
            val now = System.currentTimeMillis()
            db.unlockDao().insertAll(CosmeticCatalog.starterIds.map { UnlockEntity(it, now) })
            val profile = db.profileDao().get() ?: ProfileEntity()
            db.profileDao().upsert(
                profile.copy(
                    coins = 0,
                    equippedOrbId = "orb_classic"
                )
            )
            db.walletSyncDao().upsert(
                ws.copy(
                    ownerUid = "",
                    pendingCoinDelta = 0L,
                    equippedDirty = false
                )
            )
        }
    }

    override suspend fun deletePendingBatch(uid: String) = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext
        db.withTransaction {
            db.walletPendingBatchDao().deleteAllForUid(uid)
            db.walletPendingCosmeticsDao().delete(uid)
            val ws = getOrCreateWalletSyncLocked()
            if (ws.ownerUid == uid) {
                db.walletSyncDao().upsert(
                    ws.copy(
                        ownerUid = "",
                        pendingCoinDelta = 0L,
                        equippedDirty = false
                    )
                )
            }
        }
    }

    private fun parseSkinIdsCsv(csv: String): Set<String> =
        if (csv.isBlank()) {
            emptySet()
        } else {
            csv.split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                .take(WALLET_MAX_SKINS)
                .toSet()
        }

    /**
     * Single write path for every coin balance change in Twin.
     * Updates Room profile coins AND accumulates the exact signed delta in wallet_sync atomically.
     */
    private suspend fun applyCoinDeltaLocked(
        profileRow: ProfileEntity,
        delta: Int,
        equippedOrbId: String = profileRow.equippedOrbId,
        bestScore: Int = profileRow.bestScore,
        lifetimePasses: Long = profileRow.lifetimePasses,
        lifetimeRuns: Int = profileRow.lifetimeRuns,
        lifetimeNearMisses: Int = profileRow.lifetimeNearMisses,
        lifetimePerfects: Int = profileRow.lifetimePerfects,
        playTimeMs: Long = profileRow.playTimeMs
    ): ProfileEntity {
        val currentCoins = profileRow.coins.coerceAtLeast(0).toLong()
        val nextCoins = (currentCoins + delta.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val actualDelta = nextCoins.toLong() - currentCoins
        val updated = profileRow.copy(
            coins = nextCoins,
            bestScore = bestScore,
            lifetimePasses = lifetimePasses,
            lifetimeRuns = lifetimeRuns,
            lifetimeNearMisses = lifetimeNearMisses,
            lifetimePerfects = lifetimePerfects,
            playTimeMs = playTimeMs,
            equippedOrbId = equippedOrbId
        )
        db.profileDao().upsert(updated)
        val equippedChanged = equippedOrbId != profileRow.equippedOrbId
        if (actualDelta != 0L || equippedChanged) {
            val ws = getOrCreateWalletSyncLocked()
            db.walletSyncDao().upsert(
                ws.copy(
                    pendingCoinDelta = ws.pendingCoinDelta + actualDelta,
                    equippedDirty = ws.equippedDirty || equippedChanged
                )
            )
        }
        return updated
    }

    private suspend fun getOrCreateWalletSyncLocked(): WalletSyncEntity {
        val existing = db.walletSyncDao().get()
        if (existing != null && existing.deviceId.isNotBlank()) return existing
        val deviceId = existing?.deviceId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().replace("-", "").take(16)
        val entity = (existing ?: WalletSyncEntity()).copy(id = 1, deviceId = deviceId)
        db.walletSyncDao().upsert(entity)
        return entity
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
