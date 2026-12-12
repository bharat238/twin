package com.example.twin.domain

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.OrbSkin
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.usecase.StreakTracker
import com.example.twin.engine.InputMode
import com.example.twin.platform.games.MyRank
import com.example.twin.ui.screens.menu.NextGoalState
import com.example.twin.ui.screens.menu.RankHeroState
import com.example.twin.ui.screens.menu.StreakSnapshot
import com.example.twin.ui.screens.menu.buildMenuModules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `buildMenuModules handles new player, record, ranked, and stale cached rank states`() {
        val now = 1_797_000_000_000L
        val today = 20_800L

        // S3: New player (bestScore == 0) -> FirstRun hero, no streak strip, daily tip enabled
        val newPlayerState = buildMenuModules(
            profile = PlayerProfile(coins = 0, bestScore = 0),
            unlockedIds = CosmeticCatalog.starterIds,
            skins = CosmeticCatalog.orbs,
            myRank = null,
            signedIn = false,
            streak = StreakSnapshot(streakCount = 0, lastPlayDayEpoch = -1L, playedDaysMask = 0, todayEpochDay = today),
            now = now,
            dayOfYear = 14
        )
        assertTrue(newPlayerState.rankHero is RankHeroState.FirstRun)
        assertNull(newPlayerState.streak)
        assertEquals(14 % 6, newPlayerState.dailyTipIndex)

        // S2: Best 81, null rank, signed out -> Record hero with sign-in hint
        val recordState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            unlockedIds = CosmeticCatalog.starterIds,
            skins = CosmeticCatalog.orbs,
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

        // S1: Signed in + fresh rank
        val rival = RivalPromptInfo("Rahul", 87, 6, "Friends")
        val rankedState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            unlockedIds = CosmeticCatalog.starterIds,
            skins = CosmeticCatalog.orbs,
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

        // S1 stale cached rank (> 10 minutes old) adds updated-ago label
        val threeHoursMs = 3L * 60L * 60L * 1000L
        val staleState = buildMenuModules(
            profile = PlayerProfile(coins = 120, bestScore = 81),
            unlockedIds = CosmeticCatalog.starterIds,
            skins = CosmeticCatalog.orbs,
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
    fun `goal skin chooses cheapest locked with catalog tie-break, marks ready, clamps bar, and handles all unlocked`() {
        val now = 1_797_000_000_000L
        val today = 20_800L
        val streak = StreakSnapshot(todayEpochDay = today)

        val customSkins = listOf(
            OrbSkin("orb_a", "Expensive", 500, true, 0xFF111111, 0xFF222222),
            OrbSkin("orb_b", "Tie First", 200, true, 0xFF111111, 0xFF222222),
            OrbSkin("orb_c", "Tie Second", 200, true, 0xFF111111, 0xFF222222)
        )

        // Tie chooses first in catalog order
        val lockedState = buildMenuModules(
            profile = PlayerProfile(coins = 100, bestScore = 20),
            unlockedIds = emptySet(),
            skins = customSkins,
            myRank = null,
            signedIn = false,
            streak = streak,
            now = now
        )
        val goal = lockedState.nextGoal as NextGoalState.LockedOrb
        assertEquals("Tie First", goal.skinName)
        assertEquals(0.5f, goal.progress, 0.001f)
        assertFalse(goal.readyToUnlock)

        // Coins above price clamps progress to 1f and marks readyToUnlock
        val readyState = buildMenuModules(
            profile = PlayerProfile(coins = 999, bestScore = 20),
            unlockedIds = emptySet(),
            skins = customSkins,
            myRank = null,
            signedIn = false,
            streak = streak,
            now = now
        )
        val readyGoal = readyState.nextGoal as NextGoalState.LockedOrb
        assertEquals(1f, readyGoal.progress, 0.001f)
        assertTrue(readyGoal.readyToUnlock)

        // All unlocked
        val allUnlockedState = buildMenuModules(
            profile = PlayerProfile(coins = 999, bestScore = 20),
            unlockedIds = customSkins.map { it.id }.toSet(),
            skins = customSkins,
            myRank = null,
            signedIn = false,
            streak = streak,
            now = now
        )
        assertTrue(allUnlockedState.nextGoal is NextGoalState.AllUnlocked)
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
