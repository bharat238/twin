package com.example.twin.domain

import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.usecase.AchievementEvaluator
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.domain.usecase.EconomyConfig
import com.example.twin.domain.usecase.MissionGenerator
import com.example.twin.engine.GameMode
import com.example.twin.engine.SeedCode
import com.example.twin.engine.SyncSystem
import com.example.twin.engine.ZoneId
import com.example.twin.engine.ZoneSystem
import com.example.twin.ui.theme.BoardPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemsAndDomainTest {

    @Test
    fun `sync system transitions, resets, and maps multipliers`() {
        val sync = SyncSystem()
        assertEquals(0, sync.level)
        assertEquals(1.0, sync.coinMultiplier(), 1e-6)

        assertTrue(sync.onPass(true))
        assertEquals(1, sync.level)
        assertEquals(1.25, sync.coinMultiplier(), 1e-6)

        repeat(4) { sync.onPass(true) }
        assertEquals(5, sync.level)
        assertEquals(3.0, sync.coinMultiplier(), 1e-6)

        // Reset on non-perfect
        assertFalse(sync.onPass(false))
        assertEquals(0, sync.level)
        assertEquals(5, sync.maxLevelReached)
    }

    @Test
    fun `zone system transitions at 25 50 75 100 and loops after Prism`() {
        val zs = ZoneSystem()
        assertNull(zs.onPassesChanged(24))
        assertEquals(ZoneId.DUSK, zs.onPassesChanged(25))
        assertEquals(ZoneId.NEON, zs.onPassesChanged(50))
        assertEquals(ZoneId.VOID, zs.onPassesChanged(75))
        assertEquals(ZoneId.PRISM, zs.onPassesChanged(100))
        assertEquals(ZoneId.DAWN, zs.onPassesChanged(125))
        assertEquals(1, zs.loopCycle)
    }

    @Test
    fun `casual player 5 runs per day avg score 12 buys first 150-coin skin within 3 days`() {
        var totalCoins = 0
        for (day in 1..3) {
            var earnedToday = 0
            for (run in 1..5) {
                val summary = RunSummary(
                    runId = "$day-$run",
                    mode = GameMode.CLASSIC,
                    seed = run,
                    score = 12,
                    passes = 12,
                    nearMisses = 2,
                    perfects = 1,
                    maxSync = 1,
                    durationMs = 15_000L,
                    continued = false,
                    modifier = null,
                    deathLane = 0,
                    deathX = 15.0,
                    requiredSlewAtDeath = 0.4,
                    timestampUtcMs = 0L,
                    ghostBlob = null
                )
                val breakdown = ComputeCoins.calculate(summary, earnedToday, 0)
                earnedToday += breakdown.totalAwarded
                totalCoins += breakdown.totalAwarded
            }
        }
        assertTrue("Expected >= 150 coins in 3 days, got $totalCoins", totalCoins >= 150)
    }

    @Test
    fun `daily run coin cap of 600 is enforced`() {
        val summary = RunSummary(
            runId = "big",
            mode = GameMode.HARDCORE,
            seed = 1,
            score = 500,
            passes = 500,
            nearMisses = 50,
            perfects = 100,
            maxSync = 5,
            durationMs = 120_000L,
            continued = false,
            modifier = null,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 0L,
            ghostBlob = null
        )
        val breakdown = ComputeCoins.calculate(summary, dailyCoinsEarnedAlready = 590, dailyStreakAfterRun = 0)
        assertEquals(10, breakdown.totalAwarded)
        assertTrue(breakdown.cappedByDailyLimit)
    }

    @Test
    fun `seed code round trip and invalid rejection`() {
        val code = SeedCode.encode(12345678, GameMode.HARDCORE)
        assertEquals(6, code.length)
        val decoded = SeedCode.decode(code)
        assertNotNull(decoded)
        assertEquals(12345678, decoded?.first)
        assertEquals(GameMode.HARDCORE, decoded?.second)

        assertNull(SeedCode.decode("SHORT"))
        assertNull(SeedCode.decode("!!!!!!"))
    }

    @Test
    fun `daily seed and modifier are deterministic and streak grace works`() {
        val s1 = DailySchedule.seedForDay("2026-12-01")
        val s2 = DailySchedule.seedForDay("2026-12-01")
        assertEquals(s1, s2)
        assertEquals(DailySchedule.modifierForDay("2026-12-01"), DailySchedule.modifierForDay("2026-12-01"))

        // Missed 1 day (2 day gap) uses weekly grace token and preserves streak
        val grace = DailySchedule.computeNextStreak(
            currentStreak = 4,
            lastCompletedDay = "2026-12-01",
            graceWeek = "",
            graceUsed = false,
            todayKey = "2026-12-03"
        )
        assertEquals(5, grace.newStreak)
        assertTrue(grace.graceUsed)
    }

    @Test
    fun `missions never repeat types in one day and achievements unlock once`() {
        val missions = MissionGenerator.rollForDay("2026-12-01")
        assertEquals(3, missions.size)
        assertEquals(3, missions.map { it.type }.toSet().size)

        val summary = RunSummary(
            runId = "r1",
            mode = GameMode.CLASSIC,
            seed = 1,
            score = 26,
            passes = 26,
            nearMisses = 5,
            perfects = 10,
            maxSync = 5,
            durationMs = 20_000L,
            continued = false,
            modifier = null,
            deathLane = 1,
            deathX = 60.0,
            requiredSlewAtDeath = 0.3,
            timestampUtcMs = 0L,
            ghostBlob = null
        )
        val profile = PlayerProfile(lifetimeRuns = 1, lifetimePasses = 26)
        val first = AchievementEvaluator.evaluateNewUnlocks(summary, profile, 6, beatGhost = true, daysAwayBeforeRun = 0, alreadyUnlockedIds = emptySet())
        assertTrue("score_25" in first)
        assertTrue("sync_5" in first)
        val second = AchievementEvaluator.evaluateNewUnlocks(summary, profile, 6, beatGhost = true, daysAwayBeforeRun = 0, alreadyUnlockedIds = first.toSet())
        assertTrue(second.isEmpty())
    }

    @Test
    fun `all palettes and zones maintain bar contrast ratio at least 4_5 to 1`() {
        for (dark in listOf(false, true)) {
            for (cb in listOf(false, true)) {
                for (lane in CosmeticCatalog.lanes) {
                    val base = BoardPalettes.basePalette("orb_classic", lane.id, dark, cb)
                    for (z in 0..4) {
                        val zp = BoardPalettes.forZone(base, z, dark, cb)
                        assertTrue("Contrast A failed for ${lane.id} z=$z dark=$dark", BoardPalettes.contrastRatio(zp.bar, zp.laneA) >= 4.5)
                        assertTrue("Contrast B failed for ${lane.id} z=$z dark=$dark", BoardPalettes.contrastRatio(zp.bar, zp.laneB) >= 4.5)
                    }
                }
            }
        }
    }
}
