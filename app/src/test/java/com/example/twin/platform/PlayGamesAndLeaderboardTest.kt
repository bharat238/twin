package com.example.twin.platform

import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.InputMode
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.LeaderboardSpan
import com.example.twin.platform.games.ScorePlausibility
import com.example.twin.platform.games.SubmitResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayGamesAndLeaderboardTest {

    private class InMemorySettingsRepository : SettingsRepository {
        private val state = MutableStateFlow(GameSettings())
        override val settings: Flow<GameSettings> = state
        override suspend fun update(transform: (GameSettings) -> GameSettings) {
            state.update(transform)
        }
        override suspend fun setInputMode(mode: InputMode) = update { it.copy(inputMode = mode) }
        override suspend fun markHowToSeen() = update { it.copy(hasSeenHowTo = true) }
        override suspend fun incrementSessionCount() = update { it.copy(sessionCount = it.sessionCount + 1) }
        override suspend fun resetAll() { state.value = GameSettings() }
    }

    private lateinit var settingsStore: InMemorySettingsRepository

    @Before
    fun setUp() {
        settingsStore = InMemorySettingsRepository()
    }

    @After
    fun tearDown() = Unit

    @Test
    fun `plausibility check rejects impossible scores and allows real runs`() {
        assertFalse(ScorePlausibility.isPlausible(0, 10_000L))
        assertFalse(ScorePlausibility.isPlausible(-5, 10_000L))
        // Scores above SCORE_CAP (1000) are rejected
        assertFalse(ScorePlausibility.isPlausible(1001, 500_000L))
        // Runs longer than 4 hours are rejected
        assertFalse(ScorePlausibility.isPlausible(1000, 14_400_001L))
        // 500 points in 2 seconds is impossible
        assertFalse(ScorePlausibility.isPlausible(500, 2_000L))
        // 50 points in 10 seconds (< 300ms per point) is impossible
        assertFalse(ScorePlausibility.isPlausible(50, 10_000L))
        // 40 points in 35 seconds is completely normal (~1.14/sec)
        assertTrue(ScorePlausibility.isPlausible(40, 35_000L))
        // Mastery cap 1000 in 6 minutes is plausible
        assertTrue(ScorePlausibility.isPlausible(1000, 360_000L))
    }

    @Test
    fun `offline scores queue max pending best and flush on sign in`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = false, settingsRepository = settingsStore)

        // Signed out submit queues score cleanly
        val r1 = manager.submitScore(activity = null, score = 25, durationMs = 25_000L)
        assertEquals(SubmitResult.SKIPPED_NOT_SIGNED_IN, r1)
        assertEquals(25, settingsStore.settings.first().pendingLeaderboardScore)

        // Higher score supersedes lower pending score
        val r2 = manager.submitScore(activity = null, score = 48, durationMs = 45_000L)
        assertEquals(SubmitResult.SKIPPED_NOT_SIGNED_IN, r2)
        assertEquals(48, settingsStore.settings.first().pendingLeaderboardScore)

        // Lower score does NOT overwrite higher pending score
        manager.submitScore(activity = null, score = 12, durationMs = 15_000L)
        assertEquals(48, settingsStore.settings.first().pendingLeaderboardScore)

        // Sign-in flushes pending score and clears queue
        manager.shouldSucceedSignIn = true
        assertTrue(manager.signInInteractive(activity = null))
        assertEquals(listOf(48), manager.submittedScores)
        val after = settingsStore.settings.first()
        assertEquals(0, after.pendingLeaderboardScore)
        assertEquals(48, after.lastSubmittedBestScore)
    }

    @Test
    fun `signed out manager degrades safely with empty leaderboard lists`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = false, settingsRepository = settingsStore)
        assertTrue(manager.loadTop(null, LeaderboardSpan.ALL_TIME, 25).isEmpty())
        assertTrue(manager.loadAroundMe(null, LeaderboardSpan.WEEKLY, 11).isEmpty())
        assertNull(manager.loadMyRank(null, LeaderboardSpan.DAILY))
        assertFalse(GamesIds.isConfigured("REPLACE_WITH_LEADERBOARD_ID"))
        assertTrue(GamesIds.isConfigured("CgkI123456EAIQAA"))
    }

    @Test
    fun `rank math computes top percent across edge cases and hides unknown or exceeded totals`() {
        assertEquals(1, com.example.twin.platform.games.RankMath.topPercent(1L, 1L))
        assertEquals(8, com.example.twin.platform.games.RankMath.topPercent(4213L, 58120L))
        assertEquals(100, com.example.twin.platform.games.RankMath.topPercent(58120L, 58120L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(15L, 10L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(0L, 100L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(-1L, 100L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(5L, 0L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(5L, -1L))
        assertNull(com.example.twin.platform.games.RankMath.topPercent(5L, null))
    }

    @Test
    fun `syncLocalBestAndLoadRank submits mismatched higher local best and refreshes rank`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = true, settingsRepository = settingsStore)
        manager.fakeMyRank = com.example.twin.platform.games.MyRank(rank = 120L, score = 40L, totalPlayers = 1000L)

        val resolved = manager.syncLocalBestAndLoadRank(activity = null, localBestScore = 88)

        assertEquals(listOf(88), manager.submittedScores)
        assertEquals(120L, resolved?.rank)
        assertFalse(manager.rankUpdating.value)
        assertFalse(manager.rankOffline.value)
    }

    @Test
    fun `offline rank and board failure retain last known rank and flag offline retry`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = true, settingsRepository = settingsStore)
        val cached = com.example.twin.platform.games.MyRank(rank = 42L, score = 95L, totalPlayers = 500L)
        manager.fakeMyRank = cached
        assertEquals(cached, manager.loadMyRank(null, LeaderboardSpan.ALL_TIME))

        manager.simulateRankOffline = true
        val offlineRank = manager.loadMyRank(null, LeaderboardSpan.ALL_TIME)
        assertEquals(cached, offlineRank)
        assertTrue(manager.rankOffline.value)

        manager.simulateBoardFailure = true
        assertTrue(manager.loadTop(null, LeaderboardSpan.ALL_TIME, 25).isEmpty())
        assertTrue(manager.boardLoadFailed.value)

        manager.simulateBoardFailure = false
        manager.fakeTopRows = listOf(com.example.twin.platform.games.RankRow(1L, "Ada", 250L, false))
        assertEquals(1, manager.loadTop(null, LeaderboardSpan.ALL_TIME, 25).size)
        assertFalse(manager.boardLoadFailed.value)
    }

    @Test
    fun `tampered pending score with short duration is rejected and cleared on flush`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = true, settingsRepository = settingsStore)
        settingsStore.update {
            it.copy(pendingLeaderboardScore = 9999, pendingLeaderboardDurationMs = 2_000L)
        }

        val result = manager.flushPendingScore(activity = null)

        assertEquals(SubmitResult.REJECTED_IMPLAUSIBLE, result)
        assertTrue(manager.submittedScores.isEmpty())
        val after = settingsStore.settings.first()
        assertEquals(0, after.pendingLeaderboardScore)
        assertEquals(0L, after.pendingLeaderboardDurationMs)
    }

    @Test
    fun `legacy pending without duration drops above 25 and keeps 25 or below`() = runBlocking {
        val manager = FakePlayGamesManager(initialSignedIn = true, settingsRepository = settingsStore)

        settingsStore.update {
            it.copy(pendingLeaderboardScore = 80, pendingLeaderboardDurationMs = 0L)
        }
        val highResult = manager.flushPendingScore(activity = null)
        assertEquals(SubmitResult.REJECTED_IMPLAUSIBLE, highResult)
        assertEquals(0, settingsStore.settings.first().pendingLeaderboardScore)

        settingsStore.update {
            it.copy(pendingLeaderboardScore = 18, pendingLeaderboardDurationMs = 0L)
        }
        val lowResult = manager.flushPendingScore(activity = null)
        assertEquals(SubmitResult.SUBMITTED, lowResult)
        assertEquals(listOf(18), manager.submittedScores)
        assertEquals(0, settingsStore.settings.first().pendingLeaderboardScore)
    }
}
