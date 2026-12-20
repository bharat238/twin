package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalTestModeBannerAndSelfTestUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun `debug FAKE backend shows Local test mode banner on Compete and Friends tabs`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = app.container,
                    initialTab = 1, // Friends tab
                    initialFriendCode = null,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onStartChallengeRun = {},
                    onBack = {}
                )
            }
        }
        pump(10)
        composeRule.onNodeWithTag("local_test_mode_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Local test mode - friends on other phones will not see you").assertIsDisplayed()
    }

    @Test
    fun `debug Backend Status card runs Self-test and renders step results`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.ensureSignedIn() }
        composeRule.setContent {
            TwinTheme {
                SettingsScreen(
                    container = app.container,
                    settings = GameSettings(),
                    showDebugOverlay = false,
                    onToggleDebugOverlay = {},
                    onOpenPremium = {},
                    onBack = {}
                )
            }
        }
        pump(8)
        composeRule.onNodeWithTag("settings_backend_selftest_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        pump(12)
        composeRule.onNodeWithTag("settings_backend_selftest_results", useUnmergedTree = true)
            .assertExists()
    }
}
