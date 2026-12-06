package com.example.twin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
@Config(sdk = [36], qualifiers = "w320dp-h480dp")
class CompactQualifierUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            composeRule.mainClock.advanceTimeBy(80L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                repeat(4) {
                    composeRule.mainClock.advanceTimeBy(20L)
                    composeRule.mainClock.advanceTimeByFrame()
                }
                return
            }
            Thread.sleep(10)
        }
        throw AssertionError("Timed out waiting for tag '$tag'")
    }

    @Test
    fun `small 320x480 screen scrolls cleanly across howto, menu, and ready overlays`() {
        composeRule.mainClock.autoAdvance = false
        repeat(25) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performScrollTo().assertIsDisplayed().performClick()

        awaitTag("menu_play_button")
        composeRule.onNodeWithTag("menu_play_button").performScrollTo().assertIsDisplayed().performClick()

        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button").assertIsDisplayed()
    }
}
