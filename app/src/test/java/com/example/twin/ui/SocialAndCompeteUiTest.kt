package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.ui.screens.ChallengeScreen
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.ProfileScreen
import com.example.twin.ui.screens.SkinsScreen
import com.example.twin.ui.screens.SquadDetailScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocialAndCompeteUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 10_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(32L, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(48L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                pump(4)
                return
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for tag '$tag'")
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `profile screen validates nickname and creates player profile with friend code`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.deleteProfile() }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }
        awaitTag("profile_create_submit_button")

        composeRule.onNodeWithTag("profile_create_submit_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("profile_nickname_input").performTextInput("ab")
        pump()
        composeRule.onNodeWithTag("profile_nickname_error").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_create_submit_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("profile_nickname_input").performTextInput("dul")
        pump()
        composeRule.onNodeWithTag("profile_create_submit_button").assertIsEnabled()
        composeRule.onNodeWithTag("profile_create_submit_button").performClick()

        awaitTag("profile_friend_code_text")
        awaitTag("profile_local_notice")
        composeRule.onNodeWithTag("profile_friend_code_text").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_local_notice").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compete tabs render at 1_3x font scale for World, Friends, and Squads`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Rahul", "orb_classic", 70, 5)
            val sq = app.container.socialBackend.createSquad("Class 10B").getOrThrow()
            (app.container.socialBackend as FakeSocialBackend).seedSquadMemberCount(sq.squadId, 5)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    CompeteScreen(
                        container = app.container,
                        initialTab = 1,
                        onOpenProfile = {},
                        onOpenSquadDetail = {},
                        onOpenChallenge = {},
                        onBack = {}
                    )
                }
            }
        }
        awaitTag("friends_code_input")
        awaitTag("compete_challenges_section")

        composeRule.onNodeWithTag("friends_code_input").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_metric_toggle").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_challenges_section").performScrollTo().assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("SQUADS").performClick()
        awaitTag("squad_create_button")
        awaitTag("squads_list")

        composeRule.onNodeWithTag("squad_create_button").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("squads_list").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `menu shows avatar shortcut and closest friend rival prompt when rival ahead`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("PlayerOne", "orb_classic", 40, 2)
            val fake = app.container.socialBackend as FakeSocialBackend
            fake.seedTestPlayer(
                RawSocialPlayer("f_rahul", "Rahul", "orb_teal", "TW-RAHUL1", 65, "2026-W50", 65, 100L)
            )
            fake.addFriend("f_rahul")
            fake.loadFriendsLeaderboard(com.example.twin.domain.social.LeaderboardMetric.ALL_TIME, forceRefresh = true)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 100, bestScore = 40),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onOpenProfile = {},
                    onExitApp = {}
                )
            }
        }
        awaitTag("menu_rival_prompt")

        composeRule.onNodeWithTag("menu_profile_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_rival_prompt").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
    }

    @Test
    fun `challenge screen renders target score and share button`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        var chCode = ""
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Tester", "orb_classic", 55, 3)
            chCode = app.container.socialBackend.createChallenge(30).getOrThrow().code
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ChallengeScreen(
                    container = app.container,
                    challengeCode = chCode,
                    onStartGame = {},
                    onBack = {}
                )
            }
        }
        awaitTag("challenge_target_score")
        composeRule.onNodeWithTag("challenge_target_score").assertIsDisplayed()
        composeRule.onNodeWithTag("challenge_share_button").assertIsDisplayed()
    }

    @Test
    fun `squad detail screen renders reset countdown and play button`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        var sqId = ""
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Tester", "orb_classic", 55, 3)
            sqId = app.container.socialBackend.createSquad("Squad Alpha").getOrThrow().squadId
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SquadDetailScreen(
                    container = app.container,
                    squadId = sqId,
                    onPlay = {},
                    onBack = {}
                )
            }
        }
        awaitTag("squad_reset_countdown")
        composeRule.onNodeWithTag("squad_reset_countdown").assertIsDisplayed()
        composeRule.onNodeWithTag("squad_detail_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `skins screen shows rival slayer milestone card`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SkinsScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 0, bestScore = 55),
                    onBack = {}
                )
            }
        }
        awaitTag("skin_card_orb_rival_slayer")
        composeRule.onRoot().performTouchInput { swipeUp() }
        pump(10)
        composeRule.onNodeWithTag("skin_card_orb_rival_slayer").assertIsDisplayed()
    }
}
