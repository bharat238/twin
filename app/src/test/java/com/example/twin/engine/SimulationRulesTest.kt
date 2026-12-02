package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimulationRulesTest {

    @Test
    fun `difficulty curves match prototype milestones`() {
        // Score 0
        assertEquals(22.0, Config.classicGapWidth(0), 1e-6)
        assertEquals(56.0, Config.classicSpeed(0), 1e-6)
        assertEquals(0.74, Config.classicSpawnIntervalSec(0), 1e-6)

        // Score 10
        assertEquals(20.8, Config.classicGapWidth(10), 1e-6)
        assertEquals(67.0, Config.classicSpeed(10), 1e-6)
        assertEquals(0.66, Config.classicSpawnIntervalSec(10), 1e-6)

        // Score 35 (spawn interval hits 0.46 floor)
        assertEquals(0.46, Config.classicSpawnIntervalSec(35), 1e-6)

        // Score 51 (speed hits 112 cap)
        assertEquals(112.0, Config.classicSpeed(51), 1e-6)

        // Score 58 (gap hits 15 floor)
        assertEquals(15.04, Config.classicGapWidth(58), 1e-6)
        assertEquals(15.0, Config.classicGapWidth(100), 1e-6)
        assertEquals(112.0, Config.classicSpeed(100), 1e-6)
        assertEquals(0.46, Config.classicSpawnIntervalSec(100), 1e-6)
    }

    @Test
    fun `no tunnelling occurs at any speed from 56 to 112 at 120 Hz`() {
        val hitBandThickness = Config.TH + 2.0 * Config.R // 11.8 units
        for (score in 0..100) {
            val stepMove = Config.classicSpeed(score) * Config.STEP_SEC
            assertTrue("Step movement $stepMove must be far below hit band $hitBandThickness", stepMove < 1.0)
        }
    }

    @Test
    fun `fairness generator never violates slew limit across 10000 seeded runs`() {
        val rules = ModeRules(GameMode.CLASSIC, fairnessEnabled = true)
        val rng = Rng(12345)
        for (run in 0 until 10_000) {
            var prevUReq = 0.5
            var prevTolU = FairnessGenerator.toleranceU(rules.gapWidth(0))
            var hasPrev = false
            for (score in 0..100 step 5) {
                val gw = rules.gapWidth(score)
                val interval = rules.spawnIntervalSec(score, score)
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
        eng.configure(ModeRules(GameMode.CLASSIC), seed = 101)
        eng.start(101)
        val events = mutableListOf<EngineEvent>()
        var deathEventScore = -1
        for (f in 0 until 2000) {
            eng.setTarget(0.02) // hold far left to guarantee hit
            eng.step(Config.STEP_SEC)
            eng.drainEvents(events)
            events.filterIsInstance<EngineEvent.Died>().firstOrNull()?.let {
                deathEventScore = it.score
            }
            if (eng.phase == Phase.DEAD) break
        }
        assertTrue(deathEventScore >= 0)
        // Stepping further in DEAD must never increment score
        repeat(120) { eng.step(Config.STEP_SEC) }
        assertEquals(deathEventScore, eng.snapshot().score)
    }

    @Test
    fun `determinism and ghost re-simulation reproduce identical score`() {
        fun runOnce(): Pair<Int, ByteArray> {
            val eng = Engine()
            eng.configure(ModeRules(GameMode.CLASSIC), seed = 555)
            eng.start(555)
            val events = mutableListOf<EngineEvent>()
            for (step in 0 until 3000) {
                val uT = if ((step / 45) % 2 == 0) 0.25 else 0.75
                eng.setTarget(uT)
                eng.step(Config.STEP_SEC)
                eng.drainEvents(events)
                val died = events.filterIsInstance<EngineEvent.Died>().firstOrNull()
                if (died != null) return died.score to died.ghostBlob
            }
            return eng.snapshot().score to ByteArray(0)
        }

        val (score1, blob1) = runOnce()
        val (score2, blob2) = runOnce()
        assertEquals(score1, score2)
        assertTrue(blob1.contentEquals(blob2))

        // GhostPlayer decodes recorded blob accurately
        val decoded = GhostRecorder.decode(blob1)
        assertTrue(decoded.isNotEmpty())
        val gp = GhostPlayer()
        gp.load(blob1)
        assertTrue(gp.active)
        gp.step(0L, reducedMotion = false)
        assertTrue(gp.u in 0.0..1.0)
    }
}
