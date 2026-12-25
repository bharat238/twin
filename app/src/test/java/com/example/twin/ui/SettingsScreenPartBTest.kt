package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.platform.billing.FakeBillingManager
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.GamesIds
import com.example.twin.ui.screens.LeaderboardsScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.theme.TwinTheme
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
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class SettingsScreenPartBTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        GamesIds.testLeaderboardIdOverride = null
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val billing = app.container.billingManager as? FakeBillingManager
        billing?.setProductsForTest(
            listOf(
                com.example.twin.platform.billing.PremiumProduct(
                    productId = com.example.twin.platform.billing.BillingIds.AD_FREE_MONTHLY,
                    title = "Monthly Ad-Free",
                    description = "Cancel anytime in Play Store",
                    formattedPrice = "$0.99",
                    isSubscription = true,
                    offerToken = "fake-monthly-offer",
                    isLoaded = true
                ),
                com.example.twin.platform.billing.PremiumProduct(
                    productId = com.example.twin.platform.billing.BillingIds.AD_FREE_LIFETIME,
                    title = "Lifetime Ad-Free",
                    description = "Pay once, never see ads again",
                    formattedPrice = "$3.99",
                    isSubscription = false,
                    offerToken = null,
                    isLoaded = true
                )
            )
        )
        val games = app.container.playGamesManager as? FakePlayGamesManager
        games?.setTestSignedIn(false, null)
    }

    private fun pump(steps: Int = 8, stepMs: Long = 20L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    fun `settings hides play games and removed controls and hides remove ads until products load`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val billing = app.container.billingManager as FakeBillingManager
        billing.setProductsForTest(emptyList())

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
        composeRule.waitForIdle()

        // Removed controls must NOT appear anywhere in Settings.
        assertTrue(composeRule.onAllNodesWithText("Edge Dead Zone", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("HUD Style", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("HUD Opacity", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Lane Textures", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Play Games", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_play_games_signin_button").fetchSemanticsNodes().isEmpty())

        // Scroll to Premium card -> Remove ads hidden while products unloaded, Restore purchases kept.
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_premium_card"))
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("settings_adfree_button").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("settings_restore_purchases_button").assertIsDisplayed()

        // Scroll to Reset Local Progress -> dialog mentions coins/skins erased for good and cloud best returning.
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasText("Reset Local Progress", ignoreCase = true))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset Local Progress", ignoreCase = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("cloud best", substring = true, ignoreCase = true).assertIsDisplayed()
        composeRule.onNodeWithText("for good", substring = true, ignoreCase = true).assertIsDisplayed()
    }

    @Test
    fun `ranking screen hides play games sign in prompt when leaderboard id is placeholder`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        GamesIds.testLeaderboardIdOverride = "REPLACE_WITH_LEADERBOARD_ID"
        val games = app.container.playGamesManager as FakePlayGamesManager
        games.setTestSignedIn(false, null)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                LeaderboardsScreen(container = app.container, onBack = {})
            }
        }
        pump()

        assertTrue(composeRule.onAllNodesWithTag("lb_signin_button").fetchSemanticsNodes().isEmpty())
        assertTrue(
            composeRule.onAllNodesWithText("Sign in to Play Games", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }
}
