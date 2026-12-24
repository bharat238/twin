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
        composeRule.awaitTag(tag, timeoutMs = timeoutMs, stepMs = 80L, settleFrames = 4)
    }

    @Test
    fun `first launch shows 3-card howto overlay once, then menu play opens ready board`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        // First launch shows Account Entry card (Google / Guest) right after splash
        awaitTag("account_entry_guest_button")
        composeRule.onNodeWithTag("account_entry_guest_button").assertIsDisplayed().performClick()

        // Then the 3-card How-To overlay appears once
        awaitTag("howto_overlay")
        composeRule.onNodeWithTag("howto_next_button").assertIsDisplayed().performClick()
        composeRule.pumpFrames(4)
        composeRule.onNodeWithTag("howto_next_button").assertIsDisplayed().performClick()
        composeRule.pumpFrames(4)
        composeRule.onNodeWithTag("howto_got_it_button").assertIsDisplayed().performClick()

        // Overlay must dismiss once DataStore write completes on IO
        composeRule.awaitTagGone("howto_overlay", timeoutMs = 10_000L, stepMs = 40L, settleFrames = 2)

        awaitTag("menu_play_button")
        composeRule.onNodeWithTag("menu_play_button")
            .assertIsDisplayed()
            .performClick()

        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button")
            .assertIsDisplayed()
    }
}
