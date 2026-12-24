package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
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

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.developerTools.lock()
    }

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.developerTools.lock()
    }

    @Test
    fun `debug FAKE backend hides Local test mode banner until Developer options unlocked`() {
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
        assertTrue(
            "Banner must stay hidden while developer options are locked",
            composeRule.onAllNodesWithTag("local_test_mode_banner", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        app.container.developerTools.unlock()
        composeRule.awaitTag("local_test_mode_banner")
        composeRule.onNodeWithTag("local_test_mode_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Local test mode - friends on other phones will not see you").assertIsDisplayed()
    }

    @Test
    fun `debug Backend Status card unlocks after 7 taps and runs Self-test`() {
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
        assertTrue(
            composeRule.onAllNodesWithTag("settings_backend_status_card", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("settings_notif_test_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_version_label"))
        val versionNode = composeRule.onNodeWithTag("settings_version_label")
        repeat(6) {
            versionNode.performClick()
        }
        pump(4)
        assertTrue(
            "Developer options must stay locked after 6 taps",
            composeRule.onAllNodesWithTag("settings_backend_status_card", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        versionNode.performClick()
        composeRule.awaitCondition(
            message = "Developer options must unlock after 7th tap",
            timeoutMs = 5_000L,
            stepMs = 16L
        ) { app.container.developerTools.unlocked.value }
        pump(2)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_developer_options_card"))
        composeRule.onNodeWithTag("settings_developer_options_card", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_backend_selftest_button"))
        composeRule.onNodeWithTag("settings_backend_selftest_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.awaitTag("settings_backend_selftest_results", useUnmergedTree = true)
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_backend_selftest_results"))
        composeRule.onNodeWithTag("settings_backend_selftest_results", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_notif_test_button"))
        composeRule.onNodeWithTag("settings_notif_test_button")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
