package com.example.twin.platform.time

import android.os.SystemClock
import kotlin.math.abs

/**
 * Best-effort offline clock guard comparing wall-clock changes against monotonic [SystemClock.elapsedRealtime].
 * Used only for Daily scored attempt sanity checks; never guarantees server-grade security.
 */
open class TrustedClock {
    private var anchorWallMs: Long = currentWallMs()
    private var anchorElapsedMs: Long = currentElapsedMs()
    private var tamperedThisSession: Boolean = false

    protected open fun currentWallMs(): Long = System.currentTimeMillis()
    protected open fun currentElapsedMs(): Long = SystemClock.elapsedRealtime()

    /**
     * Returns [System.currentTimeMillis].
     *
     * Note: [checkClockConsistent] only detects clock tampering during an active session (a rollback
     * over 5 minutes or a forward jump over 36 hours relative to session start). A player who changes
     * the device date before launching the app can still play another Daily; enforcing server time
     * requires a future online integration.
     */
    fun nowUtcMs(): Long = currentWallMs()

    fun checkClockConsistent(): Boolean {
        val wallNow = currentWallMs()
        val elapsedNow = currentElapsedMs()
        val wallDelta = wallNow - anchorWallMs
        val elapsedDelta = elapsedNow - anchorElapsedMs
        val drift = wallDelta - elapsedDelta

        // Rollback > 5 min OR forward jump > 36 hours flags inconsistency for this session
        if (drift < -5 * 60_000L || abs(drift) > 36 * 3600_000L) {
            tamperedThisSession = true
        }
        return !tamperedThisSession
    }
}
