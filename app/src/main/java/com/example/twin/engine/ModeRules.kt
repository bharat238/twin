package com.example.twin.engine

/**
 * Single ruleset configuration for Twin's one endless game.
 */
data class GameRules(
    val fairnessEnabled: Boolean = true,
    val reducedMotion: Boolean = false
) {
    val maxSlewUPerSec: Double = 2.6

    fun gapWidth(score: Int): Double = Config.classicGapWidth(score)

    fun speed(score: Int): Double = Config.classicSpeed(score)

    fun spawnIntervalSec(score: Int): Double = Config.classicSpawnIntervalSec(score)
}
