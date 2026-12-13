package com.example.twin.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.usecase.StreakTracker
import com.example.twin.engine.InputMode
import com.example.twin.platform.games.MyRank
import com.example.twin.ui.screens.menu.ChallengeCardState
import com.example.twin.ui.screens.menu.RankHeroState
import com.example.twin.ui.screens.menu.StreakSnapshot
import com.example.twin.ui.screens.menu.buildChallengeCardState
import com.example.twin.ui.screens.menu.buildMenuModules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StreakAndMenuModulesTest {

    @Test
    fun `buildMenuModules handles new player, record, ranked, stale cached rank, and midnight date transitions`() {
        val now = 1_797_000_000_000L
        val today = 20_800L

        // New player (bestScore == 0) -> FirstRun hero, no streak strip, daily tip enabled
        val newPlayerState = buildMenuModules(
            profile = PlayerProfile(coins = 0, bestScore = 0),
            myRank = null,
            signedIn = false,
            streak = StreakSnapshot(streakCount = 0, lastPlayDayEpoch = -1L, playedDaysMask = 0, todayEpochDay = today),
            now = now,
            dayOfYear = 14
        )
        assertTrue(newPlayerState.rankHero is RankHeroState.FirstRun)
        assertNull(newPlayerState.streak)
        assertEquals(14 % 6, newPlayerState.dailyTipIndex)

        // BF8: Recomputing after midnight shifts dayOfYear and updates dailyTipIndex / streak snapshot
        val nextDayNewPlayer = buildMenuModules(
            profile = PlayerProfile(coins = 0, bestScore = 0),
            myRank = null,
            signedIn = false,
            streak = StreakSnapshot(streakCount = 0, lastPlayDayEpoch = -1L, playedDaysMask = 0, todayEpochDay = today + 1),
            now = now + 86_400_000L,
            dayOfYear = 15
        )
        assertNotEquals(newPlayerState.dailyTipIndex, nextDayNewPlayer.dailyTipIndex)

        // Best 81, null rank, signed out -> Record hero with sign-in hint
        val recordState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            myRank = null,
            signedIn = false,
            streak = StreakSnapshot(streakCount = 2, lastPlayDayEpoch = today, playedDaysMask = 0b11, todayEpochDay = today),
            now = now
        )
        val recordHero = recordState.rankHero as RankHeroState.Record
        assertEquals(81, recordHero.bestScore)
        assertTrue(recordHero.showSignInHint)
        assertNull(recordState.dailyTipIndex)
        assertEquals(2, recordState.streak?.streakDays)

        // Signed in + fresh rank
        val rival = RivalPromptInfo("Rahul", 87, 6, "Friends")
        val rankedState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            myRank = MyRank(rank = 1200L, score = 81L, totalPlayers = 10_000L),
            signedIn = true,
            streak = StreakSnapshot(streakCount = 3, lastPlayDayEpoch = today, playedDaysMask = 0b111, todayEpochDay = today),
            now = now,
            rival = rival
        )
        val rankedHero = rankedState.rankHero as RankHeroState.Ranked
        assertEquals(1200L, rankedHero.rank)
        assertEquals(12, rankedHero.topPercent)
        assertNull(rankedHero.updatedAgoText)
        assertEquals(rival, rankedHero.rival)

        // Stale cached rank (> 10 minutes old) adds updated-ago label
        val threeHoursMs = 3L * 60L * 60L * 1000L
        val staleState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            myRank = null,
            signedIn = true,
            streak = StreakSnapshot(streakCount = 3, lastPlayDayEpoch = today, playedDaysMask = 0b111, todayEpochDay = today),
            now = now,
            cachedRank = MyRank(rank = 1204L, score = 81L, totalPlayers = 10_000L),
            cachedRankAtMs = now - threeHoursMs
        )
        val staleHero = staleState.rankHero as RankHeroState.Ranked
        assertEquals(1204L, staleHero.rank)
        assertEquals("3h ago", staleHero.updatedAgoText)
    }

    @Test
    fun `buildChallengeCardState evaluates S0 to S4 in priority order`() {
        // S4 unavailable backend beats everything
        assertEquals(
            ChallengeCardState.Offline,
            buildChallengeCardState(
                hasProfile = false,
                isBackendAvailable = false,
                isOffline = false,
                bestScore = 81,
                pendingRequestCount = 2,
                pendingRequestPreviewName = "Rahul"
            )
        )

        // S0 no profile
        assertEquals(
            ChallengeCardState.NoProfile,
            buildChallengeCardState(
                hasProfile = false,
                isBackendAvailable = true,
                isOffline = false,
                bestScore = 81,
                pendingRequestCount = 1,
                pendingRequestPreviewName = "Rahul"
            )
        )

        // S1 best score below threshold
        assertEquals(
            ChallengeCardState.Locked(bestScore = 9, minScore = SocialConfig.CHALLENGE_MIN_SCORE),
            buildChallengeCardState(
                hasProfile = true,
                isBackendAvailable = true,
                isOffline = false,
                bestScore = 9,
                pendingRequestCount = 3,
                pendingRequestPreviewName = "Rahul"
            )
        )

        // S4 offline when backend call failed
        assertEquals(
            ChallengeCardState.Offline,
            buildChallengeCardState(
                hasProfile = true,
                isBackendAvailable = true,
                isOffline = true,
                bestScore = 81,
                pendingRequestCount = 3,
                pendingRequestPreviewName = "Rahul"
            )
        )

        // S3 requests waiting
        assertEquals(
            ChallengeCardState.RequestsWaiting(pendingCount = 3, previewName = "Rahul", bestScore = 81),
            buildChallengeCardState(
                hasProfile = true,
                isBackendAvailable = true,
                isOffline = false,
                bestScore = 81,
                pendingRequestCount = 3,
                pendingRequestPreviewName = "Rahul"
            )
        )

        // S2 ready
        assertEquals(
            ChallengeCardState.Ready(bestScore = 81),
            buildChallengeCardState(
                hasProfile = true,
                isBackendAvailable = true,
                isOffline = false,
                bestScore = 81,
                pendingRequestCount = 0,
                pendingRequestPreviewName = null
            )
        )
    }

    @Test
    fun `streak tracker handles same day, consecutive day, gap reset, clock backwards, and 7+ day mask shift`() {
        var s = GameSettings()
        val d0 = 20_800L

        // First run
        s = StreakTracker.recordRun(s, d0)
        assertEquals(d0, s.lastPlayDayEpoch)
        assertEquals(1, s.streakCount)
        assertEquals(1, s.bestStreak)
        assertEquals(0b0000001, s.playedDaysMask)

        // Same day -> no change
        val sameDay = StreakTracker.recordRun(s, d0)
        assertEquals(s, sameDay)

        // Consecutive day -> increments
        s = StreakTracker.recordRun(s, d0 + 1)
        assertEquals(2, s.streakCount)
        assertEquals(2, s.bestStreak)
        assertEquals(0b0000011, s.playedDaysMask)

        // Clock moved backwards -> ignored
        val backwards = StreakTracker.recordRun(s, d0)
        assertEquals(s, backwards)

        // Gap of 2 days -> resets to 1, preserves bestStreak = 2, shifts old bits by 2
        s = StreakTracker.recordRun(s, d0 + 3)
        assertEquals(1, s.streakCount)
        assertEquals(2, s.bestStreak)
        assertEquals(0b0001101, s.playedDaysMask)

        // Gap of 7+ days -> mask resets cleanly to 1 and inactive days report false
        val sevenDaysListBeforeRun = StreakTracker.lastSevenDaysPlayed(
            lastPlayDayEpoch = s.lastPlayDayEpoch,
            playedDaysMask = s.playedDaysMask,
            nowEpochDay = d0 + 10
        )
        assertEquals(List(7) { false }, sevenDaysListBeforeRun)
        s = StreakTracker.recordRun(s, d0 + 10)
        assertEquals(1, s.streakCount)
        assertEquals(0b0000001, s.playedDaysMask)
    }

    @Test
    fun `repository applyRunSummary records streak across IST midnight boundary and ignores short zero-score runs`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = FakeSettingsRepo()
        val istZone = ZoneId.of("Asia/Kolkata")
        val repo = TwinRepositoryImpl(db, settingsRepo, zoneIdProvider = { istZone })
        try {
            val beforeMidnightIst = ZonedDateTime.of(2026, 12, 12, 23, 59, 50, 0, istZone).toInstant().toEpochMilli()
            val afterMidnightIst = ZonedDateTime.of(2026, 12, 13, 0, 0, 10, 0, istZone).toInstant().toEpochMilli()

            // Score 0 and duration < 5s does NOT start streak
            repo.applyRunSummary(
                RunSummary("r0", 1, score = 0, passes = 0, nearMisses = 0, perfects = 0, maxSync = 0, durationMs = 2_000L, continued = false, deathLane = 0, deathX = 0.0, requiredSlewAtDeath = 0.0, timestampUtcMs = beforeMidnightIst)
            )
            assertEquals(0, settingsRepo.current.streakCount)
            assertEquals(-1L, settingsRepo.current.lastPlayDayEpoch)

            // Score 3 before midnight IST starts streak day 1
            repo.applyRunSummary(
                RunSummary("r1", 1, score = 3, passes = 3, nearMisses = 0, perfects = 0, maxSync = 0, durationMs = 3_000L, continued = false, deathLane = 0, deathX = 0.0, requiredSlewAtDeath = 0.0, timestampUtcMs = beforeMidnightIst)
            )
            assertEquals(1, settingsRepo.current.streakCount)

            // Run 20 seconds later after IST midnight increments to day 2
            repo.applyRunSummary(
                RunSummary("r2", 2, score = 0, passes = 0, nearMisses = 0, perfects = 0, maxSync = 0, durationMs = 6_000L, continued = false, deathLane = 0, deathX = 0.0, requiredSlewAtDeath = 0.0, timestampUtcMs = afterMidnightIst)
            )
            assertEquals(2, settingsRepo.current.streakCount)
            assertEquals(0b0000011, settingsRepo.current.playedDaysMask)
            assertNotNull(settingsRepo.current)
        } finally {
            db.close()
        }
    }

    private class FakeSettingsRepo : SettingsRepository {
        private val flow = MutableStateFlow(GameSettings())
        override val settings: Flow<GameSettings> = flow.asStateFlow()
        val current: GameSettings get() = flow.value

        override suspend fun update(transform: (GameSettings) -> GameSettings) {
            flow.update(transform)
        }

        override suspend fun setInputMode(mode: InputMode) = update { it.copy(inputMode = mode) }
        override suspend fun markHowToSeen() = update { it.copy(hasSeenHowTo = true) }
        override suspend fun incrementSessionCount() = update { it.copy(sessionCount = it.sessionCount + 1) }
        override suspend fun resetAll() {
            flow.value = GameSettings()
        }
    }
}
