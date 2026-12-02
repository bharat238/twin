package com.example.twin.engine

/**
 * Deterministic mulberry32 PRNG, bit-exact with the JavaScript prototype family (D01).
 */
class Rng(seed: Int) {
    private var a: Int = seed

    /** Returns a uniform Double in [0.0, 1.0). */
    fun nextDouble(): Double {
        a += 0x6D2B79F5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }

    /** Returns current internal state for determinism checks. */
    fun state(): Int = a

    /** Resets PRNG to [seed]. */
    fun reset(seed: Int) {
        a = seed
    }
}
