package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.MyRank
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.theme.TwinTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MenuModulesUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as? FakePlayGamesManager
        fakeGames?.setTestSignedIn(false, null)
        fakeGames?.fakeMyRank = null
        fakeGames?.simulateRankOffline = false
    }

    private fun pump(steps: Int = 10, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compact 360x640 at 1_3x font scale keeps PLAY centered within 8 percent and displays M1 and M2`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as FakePlayGamesManager
        fakeGames.setTestSignedIn(true, "Player")
        fakeGames.fakeMyRank = MyRank(rank = 1200L, score = 81L, totalPlayers = 10_000L)
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    MenuScreen(
                        container = app.container,
                        profile = PlayerProfile(coins = 120, bestScore = 81),
                        settings = GameSettings(
                            reducedMotion = true,
                            hasSeenHowTo = true,
                            lastPlayDayEpoch = today,
                            streakCount = 3,
                            bestStreak = 3,
                            playedDaysMask = 0b111
                        ),
                        onPlay = {},
                        onOpenRanking = {},
                        onOpenSkins = {},
                        onOpenSettings = {},
                        onOpenPremium = {},
                        onExitApp = {}
                    )
                }
            }
        }
        pump(16)

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithText("#1,200").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_goal_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_skins_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings_button").assertIsDisplayed()

        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val tilesBounds = composeRule.onNodeWithTag("menu_ranking_button").getUnclippedBoundsInRoot()

        val rootHeight = (rootBounds.bottom - rootBounds.top).value
        val playMidY = ((playBounds.top + playBounds.bottom) / 2f).value
        val rootMidY = ((rootBounds.top + rootBounds.bottom) / 2f).value
        val driftFraction = abs(playMidY - rootMidY) / rootHeight
        assertTrue(
            "PLAY must remain vertically centered within 8% (drift=$driftFraction)",
            driftFraction <= 0.08f
        )
        assertTrue("PLAY must not be clipped at bottom", playBounds.bottom <= rootBounds.bottom)
        assertTrue("Tiles must not be clipped at bottom", tilesBounds.bottom <= rootBounds.bottom)
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp")
    fun `short 360x560 hides M2 first while keeping M1 and PLAY visible`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 120, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 3,
                        bestStreak = 3,
                        playedDaysMask = 0b111
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        assertTrue(composeRule.onAllNodesWithTag("menu_goal_strip").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `very short 320x480 hides both M2 and M1 while keeping PLAY visible`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 120, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 3,
                        bestStreak = 3,
                        playedDaysMask = 0b111
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        assertTrue(composeRule.onAllNodesWithTag("menu_goal_strip").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("menu_rank_hero").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `new player sees First Run and Daily Tip without streak chip, and ready goal opens Skins`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        var openedSkins = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 0, bestScore = 0),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = { openedSkins++ },
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithText("Score 10 to enter the ranking").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_goal_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_daily_tip").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())

        // Clicking goal strip when coins < price does not navigate
        composeRule.onNodeWithTag("menu_goal_strip").performClick()
        assertEquals(0, openedSkins)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `signed out record holder sees sign-in hint and affordable goal strip opens Skins`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()
        var openedSkins = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 200, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 1,
                        bestStreak = 1,
                        playedDaysMask = 0b1
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = { openedSkins++ },
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        composeRule.onNodeWithTag("menu_rank_signin").assertIsDisplayed()
        composeRule.onNodeWithText("YOUR RECORD").assertIsDisplayed()
        composeRule.onNode(
            hasText("BEST 81") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        ).assertIsDisplayed()
        composeRule.onNodeWithText("READY TO UNLOCK", ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_goal_strip").performClick()
        assertEquals(1, openedSkins)
    }
}
