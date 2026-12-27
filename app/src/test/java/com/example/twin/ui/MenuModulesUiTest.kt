package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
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
        runBlocking {
            val fakeSocial = app.container.socialBackend as? FakeSocialBackend
            fakeSocial?.removeTestPlayer("u_rank_top_1")
            fakeSocial?.removeTestPlayer("u_rank_top_2")
            app.container.socialBackend.deleteProfile()
        }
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
    fun `compact 360x640 at 1_3x font scale keeps PLAY centered within 8 percent and shows RankHero and ChallengeFriendCard`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeSocial = app.container.socialBackend as FakeSocialBackend
        val week = WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            fakeSocial.signInOrLinkWithGoogle("fake_id_token_menu_test").getOrThrow()
            fakeSocial.createProfile("Player", "orb_classic", 81, 5).getOrThrow()
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_1", "TopOne", "orb_teal", "TW-TOP001", 120, week, 120, 100L))
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_2", "TopTwo", "orb_teal", "TW-TOP002", 100, week, 100, 100L))
        }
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
        pump(20)

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithText("#3").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_send").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_skins_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("menu_goal_strip").fetchSemanticsNodes().isEmpty())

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
    fun `short 360x560 hides streak strip first while keeping RankHero, ChallengeFriendCard, and PLAY visible`() {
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

        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `very short 320x480 hides streak and RankHero while keeping PLAY visible`() {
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

        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("menu_rank_hero").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `new player sees First Run, Daily Tip, and locked ChallengeFriendCard without streak chip, PLAY centered within 8 percent`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.createProfile("Starter", "orb_classic", 0, 0) }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 0, bestScore = 0),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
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

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithText("Score 10 to enter the ranking").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_daily_tip").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())

        // Verify PLAY remains within 8% of vertical center on 411x891
        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val rootHeight = (rootBounds.bottom - rootBounds.top).value
        val driftFraction = abs(((playBounds.top + playBounds.bottom) / 2f).value - ((rootBounds.top + rootBounds.bottom) / 2f).value) / rootHeight
        assertTrue("PLAY drift $driftFraction exceeded 8%", driftFraction <= 0.08f)

        // Clicking locked Challenge card triggers explanation snackbar
        composeRule.onNodeWithTag("menu_challenge_card").performClick()
        composeRule.awaitText("Reach a score of 10 first")
        composeRule.onNodeWithText("Reach a score of 10 first").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `signed out record holder sees sign-in hint, ChallengeFriendCard, and compete badge caps at 9+`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()
        val week = WeekClock.weekId(System.currentTimeMillis())
        val fake = app.container.socialBackend as FakeSocialBackend
        runBlocking {
            fake.createProfile("PlayerMe", "orb_classic", 81, 5).getOrThrow()
            for (i in 1..10) {
                val uid = "req_$i"
                fake.seedTestPlayer(RawSocialPlayer(uid, "Player$i", "orb_teal", "TW-REQ23%d%d".format(i / 10 + 2, (i % 8) + 2), 50, week, 50, 100L + i))
                fake.seedIncomingFriendRequest(uid, FriendRequestSource.CODE, createdAtMs = 1000L + i)
            }
            fake.loadFriendRequests(forceRefresh = true).getOrThrow()
        }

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
                    onOpenSkins = {},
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
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_compete_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_compete_badge").assertTextEquals("9+")
    }
}
