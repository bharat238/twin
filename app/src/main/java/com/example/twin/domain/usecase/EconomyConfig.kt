package com.example.twin.domain.usecase

/**
 * Economy configuration and pure coin reward formula (Phase 5).
 * Higher score = more coins, credited automatically on run end (no claim button).
 */
object EconomyConfig {
    const val NEW_BEST_BONUS_COINS: Int = 25
    const val NEW_BEST_MIN_SCORE: Int = 10
}

object ComputeCoins {

    /**
     * Pure coin reward formula:
     * base  = score + (score * score) / 120   (10->10, 40->53, 100->183, 200->533)
     * bonus = 25 if isNewBest && score >= 10 else 0
     */
    fun coinsForRun(score: Int, isNewBest: Boolean): Int {
        if (score <= 0) return 0
        val base = score + (score * score) / 120
        val bonus = if (isNewBest && score >= EconomyConfig.NEW_BEST_MIN_SCORE) {
            EconomyConfig.NEW_BEST_BONUS_COINS
        } else {
            0
        }
        return base + bonus
    }

    /** Continuation delta coins after a continue revive (credits only new progress above prior score). */
    fun coinsDeltaForContinuation(priorScore: Int, finalScore: Int): Int {
        return (coinsForRun(finalScore, isNewBest = false) - coinsForRun(priorScore, isNewBest = false))
            .coerceAtLeast(0)
    }
}
