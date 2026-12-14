package com.example.twin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SimulationRulesTest {

    @Test
    fun `difficulty curves match classic balanced milestones up to 250`() {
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
        assertEquals(12.5, Config.classicGapWidth(250), 1e-6)
        assertEquals(165.0, Config.classicSpeed(250), 1e-6)
        assertEquals(0.34, Config.classicSpawnIntervalSec(250), 1e-6)
    }

    @Test
    fun `scores 0 to 250 match legacy formula byte-for-byte`() {
        for (score in 0..250) {
            val expectedGap = maxOf(12.5, 22.0 - score * 0.06)
            val baseSpeed = minOf(150.0, 56.0 + 0.60 * score)
            val expectedSpeed = if (score <= 150) baseSpeed else minOf(165.0, baseSpeed + (score - 150) * 0.15)
            val baseSpawn = maxOf(0.38, 0.74 - 0.0025 * score)
            val expectedSpawn = if (score <= 150) baseSpawn else maxOf(0.34, baseSpawn - (score - 150) * 0.0004)
            assertEquals(expectedGap, Config.classicGapWidth(score), 1e-12)
            assertEquals(expectedSpeed, Config.classicSpeed(score), 1e-12)
            assertEquals(expectedSpawn, Config.classicSpawnIntervalSec(score), 1e-12)
        }
    }

    @Test
    fun `overdrive ramp 250 to 1000 is monotonic smooth and respects bounds and gap tolerance`() {
        assertEquals(11.8333333333, Config.classicGapWidth(500), 1e-6)
        assertEquals(176.6666666667, Config.classicSpeed(500), 1e-6)
        assertEquals(0.32, Config.classicSpawnIntervalSec(500), 1e-6)

        assertEquals(11.1666666667, Config.classicGapWidth(750), 1e-6)
        assertEquals(188.3333333333, Config.classicSpeed(750), 1e-6)
        assertEquals(0.30, Config.classicSpawnIntervalSec(750), 1e-6)

        assertEquals(10.5, Config.classicGapWidth(1000), 1e-6)
        assertEquals(200.0, Config.classicSpeed(1000), 1e-6)
        assertEquals(0.28, Config.classicSpawnIntervalSec(1000), 1e-6)

        for (score in 0..Config.SCORE_CAP) {
            val g = Config.classicGapWidth(score)
            val v = Config.classicSpeed(score)
            val s = Config.classicSpawnIntervalSec(score)
            assertTrue("gap($score)=$g < 10.5", g >= Config.OVERDRIVE_GAP_MIN - 1e-9)
            assertTrue("toleranceU($g) <= 0.08", FairnessGenerator.toleranceU(g) > 0.08)
            assertTrue("speed($score)=$v > 200", v <= Config.OVERDRIVE_SPEED_MAX + 1e-9)
            assertTrue("spawn($score)=$s < 0.28", s >= Config.OVERDRIVE_SPAWN_MIN_SEC - 1e-9)

            if (score < Config.SCORE_CAP) {
                val ng = Config.classicGapWidth(score + 1)
                val nv = Config.classicSpeed(score + 1)
                val ns = Config.classicSpawnIntervalSec(score + 1)
                assertTrue("gap not monotonic at $score: $ng > $g", ng <= g + 1e-12)
                assertTrue("speed not monotonic at $score: $nv < $v", nv >= v - 1e-12)
                assertTrue("spawn not monotonic at $score: $ns > $s", ns <= s + 1e-12)
                assertTrue("gap jump > 5% at $score", abs(ng - g) / g <= 0.05)
                assertTrue("speed jump > 5% at $score", abs(nv - v) / v <= 0.05)
                assertTrue("spawn jump > 5% at $score", abs(ns - s) / s <= 0.05)
            }
        }
    }

    @Test
    fun `no tunnelling occurs at any speed up to 200 at 120 Hz`() {
        val hitBandThickness = Config.TH + 2.0 * Config.R
        for (score in 0..Config.SCORE_CAP) {
            val stepMove = Config.classicSpeed(score) * Config.STEP_SEC
            assertTrue("Step movement $stepMove must be far below hit band $hitBandThickness", stepMove < 2.0)
        }
    }

    @Test
    fun `reaching SCORE_CAP transitions engine to MASTERED DEAD with exact score and blocks continue`() {
        val eng = Engine()
        eng.configure(GameRules(fairnessEnabled = true), seed = 77)
        eng.start(77)

        val field = Engine::class.java.getDeclaredField("score").apply { isAccessible = true }
        field.setInt(eng, Config.SCORE_CAP - 1)

        // Position a bar right at the bottom of the orb band so stepping forward scores point 1000 cleanly.
        val barPoolField = Engine::class.java.getDeclaredField("barPool").apply { isAccessible = true }
        val barPool = barPoolField.get(eng) as BarPool
        val gw = Config.classicGapWidth(Config.SCORE_CAP - 1)
        barPool.acquire(
            lane = 0,
            y = Config.OY + Config.R - 0.5,
            gapCentre = FairnessGenerator.gapCentreForU(0, 0.5, gw),
            gapWidth = gw
        )

        eng.setTarget(0.5)
        val events = mutableListOf<EngineEvent>()
        var diedEvent: EngineEvent.Died? = null
        repeat(180) {
            eng.step(Config.STEP_SEC)
            eng.drainEvents(events)
            events.filterIsInstance<EngineEvent.Died>().firstOrNull()?.let { diedEvent = it }
            if (eng.phase == Phase.DEAD) return@repeat
        }

        assertEquals(Phase.DEAD, eng.phase)
        assertEquals(EndReason.MASTERED, eng.endReason)
        assertEquals(Config.SCORE_CAP, eng.snapshot().score)
        assertEquals(EndReason.MASTERED, diedEvent?.endReason)
        assertEquals(Config.SCORE_CAP, diedEvent?.score)

        // Stepping further or attempting continueAfterDeath must keep score capped and stay DEAD/MASTERED
        repeat(60) { eng.step(Config.STEP_SEC) }
        eng.continueAfterDeath()
        assertEquals(Phase.DEAD, eng.phase)
        assertEquals(EndReason.MASTERED, eng.endReason)
        assertEquals(Config.SCORE_CAP, eng.snapshot().score)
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
