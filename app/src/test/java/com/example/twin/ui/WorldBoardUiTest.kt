package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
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
class WorldBoardUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun app() = ApplicationProvider.getApplicationContext<TwinApplication>()

    @After
    fun tearDown() {
        val fake = app().container.socialBackend as? FakeSocialBackend
        fake?.simulateNetworkError = false
    }

    private fun waitForTag(tag: String, maxSteps: Int = 25) {
        repeat(maxSteps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(40L, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
                return
            }
        }
    }

    @Test
    fun worldTab_showsRowsFiltersByCountryAndOpensPlayerDetailSheet() {
        val container = app().container
        val fake = container.socialBackend as FakeSocialBackend
        val peer = FakeSocialBackend(InMemorySocialStore(), world = fake.world)
        val usPeer = FakeSocialBackend(InMemorySocialStore(), world = fake.world)

        runBlocking {
            fake.createProfile("MeHero", "orb_classic", localBestScore = 65, lifetimeRuns = 3, country = "IN", discoverable = true).getOrThrow()
            peer.createProfile("IndAce", "orb_classic", localBestScore = 90, lifetimeRuns = 3, country = "IN", discoverable = true).getOrThrow()
            usPeer.createProfile("UsAce", "orb_classic", localBestScore = 120, lifetimeRuns = 3, country = "US", discoverable = true).getOrThrow()
        }
        val peerUid = peer.profile.value!!.uid
        val usUid = usPeer.profile.value!!.uid

        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = container,
                    initialTab = 0,
                    onBack = {},
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onStartChallengeRun = {}
                )
            }
        }

        waitForTag("world_row_$peerUid")
        composeRule.onNodeWithTag("world_my_rank_card").assertIsDisplayed()
        composeRule.onNodeWithTag("world_row_$usUid").assertIsDisplayed()
        composeRule.onNodeWithTag("world_row_$peerUid").assertIsDisplayed()

        // Switch scope to Country ("IN") -> US player disappears
        composeRule.onNode(
            hasText("${com.example.twin.domain.social.CountryUtils.flagEmoji("IN")} IN") and
                hasAnyAncestor(hasTestTag("world_scope_selector"))
        ).performClick()
        var remainingSteps = 25
        while (remainingSteps > 0 && composeRule.onAllNodesWithTag("world_row_$usUid", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(40L, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
            remainingSteps--
        }
        assert(composeRule.onAllNodesWithTag("world_row_$usUid", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        waitForTag("world_row_$peerUid")

        // Tap peer row -> PlayerDetailBottomSheet opens
        composeRule.onNodeWithTag("world_row_$peerUid").performClick()
        waitForTag("player_detail_name")
        composeRule.onNodeWithTag("player_detail_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_name").assertIsDisplayed()
    }

    @Test
    fun worldTab_showsHiddenNoticeWhenWorldBoardHiddenAndRetryWhenOffline() {
        val container = app().container
        val fake = container.socialBackend as FakeSocialBackend
        runBlocking {
            fake.createProfile(
                "Stealth",
                "orb_classic",
                localBestScore = 40,
                lifetimeRuns = 2,
                country = "IN",
                discoverable = true,
                showOnWorldBoard = false
            ).getOrThrow()
        }

        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = container,
                    initialTab = 0,
                    onBack = {},
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onStartChallengeRun = {}
                )
            }
        }

        waitForTag("world_hidden_banner")
        composeRule.onNodeWithTag("world_hidden_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("world_empty_card").assertIsDisplayed()

        // Force offline on empty cache for weekly scope -> error card + retry
        fake.simulateNetworkError = true
        composeRule.onNode(
            hasText("This Week", ignoreCase = true) and
                hasAnyAncestor(hasTestTag("world_metric_selector"))
        ).performClick()
        waitForTag("world_error_card")
        composeRule.onNodeWithTag("world_retry_button").assertIsDisplayed()
    }

    @Test
    fun worldTab_showsTruthfulExactRankOutsideTop50() {
        val container = app().container
        val fake = container.socialBackend as FakeSocialBackend
        val week = com.example.twin.domain.social.WeekClock.weekId()
        runBlocking {
            fake.createProfile(
                "Climber55",
                "orb_classic",
                localBestScore = 145,
                lifetimeRuns = 3,
                country = "IN",
                discoverable = false,
                showOnWorldBoard = true
            ).getOrThrow()
        }
        (1..54).forEach { idx ->
            fake.world.usersByUid["top_u$idx"] = com.example.twin.platform.social.RawSocialPlayer(
                uid = "top_u$idx",
                name = "Top$idx",
                avatarOrb = "orb_classic",
                friendCode = "TW-${idx.toString().padStart(6, '0')}",
                best = 200 - idx,
                weekId = week,
                weekBest = 200 - idx,
                bestAtMs = 1_700_000_000_000L,
                discoverable = false,
                showOnWorldBoard = true,
                country = "IN"
            )
        }

        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = container,
                    initialTab = 0,
                    onBack = {},
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onStartChallengeRun = {}
                )
            }
        }

        waitForTag("world_outside_top50_card")
        composeRule.onNodeWithTag("world_outside_top50_card").assertIsDisplayed()
        composeRule.onNodeWithTag("world_exact_rank_text").assertIsDisplayed()
        composeRule.onNode(hasText("#55 of 55", substring = true), useUnmergedTree = true).assertIsDisplayed()
    }
}
