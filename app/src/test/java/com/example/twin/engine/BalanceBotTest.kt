package com.example.twin.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BalanceBotTest {

    private data class SimResult(
        val seed: Int,
        val died: Boolean,
        val score: Int,
        val timeSec: Double
    )

    private fun runBot(
        seed: Int,
        maxSec: Double,
        slewMultiplier: Double,
        reactionDelayFrames: Int
    ): SimResult {
        val rules = GameRules(fairnessEnabled = true)
        val engine = Engine()
        engine.configure(rules, seed)
        engine.start(seed)

        val dt = 1.0 / 60.0
        val maxFrames = (maxSec / dt).toInt()
        val slew = rules.maxSlewUPerSec * slewMultiplier
        var target = 0.5
        val queue = ArrayDeque<Double>(reactionDelayFrames + 1)
        val events = ArrayList<EngineEvent>(8)

        for (frame in 1..maxFrames) {
            val snap = engine.snapshot()
            var targetBar: Bar? = null
            var maxY = Double.NEGATIVE_INFINITY
            for (i in 0 until snap.bars.capacity) {
                val b = snap.bars.items[i]
                if (b.active && !b.passed && b.y > maxY) {
                    maxY = b.y
                    targetBar = b
                }
            }
            val wantNow = if (targetBar != null) {
                FairnessGenerator.requiredU(targetBar.lane, targetBar.gapCentre).coerceIn(0.0, 1.0)
            } else {
                0.5
            }

            val delayedWant = if (reactionDelayFrames <= 0) {
                wantNow
            } else {
                queue.addLast(wantNow)
                if (queue.size > reactionDelayFrames) queue.removeFirst() else 0.5
            }

            val diff = delayedWant - target
            val maxStep = slew * dt
            target = if (abs(diff) <= maxStep) delayedWant else target + (if (diff > 0) maxStep else -maxStep)

            engine.setTarget(target)
            engine.step(dt)
            engine.drainEvents(events)

            if (engine.phase == Phase.DEAD) {
                return SimResult(seed = seed, died = true, score = engine.snapshot().score, timeSec = frame * dt)
            }
        }
        return SimResult(seed = seed, died = false, score = engine.snapshot().score, timeSec = maxSec)
    }

    @Test
    fun `fair bot survives 120s across 100 seeds`() {
        var deaths = 0
        var minScore = Int.MAX_VALUE
        for (k in 1..100) {
            val res = runBot(seed = 7919 * k, maxSec = 120.0, slewMultiplier = 1.0, reactionDelayFrames = 0)
            if (res.died) deaths++
            if (res.score < minScore) minScore = res.score
        }
        println("FAIR: deaths=$deaths/100, minScore120s=$minScore")
        assertTrue("FAIR bot died $deaths times before 120s", deaths == 0)
    }

    @Test
    fun `good human bot median death score stays in 90 to 120 and at least 90 percent die before 240s`() {
        val scores = mutableListOf<Int>()
        var diedCount = 0
        for (k in 1..100) {
            val res = runBot(seed = 7919 * k, maxSec = 240.0, slewMultiplier = 0.75, reactionDelayFrames = 12)
            if (res.died) diedCount++
            scores.add(res.score)
        }
        val sorted = scores.sorted()
        val p10 = sorted[9]
        val median = (sorted[49] + sorted[50]) / 2
        val p90 = sorted[89]
        println("HUMAN: died=$diedCount/100, p10=$p10, median=$median, p90=$p90")
        assertTrue("Expected >= 90/100 HUMAN deaths before 240s, got $diedCount", diedCount >= 90)
        assertTrue("Expected HUMAN median score in 90..120, got $median", median in 90..120)
    }

    @Test
    fun `perfect slew-limited bot dies or hits mastery cap over 100 seeds in 1500s and never exceeds 1000`() {
        val scores = mutableListOf<Int>()
        var endedCount = 0
        for (k in 1..100) {
            val res = runBot(seed = 7919 * k, maxSec = 1500.0, slewMultiplier = 1.0, reactionDelayFrames = 0)
            if (res.died) endedCount++
            assertTrue("Score ${res.score} exceeded cap ${Config.SCORE_CAP}", res.score <= Config.SCORE_CAP)
            scores.add(res.score)
        }
        val sorted = scores.sorted()
        val p10 = sorted[9]
        val median = (sorted[49] + sorted[50]) / 2
        val p90 = sorted[89]
        val max = sorted.last()
        println("PERFECT_OVERDRIVE: ended=$endedCount/100, p10=$p10, median=$median, p90=$p90, max=$max")
        assertTrue("Expected all 100 runs to terminate via death or Mastery cap, got $endedCount/100", endedCount == 100)
        assertTrue("Expected max <= ${Config.SCORE_CAP}, got $max", max <= Config.SCORE_CAP)
    }
}
