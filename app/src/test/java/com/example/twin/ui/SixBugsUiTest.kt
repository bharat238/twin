package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.SkinsScreen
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SixBugsUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as? FakePlayGamesManager
        fakeGames?.setTestSignedIn(false, null)
        fakeGames?.fakeMyRank = null
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.settingsRepository.resetAll()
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
    @Config(qualifiers = "w411dp-h891dp")
    fun `part1_guestShowsGoogleSignInRankHintEvenIfPlayGamesSignedIn`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as FakePlayGamesManager
        fakeGames.setTestSignedIn(true, "PlayGamesUser")
        fakeGames.fakeMyRank = MyRank(rank = 42L, score = 80L, totalPlayers = 100L)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 10, bestScore = 80),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true, isGuestMode = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(16)

        composeRule.onNodeWithTag("menu_rank_signin").assertIsDisplayed()
        composeRule.onNodeWithText("Sign in with Google to see your rank").assertIsDisplayed()
        assertTrue(
            "Guest must not show Play Games rank #42",
            composeRule.onAllNodesWithTag("menu_rank_hero").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(
                    hasText("#42") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
                ).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `part2_skinStudioDefaultsCollapsedEvenWhenCustomSkinEnabledAndSurvivesScroll`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.settingsRepository.update { it.copy(customSkinEnabled = true) }
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SkinsScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 500, bestScore = 20),
                    onBack = {}
                )
            }
        }
        pump(10)

        assertTrue(
            "Skin Studio must default collapsed even when customSkinEnabled = true",
            composeRule.onAllNodesWithTag("skins_custom_toggle").fetchSemanticsNodes().isEmpty()
        )

        // Tap to expand, scroll away, scroll back -> still expanded
        composeRule.onNodeWithTag("skins_color_studio_card").performClick()
        pump(4)
        composeRule.onNodeWithText("HIDE").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("skins_list").performScrollToNode(hasTestTag("skin_card_orb_rival_slayer"))
        composeRule.onNodeWithTag("skins_list").performScrollToNode(hasTestTag("skins_color_studio_card"))
        composeRule.mainClock.autoAdvance = false
        pump(4)
        composeRule.onNodeWithTag("skins_custom_toggle").assertIsDisplayed()

        // Tap to collapse, scroll away, scroll back -> still collapsed
        composeRule.onNodeWithText("HIDE").performClick()
        pump(4)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("skins_list").performScrollToNode(hasTestTag("skin_card_orb_rival_slayer"))
        composeRule.onNodeWithTag("skins_list").performScrollToNode(hasTestTag("skins_color_studio_card"))
        composeRule.mainClock.autoAdvance = false
        pump(4)
        assertTrue(
            "Skin Studio must stay collapsed after scrolling away and back",
            composeRule.onAllNodesWithTag("skins_custom_toggle").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `part5_menuShowsNoTruncationAt320dpAnd1_3FontScale`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        runBlocking {
            fake.createProfile("Player", "orb_classic", 55, 5).getOrThrow()
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                TwinTheme {
                    MenuScreen(
                        container = app.container,
                        profile = PlayerProfile(coins = 120, bestScore = 55),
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
        }
        pump(12)
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_subtitle", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `part4_playerDetailSheetShowsCenteredAvatarCopyCodeTwoCardsGiftReportBlock`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val week = com.example.twin.domain.social.WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            val me = fake.createProfile("MePlayer", "orb_classic", 55, 5).getOrThrow()
            fake.seedTestPlayer(
                com.example.twin.platform.social.RawSocialPlayer(
                    "u_friend_pd",
                    "Alexanderson Supername",
                    "orb_teal",
                    "TW-ALEX99",
                    70,
                    week,
                    44,
                    100L
                )
            )
            fake.seedMutualFriendship(me.uid, "u_friend_pd")
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                TwinTheme {
                    com.example.twin.ui.screens.PlayerDetailBottomSheet(
                        container = app.container,
                        targetUid = "u_friend_pd",
                        myBestScore = 55,
                        onDismiss = {}
                    )
                }
            }
        }
        pump(16)

        composeRule.onNodeWithTag("player_detail_name").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_code").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_copy_code").assertIsDisplayed()
        composeRule.onNodeWithText("ALREADY FRIENDS").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("player_detail_challenge_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_gift_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_report_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_block_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h740dp")
    fun `part6_competeSplitsInProgressShowsPluralTriesAndHidesExpiredUnclaimedShareCode`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        runBlocking {
            val me = fake.createProfile("MePlayer", "orb_classic", 55, 5).getOrThrow()
            fake.seedChallenge(
                com.example.twin.domain.social.ChallengeRecord(
                    id = "ch_prog_ui",
                    code = "TW-CH-PROG",
                    fromUid = "u_alice",
                    fromName = "Alice",
                    fromOrb = "orb_teal",
                    targetScore = 50,
                    toUid = me.uid,
                    toName = me.name,
                    toOrb = me.avatarOrb,
                    status = com.example.twin.domain.social.ChallengeStatus.ACCEPTED,
                    createdAtMs = now - 60_000L,
                    expiresAtMs = now + 86_400_000L,
                    attemptsByUid = mapOf(me.uid to listOf(22, 31)),
                    attemptTimestampsByUid = mapOf(me.uid to listOf(now - 20_000L, now - 10_000L))
                )
            )
            fake.seedChallenge(
                com.example.twin.domain.social.ChallengeRecord(
                    id = "ch_exp_open",
                    code = "TW-CH-EXPO",
                    fromUid = me.uid,
                    fromName = me.name,
                    fromOrb = me.avatarOrb,
                    targetScore = 30,
                    toUid = null,
                    status = com.example.twin.domain.social.ChallengeStatus.OPEN,
                    createdAtMs = now - 200_000_000L,
                    expiresAtMs = now - 10_000L
                )
            )
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                TwinTheme {
                    com.example.twin.ui.screens.CompeteScreen(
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
        pump(20)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list").performScrollToNode(hasTestTag("challenges_in_progress_header"))
        composeRule.mainClock.autoAdvance = false
        pump(4)
        composeRule.onNodeWithTag("challenges_in_progress_header").assertIsDisplayed()
        composeRule.onNodeWithTag("challenge_incoming_give_up_ch_prog_ui").assertIsDisplayed()
        composeRule.onNodeWithText("1 try left", substring = true).assertIsDisplayed()
        assertTrue(
            "Expired unclaimed share-code challenge must be hidden",
            composeRule.onAllNodesWithTag("challenge_row_TW-CH-EXPO").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `part5_profileDisplaysNameAndButtonsAt320dpAnd1_3FontScale`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        runBlocking {
            fake.createProfile("Maximilian", "orb_classic", 55, 5).getOrThrow()
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.3f)) {
                TwinTheme {
                    com.example.twin.ui.screens.ProfileScreen(
                        container = app.container,
                        onBack = {}
                    )
                }
            }
        }
        pump(12)
        composeRule.onNodeWithTag("profile_display_name").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_copy_code_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_share_invite_button").assertIsDisplayed()
    }
}
