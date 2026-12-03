package com.example.twin.domain.model

import com.example.twin.engine.DailyModifier
import com.example.twin.engine.GameMode
import com.example.twin.engine.InputMode

enum class ThemeChoice { SYSTEM, LIGHT, DARK }
enum class HudStyle { DIVIDER, TOP, MINIMAL }
enum class HapticIntensity { OFF, LIGHT, STANDARD }
enum class HudScale(val factor: Float, val label: String) {
    NORMAL(1.0f, "100%"),
    LARGE(1.25f, "125%"),
    EXTRA_LARGE(1.50f, "150%")
}

enum class ConsentStatus { UNKNOWN, PERSONALISED, NON_PERSONALISED }

data class GameSettings(
    val masterMute: Boolean = false,
    val musicVolume: Float = 0.45f,
    val sfxVolume: Float = 0.85f,
    val hapticIntensity: HapticIntensity = HapticIntensity.STANDARD,
    val inputMode: InputMode = InputMode.ABSOLUTE,
    val sensitivity: Float = 1.0f,
    val deadZone: Float = 0.0f,
    val leftHanded: Boolean = false,
    val themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    val reducedMotion: Boolean = false,
    val hudStyle: HudStyle = HudStyle.DIVIDER,
    val hudScale: HudScale = HudScale.NORMAL,
    val hudOpacity: Float = 0.92f,
    val colorBlindPalette: Boolean = false,
    val laneTexturesEnabled: Boolean = true,
    val showGhost: Boolean = true,
    val nearMissEffects: Boolean = true,
    val reminderEnabled: Boolean = false,
    val consentStatus: ConsentStatus = ConsentStatus.UNKNOWN,
    val tutorialCompleted: Boolean = false,
    val completedRunsCount: Int = 0,
    val relativePromptShown: Boolean = false,
    val sessionCount: Int = 0,
    val runsSinceLastInterstitial: Int = 0,
    val lastInterstitialMs: Long = 0L,
    val lastReviewPromptMs: Long = 0L,
    val lastPlayedDayKey: String = ""
)

data class RunSummary(
    val runId: String,
    val mode: GameMode,
    val seed: Int,
    val score: Int,
    val passes: Int,
    val nearMisses: Int,
    val perfects: Int,
    val maxSync: Int,
    val durationMs: Long,
    val continued: Boolean,
    val modifier: DailyModifier?,
    val deathLane: Int,
    val deathX: Double,
    val requiredSlewAtDeath: Double,
    val timestampUtcMs: Long,
    val ghostBlob: ByteArray?,
    val isDailyScoredAttempt: Boolean = false,
    val isContinuation: Boolean = false
)

data class PlayerProfile(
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

enum class MissionTier { EASY, MEDIUM, HARD }

enum class MissionType {
    PASS_BARS,
    NEAR_MISS_SINGLE_RUN,
    HARDCORE_SCORE,
    REACH_SYNC_LEVEL,
    FINISH_DAILY,
    PERFECT_PASSES_TOTAL,
    PLAY_RUNS
}

data class Mission(
    val dayKey: String,
    val slot: Int,
    val tier: MissionTier,
    val type: MissionType,
    val target: Int,
    val progress: Int,
    val rewardCoins: Int,
    val rewardShards: Int,
    val claimed: Boolean,
    val rerolled: Boolean
) {
    val completed: Boolean get() = progress >= target
}

data class AchievementDef(
    val id: String,
    val title: String,
    val description: String,
    val target: Int
)

data class AchievementState(
    val def: AchievementDef,
    val unlocked: Boolean,
    val unlockedAtMs: Long,
    val syncedToPlayGames: Boolean
)

enum class CosmeticType { ORB, LANE, TRAIL, TITLE }

data class CosmeticItem(
    val id: String,
    val type: CosmeticType,
    val name: String,
    val costCoins: Int,
    val colorBlindSafe: Boolean = false,
    val unlockHint: String = "",
    val primaryHex: Long = 0xFFFF5A2E,
    val secondaryHex: Long = 0xFF2740FF,
    val laneAHex: Long = 0xFFFFE9A6,
    val laneBHex: Long = 0xFFCADBFF
)

data class DailyRecord(
    val dayKey: String,
    val attemptsUsed: Int,
    val scoredResult: Int?,
    val completed: Boolean
)

data class TrailMilestone(
    val index: Int,
    val requiredPasses: Long,
    val rewardLabel: String,
    val rewardCoins: Int,
    val rewardShards: Int,
    val unlockCosmeticId: String? = null
)

data class StatsSummary(
    val gamesPlayed: Int = 0,
    val totalPasses: Long = 0L,
    val bestClassic: Int = 0,
    val bestDaily: Int = 0,
    val bestHardcore: Int = 0,
    val averageScore: Double = 0.0,
    val totalPlayTimeMs: Long = 0L,
    val perfectRate: Double = 0.0,
    val lifetimeNearMisses: Int = 0,
    val sevenDayCounts: List<Pair<String, Int>> = emptyList()
)

data class LeaderboardEntry(
    val rank: Int,
    val playerName: String,
    val score: Int,
    val isLocalPlayer: Boolean
)
