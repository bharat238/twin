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

    /** Format v2: [0x42][count hi][count lo] then count x unsigned 16-bit absolute big-endian samples. */
    fun toByteArray(): ByteArray {
        if (sampleCount == 0) return ByteArray(0)
        val out = ByteArray(HEADER + sampleCount * 2)
        out[0] = FORMAT_V2
        out[1] = ((sampleCount ushr 8) and 0xFF).toByte()
        out[2] = (sampleCount and 0xFF).toByte()
        var pos = HEADER
        for (i in 0 until sampleCount) {
            val v = quantised[i].coerceIn(0, 65535)
            out[pos++] = ((v ushr 8) and 0xFF).toByte()
            out[pos++] = (v and 0xFF).toByte()
        }
        return out
    }

    fun sampleCount(): Int = sampleCount

    companion object {
        const val FORMAT_V2: Byte = 0x42
        const val HEADER = 3

        /** Decodes a byte blob back into normalized uTarget samples in 0..1. */
        fun decode(blob: ByteArray?): DoubleArray {
            if (blob == null || blob.size < HEADER || blob[0] != FORMAT_V2) return DoubleArray(0)
            val count = ((blob[1].toInt() and 0xFF) shl 8) or (blob[2].toInt() and 0xFF)
            if (count <= 0 || blob.size < HEADER + count * 2) return DoubleArray(0)
            val result = DoubleArray(count)
            var pos = HEADER
            for (i in 0 until count) {
                val hi = blob[pos++].toInt() and 0xFF
                val lo = blob[pos++].toInt() and 0xFF
                result[i] = (((hi shl 8) or lo).toDouble() / 65535.0).coerceIn(0.0, 1.0)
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
        val idx = (tick / Config.GHOST_TICK_INTERVAL).toInt() - 1
        if (idx < 0) return
        if (idx >= samples.size) {
            active = false
            return
        }
        uTarget = samples[idx]
        val k = if (reducedMotion) 1.0 else Config.SMOOTHING_K_120HZ
        u += (uTarget - u) * k
    }
}
