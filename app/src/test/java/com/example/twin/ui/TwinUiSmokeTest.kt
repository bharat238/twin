package com.example.twin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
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
    fun `consent gate leads into app flow cleanly`() {
        composeRule.mainClock.autoAdvance = false
        // Advance past 850ms Splash screen
        repeat(30) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

        awaitTag("consent_non_personalised_button")
        composeRule.onNodeWithTag("consent_non_personalised_button")
            .assertIsDisplayed()
            .performClick()

        // Wait for DataStore write + Tutorial route (with active BoardCanvas frame loop)
        awaitTag("tutorial_skip_button")
        composeRule.onNodeWithTag("tutorial_skip_button")
            .assertIsDisplayed()
            .performClick()

        // Wait for Classic Ready overlay
        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button")
            .assertIsDisplayed()
    }
}
