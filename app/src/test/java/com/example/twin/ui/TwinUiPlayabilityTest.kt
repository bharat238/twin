package com.example.twin.ui

import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
    fun `tutorial drag, ready drag-to-start, active simulation, pause resume, and menu play classic all work smoothly`() {
        composeRule.mainClock.autoAdvance = false
        pumpFrames(30, 40L)

        // 1. Consent gate
        awaitTag("consent_non_personalised_button")
        composeRule.onNodeWithTag("consent_non_personalised_button").performClick()

        // 2. Tutorial loads & dragging across >70% width advances Tutorial Step 1 -> Step 2!
        awaitTag("tutorial_skip_button")
        composeRule.onNodeWithTag("game_board_canvas").performTouchInput {
            down(Offset(width * 0.1f, height * 0.65f))
        }
        pumpFrames(15, 16L) // ~240ms at left edge so orb tracks to u=0.1
        composeRule.onNodeWithTag("game_board_canvas").performTouchInput {
            moveTo(Offset(width * 0.9f, height * 0.65f))
        }
        pumpFrames(15, 16L) // ~240ms at right edge so orb tracks to u=0.9
        composeRule.onNodeWithTag("game_board_canvas").performTouchInput {
            up()
        }
        pumpFrames(5, 16L)
        assertTrue(
            "Expected Tutorial step 1 drag to advance to step 2 (2/3)",
            composeRule.onAllNodesWithText("2/3", substring = true).fetchSemanticsNodes().isNotEmpty()
        )

        // Skip tutorial to Classic
        composeRule.onNodeWithTag("tutorial_skip_button").performClick()

        // 3. Classic ReadyOverlay appears -> Dragging anywhere on board starts immediately & simulation runs!
        awaitTag("ready_start_button")
        pumpFrames(20, 16L) // Allow 220ms NavHost fadeOut of Tutorial screen to complete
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

        // 4. Advance gameplay frames and verify bars spawn, fall, and either score increments or player dies (not frozen!)
        var endedOrScored = false
        for (i in 0 until 400) {
            pumpFrames(1, 16L)
            if (composeRule.onAllNodesWithTag("gameover_again_button").fetchSemanticsNodes().isNotEmpty()) {
                endedOrScored = true
                break
            }
            if (composeRule.onAllNodesWithTag("pause_button").fetchSemanticsNodes().isEmpty()) {
                // Entered Phase.DEAD; await Game Over card cleanly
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
        assertTrue(
            "Simulation appeared frozen: after >6s of active frames neither score increased nor collision ended run",
            endedOrScored
        )

        // 5. If Dead (or dying), replay via Play Again -> immediately test Pause & Resume countdown -> PLAYING
        if (composeRule.onAllNodesWithTag("gameover_again_button").fetchSemanticsNodes().isNotEmpty()) {
            pumpFrames(30, 20L) // Wait for Game Over button unlock (350ms)
            composeRule.onNodeWithTag("gameover_again_button").performClick()
            awaitTag("hud_score")
        } else if (composeRule.onAllNodesWithTag("pause_button").fetchSemanticsNodes().isEmpty()) {
            awaitTag("gameover_again_button")
            pumpFrames(30, 20L)
            composeRule.onNodeWithTag("gameover_again_button").performClick()
            awaitTag("hud_score")
        }

        // Now in PLAYING: pause and resume immediately
        composeRule.onNodeWithTag("pause_button").performClick()
        awaitTag("pause_resume_button")
        composeRule.onNodeWithTag("pause_resume_button").performClick()

        // Countdown appears and completes back to active PLAYING without pause overlay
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

        // 6. Pause -> Quit to Menu -> Play Classic via Start button
        composeRule.onNodeWithTag("pause_button").performClick()
        awaitTag("pause_menu_button")
        composeRule.onNodeWithTag("pause_menu_button").performClick()
        pumpFrames(6, 16L)
        composeRule.onNodeWithText("Confirm", ignoreCase = true).performClick()

        awaitTag("menu_play_classic_button")
        composeRule.onNodeWithTag("menu_play_classic_button").performClick()
        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button").performClick()
        awaitTag("hud_score")
        composeRule.onNodeWithTag("hud_score").assertTextContains("0")

        // 7. Steer to far edge (u -> 0.0, outside minimum/maximum gap range) so Bar 1 deterministically triggers Game Over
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
        pumpFrames(25, 25L) // Wait for 350ms button unlock
        composeRule.onNodeWithTag("gameover_again_button").performClick()
        awaitTag("hud_score")
        composeRule.onNodeWithTag("hud_score").assertTextContains("0")
    }
}
