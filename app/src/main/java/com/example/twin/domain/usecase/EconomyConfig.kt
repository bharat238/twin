package com.example.twin.domain.usecase

import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.DailyModifier
import com.example.twin.engine.GameMode
import com.example.twin.engine.SyncSystem
import kotlin.math.floor
import kotlin.math.min

/**
 * Tunable economy constants (Section 9, EconomyConfig.kt).
 */
object EconomyConfig {
    const val PASSES_PER_COIN: Int = 2
    const val COINS_PER_NEAR_MISS: Int = 1
    const val COINS_PER_HIGH_SYNC_PERFECT: Int = 2
    const val COMPLETION_FLOOR_SCORE: Int = 5
    const val COMPLETION_FLOOR_COINS: Int = 3
    const val DAILY_COMPLETION_COINS: Int = 25
    const val DAILY_STREAK_STEP_COINS: Int = 5
    const val DAILY_STREAK_MAX_BONUS: Int = 25
    const val HARDCORE_MULTIPLIER: Double = 1.5
    const val MAX_RUN_MULTIPLIER: Double = 3.0
    const val DAILY_RUN_COIN_CAP: Int = 600
    const val MISSION_REROLL_COINS: Int = 40
    const val SHARDS_FOR_UNLOCK: Int = 5
}

data class CoinBreakdown(
    val basePassCoins: Int,
    val nearMissCoins: Int,
    val perfectCoins: Int,
    val floorApplied: Boolean,
    val multiplier: Double,
    val dailyBonusCoins: Int,
    val totalAwarded: Int,
    val cappedByDailyLimit: Boolean
)

/**
 * Pure coin calculator with Sync/Hardcore multipliers and daily soft cap.
 */
object ComputeCoins {

    fun calculate(
        summary: RunSummary,
        dailyCoinsEarnedAlready: Int,
        dailyStreakAfterRun: Int
    ): CoinBreakdown {
        if (summary.mode == GameMode.TUTORIAL || summary.mode == GameMode.ZEN) {
            return CoinBreakdown(0, 0, 0, false, 1.0, 0, 0, false)
        }

        val passCoins = summary.passes / EconomyConfig.PASSES_PER_COIN
        val nearCoins = summary.nearMisses * EconomyConfig.COINS_PER_NEAR_MISS
        val perfCoins = if (summary.maxSync >= 2) {
            summary.perfects * EconomyConfig.COINS_PER_HIGH_SYNC_PERFECT
        } else {
            0
        }

        var rawBase = passCoins + nearCoins + perfCoins
        var floorApplied = false
        if (!summary.isContinuation &&
            summary.score >= EconomyConfig.COMPLETION_FLOOR_SCORE &&
            rawBase < EconomyConfig.COMPLETION_FLOOR_COINS
        ) {
            rawBase = EconomyConfig.COMPLETION_FLOOR_COINS
            floorApplied = true
        }

        val syncMult = SyncSystem.multiplierForLevel(summary.maxSync)
        val modeMult = if (summary.mode == GameMode.HARDCORE) EconomyConfig.HARDCORE_MULTIPLIER else 1.0
        val marathonMult = if (summary.modifier == DailyModifier.MARATHON && summary.score >= 30) 2.0 else 1.0
        val effectiveMult = min(EconomyConfig.MAX_RUN_MULTIPLIER, syncMult * modeMult * marathonMult)

        val multipliedRunCoins = floor(rawBase * effectiveMult).toInt()
        val remainingCap = (EconomyConfig.DAILY_RUN_COIN_CAP - dailyCoinsEarnedAlready).coerceAtLeast(0)
        val cappedRunCoins = min(multipliedRunCoins, remainingCap)
        val wasCapped = multipliedRunCoins > remainingCap

        val dailyBonus = if (summary.isDailyScoredAttempt) {
            EconomyConfig.DAILY_COMPLETION_COINS +
                min(EconomyConfig.DAILY_STREAK_MAX_BONUS, dailyStreakAfterRun * EconomyConfig.DAILY_STREAK_STEP_COINS)
        } else {
            0
        }

        return CoinBreakdown(
            basePassCoins = passCoins,
            nearMissCoins = nearCoins,
            perfectCoins = perfCoins,
            floorApplied = floorApplied,
            multiplier = effectiveMult,
            dailyBonusCoins = dailyBonus,
            totalAwarded = cappedRunCoins + dailyBonus,
            cappedByDailyLimit = wasCapped
        )
    }
}
