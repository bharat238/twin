package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PhaseStateFuzzTest {

    @Test
    fun `1000 randomized phase transitions never throw or corrupt engine invariants`() {
        val eng = Engine()
        eng.configure(GameRules(fairnessEnabled = true), seed = 909)
        val rng = Random(2026)
        val events = ArrayList<EngineEvent>(16)

        for (i in 0 until 1000) {
            when (rng.nextInt(7)) {
                0 -> eng.start(rng.nextInt(1, 10_000))
                1 -> eng.pause()
                2 -> eng.resume(withCountdown = rng.nextBoolean())
                3 -> eng.continueAfterDeath()
                4 -> {
                    eng.setTarget(rng.nextDouble(-0.5, 1.5))
                    eng.step(rng.nextDouble(0.0, 0.08))
                }
                5 -> eng.step(1.0 / 60.0)
                6 -> eng.configure(GameRules(fairnessEnabled = true, reducedMotion = rng.nextBoolean()), seed = rng.nextInt(1, 10_000))
            }
            eng.drainEvents(events)
            val snap = eng.snapshot()
            assertEquals(eng.phase, snap.phase)
            assertTrue("Normalized u must stay in 0..1", snap.u in 0.0f..1.0f)
            assertTrue("Score must never go negative", snap.score >= 0)
            if (snap.phase != Phase.COUNTDOWN) {
                assertEquals(0, eng.countdownNumber())
            } else {
                assertTrue(eng.countdownNumber() in 1..3)
            }
        }
    }
}
