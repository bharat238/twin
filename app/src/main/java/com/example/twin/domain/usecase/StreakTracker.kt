package com.example.twin.domain.usecase

import com.example.twin.domain.model.GameSettings

/**
 * Pure local-date streak and 7-day activity mask logic.
 * Bit 0 = most recent recorded day, bit i = i days before that (7-bit mask 0x7F).
 */
object StreakTracker {
    const val SEVEN_DAY_MASK = 0x7F

    fun recordRun(settings: GameSettings, todayEpochDay: Long): GameSettings {
        val last = settings.lastPlayDayEpoch
        if (last < 0L) {
            return settings.copy(
                lastPlayDayEpoch = todayEpochDay,
                streakCount = 1,
                bestStreak = maxOf(settings.bestStreak, 1),
                playedDaysMask = 1
            )
        }
        val diff = todayEpochDay - last
        return when {
            diff < 0L -> settings
            diff == 0L -> {
                if ((settings.playedDaysMask and 1) == 1 && settings.streakCount > 0) {
                    settings
                } else {
                    val ensuredStreak = maxOf(settings.streakCount, 1)
                    settings.copy(
                        streakCount = ensuredStreak,
                        bestStreak = maxOf(settings.bestStreak, ensuredStreak),
                        playedDaysMask = (settings.playedDaysMask or 1) and SEVEN_DAY_MASK
                    )
                }
            }
            diff == 1L -> {
                val nextStreak = settings.streakCount + 1
                val nextMask = ((settings.playedDaysMask shl 1) or 1) and SEVEN_DAY_MASK
                settings.copy(
                    lastPlayDayEpoch = todayEpochDay,
                    streakCount = nextStreak,
                    bestStreak = maxOf(settings.bestStreak, nextStreak),
                    playedDaysMask = nextMask
                )
            }
            else -> {
                val shiftedMask = if (diff >= 7L) {
                    1
                } else {
                    ((settings.playedDaysMask shl diff.toInt()) or 1) and SEVEN_DAY_MASK
                }
                settings.copy(
                    lastPlayDayEpoch = todayEpochDay,
                    streakCount = 1,
                    bestStreak = maxOf(settings.bestStreak, 1),
                    playedDaysMask = shiftedMask
                )
            }
        }
    }

    /**
     * Active streak count relative to [nowEpochDay]:
     * - 0 if never played or 2+ days elapsed since last play
     * - [streakCount] if played today or yesterday (or clock moved backwards after a valid run)
     */
    fun activeStreakCount(
        lastPlayDayEpoch: Long,
        streakCount: Int,
        nowEpochDay: Long
    ): Int {
        if (lastPlayDayEpoch < 0L || streakCount <= 0) return 0
        val gap = nowEpochDay - lastPlayDayEpoch
        return if (gap <= 1L) streakCount else 0
    }

    /**
     * Returns 7 booleans ordered oldest-to-today: index 0 = 6 days ago, index 6 = today.
     */
    fun lastSevenDaysPlayed(
        lastPlayDayEpoch: Long,
        playedDaysMask: Int,
        nowEpochDay: Long
    ): List<Boolean> {
        if (lastPlayDayEpoch < 0L) return List(7) { false }
        val gap = nowEpochDay - lastPlayDayEpoch
        val effectiveMask = when {
            gap < 0L -> playedDaysMask and SEVEN_DAY_MASK
            gap >= 7L -> 0
            else -> (playedDaysMask shl gap.toInt()) and SEVEN_DAY_MASK
        }
        return (6 downTo 0).map { bit -> ((effectiveMask ushr bit) and 1) == 1 }
    }
}
