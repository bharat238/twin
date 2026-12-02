package com.example.twin.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "runs")
data class RunEntity(
    @PrimaryKey val id: String,
    val mode: String,
    val seed: Int,
    val score: Int,
    val passes: Int,
    val nearMisses: Int,
    val perfects: Int,
    val maxSync: Int,
    val durationMs: Long,
    val continued: Boolean,
    val modifierId: String?,
    val timestampUtc: Long,
    val dayKey: String,
    val ghostBlob: ByteArray?
)

@Entity(tableName = "bests")
data class BestEntity(
    @PrimaryKey val mode: String,
    val score: Int,
    val runId: String,
    val updatedAt: Long
)

@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: Int = 1,
    val coins: Int = 0,
    val shards: Int = 0,
    val lifetimePasses: Long = 0L,
    val lifetimeRuns: Int = 0,
    val lifetimeNearMisses: Int = 0,
    val lifetimePerfects: Int = 0,
    val playTimeMs: Long = 0L,
    val zenTimeMs: Long = 0L,
    val dailyStreak: Int = 0,
    val lastDailyCompletedDay: String = "",
    val graceTokenWeek: String = "",
    val graceTokenUsed: Boolean = false,
    val dailyCoinsDayKey: String = "",
    val dailyCoinsEarnedToday: Int = 0,
    val equippedOrbId: String = "orb_classic",
    val equippedLaneId: String = "lane_classic",
    val equippedTrailId: String = "trail_classic",
    val equippedTitleId: String = "title_rookie",
    val removeAdsOwned: Boolean = false,
    val starterBundleOwned: Boolean = false
)

@Entity(tableName = "unlocks")
data class UnlockEntity(
    @PrimaryKey val cosmeticId: String,
    val source: String,
    val unlockedAt: Long
)

@Entity(tableName = "missions", primaryKeys = ["dayKey", "slot"])
data class MissionEntity(
    val dayKey: String,
    val slot: Int,
    val tier: String,
    val type: String,
    val target: Int,
    val progress: Int,
    val rewardCoins: Int,
    val rewardShards: Int,
    val claimed: Boolean,
    val rerolled: Boolean
)

@Entity(tableName = "achievements")
data class AchievementEntity(
    @PrimaryKey val id: String,
    val unlockedAt: Long,
    val syncedToPlayGames: Boolean
)

@Entity(tableName = "daily_state")
data class DailyEntity(
    @PrimaryKey val dayKey: String,
    val attemptsUsed: Int,
    val scoredResult: Int?,
    val completed: Boolean
)

@Entity(tableName = "trail_claims")
data class TrailClaimEntity(
    @PrimaryKey val milestoneIndex: Int,
    val claimedAt: Long
)
