package com.example.twin.domain.usecase

import com.example.twin.engine.Config

/**
 * Economy configuration and pure coin reward formula (Phase 5 + V1 safe math).
 * Higher score = more coins, credited automatically on run end (no claim button).
 */
object EconomyConfig {
    const val NEW_BEST_BONUS_COINS: Int = 25
    const val NEW_BEST_MIN_SCORE: Int = 10
    const val MAX_COINS_PER_RUN: Int = 9_500
}

object ComputeCoins {

    /**
     * Pure coin reward formula (Long-safe, clamped to 0..Config.SCORE_CAP, capped at 9,500/run):
     * base  = score + (score * score) / 120   (10->10, 40->53, 100->183, 200->533, 1000->9333)
     * bonus = 25 if isNewBest && score >= 10 else 0
     */
    fun coinsForRun(score: Int, isNewBest: Boolean): Int {
        val clamped = score.coerceIn(0, Config.SCORE_CAP).toLong()
        if (clamped <= 0L) return 0
        val base = clamped + (clamped * clamped) / 120L
        val bonus = if (isNewBest && clamped >= EconomyConfig.NEW_BEST_MIN_SCORE.toLong()) {
            EconomyConfig.NEW_BEST_BONUS_COINS.toLong()
        } else {
            0L
        }
        return (base + bonus)
            .coerceIn(0L, EconomyConfig.MAX_COINS_PER_RUN.toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    /** Continuation delta coins after a continue revive (credits only new progress above prior score). */
    fun coinsDeltaForContinuation(priorScore: Int, finalScore: Int): Int {
        val delta = coinsForRun(finalScore, isNewBest = false).toLong() -
            coinsForRun(priorScore, isNewBest = false).toLong()
        return delta.coerceIn(0L, EconomyConfig.MAX_COINS_PER_RUN.toLong()).toInt()
    }
}
