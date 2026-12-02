package com.example.twin.engine

/**
 * Sync streak system (F1). Rewards consecutive Perfect passes with audiovisual
 * feedback and coin multipliers without changing physics or leaderboard score.
 */
class SyncSystem {
    var level: Int = 0
        private set
    var consecutivePerfects: Int = 0
        private set
    var maxLevelReached: Int = 0
        private set

    fun reset() {
        level = 0
        consecutivePerfects = 0
        maxLevelReached = 0
    }

    /** Records a bar pass. Returns true if [level] increased. */
    fun onPass(isPerfect: Boolean): Boolean {
        return if (isPerfect) {
            consecutivePerfects++
            val prev = level
            if (level < Config.SYNC_LEVELS) {
                level++
            }
            if (level > maxLevelReached) {
                maxLevelReached = level
            }
            level > prev
        } else {
            level = 0
            consecutivePerfects = 0
            false
        }
    }

    /** Coin multiplier for current Sync level: x1, x1.25, x1.5, x2, x2.5, x3. */
    fun coinMultiplier(): Double = multiplierForLevel(level)

    companion object {
        fun multiplierForLevel(lvl: Int): Double = when (lvl.coerceIn(0, Config.SYNC_LEVELS)) {
            0 -> 1.0
            1 -> 1.25
            2 -> 1.5
            3 -> 2.0
            4 -> 2.5
            else -> 3.0
        }
    }
}
