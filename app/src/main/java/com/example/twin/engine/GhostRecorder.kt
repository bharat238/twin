package com.example.twin.engine

import kotlin.math.roundToInt

/**
 * Records normalized uTarget samples at [Config.GHOST_SAMPLE_HZ] using delta encoding,
 * capped at [Config.GHOST_MAX_SEC] seconds (F3).
 */
class GhostRecorder(
    maxSamples: Int = Config.GHOST_MAX_SEC * Config.GHOST_SAMPLE_HZ
) {
    private val quantised = IntArray(maxSamples)
    private var sampleCount: Int = 0

    fun reset() {
        sampleCount = 0
    }

    fun recordSample(uTarget: Double) {
        if (sampleCount >= quantised.size) return
        quantised[sampleCount++] = (uTarget.coerceIn(0.0, 1.0) * 65535.0).roundToInt()
    }

    /** Encodes recorded samples as signed 16-bit delta-encoded byte blob. */
    fun toByteArray(): ByteArray {
        if (sampleCount == 0) return ByteArray(0)
        // Header: 2 bytes sampleCount, followed by 2-byte initial value, then 1-byte or 3-byte deltas
        val out = ByteArray(2 + sampleCount * 2)
        out[0] = ((sampleCount ushr 8) and 0xFF).toByte()
        out[1] = (sampleCount and 0xFF).toByte()
        var prev = 0
        var pos = 2
        for (i in 0 until sampleCount) {
            val cur = quantised[i]
            val delta = cur - prev
            out[pos++] = ((delta shr 8) and 0xFF).toByte()
            out[pos++] = (delta and 0xFF).toByte()
            prev = cur
        }
        return out
    }

    fun sampleCount(): Int = sampleCount

    companion object {
        /** Decodes a byte blob back into normalized uTarget samples in 0..1. */
        fun decode(blob: ByteArray?): DoubleArray {
            if (blob == null || blob.size < 2) return DoubleArray(0)
            val count = ((blob[0].toInt() and 0xFF) shl 8) or (blob[1].toInt() and 0xFF)
            if (count <= 0 || blob.size < 2 + count * 2) return DoubleArray(0)
            val result = DoubleArray(count)
            var prev = 0
            var pos = 2
            for (i in 0 until count) {
                val hi = blob[pos++].toInt()
                val lo = blob[pos++].toInt() and 0xFF
                val delta = (hi shl 8) or lo
                prev += delta
                result[i] = (prev.toDouble() / 65535.0).coerceIn(0.0, 1.0)
            }
            return result
        }
    }
}

/**
 * Replays a recorded ghost uTarget log smoothly in parallel with the live run (F3).
 * Has zero collision and cannot alter the live simulation.
 */
class GhostPlayer {
    private var samples: DoubleArray = DoubleArray(0)
    var active: Boolean = false
        private set
    var u: Double = 0.5
        private set
    var prevU: Double = 0.5
        private set
    private var uTarget: Double = 0.5

    fun load(blob: ByteArray?) {
        samples = GhostRecorder.decode(blob)
        reset()
    }

    fun reset() {
        active = samples.isNotEmpty()
        u = 0.5
        prevU = 0.5
        uTarget = if (active) samples[0] else 0.5
    }

    fun step(tick: Long, reducedMotion: Boolean) {
        if (!active) return
        prevU = u
        val idx = (tick / Config.GHOST_TICK_INTERVAL).toInt()
        if (idx >= samples.size) {
            active = false
            return
        }
        uTarget = samples[idx]
        val k = if (reducedMotion) 1.0 else Config.SMOOTHING_K_120HZ
        u += (uTarget - u) * k
    }
}
