package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimulationRulesTest {

    @Test
    fun `difficulty curves match phase 9 balanced milestones`() {
        // Score 0 (start values unchanged)
        assertEquals(22.0, Config.classicGapWidth(0), 1e-6)
        assertEquals(56.0, Config.classicSpeed(0), 1e-6)
        assertEquals(0.74, Config.classicSpawnIntervalSec(0), 1e-6)

        // Score 10 (Phase 9 softened slopes: shrink 0.06, speed slope 0.60, spawn slope 0.0025)
        assertEquals(21.4, Config.classicGapWidth(10), 1e-6)
        assertEquals(62.0, Config.classicSpeed(10), 1e-6)
        assertEquals(0.715, Config.classicSpawnIntervalSec(10), 1e-6)

        // Score 144 (Phase 9: spawn interval hits 0.38 floor at score 144 instead of 35)
        assertEquals(0.38, Config.classicSpawnIntervalSec(144), 1e-6)

        // Score 157 (Phase 9: speed reaches 150.0 cap around score 157 instead of 51)
        assertEquals(150.0, Config.classicSpeed(157), 1e-6)

        // Score 158+ (Phase 9: gap reaches 12.5 floor around score 159 instead of 58)
        assertEquals(12.52, Config.classicGapWidth(158), 1e-6)
        assertEquals(12.5, Config.classicGapWidth(200), 1e-6)
        assertEquals(150.0, Config.classicSpeed(200), 1e-6)
        assertEquals(0.38, Config.classicSpawnIntervalSec(200), 1e-6)
    }

    @Test
    fun `no tunnelling occurs at any speed from 56 to 150 at 120 Hz`() {
        val hitBandThickness = Config.TH + 2.0 * Config.R // 11.8 units
        for (score in 0..200) {
            val stepMove = Config.classicSpeed(score) * Config.STEP_SEC
            // Phase 9 retune: max step at speed 150 is 1.25 units (still <11% of the 11.8-unit hit band)
            assertTrue("Step movement $stepMove must be far below hit band $hitBandThickness", stepMove < 1.3)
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
            for (score in 0..200 step 5) {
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
