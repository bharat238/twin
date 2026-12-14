package com.example.twin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class TwinUiSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun resetSettings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            composeRule.mainClock.advanceTimeBy(80L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                repeat(10) {
                    composeRule.mainClock.advanceTimeBy(32L)
                    composeRule.mainClock.advanceTimeByFrame()
                }
                return
            }
            Thread.sleep(10)
        }
        throw AssertionError("Timed out after ${timeoutMs}ms waiting for tag '$tag'")
    }

    @Test
    fun `first launch shows 3-card howto overlay once, then menu play opens ready board`() {
        composeRule.mainClock.autoAdvance = false
        repeat(25) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

        // First launch must present the 3-card How-To overlay
        awaitTag("howto_overlay")
        composeRule.onNodeWithTag("howto_next_button").assertIsDisplayed().performClick()
        repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("howto_next_button").assertIsDisplayed().performClick()
        repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("howto_got_it_button").assertIsDisplayed().performClick()

        // Overlay must dismiss once DataStore write completes on IO
        val dismissStart = System.currentTimeMillis()
        while (composeRule.onAllNodesWithTag("howto_overlay").fetchSemanticsNodes().isNotEmpty() &&
            System.currentTimeMillis() - dismissStart < 5_000L
        ) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(32L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
            Thread.sleep(10)
        }
        org.junit.Assert.assertTrue(
            "How-To overlay must stay dismissed after Got it",
            composeRule.onAllNodesWithTag("howto_overlay").fetchSemanticsNodes().isEmpty()
        )

        awaitTag("menu_play_button")
        composeRule.onNodeWithTag("menu_play_button")
            .assertIsDisplayed()
            .performClick()

        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button")
            .assertIsDisplayed()
    }
}
