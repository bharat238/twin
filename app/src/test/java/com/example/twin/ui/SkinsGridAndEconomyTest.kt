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
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(40L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(80L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                repeat(6) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                        .idleFor(20L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    composeRule.mainClock.advanceTimeBy(20L)
                    composeRule.mainClock.advanceTimeByFrame()
                }
                return
            }
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for tag '$tag'")
    }

    private fun awaitGone(tag: String, timeoutMs: Long = 10_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(40L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) {
                return
            }
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for tag '$tag' to disappear")
    }

    @Test
    fun `skins grid shows shortfall when locked and buys plus equips atomically when affordable`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        repeat(25) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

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
        val coinsDeadline = System.currentTimeMillis() + 3_000L
        while (!hasText("208") && System.currentTimeMillis() < coinsDeadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeBy(32L)
            composeRule.mainClock.advanceTimeByFrame()
            Thread.sleep(15)
        }

        composeRule.onNodeWithTag("skins_list")
            .performScrollToNode(hasTestTag("skin_card_orb_teal"))
        composeRule.onNodeWithTag("skin_card_orb_teal").performClick()
        repeat(4) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeByFrame()
        }
        composeRule.onNodeWithText("Confirm", ignoreCase = true).performClick()

        val deadline = System.currentTimeMillis() + 3_000L
        var profile = runBlocking { app.container.twinRepository.observeProfile().first() }
        while (profile.equippedOrbId != "orb_teal" && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeRule.mainClock.advanceTimeBy(32L)
            composeRule.mainClock.advanceTimeByFrame()
            Thread.sleep(20)
            profile = runBlocking { app.container.twinRepository.observeProfile().first() }
        }

        assertEquals("orb_teal", profile.equippedOrbId)
        assertEquals(208 - 150, profile.coins)
    }
}
