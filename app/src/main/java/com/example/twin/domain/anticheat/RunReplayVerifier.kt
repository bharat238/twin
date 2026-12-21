package com.example.twin.domain.anticheat

import com.example.twin.engine.Config
import com.example.twin.engine.EndReason
import com.example.twin.engine.Engine
import com.example.twin.engine.EngineEvent
import com.example.twin.engine.GameRules
import com.example.twin.engine.Phase

/**
 * Pure Kotlin/JVM deterministic replay verifier for Twin [RunRecord] submissions (P8 / G7).
 *
 * Reuses the exact production [Engine] with zero Android imports so the same verifier can run
 * in unit tests, a standalone Kotlin/JVM CLI, or a future server-side job (e.g. Cloud Run).
 *
 * Honest limitations:
 * - [RunRecorder] samples inputs at 30 Hz quantized to 8-bit (`0..255`), while live gameplay
 *   steps at 120 Hz with `Double` targets; slight rounding differences can shift tight gaps.
 * - One-time Continue invulnerability and mid-run `reducedMotion` toggles are not yet encoded
 *   in [RunRecord] v1.
 * - Client-generated hashes alone cannot stop a modified client; authoritative trust requires
 *   running this verifier server-side (and optionally pairing with Play Integrity attestation).
 */
enum class ReplayRejectReason {
    UNSUPPORTED_RULES_VERSION,
    INTEGRITY_INVALID,
    IMPLAUSIBLE_BOUNDS,
    EMPTY_TRACE,
    SCORE_MISMATCH,
    PASS_TICKS_MISMATCH,
    DURATION_OUT_OF_RANGE
}

data class ReplayVerificationOptions(
    val reducedMotion: Boolean = false,
    val scoreTolerance: Int = 0,
    val requireExactPassTicks: Boolean = true,
    val durationToleranceMs: Long = 2_000L,
    val maxReplayTicks: Long = MAX_DEFAULT_REPLAY_TICKS
) {
    companion object {
        // 40,960 ticks ~= 341s at 120 Hz; allow up to 3x buffer past MAX_TRACE_BYTES while bounding CPU.
        const val MAX_DEFAULT_REPLAY_TICKS: Long = 1_728_000L // 4 hours at 120 Hz
    }
}

sealed class ReplayVerificationResult {
    data class Verified(
        val replayedScore: Int,
        val claimedScore: Int,
        val replayedPassCount: Int,
        val claimedPassCount: Int,
        val replayedTicks: Long,
        val replayedDurationMs: Long,
        val claimedDurationMs: Long,
        val endReason: EndReason,
        val endedNaturally: Boolean
    ) : ReplayVerificationResult()

    data class Rejected(
        val reason: ReplayRejectReason,
        val message: String,
        val replayedScore: Int? = null,
        val claimedScore: Int,
        val replayedPassCount: Int? = null,
        val claimedPassCount: Int,
        val replayedTicks: Long = 0L,
        val replayedDurationMs: Long = 0L,
        val claimedDurationMs: Long
    ) : ReplayVerificationResult()
}

object RunReplayVerifier {

    fun verify(
        record: RunRecord,
        options: ReplayVerificationOptions = ReplayVerificationOptions()
    ): ReplayVerificationResult {
        if (record.rulesVersion != RunRecorder.RULES_VERSION) {
            return reject(
                reason = ReplayRejectReason.UNSUPPORTED_RULES_VERSION,
                message = "Unsupported rulesVersion=${record.rulesVersion}; expected ${RunRecorder.RULES_VERSION}",
                record = record
            )
        }
        if (!RunRecorder.verifyIntegrity(record)) {
            return reject(
                reason = ReplayRejectReason.INTEGRITY_INVALID,
                message = "RunRecord hash chain or size limits failed verification",
                record = record
            )
        }
        if (!ScorePlausibility.isStrictlyPlausible(record.finalScore, record.durationMs)) {
            return reject(
                reason = ReplayRejectReason.IMPLAUSIBLE_BOUNDS,
                message = "Score ${record.finalScore} with durationMs=${record.durationMs} violates plausibility bounds",
                record = record
            )
        }
        if (record.traceBytes.isEmpty()) {
            return reject(
                reason = ReplayRejectReason.EMPTY_TRACE,
                message = "Input trace is empty",
                record = record
            )
        }

        val engine = Engine()
        val rules = GameRules(fairnessEnabled = true, reducedMotion = options.reducedMotion)
        val seedInt = record.seed.toInt()
        engine.configure(rules, seedInt)
        engine.start(seedInt)

        val events = ArrayList<EngineEvent>(8)
        val replayedPassTicks = ArrayList<Int>(record.passTicks.size.coerceAtLeast(16))
        val interval = RunRecorder.SAMPLE_INTERVAL_TICKS.toLong().coerceAtLeast(1L)
        val maxTicks = minOf(
            options.maxReplayTicks.coerceAtLeast(1L),
            record.traceBytes.size.toLong() * interval + interval
        )

        var lastSampleIdx = -1
        while (engine.phase == Phase.PLAYING && engine.currentTick() < maxTicks) {
            val tick = engine.currentTick()
            val sampleIdx = (tick / interval).toInt()
            if (sampleIdx in record.traceBytes.indices && sampleIdx != lastSampleIdx) {
                val targetU = (record.traceBytes[sampleIdx].toInt() and 0xFF) / 255.0
                engine.setTarget(targetU)
                lastSampleIdx = sampleIdx
            }

            engine.step(Config.STEP_SEC + 1e-12)
            events.clear()
            engine.drainEvents(events)
            for (event in events) {
                if (event is EngineEvent.Passed) {
                    replayedPassTicks.add(engine.currentTick().toInt())
                }
            }
        }

        val snap = engine.snapshot()
        val replayedScore = snap.score
        val replayedTicks = engine.currentTick()
        val replayedDurationMs = (replayedTicks * 1_000L) / Config.STEP_HZ.toLong()
        val endedNaturally = engine.phase == Phase.DEAD

        val tol = options.scoreTolerance.coerceAtLeast(0)
        if (kotlin.math.abs(replayedScore - record.finalScore) > tol) {
            return reject(
                reason = ReplayRejectReason.SCORE_MISMATCH,
                message = "Replayed score $replayedScore != claimed ${record.finalScore} (tolerance=$tol)",
                record = record,
                replayedScore = replayedScore,
                replayedPassCount = replayedPassTicks.size,
                replayedTicks = replayedTicks,
                replayedDurationMs = replayedDurationMs
            )
        }

        if (options.requireExactPassTicks) {
            val actualArray = replayedPassTicks.toIntArray()
            if (!actualArray.contentEquals(record.passTicks)) {
                return reject(
                    reason = ReplayRejectReason.PASS_TICKS_MISMATCH,
                    message = "Replayed passTicks (${actualArray.size}) do not match claimed passTicks (${record.passTicks.size})",
                    record = record,
                    replayedScore = replayedScore,
                    replayedPassCount = replayedPassTicks.size,
                    replayedTicks = replayedTicks,
                    replayedDurationMs = replayedDurationMs
                )
            }
        }

        val durTol = options.durationToleranceMs.coerceAtLeast(0L)
        if (endedNaturally && kotlin.math.abs(replayedDurationMs - record.durationMs) > durTol) {
            return reject(
                reason = ReplayRejectReason.DURATION_OUT_OF_RANGE,
                message = "Replayed durationMs=$replayedDurationMs differs from claimed ${record.durationMs} by more than ${durTol}ms",
                record = record,
                replayedScore = replayedScore,
                replayedPassCount = replayedPassTicks.size,
                replayedTicks = replayedTicks,
                replayedDurationMs = replayedDurationMs
            )
        }

        return ReplayVerificationResult.Verified(
            replayedScore = replayedScore,
            claimedScore = record.finalScore,
            replayedPassCount = replayedPassTicks.size,
            claimedPassCount = record.passTicks.size,
            replayedTicks = replayedTicks,
            replayedDurationMs = replayedDurationMs,
            claimedDurationMs = record.durationMs,
            endReason = engine.endReason,
            endedNaturally = endedNaturally
        )
    }

    private fun reject(
        reason: ReplayRejectReason,
        message: String,
        record: RunRecord,
        replayedScore: Int? = null,
        replayedPassCount: Int? = null,
        replayedTicks: Long = 0L,
        replayedDurationMs: Long = 0L
    ): ReplayVerificationResult.Rejected = ReplayVerificationResult.Rejected(
        reason = reason,
        message = message,
        replayedScore = replayedScore,
        claimedScore = record.finalScore,
        replayedPassCount = replayedPassCount,
        claimedPassCount = record.passTicks.size,
        replayedTicks = replayedTicks,
        replayedDurationMs = replayedDurationMs,
        claimedDurationMs = record.durationMs
    )
}
