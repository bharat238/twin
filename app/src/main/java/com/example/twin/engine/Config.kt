package com.example.twin.engine

import kotlin.math.exp

/**
 * Core simulation constants and single endless difficulty curve.
 */
object Config {
    const val W: Double = 100.0
    const val H: Double = 150.0
    const val OY: Double = 120.0
    const val R: Double = 3.4
    const val LANE: Double = 50.0
    const val TH: Double = 5.0
    const val ORB_MARGIN: Double = 4.0
    const val BAR_MARGIN: Double = 2.0
    const val BAR_CORNER_RADIUS: Double = 1.6

    const val STEP_HZ: Int = 120
    const val STEP_SEC: Double = 1.0 / 120.0
    const val MAX_STEPS_PER_FRAME: Int = 6
    const val MAX_DT_CLAMP_SEC: Double = 0.05

    const val SMOOTHING_TAU_SEC: Double = 0.035
    val SMOOTHING_K_120HZ: Double = 1.0 - exp(-STEP_SEC / SMOOTHING_TAU_SEC)

    const val GAP_START: Double = 22.0
    const val GAP_SHRINK_PER_SCORE: Double = 0.06
    const val GAP_MIN: Double = 12.5

    const val SPEED_START: Double = 56.0
    const val SPEED_SLOPE: Double = 0.60
    const val SPEED_CAP: Double = 150.0
    const val SPEED_LATE_CAP: Double = 165.0

    const val SPAWN_START_SEC: Double = 0.74
    const val SPAWN_SLOPE: Double = 0.0025
    const val SPAWN_MIN_SEC: Double = 0.38
    const val SPAWN_LATE_MIN_SEC: Double = 0.34
    const val FIRST_SPAWN_SEC: Double = 0.4

    const val HIT_FORGIVENESS_R_FACTOR: Double = 0.35
    const val NEAR_MISS_MARGIN: Double = 0.9
    const val PERFECT_RATIO: Double = 0.18

    const val SYNC_LEVELS: Int = 5
    const val ZONE_EVERY_PASSES: Int = 25
    const val ZONE_BLEND_SEC: Double = 2.0

    const val SCORE_CAP: Int = 1000
    const val MIN_MS_PER_POINT: Long = 300L
    const val OVERDRIVE_START: Int = 250
    const val OVERDRIVE_END: Int = 1000
    const val OVERDRIVE_GAP_MIN: Double = 10.5
    const val OVERDRIVE_SPEED_MAX: Double = 200.0
    const val OVERDRIVE_SPAWN_MIN_SEC: Double = 0.28

    const val DEATH_SLOWMO_SEC: Double = 1.2
    const val DEATH_SLOWMO_SCALE: Double = 0.25
    const val GAMEOVER_INPUT_LOCK_MS: Long = 350L
    const val RESUME_COUNTDOWN_STEP_SEC: Double = 0.6
    const val CONTINUE_INVULN_SEC: Double = 1.5

    const val TRAIL_DURATION_SEC: Double = 0.18
    const val TRAIL_MAX_ALPHA: Double = 0.25

    /** Logical X coordinate of Orb A for normalized input u in 0..1. */
    fun orbAX(u: Double): Double = ORB_MARGIN + (LANE - 8.0) * u

    /** Logical X coordinate of Orb B in board coordinates for normalized input u in 0..1. */
    fun orbBX(u: Double): Double = LANE + ORB_MARGIN + (LANE - 8.0) * (1.0 - u)

    /** Logical X coordinate of Orb B relative to Lane B origin (0..50). */
    fun orbBLaneX(u: Double): Double = ORB_MARGIN + (LANE - 8.0) * (1.0 - u)

    private fun overdriveT(score: Int): Double =
        ((score - OVERDRIVE_START) / (OVERDRIVE_END - OVERDRIVE_START).toDouble()).coerceIn(0.0, 1.0)

    /** Gap width at [score] in logical units. */
    fun classicGapWidth(score: Int): Double {
        val base = maxOf(GAP_MIN, GAP_START - GAP_SHRINK_PER_SCORE * score)
        if (score <= OVERDRIVE_START) return base
        return base - (base - OVERDRIVE_GAP_MIN) * overdriveT(score)
    }

    /** Speed at [score] in logical units per second, with gentle late-game ramp above 150 and Overdrive above 250. */
    fun classicSpeed(score: Int): Double {
        val base = minOf(SPEED_CAP, SPEED_START + SPEED_SLOPE * score)
        val late = if (score <= 150) base else minOf(SPEED_LATE_CAP, base + (score - 150) * 0.15)
        if (score <= OVERDRIVE_START) return late
        return late + (OVERDRIVE_SPEED_MAX - late) * overdriveT(score)
    }

    /** Spawn interval at [score] in seconds, gently tapering above score 150 and Overdrive above 250. */
    fun classicSpawnIntervalSec(score: Int): Double {
        val base = maxOf(SPAWN_MIN_SEC, SPAWN_START_SEC - SPAWN_SLOPE * score)
        val late = if (score <= 150) base else maxOf(SPAWN_LATE_MIN_SEC, base - (score - 150) * 0.0004)
        if (score <= OVERDRIVE_START) return late
        return late - (late - OVERDRIVE_SPAWN_MIN_SEC) * overdriveT(score)
    }
}
