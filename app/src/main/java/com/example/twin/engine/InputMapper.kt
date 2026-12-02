package com.example.twin.engine

import kotlin.math.abs

/**
 * Input mapping mode (D04).
 * ABSOLUTE matches Twin_Demo.html (snaps target to pointer X).
 * RELATIVE adjusts u by horizontal delta from touch-down anchor.
 */
enum class InputMode {
    ABSOLUTE,
    RELATIVE
}

/**
 * Pure Kotlin input mapper supporting Absolute and Relative drag modes with
 * configurable sensitivity and edge dead zone.
 */
class InputMapper {
    var mode: InputMode = InputMode.ABSOLUTE
    var sensitivity: Double = 1.0
    var deadZone: Double = 0.0

    private var anchorNormX: Double = 0.5
    private var anchorU: Double = 0.5

    fun onPointerDown(normX: Double, currentU: Double): Double {
        val clamped = applyDeadZone(normX.coerceIn(0.0, 1.0))
        anchorNormX = clamped
        anchorU = currentU.coerceIn(0.0, 1.0)
        return if (mode == InputMode.ABSOLUTE) {
            clamped
        } else {
            anchorU
        }
    }

    fun onPointerMove(normX: Double): Double {
        val clamped = applyDeadZone(normX.coerceIn(0.0, 1.0))
        return if (mode == InputMode.ABSOLUTE) {
            clamped
        } else {
            val delta = (clamped - anchorNormX) * sensitivity
            (anchorU + delta).coerceIn(0.0, 1.0)
        }
    }

    fun stepKey(currentTargetU: Double, direction: Int, dtSec: Double): Double {
        val ratePerSec = 1.6 * sensitivity
        return (currentTargetU + direction * ratePerSec * dtSec).coerceIn(0.0, 1.0)
    }

    private fun applyDeadZone(normX: Double): Double {
        val dz = deadZone.coerceIn(0.0, 0.08)
        if (dz <= 0.0) return normX
        val usable = 1.0 - 2.0 * dz
        if (usable <= 0.05) return normX
        return ((normX - dz) / usable).coerceIn(0.0, 1.0)
    }

    fun isNearEdge(u: Double): Boolean = abs(u - 0.5) > 0.48
}
