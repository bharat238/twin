package com.example.twin.engine

import kotlin.math.abs

/**
 * Reachability-constrained gap generator (D03).
 * Prevents physically impossible full-width consecutive swings at high speed
 * while leaving Classic feel unchanged.
 */
object FairnessGenerator {

    /** Returns normalized u in 0..1 required to align the orb in [lane] with [gapCentre]. */
    fun requiredU(lane: Int, gapCentre: Double): Double {
        val span = Config.LANE - 8.0
        val norm = ((gapCentre - Config.ORB_MARGIN) / span).coerceIn(0.0, 1.0)
        return if (lane == 0) norm else 1.0 - norm
    }

    /** Converts a target [u] in 0..1 back into a lane gap centre in [minG, maxG]. */
    fun gapCentreForU(lane: Int, u: Double, gapWidth: Double): Double {
        val minG = gapWidth / 2.0 + Config.ORB_MARGIN
        val maxG = Config.LANE - gapWidth / 2.0 - Config.ORB_MARGIN
        val laneNorm = if (lane == 0) u else 1.0 - u
        return (Config.ORB_MARGIN + (Config.LANE - 8.0) * laneNorm).coerceIn(minG, maxG)
    }

    /** Tolerance in normalized u space given [gapWidth]. */
    fun toleranceU(gapWidth: Double): Double {
        val halfClearance = gapWidth / 2.0 - Config.R * Config.HIT_FORGIVENESS_R_FACTOR
        return (halfClearance / (Config.LANE - 8.0)).coerceAtLeast(0.0)
    }

    /**
     * Generates a gap centre in [0, LANE] using [rng].
     * When [fairnessEnabled] is true and a previous bar exists, limits required slew
     * to [maxSlewUPerSec] with up to 6 redraws before clamping toward [prevUReq].
     */
    fun nextGapCentre(
        rng: Rng,
        lane: Int,
        gapWidth: Double,
        hasPrevBar: Boolean,
        prevUReq: Double,
        prevTolU: Double,
        dtArriveSec: Double,
        maxSlewUPerSec: Double,
        fairnessEnabled: Boolean
    ): Double {
        val minG = gapWidth / 2.0 + Config.ORB_MARGIN
        val maxG = Config.LANE - gapWidth / 2.0 - Config.ORB_MARGIN
        val spanG = (maxG - minG).coerceAtLeast(0.0)

        var candidate = minG + rng.nextDouble() * spanG
        if (!fairnessEnabled || !hasPrevBar || dtArriveSec <= 0.0) {
            return candidate
        }

        val tolU = toleranceU(gapWidth)
        val maxDeltaU = maxSlewUPerSec * dtArriveSec + prevTolU + tolU

        for (attempt in 0 until 6) {
            val uReq = requiredU(lane, candidate)
            if (abs(uReq - prevUReq) <= maxDeltaU) {
                return candidate
            }
            candidate = minG + rng.nextDouble() * spanG
        }

        // Clamp toward previous bar's required u so consecutive bars remain reachable.
        val uReq = requiredU(lane, candidate)
        val clampedU = if (uReq > prevUReq) {
            (prevUReq + maxDeltaU).coerceIn(0.0, 1.0)
        } else {
            (prevUReq - maxDeltaU).coerceIn(0.0, 1.0)
        }
        return gapCentreForU(lane, clampedU, gapWidth)
    }
}
