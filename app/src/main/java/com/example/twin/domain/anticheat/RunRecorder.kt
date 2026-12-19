package com.example.twin.domain.anticheat

import com.example.twin.engine.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Compact run record capturing seed, rules version, 30 Hz quantized input trace (8-bit),
 * pass tick numbers, and a deterministic SHA-256 hash chain (`runHash`).
 *
 * Designed to sit cleanly beside the game engine without modifying the READY/PAUSED loop.
 */
data class RunRecord(
    val seed: Long,
    val rulesVersion: Int,
    val traceBytes: ByteArray,
    val passTicks: IntArray,
    val finalScore: Int,
    val durationMs: Long,
    val runHash: String,
    val recordedAtMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RunRecord) return false
        return seed == other.seed &&
            rulesVersion == other.rulesVersion &&
            traceBytes.contentEquals(other.traceBytes) &&
            passTicks.contentEquals(other.passTicks) &&
            finalScore == other.finalScore &&
            durationMs == other.durationMs &&
            runHash == other.runHash &&
            recordedAtMs == other.recordedAtMs
    }

    override fun hashCode(): Int {
        var result = seed.hashCode()
        result = 31 * result + rulesVersion
        result = 31 * result + traceBytes.contentHashCode()
        result = 31 * result + passTicks.contentHashCode()
        result = 31 * result + finalScore
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + runHash.hashCode()
        result = 31 * result + recordedAtMs.hashCode()
        return result
    }
}

class RunRecorder(
    private val seed: Long,
    private val rulesVersion: Int = RULES_VERSION
) {
    private val traceStream = ByteArrayOutputStream(256)
    private val passTickList = ArrayList<Int>(64)
    private var lastSampleTick: Int = -SAMPLE_INTERVAL_TICKS

    fun recordInputSample(tick: Int, normalizedTargetU: Double) {
        if (traceStream.size() >= MAX_TRACE_BYTES) return
        if (tick < 0 || tick - lastSampleTick < SAMPLE_INTERVAL_TICKS) return
        lastSampleTick = tick
        val clamped = normalizedTargetU.coerceIn(0.0, 1.0)
        val quantized = (clamped * 255.0).roundToInt().coerceIn(0, 255)
        traceStream.write(quantized)
    }

    fun recordPass(tick: Int) {
        if (passTickList.size >= MAX_PASS_TICKS) return
        if (tick >= 0) {
            passTickList.add(tick)
        }
    }

    fun sampleCount(): Int = traceStream.size()
    fun passCount(): Int = passTickList.size

    fun finalize(finalScore: Int, durationMs: Long, recordedAtMs: Long = 0L): RunRecord {
        val cleanScore = finalScore.coerceIn(0, Config.SCORE_CAP)
        val cleanDuration = durationMs.coerceAtLeast(0L)
        val trace = traceStream.toByteArray()
        val passes = passTickList.toIntArray()
        val hash = computeRunHash(
            seed = seed,
            rulesVersion = rulesVersion,
            finalScore = cleanScore,
            durationMs = cleanDuration,
            traceBytes = trace,
            passTicks = passes
        )
        return RunRecord(
            seed = seed,
            rulesVersion = rulesVersion,
            traceBytes = trace,
            passTicks = passes,
            finalScore = cleanScore,
            durationMs = cleanDuration,
            runHash = hash,
            recordedAtMs = recordedAtMs
        )
    }

    companion object {
        const val RULES_VERSION: Int = 1
        const val SAMPLE_HZ: Int = 30
        const val SAMPLE_INTERVAL_TICKS: Int = Config.STEP_HZ / SAMPLE_HZ
        const val MAX_TRACE_BYTES: Int = 10_240
        const val MAX_PASS_TICKS: Int = 1_200
        const val MAX_STORED_RECORDS: Int = 3
        const val PERSIST_MIN_SCORE: Int = 100

        fun shouldPersist(score: Int, isNewPersonalBest: Boolean): Boolean =
            isNewPersonalBest || score >= PERSIST_MIN_SCORE

        fun computeRunHash(
            seed: Long,
            rulesVersion: Int,
            finalScore: Int,
            durationMs: Long,
            traceBytes: ByteArray,
            passTicks: IntArray
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            // Header block (seed, rulesVersion, finalScore, durationMs, lengths)
            val header = ByteBuffer.allocate(32)
                .putLong(seed)
                .putInt(rulesVersion)
                .putInt(finalScore)
                .putLong(durationMs)
                .putInt(traceBytes.size)
                .putInt(passTicks.size)
                .array()
            var chain = digest.digest(header)

            // Hash-chain trace in 64-byte chunks so any single-byte flip changes final runHash
            var offset = 0
            while (offset < traceBytes.size) {
                val end = minOf(offset + 64, traceBytes.size)
                digest.reset()
                digest.update(chain)
                digest.update(traceBytes, offset, end - offset)
                chain = digest.digest()
                offset = end
            }

            // Hash-chain pass tick ints
            if (passTicks.isNotEmpty()) {
                val tickBuf = ByteBuffer.allocate(passTicks.size * 4)
                for (t in passTicks) {
                    tickBuf.putInt(t)
                }
                digest.reset()
                digest.update(chain)
                digest.update(tickBuf.array())
                chain = digest.digest()
            }

            return chain.joinToString("") { "%02x".format(it) }
        }

        fun verifyIntegrity(record: RunRecord): Boolean {
            if (!ScorePlausibility.isValidRunHash(record.runHash)) return false
            if (record.traceBytes.size > MAX_TRACE_BYTES) return false
            if (record.passTicks.size > MAX_PASS_TICKS) return false
            val expected = computeRunHash(
                seed = record.seed,
                rulesVersion = record.rulesVersion,
                finalScore = record.finalScore,
                durationMs = record.durationMs,
                traceBytes = record.traceBytes,
                passTicks = record.passTicks
            )
            return expected == record.runHash
        }
    }
}

/**
 * Keeps only the most recent [capacity] run records (default 3) and supports clearing on delete.
 */
class RunRecordRingBuffer(
    private val capacity: Int = RunRecorder.MAX_STORED_RECORDS
) {
    private val records = ArrayDeque<RunRecord>(capacity.coerceAtLeast(1))

    @Synchronized
    fun add(record: RunRecord) {
        val cap = capacity.coerceAtLeast(1)
        while (records.size >= cap) {
            records.removeFirst()
        }
        records.addLast(record)
    }

    @Synchronized
    fun list(): List<RunRecord> = records.toList()

    @Synchronized
    fun clear() {
        records.clear()
    }
}
