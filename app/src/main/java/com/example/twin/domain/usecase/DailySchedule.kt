package com.example.twin.domain.usecase

import com.example.twin.engine.DailyModifier
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

/**
 * Deterministic UTC Daily Challenge schedule, streak calendar with weekly grace token (F9),
 * and best-effort clock consistency check.
 */
object DailySchedule {
    private const val DAILY_SALT = 0x5457494E // "TWIN"

    fun utcDayKey(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()

    fun utcWeekKey(dayKey: String): String {
        val date = LocalDate.parse(dayKey)
        val week = date.get(WeekFields.ISO.weekOfWeekBasedYear())
        val year = date.get(WeekFields.ISO.weekBasedYear())
        return "$year-W$week"
    }

    fun hashDayKey(dayKey: String): Int {
        var h = DAILY_SALT
        for (ch in dayKey) {
            h = h * 31 + ch.code
        }
        return h
    }

    fun seedForDay(dayKey: String): Int = hashDayKey(dayKey)

    fun modifierForDay(dayKey: String): DailyModifier =
        DailyModifier.forDateSeed(seedForDay(dayKey))

    fun secondsUntilUtcMidnight(epochMs: Long): Long {
        val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC)
        val nextMidnight = zdt.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
        return ChronoUnit.SECONDS.between(zdt, nextMidnight).coerceAtLeast(0L)
    }

    data class StreakUpdate(
        val newStreak: Int,
        val graceUsed: Boolean,
        val graceWeek: String
    )

    /**
     * Updates Daily streak when completing [todayKey].
     * Missing 1 day pauses streak once per ISO week using the weekly grace token (F9).
     */
    fun computeNextStreak(
        currentStreak: Int,
        lastCompletedDay: String,
        graceWeek: String,
        graceUsed: Boolean,
        todayKey: String
    ): StreakUpdate {
        val todayWeek = utcWeekKey(todayKey)
        val weekGraceUsed = if (graceWeek == todayWeek) graceUsed else false

        if (lastCompletedDay.isBlank()) {
            return StreakUpdate(1, weekGraceUsed, todayWeek)
        }
        if (lastCompletedDay == todayKey) {
            return StreakUpdate(currentStreak.coerceAtLeast(1), weekGraceUsed, todayWeek)
        }

        val lastDate = LocalDate.parse(lastCompletedDay)
        val todayDate = LocalDate.parse(todayKey)
        val gapDays = ChronoUnit.DAYS.between(lastDate, todayDate)

        return when {
            gapDays == 1L -> StreakUpdate(currentStreak + 1, weekGraceUsed, todayWeek)
            gapDays == 2L && !weekGraceUsed -> StreakUpdate(currentStreak + 1, true, todayWeek)
            else -> StreakUpdate(1, weekGraceUsed, todayWeek)
        }
    }
}
