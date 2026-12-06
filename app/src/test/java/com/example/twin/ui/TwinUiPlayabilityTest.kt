package com.example.twin.ui

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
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
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class TwinUiPlayabilityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun resetSettings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
    }

    private fun pumpFrames(count: Int, stepMs: Long = 16L) {
        repeat(count) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 20_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            pumpFrames(1, 100L)
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                pumpFrames(3, 16L)
                return
            }
            Thread.sleep(10)
        }
        val tree = runCatching { composeRule.onRoot(useUnmergedTree = true).printToString() }.getOrElse { it.toString() }
        throw AssertionError("Timed out after ${timeoutMs}ms waiting for tag '$tag'. Tree:\n$tree")
    }

    @Test
    fun `menu play, ready drag-to-start, active simulation, pause resume, and death restart all work smoothly`() {
        composeRule.mainClock.autoAdvance = false
        pumpFrames(25, 40L)

        // 0. Dismiss first-launch How-To overlay via Skip
        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performClick()
        pumpFrames(6, 16L)
        assertTrue(
            "How-To overlay must dismiss on Skip",
            composeRule.onAllNodesWithTag("howto_overlay").fetchSemanticsNodes().isEmpty()
        )

        // 1. Menu Play -> ReadyOverlay
        awaitTag("menu_play_button")
        composeRule.onNodeWithTag("menu_play_button").performClick()

        // 2. ReadyOverlay -> Dragging anywhere on board starts immediately & simulation runs
        awaitTag("ready_start_button")
        pumpFrames(20, 16L)
        composeRule.onNodeWithTag("ready_start_button").assertIsDisplayed()

        composeRule.onNodeWithTag("game_board_canvas").performTouchInput {
            down(center)
            moveBy(Offset(140f, 0f))
            moveBy(Offset(-240f, 0f))
            up()
        }
        pumpFrames(10, 16L)

        assertTrue(
            "Dragging on Ready screen must start gameplay and show HUD score",
            composeRule.onAllNodesWithTag("hud_score").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            "Ready overlay must dismiss immediately when drag starts",
            composeRule.onAllNodesWithTag("ready_start_button").fetchSemanticsNodes().isEmpty()
        )

        // 3. Advance gameplay frames and verify bars spawn, fall, and either score increments or player dies
        var endedOrScored = false
        for (i in 0 until 400) {
            pumpFrames(1, 16L)
            if (composeRule.onAllNodesWithTag("gameover_again_button").fetchSemanticsNodes().isNotEmpty()) {
                endedOrScored = true
                break
            }
            if (composeRule.onAllNodesWithTag("pause_button").fetchSemanticsNodes().isEmpty()) {
                awaitTag("gameover_again_button")
                endedOrScored = true
                break
            }
            val scoreNodes = composeRule.onAllNodesWithTag("hud_score").fetchSemanticsNodes()
            val scoreText = scoreNodes.firstOrNull()?.config?.getOrNull(
                SemanticsProperties.Text
            )?.firstOrNull()?.text
            if (scoreText != null && scoreText != "0") {
                endedOrScored = true
                break
            }
        }
        assertTrue("Simulation appeared frozen", endedOrScored)

        if (composeRule.onAllNodesWithTag("gameover_again_button").fetchSemanticsNodes().isNotEmpty()) {
            pumpFrames(30, 20L)
            composeRule.onNodeWithTag("gameover_again_button").performClick()
            awaitTag("hud_score")
        } else if (composeRule.onAllNodesWithTag("pause_button").fetchSemanticsNodes().isEmpty()) {
            awaitTag("gameover_again_button")
            pumpFrames(30, 20L)
            composeRule.onNodeWithTag("gameover_again_button").performClick()
            awaitTag("hud_score")
        }

        // 4. Pause & Resume countdown -> PLAYING
        composeRule.onNodeWithTag("pause_button").performClick()
        awaitTag("pause_resume_button")
        composeRule.onNodeWithTag("pause_resume_button").performClick()

        awaitTag("countdown_text")
        var countdownCleared = false
        for (i in 0 until 200) {
            pumpFrames(1, 16L)
            if (composeRule.onAllNodesWithTag("countdown_text").fetchSemanticsNodes().isEmpty()) {
                countdownCleared = true
                break
            }
        }
        assertTrue("Countdown must clear back into active PLAYING", countdownCleared)
        composeRule.onNodeWithTag("pause_button").assertIsDisplayed()

        // 5. Pause -> Quit to Menu -> verify How-To does NOT reappear -> Play via Start button -> Die -> Play Again
        composeRule.onNodeWithTag("pause_button").performClick()
        awaitTag("pause_menu_button")
        composeRule.onNodeWithTag("pause_menu_button").performClick()
        pumpFrames(6, 16L)
        composeRule.onNodeWithText("Confirm", ignoreCase = true).performClick()

        awaitTag("menu_play_button")
        assertTrue(
            "How-To overlay must NOT reappear after being skipped",
            composeRule.onAllNodesWithTag("howto_overlay").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("menu_play_button").performClick()
        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button").performClick()
        awaitTag("hud_score")
        composeRule.onNodeWithTag("hud_score").assertTextContains("0")

        composeRule.onNodeWithTag("game_board_canvas").performTouchInput {
            down(Offset(width * 0.02f, height * 0.65f))
            up()
        }
        for (i in 0 until 320) {
            pumpFrames(1, 25L)
            if (composeRule.onAllNodesWithTag("gameover_again_button").fetchSemanticsNodes().isNotEmpty()) {
                break
            }
        }
        awaitTag("gameover_again_button")
        pumpFrames(25, 25L)
        composeRule.onNodeWithTag("gameover_again_button").performClick()
        awaitTag("hud_score")
        composeRule.onNodeWithTag("hud_score").assertTextContains("0")
    }
}
