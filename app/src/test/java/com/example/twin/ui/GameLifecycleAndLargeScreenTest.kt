package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.engine.Phase
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h600dp")
class GameLifecycleAndLargeScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun awaitAction(done: CompletableDeferred<Unit>, timeoutMs: Long = 5_000L) {
        val start = System.currentTimeMillis()
        while (!done.isCompleted && System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
        check(done.isCompleted) { "Timed out waiting for async action" }
    }

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun resetAppDb(app: TwinApplication) {
        val ready = CompletableDeferred<Unit>()
        app.container.appScope.launch {
            app.container.twinRepository.resetLocalProgress()
            app.container.settingsRepository.resetAll()
            ready.complete(Unit)
        }
        awaitAction(ready)
    }

    @Test
    fun `wide tablet window renders Menu Settings and Game board cleanly`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        resetAppDb(app)
        val vm = GameViewModel(app.container, SavedStateHandle())

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = vm.profile.value,
                    settings = vm.settings.value,
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(6)
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings_button").assertIsDisplayed()

        // Verify GameScreen + GameHud + BoardCanvas + Pause button on wide 840x600dp window
        composeRule.activityRule.scenario.recreate()
        pump(4)
        composeRule.setContent {
            TwinTheme {
                GameScreen(
                    viewModel = vm,
                    container = app.container,
                    showDebugOverlay = false,
                    onOpenPremium = {},
                    onExitToMenu = {}
                )
            }
        }
        pump(6)
        composeRule.onNodeWithTag("game_board_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("ready_start_button").assertIsDisplayed().performClick()
        pump(4)
        assertEquals(Phase.PLAYING, vm.uiState.value.phase)
        composeRule.onNodeWithTag("pause_button").assertIsDisplayed()
    }

    @Test
    fun `calling initSession twice does not wipe an active paused run after recreate`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        resetAppDb(app)
        val vm = GameViewModel(app.container, SavedStateHandle())
        vm.initSession()
        vm.startIfReady()
        repeat(240) { vm.stepFrame(1.0 / 60.0) }
        vm.pauseGame()
        assertEquals(Phase.PAUSED, vm.uiState.value.phase)

        // Simulate Activity recreation re-invoking LaunchedEffect(Unit) -> initSession()
        vm.initSession()
        assertEquals(Phase.PAUSED, vm.uiState.value.phase)
    }

    @Test
    fun `process death during paused run settles score and coins once without losing or duplicating`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        resetAppDb(app)

        val handle = SavedStateHandle()
        val vm1 = GameViewModel(app.container, handle)
        vm1.initSession()
        vm1.startIfReady()

        // Step safely near center until score > 0
        var guard = 0
        while (vm1.uiState.value.score < 5 && guard < 1800) {
            vm1.stepFrame(1.0 / 60.0)
            guard++
        }
        val scored = vm1.uiState.value.score
        assertTrue("Expected positive score before pause, got $scored", scored >= 5)
        vm1.pauseGame()
        assertEquals(Phase.PAUSED, vm1.uiState.value.phase)

        // Simulate OS process death: new GameViewModel recreated with the same SavedStateHandle
        val vmRestored = GameViewModel(app.container, handle)
        pump(12, 20L)

        val expectedCoins = ComputeCoins.coinsForRun(score = scored, isNewBest = true)
        val settledDone = CompletableDeferred<Unit>()
        var coinsAfterFirstRestore = -1
        var bestAfterFirstRestore = -1
        app.container.appScope.launch {
            val prof = app.container.twinRepository.observeProfile().first()
            coinsAfterFirstRestore = prof.coins
            bestAfterFirstRestore = prof.bestScore
            settledDone.complete(Unit)
        }
        awaitAction(settledDone)

        assertEquals(Phase.DEAD, vmRestored.uiState.value.phase)
        assertTrue(vmRestored.uiState.value.showGameOverCard)
        assertEquals(scored, bestAfterFirstRestore)
        assertEquals(expectedCoins, coinsAfterFirstRestore)

        // Simulate a second process death restoration from the updated handle: must NEVER duplicate coins!
        val vmRestoredAgain = GameViewModel(app.container, handle)
        pump(10, 20L)
        val secondCheckDone = CompletableDeferred<Unit>()
        var coinsAfterSecondRestore = -1
        app.container.appScope.launch {
            coinsAfterSecondRestore = app.container.twinRepository.observeProfile().first().coins
            secondCheckDone.complete(Unit)
        }
        awaitAction(secondCheckDone)

        assertEquals(Phase.DEAD, vmRestoredAgain.uiState.value.phase)
        assertEquals(expectedCoins, coinsAfterSecondRestore)
    }

    @Test
    fun `settings screen shows 13 plus audience notice and privacy policy button on wide window`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val vm = GameViewModel(app.container, SavedStateHandle())
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SettingsScreen(
                    container = app.container,
                    settings = vm.settings.value,
                    showDebugOverlay = false,
                    onToggleDebugOverlay = {},
                    onOpenPremium = {},
                    onBack = {}
                )
            }
        }
        pump(6)
        composeRule.onNodeWithTag("settings_age_notice", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("settings_privacy_policy_button", useUnmergedTree = true).assertExists()
    }
}
