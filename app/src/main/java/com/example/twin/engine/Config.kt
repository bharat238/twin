package com.example.twin.engine

import kotlin.math.exp

/**
 * Core simulation constants and difficulty curves.
 * Preserves Twin_Demo.html prototype numbers exactly (Invariant I4).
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

    const val SPAWN_START_SEC: Double = 0.74
    const val SPAWN_SLOPE: Double = 0.0025
    const val SPAWN_MIN_SEC: Double = 0.38
    const val FIRST_SPAWN_SEC: Double = 0.4

    const val HIT_FORGIVENESS_R_FACTOR: Double = 0.35
    const val NEAR_MISS_MARGIN: Double = 0.9
    const val PERFECT_RATIO: Double = 0.18

    const val SYNC_LEVELS: Int = 5
    const val ZONE_EVERY_PASSES: Int = 25
    const val ZONE_BLEND_SEC: Double = 2.0

    const val DEATH_SLOWMO_SEC: Double = 1.2
    const val DEATH_SLOWMO_SCALE: Double = 0.25
    const val GAMEOVER_INPUT_LOCK_MS: Long = 350L
    const val RESUME_COUNTDOWN_STEP_SEC: Double = 0.6
    const val CONTINUE_INVULN_SEC: Double = 1.5

    const val GHOST_MAX_SEC: Int = 90
    const val GHOST_SAMPLE_HZ: Int = 30
    const val GHOST_TICK_INTERVAL: Int = STEP_HZ / GHOST_SAMPLE_HZ // 4 ticks at 120 Hz

    const val TRAIL_DURATION_SEC: Double = 0.18
    const val TRAIL_MAX_ALPHA: Double = 0.25

    const val LATE_GAME_CREEP_ENABLED: Boolean = false
    const val LATE_GAME_CREEP_START_SCORE: Int = 60
    const val LATE_GAME_CREEP_SLOPE: Double = 0.15
    const val LATE_GAME_CREEP_CAP: Double = 130.0

    /** Logical X coordinate of Orb A for normalized input u in 0..1. */
    fun orbAX(u: Double): Double = ORB_MARGIN + (LANE - 8.0) * u

    /** Logical X coordinate of Orb B in board coordinates for normalized input u in 0..1. */
    fun orbBX(u: Double): Double = LANE + ORB_MARGIN + (LANE - 8.0) * (1.0 - u)

    /** Logical X coordinate of Orb B relative to Lane B origin (0..50). */
    fun orbBLaneX(u: Double): Double = ORB_MARGIN + (LANE - 8.0) * (1.0 - u)

    /** Prototype gap width at [score] in logical units. */
    fun classicGapWidth(score: Int): Double =
        maxOf(GAP_MIN, GAP_START - GAP_SHRINK_PER_SCORE * score)

    /** Prototype speed at [score] in logical units per second. */
    fun classicSpeed(score: Int): Double {
        val base = minOf(SPEED_CAP, SPEED_START + SPEED_SLOPE * score)
        return if (LATE_GAME_CREEP_ENABLED && score > LATE_GAME_CREEP_START_SCORE) {
            minOf(LATE_GAME_CREEP_CAP, base + LATE_GAME_CREEP_SLOPE * (score - LATE_GAME_CREEP_START_SCORE))
        } else {
            base
        }
    }

    /** Prototype spawn interval at [score] in seconds. */
    fun classicSpawnIntervalSec(score: Int): Double =
        maxOf(SPAWN_MIN_SEC, SPAWN_START_SEC - SPAWN_SLOPE * score)
}
