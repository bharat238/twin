package com.example.twin.domain.anticheat

import com.example.twin.engine.Config

/**
 * Pure Kotlin plausibility bounds and statistical anti-cheat flag analyzer (M6 / V5).
 *
 * Honest limit: client-side checks raise the bar against casual tampering and glitches,
 * but cannot make an untrusted client unhackable without server-side replay verification.
 */
object ScorePlausibility {
    const val MAX_SCORE: Int = Config.SCORE_CAP
    const val MIN_MS_PER_POINT: Long = Config.MIN_MS_PER_POINT
    const val MAX_RUN_DURATION_MS: Long = 14_400_000L // 4 hours
    const val RUN_HASH_REQUIRED_ABOVE: Int = 150
    const val ATTEMPT_CLOCK_SKEW_MS: Long = 5_000L
    const val FLAG_WAIT_MS: Long = 24L * 60L * 60L * 1000L
    const val CONFIRM_SCORE_RATIO: Double = 0.80

    const val SUSPICIOUS_PERFECT_RATIO: Double = 0.98
    const val SUSPICIOUS_PERFECT_MIN_PASSES: Int = 100
    const val SUSPICIOUS_PASS_RATE_PER_SEC: Double = 2.8
    const val SUSPICIOUS_PASS_RATE_MIN_MS: Long = 120_000L
    const val SUSPICIOUS_JITTER_VARIANCE_MAX: Double = 0.0005
    const val SUSPICIOUS_JITTER_MIN_PASSES: Int = 100
    const val SUSPICIOUS_ZERO_NEAR_MISS_MIN_PASSES: Int = 200

    private val runHashRegex = Regex("^[0-9a-f]{64}$")

    enum class RunFlag {
        IMPLAUSIBLE_SCORE,
        IMPLAUSIBLE_DURATION,
        HIGH_PERFECT_RATIO,
        FAST_PASS_RATE,
        LOW_INPUT_JITTER,
        NO_NEAR_MISS_HIGH_SCORE
    }

    data class RunTelemetry(
        val score: Int,
        val durationMs: Long,
        val passes: Int = score,
        val perfects: Int = 0,
        val nearMisses: Int = 0,
        val inputJitterVariance: Double? = null,
        val runHash: String? = null
    )

    /**
     * Checks bounds allowing `durationMs == 0L` for legacy records where duration was not stored.
     */
    fun isPlausible(score: Int, durationMs: Long): Boolean {
        if (score !in 0..MAX_SCORE) return false
        if (durationMs < 0L || durationMs > MAX_RUN_DURATION_MS) return false
        if (score > 0 && durationMs > 0L && durationMs < score.toLong() * MIN_MS_PER_POINT) {
            return false
        }
        return true
    }

    /**
     * Strict check requiring positive duration for any positive score.
     */
    fun isStrictlyPlausible(score: Int, durationMs: Long): Boolean {
        if (score > 0 && durationMs <= 0L) return false
        return isPlausible(score, durationMs)
    }

    fun isValidRunHash(hash: String?): Boolean {
        if (hash == null) return false
        return runHashRegex.matches(hash)
    }

    fun analyze(telemetry: RunTelemetry): List<RunFlag> {
        val flags = mutableListOf<RunFlag>()
        val score = telemetry.score
        val durationMs = telemetry.durationMs
        val passes = telemetry.passes.coerceAtLeast(0)
        val perfects = telemetry.perfects.coerceAtLeast(0)
        val nearMisses = telemetry.nearMisses.coerceAtLeast(0)

        if (score !in 0..MAX_SCORE) {
            flags.add(RunFlag.IMPLAUSIBLE_SCORE)
        }
        if (durationMs < 0L || durationMs > MAX_RUN_DURATION_MS ||
            (score > 0 && durationMs > 0L && durationMs < score.toLong() * MIN_MS_PER_POINT)
        ) {
            flags.add(RunFlag.IMPLAUSIBLE_DURATION)
        }
        if (passes >= SUSPICIOUS_PERFECT_MIN_PASSES &&
            perfects.toDouble() / passes.toDouble() >= SUSPICIOUS_PERFECT_RATIO
        ) {
            flags.add(RunFlag.HIGH_PERFECT_RATIO)
        }
        if (durationMs > SUSPICIOUS_PASS_RATE_MIN_MS) {
            val passesPerSec = passes.toDouble() / (durationMs.toDouble() / 1000.0)
            if (passesPerSec >= SUSPICIOUS_PASS_RATE_PER_SEC) {
                flags.add(RunFlag.FAST_PASS_RATE)
            }
        }
        val jitter = telemetry.inputJitterVariance
        if (passes >= SUSPICIOUS_JITTER_MIN_PASSES &&
            jitter != null &&
            jitter >= 0.0 &&
            jitter < SUSPICIOUS_JITTER_VARIANCE_MAX
        ) {
            flags.add(RunFlag.LOW_INPUT_JITTER)
        }
        if (passes >= SUSPICIOUS_ZERO_NEAR_MISS_MIN_PASSES && nearMisses == 0) {
            flags.add(RunFlag.NO_NEAR_MISS_HIGH_SCORE)
        }
        return flags
    }

    fun isFlagged(telemetry: RunTelemetry): Boolean = analyze(telemetry).isNotEmpty()

    /**
     * A flagged personal best stays local ("Score pending check") until either 24 h pass
     * or a subsequent unflagged run reaches at least 80% of the flagged score.
     */
    fun canReleaseFlaggedBest(
        flaggedScore: Int,
        flaggedAtMs: Long,
        nowMs: Long,
        confirmingUnflaggedScore: Int = 0
    ): Boolean {
        if (flaggedScore <= 0) return false
        val elapsedOk = flaggedAtMs > 0L && nowMs >= flaggedAtMs && (nowMs - flaggedAtMs) >= FLAG_WAIT_MS
        val requiredConfirm = (flaggedScore * CONFIRM_SCORE_RATIO).toInt().coerceAtLeast(1)
        val confirmedOk = confirmingUnflaggedScore >= requiredConfirm
        return elapsedOk || confirmedOk
    }
}
