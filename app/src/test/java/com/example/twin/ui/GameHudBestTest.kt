package com.example.twin.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HudStyle
import com.example.twin.ui.game.GameHud
import com.example.twin.ui.game.GameUiState
import com.example.twin.ui.theme.TwinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class GameHudBestTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `game hud shows prior best before beating it and NEW BEST when beating positive record`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(score = 5, bestScore = 10),
                    settings = GameSettings(hudStyle = HudStyle.DIVIDER),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("hud_best").assertIsDisplayed().assertTextEquals("BEST 10")
    }

    @Test
    fun `game hud switches to NEW BEST with live score when score exceeds prior best`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(score = 12, bestScore = 10),
                    settings = GameSettings(hudStyle = HudStyle.DIVIDER),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("hud_best").assertIsDisplayed().assertTextEquals("NEW BEST 12")
    }

    @Test
    fun `first ever run with bestScore zero shows live BEST without NEW BEST label`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(score = 5, bestScore = 0),
                    settings = GameSettings(hudStyle = HudStyle.DIVIDER),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("hud_best").assertIsDisplayed().assertTextEquals("BEST 5")
    }

    @Test
    fun `minimal hud hides best until liveBest exceeds bestScore`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(score = 5, bestScore = 10),
                    settings = GameSettings(hudStyle = HudStyle.MINIMAL),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        assertTrue(composeRule.onAllNodesWithTag("hud_best").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `minimal hud shows NEW BEST once liveBest exceeds bestScore`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(score = 12, bestScore = 10),
                    settings = GameSettings(hudStyle = HudStyle.MINIMAL),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("hud_best").assertIsDisplayed().assertTextEquals("NEW BEST 12")
    }
}
