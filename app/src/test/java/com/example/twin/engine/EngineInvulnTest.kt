package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineInvulnTest {

    @Test
    fun `invulnerable continue does not award free score or near miss on unsafe bars then scores on safe bar`() {
        val engine = Engine()
        engine.configure(ModeRules(GameMode.CLASSIC), seed = 101)
        engine.start(101)

        // Stand at u = 0.0 until a bar kills the orb
        val events = mutableListOf<EngineEvent>()
        var ticks = 0
        while (engine.phase != Phase.DEAD && ticks < 2400) {
            engine.setTarget(0.0)
            engine.step(Config.STEP_SEC)
            engine.drainEvents(events)
            ticks++
        }
        assertEquals(Phase.DEAD, engine.phase)

        val scoreAtDeath = engine.snapshot().score
        val nearMissesAtDeath = engine.snapshot().nearMisses

        engine.continueAfterDeath()
        assertEquals(Phase.PLAYING, engine.phase)

        // For 1.4s (< 1.5s CONTINUE_INVULN_SEC), keep the orb at the worst position for the lowest active unpassed bar
        val invulnSteps = (1.4 / Config.STEP_SEC).toInt()
        for (i in 0 until invulnSteps) {
            val snap = engine.snapshot()
            var targetBar: Bar? = null
            var maxY = Double.NEGATIVE_INFINITY
            for (bIdx in 0 until snap.bars.capacity) {
                val b = snap.bars.items[bIdx]
                if (b.active && !b.passed && b.y > maxY) {
                    maxY = b.y
                    targetBar = b
                }
            }
            if (targetBar != null) {
                val safeU = FairnessGenerator.requiredU(targetBar.lane, targetBar.gapCentre)
                val worstU = if (safeU < 0.5) 1.0 else 0.0
                engine.setTarget(worstU)
            }
            engine.step(Config.STEP_SEC)
            engine.drainEvents(events)
            assertEquals("Engine must remain PLAYING while invulnerable at step $i", Phase.PLAYING, engine.phase)
        }

        assertEquals(
            "Score must not increase for unsafe bars passed during invulnerability",
            scoreAtDeath,
            engine.snapshot().score
        )
        assertEquals(
            "Near-miss must not increment for unsafe bars during invulnerability",
            nearMissesAtDeath,
            engine.snapshot().nearMisses
        )

        // Now steer cleanly through upcoming bars and verify score increases on a safe pass
        var passedSafeBar = false
        for (i in 0 until 600) {
            val snap = engine.snapshot()
            var targetBar: Bar? = null
            var maxY = Double.NEGATIVE_INFINITY
            for (bIdx in 0 until snap.bars.capacity) {
                val b = snap.bars.items[bIdx]
                if (b.active && !b.passed && b.y > maxY) {
                    maxY = b.y
                    targetBar = b
                }
            }
            if (targetBar != null) {
                val safeU = FairnessGenerator.requiredU(targetBar.lane, targetBar.gapCentre).coerceIn(0.0, 1.0)
                engine.setTarget(safeU)
            }
            engine.step(Config.STEP_SEC)
            engine.drainEvents(events)
            if (engine.snapshot().score > scoreAtDeath) {
                passedSafeBar = true
                break
            }
        }
        assertTrue("Score should increase once a safe bar passes", passedSafeBar)
    }
}
