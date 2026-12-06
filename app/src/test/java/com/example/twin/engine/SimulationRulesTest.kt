package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimulationRulesTest {

    @Test
    fun `difficulty curves match classic balanced milestones`() {
        assertEquals(22.0, Config.classicGapWidth(0), 1e-6)
        assertEquals(56.0, Config.classicSpeed(0), 1e-6)
        assertEquals(0.74, Config.classicSpawnIntervalSec(0), 1e-6)

        assertEquals(21.4, Config.classicGapWidth(10), 1e-6)
        assertEquals(62.0, Config.classicSpeed(10), 1e-6)
        assertEquals(0.715, Config.classicSpawnIntervalSec(10), 1e-6)

        assertEquals(0.38, Config.classicSpawnIntervalSec(144), 1e-6)
        assertEquals(146.0, Config.classicSpeed(150), 1e-6)
        assertEquals(0.38, Config.classicSpawnIntervalSec(150), 1e-6)
        assertEquals(12.52, Config.classicGapWidth(158), 1e-6)
        assertEquals(12.5, Config.classicGapWidth(200), 1e-6)
        assertEquals(157.5, Config.classicSpeed(200), 1e-6)
        assertEquals(0.36, Config.classicSpawnIntervalSec(200), 1e-6)
        assertEquals(165.0, Config.classicSpeed(260), 1e-6)
        assertEquals(0.34, Config.classicSpawnIntervalSec(260), 1e-6)
    }

    @Test
    fun `no tunnelling occurs at any speed from 56 to 165 at 120 Hz`() {
        val hitBandThickness = Config.TH + 2.0 * Config.R
        for (score in 0..300) {
            val stepMove = Config.classicSpeed(score) * Config.STEP_SEC
            assertTrue("Step movement $stepMove must be far below hit band $hitBandThickness", stepMove < 1.45)
        }
    }

    @Test
    fun `fairness generator never violates slew limit across 10000 seeded runs`() {
        val rules = GameRules(fairnessEnabled = true)
        val rng = Rng(12345)
        for (run in 0 until 10_000) {
            var prevUReq = 0.5
            var prevTolU = FairnessGenerator.toleranceU(rules.gapWidth(0))
            var hasPrev = false
            for (score in 0..200 step 5) {
                val gw = rules.gapWidth(score)
                val interval = rules.spawnIntervalSec(score)
                val lane = score % 2
                val g = FairnessGenerator.nextGapCentre(
                    rng = rng,
                    lane = lane,
                    gapWidth = gw,
                    hasPrevBar = hasPrev,
                    prevUReq = prevUReq,
                    prevTolU = prevTolU,
                    dtArriveSec = interval,
                    maxSlewUPerSec = rules.maxSlewUPerSec,
                    fairnessEnabled = true
                )
                assertTrue(g >= gw / 2.0 + 4.0 - 1e-6 && g <= Config.LANE - gw / 2.0 - 4.0 + 1e-6)
                val uReq = FairnessGenerator.requiredU(lane, g)
                val tolU = FairnessGenerator.toleranceU(gw)
                if (hasPrev) {
                    val reqSlew = maxOf(0.0, abs(uReq - prevUReq) - prevTolU - tolU) / interval
                    assertTrue("Run $run score $score slew $reqSlew exceeded ${rules.maxSlewUPerSec}", reqSlew <= rules.maxSlewUPerSec + 1e-6)
                }
                prevUReq = uReq
                prevTolU = tolU
                hasPrev = true
            }
        }
    }

    @Test
    fun `score freezes immediately on death (D05 regression)`() {
        val eng = Engine()
        eng.configure(GameRules(), seed = 101)
        eng.start(101)
        val events = mutableListOf<EngineEvent>()
        var deathEventScore = -1
        for (f in 0 until 2000) {
            eng.setTarget(0.02)
            eng.step(Config.STEP_SEC)
            eng.drainEvents(events)
            events.filterIsInstance<EngineEvent.Died>().firstOrNull()?.let {
                deathEventScore = it.score
            }
            if (eng.phase == Phase.DEAD) break
        }
        assertTrue(deathEventScore >= 0)
        repeat(120) { eng.step(Config.STEP_SEC) }
        assertEquals(deathEventScore, eng.snapshot().score)
    }

    @Test
    fun `determinism reproduces identical score and death coordinates`() {
        fun runOnce(): Pair<Int, Double> {
            val eng = Engine()
            eng.configure(GameRules(), seed = 555)
            eng.start(555)
            val events = mutableListOf<EngineEvent>()
            for (step in 0 until 3000) {
                val uT = if ((step / 45) % 2 == 0) 0.25 else 0.75
                eng.setTarget(uT)
                eng.step(Config.STEP_SEC)
                eng.drainEvents(events)
                val died = events.filterIsInstance<EngineEvent.Died>().firstOrNull()
                if (died != null) return died.score to died.deathX
            }
            return eng.snapshot().score to -1.0
        }

        val (score1, x1) = runOnce()
        val (score2, x2) = runOnce()
        assertEquals(score1, score2)
        assertEquals(x1, x2, 1e-9)
    }
}
