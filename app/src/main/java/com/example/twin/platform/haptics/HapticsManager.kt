package com.example.twin.platform.haptics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.example.twin.domain.model.HapticIntensity

import java.util.concurrent.Executors

/**
 * Rate-limited haptic feedback engine (Section 14, F13).
 * Dispatches Vibrator Binder IPC off the 120 Hz render thread.
 */
class HapticsManager(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        mgr?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val hasVibrator: Boolean = runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)
    private val executor = Executors.newSingleThreadExecutor()
    private var lastPassTickMs: Long = 0L

    fun onPass(intensity: HapticIntensity, syncLevel: Int) {
        if (!hasVibrator || intensity == HapticIntensity.OFF) return
        val now = SystemClock.elapsedRealtime()
        // Rate limit to at most 12 ticks/second
        if (now - lastPassTickMs < 84L) return
        lastPassTickMs = now

        val amp = when (intensity) {
            HapticIntensity.OFF -> return
            HapticIntensity.LIGHT -> 45
            HapticIntensity.STANDARD -> (70 + syncLevel * 18).coerceAtMost(180)
        }
        vibratePulse(durationMs = 14L, amplitude = amp, predefined = VibrationEffect.EFFECT_TICK)
    }

    fun onPerfect(intensity: HapticIntensity, syncLevel: Int) {
        if (!hasVibrator || intensity == HapticIntensity.OFF) return
        val amp = if (intensity == HapticIntensity.LIGHT) 80 else (120 + syncLevel * 22).coerceAtMost(255)
        vibratePulse(durationMs = 20L, amplitude = amp, predefined = VibrationEffect.EFFECT_CLICK)
    }

    fun onDeath(intensity: HapticIntensity) {
        if (!hasVibrator || intensity == HapticIntensity.OFF) return
        val amp = if (intensity == HapticIntensity.LIGHT) 130 else 235
        vibratePulse(durationMs = 45L, amplitude = amp, predefined = VibrationEffect.EFFECT_HEAVY_CLICK)
    }

    fun onUiTap(intensity: HapticIntensity) {
        if (!hasVibrator || intensity == HapticIntensity.OFF) return
        vibratePulse(durationMs = 10L, amplitude = 40, predefined = VibrationEffect.EFFECT_TICK)
    }

    private fun vibratePulse(durationMs: Long, amplitude: Int, predefined: Int) {
        val v = vibrator ?: return
        executor.execute {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    v.vibrate(VibrationEffect.createPredefined(predefined))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(durationMs)
                }
            }
        }
    }
}
