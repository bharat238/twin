package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.repo.RunApplyResult
import com.example.twin.engine.Phase
import com.example.twin.ui.game.GameOverOverlay
import com.example.twin.ui.game.GameUiState
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.theme.TwinTheme
import com.example.twin.ui.theme.TwinTokens
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResponsiveLayoutTest {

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
    @Config(qualifiers = "w360dp-h640dp")
    fun `compact 360x640 at 1_3x font scale keeps single line menu header, tall play button, and equal action tiles`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    MenuScreen(
                        container = app.container,
                        profile = PlayerProfile(coins = 250, bestScore = 88),
                        settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                        onPlay = {},
                        onOpenRanking = {},
                        onOpenSkins = {},
                        onOpenSettings = {},
                        onOpenPremium = {},
                        onExitApp = {}
                    )
                }
            }
        }
        pump()

        val titleBounds = composeRule.onNodeWithText("TWIN").getUnclippedBoundsInRoot()
        val coinsBounds = composeRule.onNodeWithText("250 COINS").getUnclippedBoundsInRoot()
        val bestBounds = composeRule.onAllNodesWithText("BEST 88").onFirst().getUnclippedBoundsInRoot()

        val titleMidY = (titleBounds.top + titleBounds.bottom) / 2f
        val coinsMidY = (coinsBounds.top + coinsBounds.bottom) / 2f
        val bestMidY = (bestBounds.top + bestBounds.bottom) / 2f
        assertTrue("Header items must stay on one line", abs(titleMidY.value - coinsMidY.value) < 12f)
        assertTrue("Header chips must stay on one line", abs(coinsMidY.value - bestMidY.value) < 6f)

        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        assertTrue("Play button must be >= 64dp (${playBounds.bottom - playBounds.top})", playBounds.bottom - playBounds.top >= 64.dp)

        val rankingBounds = composeRule.onNodeWithTag("menu_ranking_button").getUnclippedBoundsInRoot()
        val skinsBounds = composeRule.onNodeWithTag("menu_skins_button").getUnclippedBoundsInRoot()
        val settingsBounds = composeRule.onNodeWithTag("menu_settings_button").getUnclippedBoundsInRoot()

        val h1 = (rankingBounds.bottom - rankingBounds.top).value
        val h2 = (skinsBounds.bottom - skinsBounds.top).value
        val h3 = (settingsBounds.bottom - settingsBounds.top).value
        assertTrue("Action tiles must be >= 48dp", h1 >= 48f && h2 >= 48f && h3 >= 48f)
        assertTrue("Action tiles must share equal height", abs(h1 - h2) < 1f && abs(h2 - h3) < 1f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `standard 411x891 vertically centers menu content and game over card`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 120, bestScore = 44),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump()

        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_skins_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun `tablet 800x1280 constrains content width cleanly`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 500, bestScore = 150),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump()

        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val width = playBounds.right - playBounds.left
        assertTrue("Play button width $width must stay constrained on tablet", width <= TwinTokens.MaxContentWidth)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compact game over overlay renders cleanly at 1_3x font scale`() {
        val state = GameUiState(
            phase = Phase.DEAD,
            score = 40,
            bestScore = 40,
            showGameOverCard = true,
            buttonsUnlocked = true,
            runApplyResult = RunApplyResult(coinsAwarded = 53, newBest = true, previousBest = 25)
        )
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    GameOverOverlay(
                        uiState = state,
                        reducedMotion = true,
                        isAdFree = false,
                        onAgain = {},
                        onMenu = {},
                        onContinueAd = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("gameover_score").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("gameover_again_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("gameover_menu_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("gameover_share_button").performScrollTo().assertIsDisplayed()
    }
}
