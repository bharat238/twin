package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.engine.Phase
import com.example.twin.platform.ads.FakeAdsManager
import com.example.twin.ui.game.GameScreen
import com.example.twin.ui.game.GameViewModel
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class GameBackNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun awaitAction(done: CompletableDeferred<Unit>, timeoutMs: Long = 5_000L) {
        val start = System.currentTimeMillis()
        while (!done.isCompleted && System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
        check(done.isCompleted) { "Timed out waiting for async setup" }
    }

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun prepareEligibleAdsEnvironment(app: TwinApplication): FakeAdsManager {
        val fakeAds = app.container.adsManager as FakeAdsManager
        fakeAds.shouldSucceedInterstitial = true
        fakeAds.interstitialShowCount = 0

        val ready = CompletableDeferred<Unit>()
        app.container.appScope.launch {
            app.container.settingsRepository.resetAll()
            app.container.settingsRepository.update {
                it.copy(
                    completedRunsCount = 10,
                    runsSinceLastInterstitial = 3,
                    lastInterstitialMs = 1_000L,
                    reducedMotion = false
                )
            }
            app.container.billingManager.connect()
            ready.complete(Unit)
        }
        awaitAction(ready)
        return fakeAds
    }

    @Test
    fun `back on READY exits immediately without interstitial`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeAds = prepareEligibleAdsEnvironment(app)
        val viewModel = GameViewModel(app.container, SavedStateHandle())
        val exitCount = mutableIntStateOf(0)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                GameScreen(
                    viewModel = viewModel,
                    container = app.container,
                    showDebugOverlay = false,
                    onOpenPremium = {},
                    onExitToMenu = { exitCount.intValue++ }
                )
            }
        }
        pump(10, 20L)
        assertEquals(Phase.READY, viewModel.uiState.value.phase)

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.awaitCondition(
            message = "Expected back on READY to exit to menu",
            timeoutMs = 5_000L,
            stepMs = 20L
        ) { exitCount.intValue == 1 }

        assertEquals(1, exitCount.intValue)
        assertEquals(0, fakeAds.interstitialShowCount)
    }

    @Test
    fun `back during DEAD slow-mo before Game Over card skips interstitial, while DEAD with card allows it`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeAds = prepareEligibleAdsEnvironment(app)

        // Part A: Die after > 8s run and press Back immediately during slow-mo (!showGameOverCard)
        val vmSlowMo = GameViewModel(app.container, SavedStateHandle())
        val slowMoExitCount = mutableIntStateOf(0)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                GameScreen(
                    viewModel = vmSlowMo,
                    container = app.container,
                    showDebugOverlay = false,
                    onOpenPremium = {},
                    onExitToMenu = { slowMoExitCount.intValue++ }
                )
            }
        }
        pump(8, 20L)

        composeRule.runOnUiThread {
            vmSlowMo.startIfReady()
            // Step safely beyond 8s so durationMs >= MIN_RUN_DURATION_MS_FOR_INTERSTITIAL
            stepSafelyFrames(vmSlowMo, 540)
            // Sweep lanes until collision occurs
            var steps = 0
            while (vmSlowMo.engine.phase == Phase.PLAYING && steps < 600) {
                val target = if ((steps / 25) % 2 == 0) 0.05 else 0.95
                vmSlowMo.engine.setTarget(target)
                vmSlowMo.stepFrame(1.0 / 60.0)
                steps++
            }
        }
        assertEquals(Phase.DEAD, vmSlowMo.uiState.value.phase)
        assertFalse("Slow-mo must still be hiding Game Over card", vmSlowMo.uiState.value.showGameOverCard)

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.awaitCondition(
            message = "Expected back during DEAD slow-mo to exit to menu",
            timeoutMs = 5_000L,
            stepMs = 20L
        ) { slowMoExitCount.intValue == 1 }

        assertEquals(1, slowMoExitCount.intValue)
        assertEquals("Back during DEAD slow-mo must never show interstitial", 0, fakeAds.interstitialShowCount)
    }

    private fun stepSafelyFrames(vm: GameViewModel, frames: Int) {
        repeat(frames) {
            if (vm.engine.phase != Phase.PLAYING) return
            val snap = vm.snapshot()
            var bestY = Double.NEGATIVE_INFINITY
            var targetU = 0.5
            for (i in 0 until snap.bars.capacity) {
                val bar = snap.bars.items[i]
                if (bar.active && !bar.passed && bar.y > bestY) {
                    bestY = bar.y
                    targetU = com.example.twin.engine.FairnessGenerator.requiredU(bar.lane, bar.gapCentre)
                }
            }
            vm.engine.setTarget(targetU)
            vm.stepFrame(1.0 / 60.0)
        }
    }

    @Test
    fun `back on DEAD after Game Over card appears checks interstitial before exit`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeAds = prepareEligibleAdsEnvironment(app)

        val vmCard = GameViewModel(app.container, SavedStateHandle())
        val cardExitCount = mutableIntStateOf(0)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                GameScreen(
                    viewModel = vmCard,
                    container = app.container,
                    showDebugOverlay = false,
                    onOpenPremium = {},
                    onExitToMenu = { cardExitCount.intValue++ }
                )
            }
        }
        pump(8, 20L)

        composeRule.runOnUiThread {
            vmCard.startIfReady()
            stepSafelyFrames(vmCard, 540)
            var guard = 0
            while (vmCard.engine.phase == Phase.PLAYING && guard < 600) {
                vmCard.engine.setTarget(if ((guard / 25) % 2 == 0) 0.05 else 0.95)
                vmCard.stepFrame(1.0 / 60.0)
                guard++
            }
            vmCard.skipSlowMoToCard()
        }
        pump(4, 16L)
        assertEquals(Phase.DEAD, vmCard.uiState.value.phase)
        assertTrue(vmCard.uiState.value.showGameOverCard)

        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.awaitCondition(
            message = "Expected back on DEAD card to check interstitial and exit",
            timeoutMs = 5_000L,
            stepMs = 20L
        ) { cardExitCount.intValue == 1 && fakeAds.interstitialShowCount == 1 }

        assertEquals(1, cardExitCount.intValue)
        assertEquals(1, fakeAds.interstitialShowCount)
    }
}
