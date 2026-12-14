package com.example.twin.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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

    @Test
    fun `hud displays overdrive milestone banner when milestoneBannerRes is set`() {
        composeRule.setContent {
            TwinTheme {
                GameHud(
                    uiState = GameUiState(
                        score = 250,
                        bestScore = 250,
                        milestoneBannerRes = com.example.R.string.milestone_overdrive
                    ),
                    settings = GameSettings(hudStyle = HudStyle.DIVIDER),
                    showDebugOverlay = false,
                    onPauseClick = {}
                )
            }
        }
        composeRule.onNodeWithTag("hud_milestone_banner").assertIsDisplayed()
        composeRule.onNodeWithText("OVERDRIVE").assertIsDisplayed()
    }

    @Test
    fun `mastered game over overlay displays clear headline time taken and hides continue`() {
        val summary = com.example.twin.domain.model.RunSummary(
            runId = "master_ui_test",
            seed = 77,
            score = 1000,
            passes = 1000,
            nearMisses = 4,
            perfects = 25,
            maxSync = 5,
            durationMs = 365_000L,
            continued = false,
            deathLane = 0,
            deathX = 25.0,
            requiredSlewAtDeath = 0.0,
            timestampUtcMs = 1_796_136_800_000L,
            mastered = true
        )
        composeRule.setContent {
            TwinTheme {
                com.example.twin.ui.game.GameOverOverlay(
                    uiState = GameUiState(
                        score = 1000,
                        bestScore = 1000,
                        endReason = com.example.twin.engine.EndReason.MASTERED,
                        lastDeathSummary = summary,
                        continueAvailable = false,
                        buttonsUnlocked = true
                    ),
                    reducedMotion = true,
                    isAdFree = false,
                    onAgain = {},
                    onMenu = {},
                    onContinueAd = {}
                )
            }
        }
        composeRule.onNodeWithTag("gameover_headline")
            .assertIsDisplayed()
            .assertTextEquals("MASTER - you cleared Twin")
        composeRule.onNodeWithTag("gameover_score")
            .assertIsDisplayed()
            .assertTextEquals("1000")
        composeRule.onNodeWithTag("gameover_mastered_time")
            .assertIsDisplayed()
            .assertTextEquals("Time 6m 05s")
        assertTrue(composeRule.onAllNodesWithTag("gameover_continue_button").fetchSemanticsNodes().isEmpty())
    }
}
