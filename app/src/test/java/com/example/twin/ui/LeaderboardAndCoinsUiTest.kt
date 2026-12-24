package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.repo.RunApplyResult
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.engine.Phase
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.games.RankRow
import com.example.twin.ui.game.GameOverOverlay
import com.example.twin.ui.game.GameUiState
import com.example.twin.ui.screens.LeaderboardsScreen
import com.example.twin.ui.theme.TwinTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class LeaderboardAndCoinsUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        GamesIds.testLeaderboardIdOverride = null
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as? FakePlayGamesManager
        fakeGames?.setTestSignedIn(false, null)
        fakeGames?.fakeMyRank = null
        fakeGames?.fakeTopRows = emptyList()
        fakeGames?.fakeAroundRows = emptyList()
        fakeGames?.simulateBoardFailure = false
        fakeGames?.simulateRankOffline = false
    }

    private fun pump(steps: Int = 8, stepMs: Long = 20L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun `signed out leaderboard shows sign in card without fake ranks`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as FakePlayGamesManager
        fakeGames.setTestSignedIn(false)
        GamesIds.testLeaderboardIdOverride = "CgkTestLeaderboardId"

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                LeaderboardsScreen(container = app.container, onBack = {})
            }
        }
        pump()

        composeRule.onNodeWithTag("lb_signin_button").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in to Play Games to get your world rank.").assertIsDisplayed()
        composeRule.onNodeWithTag("lb_rank_percent").assertDoesNotExist()
    }

    @Test
    fun `signed in leaderboard shows span in you card, initials rows, hides invalid pct, and shows retry on error`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as FakePlayGamesManager
        GamesIds.testLeaderboardIdOverride = "CgkTestLeaderboardId"
        fakeGames.setTestSignedIn(true, "Bharat Rao")
        // rank > totalPlayers -> Top % MUST stay hidden!
        fakeGames.fakeMyRank = MyRank(rank = 42L, score = 88L, totalPlayers = 10L)
        fakeGames.fakeTopRows = listOf(
            RankRow(rank = 1L, name = "Ada Lovelace", score = 250L, isMe = false),
            RankRow(rank = 2L, name = "Bharat Rao", score = 88L, isMe = true)
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                LeaderboardsScreen(container = app.container, onBack = {})
            }
        }
        composeRule.awaitText("#42 · All time", ignoreCase = true)
        composeRule.onNodeWithText("#42 · All time", ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithTag("lb_rank_percent").assertDoesNotExist()
        composeRule.onNodeWithText("AL").assertIsDisplayed()
        composeRule.onNodeWithText("Ada Lovelace").assertIsDisplayed()
        composeRule.onNodeWithText("Bharat Rao (You)").assertIsDisplayed()

        // Switch span to Weekly
        composeRule.onNodeWithText("Weekly", ignoreCase = true).performClick()
        composeRule.awaitText("#42 · Weekly", ignoreCase = true)
        composeRule.onNodeWithText("#42 · Weekly", ignoreCase = true).assertIsDisplayed()

        // Simulate board failure and click Retry
        fakeGames.simulateBoardFailure = true
        fakeGames.fakeTopRows = emptyList()
        composeRule.onNodeWithTag("lb_refresh_button").performClick()
        composeRule.awaitTag("lb_retry_button")
        composeRule.onNodeWithTag("lb_retry_button").assertIsDisplayed()
    }

    @Test
    fun `game over overlay shows exact coins from RunApplyResult and hides invalid rank percent`() {
        val awarded = ComputeCoins.coinsForRun(score = 40, isNewBest = false)
        val uiState = GameUiState(
            phase = Phase.DEAD,
            score = 40,
            bestScore = 100,
            showGameOverCard = true,
            buttonsUnlocked = true,
            runApplyResult = RunApplyResult(
                coinsAwarded = awarded,
                newBest = false,
                previousBest = 100
            ),
            worldRankAfterRun = MyRank(rank = 50L, score = 100L, totalPlayers = 20L)
        )

        composeRule.setContent {
            TwinTheme {
                GameOverOverlay(
                    uiState = uiState,
                    reducedMotion = true,
                    isAdFree = false,
                    onAgain = {},
                    onMenu = {},
                    onContinueAd = {}
                )
            }
        }

        composeRule.onNodeWithText("+53 Coins", ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithTag("gameover_rank_percent").assertDoesNotExist()
    }
}
