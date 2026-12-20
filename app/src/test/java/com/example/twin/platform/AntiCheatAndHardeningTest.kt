package com.example.twin.platform

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.anticheat.RunRecordRingBuffer
import com.example.twin.domain.anticheat.RunRecorder
import com.example.twin.domain.anticheat.ScorePlausibility
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.WorldScope
import com.example.twin.domain.usecase.StreakTracker
import com.example.twin.engine.InputMapper
import com.example.twin.engine.InputMode
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.platform.social.SocialLeaderboardSorter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiCheatAndHardeningTest {

    @Test
    fun scorePlausibility_enforcesScoreCapAndDurationBounds() {
        assertTrue(ScorePlausibility.isPlausible(0, 0L))
        assertTrue(ScorePlausibility.isPlausible(100, 0L)) // legacy missing duration
        assertFalse(ScorePlausibility.isStrictlyPlausible(100, 0L))
        assertTrue(ScorePlausibility.isPlausible(100, 30_000L))
        assertTrue(ScorePlausibility.isStrictlyPlausible(100, 30_000L))
        assertFalse(ScorePlausibility.isPlausible(100, 29_999L))
        assertTrue(ScorePlausibility.isPlausible(1000, 300_000L))
        assertFalse(ScorePlausibility.isPlausible(1001, 500_000L))
        assertTrue(ScorePlausibility.isPlausible(500, ScorePlausibility.MAX_RUN_DURATION_MS))
        assertFalse(ScorePlausibility.isPlausible(500, ScorePlausibility.MAX_RUN_DURATION_MS + 1L))
        assertFalse(ScorePlausibility.isPlausible(10, -5L))
    }

    @Test
    fun scorePlausibility_validatesRunHashAndStatisticalFlags() {
        assertTrue(ScorePlausibility.isValidRunHash("0123456789abcdef".repeat(4)))
        assertFalse(ScorePlausibility.isValidRunHash("0123456789ABCDEF".repeat(4)))
        assertFalse(ScorePlausibility.isValidRunHash("a".repeat(63)))
        assertFalse(ScorePlausibility.isValidRunHash(null))

        // Clean human-like run produces zero flags
        val clean = ScorePlausibility.RunTelemetry(
            score = 220,
            durationMs = 150_000L,
            passes = 220,
            perfects = 80,
            nearMisses = 14,
            inputJitterVariance = 0.02
        )
        assertTrue(ScorePlausibility.analyze(clean).isEmpty())

        // Statistical bot-like flags
        val flagged = ScorePlausibility.RunTelemetry(
            score = 400,
            durationMs = 130_000L, // 3.07 passes/sec > 2.8 for > 120s
            passes = 400,
            perfects = 396, // 99% perfects
            nearMisses = 0, // 0 near-misses over 200+ passes
            inputJitterVariance = 0.0001 // near-zero jitter
        )
        val flags = ScorePlausibility.analyze(flagged)
        assertTrue(ScorePlausibility.RunFlag.HIGH_PERFECT_RATIO in flags)
        assertTrue(ScorePlausibility.RunFlag.FAST_PASS_RATE in flags)
        assertTrue(ScorePlausibility.RunFlag.LOW_INPUT_JITTER in flags)
        assertTrue(ScorePlausibility.RunFlag.NO_NEAR_MISS_HIGH_SCORE in flags)
    }

    @Test
    fun scorePlausibility_flaggedReleaseAfter24hOr80PercentConfirmation() {
        val flaggedAt = 1_000_000L
        assertFalse(
            ScorePlausibility.canReleaseFlaggedBest(
                flaggedScore = 200,
                flaggedAtMs = flaggedAt,
                nowMs = flaggedAt + 60_000L,
                confirmingUnflaggedScore = 159
            )
        )
        assertTrue(
            ScorePlausibility.canReleaseFlaggedBest(
                flaggedScore = 200,
                flaggedAtMs = flaggedAt,
                nowMs = flaggedAt + 60_000L,
                confirmingUnflaggedScore = 160
            )
        )
        assertTrue(
            ScorePlausibility.canReleaseFlaggedBest(
                flaggedScore = 200,
                flaggedAtMs = flaggedAt,
                nowMs = flaggedAt + ScorePlausibility.FLAG_WAIT_MS,
                confirmingUnflaggedScore = 0
            )
        )
    }

    @Test
    fun runRecorder_isDeterministicBoundedAndDetectsSingleByteTamper() {
        val recA = RunRecorder(seed = 42L)
        val recB = RunRecorder(seed = 42L)
        for (tick in 0 until 200 step RunRecorder.SAMPLE_INTERVAL_TICKS) {
            val u = (tick % 100) / 100.0
            recA.recordInputSample(tick, u)
            recB.recordInputSample(tick, u)
        }
        recA.recordPass(60)
        recB.recordPass(60)
        recA.recordPass(120)
        recB.recordPass(120)

        val finalizedA = recA.finalize(finalScore = 2, durationMs = 2_000L)
        val finalizedB = recB.finalize(finalScore = 2, durationMs = 2_000L)
        assertEquals(finalizedA.runHash, finalizedB.runHash)
        assertTrue(RunRecorder.verifyIntegrity(finalizedA))

        // Flip 1 byte in trace and verify integrity fails
        val tamperedTrace = finalizedA.traceBytes.copyOf()
        tamperedTrace[0] = (tamperedTrace[0].toInt() xor 0x01).toByte()
        assertFalse(RunRecorder.verifyIntegrity(finalizedA.copy(traceBytes = tamperedTrace)))

        // Trace cap is enforced
        val longRecorder = RunRecorder(seed = 7L)
        for (i in 0 until 20_000) {
            longRecorder.recordInputSample(i * RunRecorder.SAMPLE_INTERVAL_TICKS, 0.5)
        }
        assertEquals(RunRecorder.MAX_TRACE_BYTES, longRecorder.sampleCount())

        // Persist threshold & ring buffer max 3 + clear
        assertFalse(RunRecorder.shouldPersist(score = 50, isNewPersonalBest = false))
        assertTrue(RunRecorder.shouldPersist(score = 50, isNewPersonalBest = true))
        assertTrue(RunRecorder.shouldPersist(score = 100, isNewPersonalBest = false))

        val ring = RunRecordRingBuffer()
        repeat(5) { idx ->
            ring.add(finalizedA.copy(finalScore = idx + 1))
        }
        assertEquals(listOf(3, 4, 5), ring.list().map { it.finalScore })
        ring.clear()
        assertTrue(ring.list().isEmpty())
    }

    @Test
    fun leaderboardsAndSearch_excludeHiddenUsers() = runTest {
        val now = 1_700_000_000_000L
        val week = WeekClock.weekId(now)
        val me = RawSocialPlayer("me", "Alice", "orb_classic", "TW-ALICE1", 50, week, 50, now, 25_000L)
        val cheater = RawSocialPlayer("bad", "Cheater", "orb_classic", "TW-CHEAT1", 999, week, 999, now, 310_000L, hidden = true)
        val good = RawSocialPlayer("ok", "Rahul", "orb_classic", "TW-RAHUL1", 80, week, 80, now, 35_000L)

        val world = SocialLeaderboardSorter.buildWorldEntries(
            meUid = "me",
            myProfileScore = 50,
            myDiscoverable = true,
            players = listOf(me, cheater, good),
            metric = LeaderboardMetric.ALL_TIME,
            scope = WorldScope.GLOBAL,
            currentWeekId = week,
            nowMs = now
        )
        assertEquals(listOf("ok", "me"), world.entries.map { it.uid })

        val friends = SocialLeaderboardSorter.buildFriendsEntries(
            meUid = "me",
            players = listOf(me, cheater, good),
            metric = LeaderboardMetric.ALL_TIME,
            currentWeekId = week,
            nowMs = now
        )
        assertEquals(listOf("ok", "me"), friends.map { it.uid })

        val squad = SocialLeaderboardSorter.buildSquadDetail(
            squadId = "sq1",
            name = "Squad",
            code = "TW-SQ11",
            ownerUid = "me",
            memberCount = 3,
            meUid = "me",
            rawMembers = listOf(me, cheater, good),
            metric = LeaderboardMetric.ALL_TIME,
            currentWeekId = week,
            nowMs = now
        )
        assertEquals(listOf("ok", "me"), squad.members.map { it.uid })

        // FakeSocialBackend enforces duration plausibility and hides moderated players from search & world
        val sharedWorld = FakeSocialWorld()
        val aliceBackend = FakeSocialBackend(
            store = InMemorySocialStore(),
            nowMs = { now },
            world = sharedWorld
        )
        val badBackend = FakeSocialBackend(
            store = InMemorySocialStore(),
            nowMs = { now },
            world = sharedWorld
        )
        aliceBackend.createProfile("Alice", "orb_classic", 50, 5).getOrThrow()
        val badProf = badBackend.createProfile("CheatBot", "orb_classic", 50, 5).getOrThrow()

        // Implausible duration fails cleanly
        val implausible = badBackend.submitBest(score = 500, lifetimeRuns = 6, durationMs = 5_000L)
        assertTrue(implausible.isFailure)

        // Hidden user disappears from name search and world board
        aliceBackend.setUserHiddenForModeration(badProf.uid, true)
        val searchRes = aliceBackend.searchPlayersByName("cheat").getOrThrow()
        assertTrue(searchRes.isEmpty())
        val worldSnap = aliceBackend.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertTrue(worldSnap.entries.none { it.uid == badProf.uid })
    }

    @Test
    fun glitchHardening_clockRollbackAndInputClampingHold() {
        val base = GameSettings()
        val day10 = StreakTracker.recordRun(base, todayEpochDay = 10L)
        assertEquals(1, day10.streakCount)
        assertEquals(10L, day10.lastPlayDayEpoch)

        // Clock rolled backwards to day 5 must NOT alter streak or lastPlayDayEpoch
        val rolledBack = StreakTracker.recordRun(day10, todayEpochDay = 5L)
        assertEquals(1, rolledBack.streakCount)
        assertEquals(10L, rolledBack.lastPlayDayEpoch)
        assertEquals(1, StreakTracker.activeStreakCount(rolledBack.lastPlayDayEpoch, rolledBack.streakCount, nowEpochDay = 5L))

        // InputMapper clamps out-of-range pointer inputs strictly to 0..1
        val mapper = InputMapper().apply { mode = InputMode.ABSOLUTE }
        assertEquals(0.0, mapper.onPointerDown(-2.5, 0.5), 1e-9)
        assertEquals(1.0, mapper.onPointerMove(9.9), 1e-9)
        mapper.mode = InputMode.RELATIVE
        assertEquals(1.0, mapper.onPointerMove(9.9), 1e-9)
        assertEquals(0.0, mapper.stepKey(0.05, direction = -1, dtSec = 1.0), 1e-9)
        assertEquals(1.0, mapper.stepKey(0.95, direction = 1, dtSec = 1.0), 1e-9)

        // WeekClock IST boundary consistency: Sunday 23:59 IST vs Monday 00:01 IST
        val sundayLateIst = java.time.ZonedDateTime.of(2026, 12, 20, 23, 59, 0, 0, WeekClock.IST_ZONE)
            .toInstant().toEpochMilli()
        val mondayEarlyIst = java.time.ZonedDateTime.of(2026, 12, 21, 0, 1, 0, 0, WeekClock.IST_ZONE)
            .toInstant().toEpochMilli()
        assertFalse(WeekClock.weekId(sundayLateIst) == WeekClock.weekId(mondayEarlyIst))
    }

    @Test
    fun phaseF2_fakeBackendEnforcesStrictAntiCheatAndPrivateDocRules() = runTest {
        var now = 1_797_000_000_000L
        val validHash = "d".repeat(64)
        val backend = FakeSocialBackend(
            store = InMemorySocialStore(),
            nowMs = { now }
        )
        backend.createProfile("SecureUser", "orb_classic", 0, 0).getOrThrow()

        // 1. dur == 0 rejected when score > 0
        assertTrue(backend.submitBest(score = 1000, lifetimeRuns = 1, durationMs = 0L, runHash = validHash).isFailure)
        assertTrue(backend.writeUserScoreDirectForTest(best = 50, durationMs = 0L, bestServerAtMs = now, runHash = null).isFailure)

        // 2. Missing runHash above 150 rejected
        assertTrue(backend.submitBest(score = 151, lifetimeRuns = 1, durationMs = 60_000L, runHash = null).isFailure)
        assertTrue(backend.submitBest(score = 1000, lifetimeRuns = 1, durationMs = 300_000L, runHash = null).isFailure)

        // First legitimate write 0 -> 50 succeeds
        assertTrue(backend.submitBest(score = 50, lifetimeRuns = 1, durationMs = 20_000L).isSuccess)

        // 3. Rapid jump rejected: 50 -> 200 after only 6s (needs 45s)
        now += 6_000L
        assertTrue(backend.submitBest(score = 200, lifetimeRuns = 2, durationMs = 70_000L, runHash = validHash).isFailure)

        // 4. Stale/client-fabricated bestServerAt rejected
        assertTrue(backend.writeUserScoreDirectForTest(best = 55, durationMs = 22_000L, bestServerAtMs = now - 60_000L, runHash = null).isFailure)

        // 5. Slow legitimate increase accepted with valid runHash > 150
        now += 40_000L
        assertTrue(backend.submitBest(score = 160, lifetimeRuns = 2, durationMs = 60_000L, runHash = validHash).isSuccess)

        // 6. Owner cannot write private/pushRate or non-fcm docs; private/fcm succeeds
        assertTrue(backend.writePrivateDocForTest("pushRate", mapOf("count" to 0)).isFailure)
        assertTrue(backend.writePrivateDocForTest("otherDoc", mapOf("a" to 1)).isFailure)
        assertTrue(backend.writePrivateDocForTest("fcm", mapOf("token" to "abc")).isSuccess)

        // 7. Challenge attempt clock skew window is ±5 s
        assertTrue(backend.validateChallengeAttemptAtMsForTest(now))
        assertTrue(backend.validateChallengeAttemptAtMsForTest(now - 5_000L))
        assertTrue(backend.validateChallengeAttemptAtMsForTest(now + 5_000L))
        assertFalse(backend.validateChallengeAttemptAtMsForTest(now - 5_001L))
        assertFalse(backend.validateChallengeAttemptAtMsForTest(now + 5_001L))
    }
}
