package com.example.twin.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h480dp")
class CompactQualifierUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun ensureCleanSettings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
    }

    @After
    fun reset() = runBlocking {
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
                pumpFrames(4, 20L)
                return
            }
            Thread.sleep(10)
        }
        val tree = runCatching { composeRule.onRoot(useUnmergedTree = true).printToString() }.getOrElse { it.toString() }
        throw AssertionError("Timed out waiting for tag '$tag'. Tree:\n$tree")
    }

    @Test
    fun `small 320x480 screen scrolls cleanly across howto, menu, and ready overlays`() {
        composeRule.mainClock.autoAdvance = false
        pumpFrames(25, 40L)

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performScrollTo().assertIsDisplayed().performClick()
        pumpFrames(6, 16L)

        awaitTag("menu_play_button")
        composeRule.onNodeWithTag("menu_play_button").performScrollTo().assertIsDisplayed().performClick()
        pumpFrames(6, 16L)

        awaitTag("ready_start_button")
        composeRule.onNodeWithTag("ready_start_button").assertIsDisplayed()
    }
}
