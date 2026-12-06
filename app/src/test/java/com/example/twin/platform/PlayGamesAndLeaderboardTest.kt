package com.example.twin.platform

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.LeaderboardSpan
import com.example.twin.platform.games.ScorePlausibility
import com.example.twin.platform.games.SubmitResult
import kotlinx.coroutines.flow.first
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

    private lateinit var settingsStore: SettingsStore

    @Before
    fun setUp() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        settingsStore = SettingsStore(ctx)
        settingsStore.resetAll()
    }

    @After
    fun tearDown() = runBlocking {
        settingsStore.resetAll()
    }

    @Test
    fun `plausibility check rejects impossible scores and allows real runs`() {
        assertFalse(ScorePlausibility.isPlausible(0, 10_000L))
        assertFalse(ScorePlausibility.isPlausible(-5, 10_000L))
        // 500 points in 2 seconds is impossible
        assertFalse(ScorePlausibility.isPlausible(500, 2_000L))
        // 50 points in 10 seconds (< 300ms per point) is impossible
        assertFalse(ScorePlausibility.isPlausible(50, 10_000L))
        // 40 points in 35 seconds is completely normal (~1.14/sec)
        assertTrue(ScorePlausibility.isPlausible(40, 35_000L))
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
}
