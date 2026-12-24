package com.example.twin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
import com.example.twin.domain.model.RunSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class SkinsGridAndEconomyTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
        app.container.twinRepository.resetLocalProgress()
    }

    private fun hasText(text: String): Boolean =
        composeRule.onAllNodesWithText(text, substring = true, ignoreCase = true)
            .fetchSemanticsNodes().isNotEmpty()

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        composeRule.awaitTag(tag, timeoutMs = timeoutMs, stepMs = 80L, settleFrames = 4)
    }

    private fun awaitGone(tag: String, timeoutMs: Long = 10_000L) {
        composeRule.awaitTagGone(tag, timeoutMs = timeoutMs, stepMs = 40L, settleFrames = 0)
    }

    @Test
    fun `skins grid shows shortfall when locked and buys plus equips atomically when affordable`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        repeat(25) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

        awaitTag("account_entry_guest_button")
        composeRule.onNodeWithTag("account_entry_guest_button").performClick()

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performClick()
        awaitGone("howto_overlay")

        awaitTag("menu_skins_button")
        composeRule.onNodeWithTag("menu_skins_button").performClick()

        awaitTag("skin_card_orb_teal")
        // With 0 coins, tapping Teal & Rose (150 coins) shows shortfall banner
        composeRule.onNodeWithTag("skin_card_orb_teal").performClick()
        awaitTag("skins_shortfall_banner")
        composeRule.onNodeWithTag("skins_shortfall_banner").assertIsDisplayed()

        // Award automatic end-of-run coins (score 100 new best = 183 + 25 = 208 coins)
        runBlocking {
            app.container.twinRepository.applyRunSummary(
                RunSummary(
                    runId = "skins-test-run",
                    seed = 7,
                    score = 100,
                    passes = 100,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 45_000L,
                    continued = false,
                    deathLane = 0,
                    deathX = 10.0,
                    requiredSlewAtDeath = 0.2,
                    timestampUtcMs = 1_796_136_800_000L
                )
            )
        }
        composeRule.awaitCondition(
            message = "Expected coin balance 208 to appear on Skins screen",
            timeoutMs = 10_000L,
            stepMs = 32L,
            sleepMs = 15L
        ) { hasText("208") }

        composeRule.onNodeWithTag("skins_list")
            .performScrollToNode(hasTestTag("skin_card_orb_teal"))
        composeRule.onNodeWithTag("skin_card_orb_teal").performClick()
        composeRule.awaitText("Confirm", ignoreCase = true)
        composeRule.onNodeWithText("Confirm", ignoreCase = true).performClick()

        var profile = runBlocking { app.container.twinRepository.observeProfile().first() }
        composeRule.awaitCondition(
            message = "Expected orb_teal purchase and equip to persist",
            timeoutMs = 10_000L,
            stepMs = 32L,
            sleepMs = 15L
        ) {
            profile = runBlocking { app.container.twinRepository.observeProfile().first() }
            profile.equippedOrbId == "orb_teal"
        }

        assertEquals("orb_teal", profile.equippedOrbId)
        assertEquals(208 - 150, profile.coins)
    }
}
