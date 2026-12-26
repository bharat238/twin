package com.example.twin.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "runs")
data class RunEntity(
    @PrimaryKey val id: String,
    val seed: Int,
    val score: Int,
    val passes: Int,
    val nearMisses: Int,
    val perfects: Int,
    val maxSync: Int,
    val durationMs: Long,
    val continued: Boolean,
    val timestampUtc: Long
)

@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: Int = 1,
    val coins: Int = 0,
    val bestScore: Int = 0,
    val lifetimePasses: Long = 0L,
    val lifetimeRuns: Int = 0,
    val lifetimeNearMisses: Int = 0,
    val lifetimePerfects: Int = 0,
    val playTimeMs: Long = 0L,
    val equippedOrbId: String = "orb_classic"
)

@Entity(tableName = "unlocks")
data class UnlockEntity(
    @PrimaryKey val cosmeticId: String,
    val unlockedAt: Long
)

@Entity(tableName = "entitlements")
data class EntitlementEntity(
    @PrimaryKey val productId: String,
    val state: String,
    val purchaseTimeMs: Long,
    val lastSeenMs: Long,
    val purchaseTokenHash: String = "",
    val acknowledged: Boolean = false
)

@Entity(tableName = "challenge_stats")
data class ChallengeStatsEntity(
    @PrimaryKey val id: Int = 1,
    val wins: Int = 0,
    val updatedAtMs: Long = 0L
)

@Entity(tableName = "wallet_sync")
data class WalletSyncEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String = "",
    val ownerUid: String = "",
    val pendingCoinDelta: Long = 0L,
    val lastSyncedSeq: Long = 0L,
    val equippedDirty: Boolean = false
)

@Entity(
    tableName = "wallet_pending_batches",
    primaryKeys = ["uid", "seq"]
)
data class WalletPendingBatchEntity(
    val uid: String,
    val deviceId: String,
    val seq: Long,
    val delta: Long
)

@Entity(tableName = "wallet_pending_cosmetics")
data class WalletPendingCosmeticsEntity(
    @PrimaryKey val uid: String,
    val ownedSkinIdsCsv: String = "",
    val equippedOrbId: String = "",
    val equippedDirty: Boolean = false
)
