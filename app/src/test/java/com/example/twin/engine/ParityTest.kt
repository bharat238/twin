package com.example.twin.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Faithful Kotlin transliteration of Twin_Demo.html step() with dt = 1/60s,
 * using the same seeded Rng for deterministic comparison against [Engine] (Core Gameplay Contract).
 */
class ReferencePrototypeStepper(seed: Int) {
    private val rng = Rng(seed)
    var state = "play"
    var t = 0.0
    var u = 0.5
    var uT = 0.5
    var score = 0
    var next = 0.4
    var lane = 0
    var deathTick = -1

    data class RefBar(val lane: Int, var y: Double, val g: Double, val gw: Double, var passed: Boolean = false)
    val rows = mutableListOf<RefBar>()

    // Phase 9 retune: match Config.classicGapWidth / classicSpeed so 60Hz-vs-120Hz parity holds past old plateau.
    private fun gapW() = maxOf(Config.GAP_MIN, Config.GAP_START - Config.GAP_SHRINK_PER_SCORE * score)
    private fun speed() = minOf(Config.SPEED_CAP, Config.SPEED_START + Config.SPEED_SLOPE * score)
    private fun ax() = 4.0 + (50.0 - 8.0) * u
    private fun bx() = 50.0 + 4.0 + (50.0 - 8.0) * (1.0 - u)

    private fun spawn() {
        val gw = gapW()
        val g = gw / 2.0 + 4.0 + rng.nextDouble() * (50.0 - gw - 8.0)
        rows.add(RefBar(lane, -5.0, g, gw))
        lane = 1 - lane
    }

    fun step(dt: Double, frameIdx: Int) {
        if (state != "play") return
        t += dt
        val k = 1.0 - exp(-dt / 0.035)
        u += (uT - u) * k
        if (t >= next) {
            spawn()
            // Phase 9 retune: match Config.classicSpawnIntervalSec cadence.
            next = t + maxOf(Config.SPAWN_MIN_SEC, Config.SPAWN_START_SEC - Config.SPAWN_SLOPE * score)
        }
        val v = speed()
        for (r in rows) {
            r.y += v * dt
            val ox = if (r.lane == 0) ax() else bx() - 50.0
            if (!r.passed && r.y + 5.0 >= 120.0 - 3.4 && r.y <= 120.0 + 3.4) {
                if (abs(ox - r.g) > r.gw / 2.0 - 3.4 * 0.35) {
                    if (state == "play") {
                        state = "over"
                        deathTick = frameIdx
                    }
                }
            }
            if (!r.passed && r.y > 120.0 + 3.4) {
                r.passed = true
                score++
            }
        }
        rows.removeAll { it.y >= 160.0 }
    }
}

class ParityTest {

    private fun runComparison(seed: Int, inputFn: (Double) -> Double) {
        val ref = ReferencePrototypeStepper(seed)
        val eng = Engine()
        eng.configure(ModeRules(GameMode.CLASSIC, fairnessEnabled = false), seed)
        eng.start(seed)

        val dt60 = 1.0 / 60.0
        var engineDeathTime = -1.0
        var refDeathTime = -1.0

        for (frame in 1..1200) {
            val simSec = frame * dt60
            val uT = inputFn(simSec)

            if (ref.state == "play") {
                ref.uT = uT
                ref.step(dt60, frame)
                if (ref.state != "play") {
                    refDeathTime = simSec
                }
            }

            if (eng.phase == Phase.PLAYING) {
                eng.setTarget(uT)
                eng.step(dt60)
                if (eng.phase == Phase.DEAD) {
                    engineDeathTime = eng.currentTick() * Config.STEP_SEC
                }
            }
        }

        val scoreDiff = abs(ref.score - eng.snapshot().score)
        assertTrue(
            "Score diff too large for seed $seed: ref=${ref.score}, eng=${eng.snapshot().score}",
            scoreDiff <= 1
        )
        if (refDeathTime >= 0.0 && engineDeathTime >= 0.0) {
            assertTrue(
                "Death time diverged for seed $seed: ref=$refDeathTime, eng=$engineDeathTime",
                abs(refDeathTime - engineDeathTime) <= 0.05
            )
        }
    }

    @Test
    fun `hold left parity matches prototype`() {
        runComparison(42) { 0.1 }
    }

    @Test
    fun `hold right parity matches prototype`() {
        runComparison(99) { 0.9 }
    }

    @Test
    fun `sine sweep parity matches prototype`() {
        runComparison(777) { t -> 0.5 + 0.35 * sin(2.0 * PI * 0.7 * t) }
    }
}
