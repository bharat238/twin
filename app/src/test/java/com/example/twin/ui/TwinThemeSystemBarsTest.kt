package com.example.twin.ui

import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class TwinThemeSystemBarsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun assertBarsFor(phoneDark: Boolean, appChoice: ThemeChoice, expectedDark: Boolean) {
        var viewRef: View? = null
        var resolvedDark: Boolean? = null
        var currentChoice by mutableStateOf(appChoice)
        val baseConfig = composeRule.activity.resources.configuration
        val config = Configuration(baseConfig).apply {
            val mask = if (phoneDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mask
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalConfiguration provides config) {
                TwinTheme(themeChoice = currentChoice) {
                    viewRef = LocalView.current
                    resolvedDark = LocalTwinColors.current.isDark
                }
            }
        }
        composeRule.waitForIdle()

        val view = checkNotNull(viewRef)
        val controller = WindowCompat.getInsetsController(composeRule.activity.window, view)
        assertEquals(expectedDark, resolvedDark)
        assertEquals(!expectedDark, controller.isAppearanceLightStatusBars)
        assertEquals(!expectedDark, controller.isAppearanceLightNavigationBars)
    }

    @Test
    fun `phone light with app system uses dark bar icons`() {
        assertBarsFor(phoneDark = false, appChoice = ThemeChoice.SYSTEM, expectedDark = false)
    }

    @Test
    fun `phone light with app light uses dark bar icons`() {
        assertBarsFor(phoneDark = false, appChoice = ThemeChoice.LIGHT, expectedDark = false)
    }

    @Test
    fun `phone light with app dark uses light bar icons`() {
        assertBarsFor(phoneDark = false, appChoice = ThemeChoice.DARK, expectedDark = true)
    }

    @Test
    fun `phone dark with app system uses light bar icons`() {
        assertBarsFor(phoneDark = true, appChoice = ThemeChoice.SYSTEM, expectedDark = true)
    }

    @Test
    fun `phone dark with app light uses dark bar icons`() {
        assertBarsFor(phoneDark = true, appChoice = ThemeChoice.LIGHT, expectedDark = false)
    }

    @Test
    fun `phone dark with app dark uses light bar icons`() {
        assertBarsFor(phoneDark = true, appChoice = ThemeChoice.DARK, expectedDark = true)
    }

    @Test
    fun `changing theme choice updates bars immediately and onResume reapplies after external change`() {
        var viewRef: View? = null
        var currentChoice by mutableStateOf(ThemeChoice.DARK)
        val customOwner = object : androidx.lifecycle.LifecycleOwner {
            val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
        }
        customOwner.registry.currentState = Lifecycle.State.RESUMED

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides customOwner) {
                TwinTheme(themeChoice = currentChoice) {
                    viewRef = LocalView.current
                }
            }
        }
        composeRule.waitForIdle()

        val view = checkNotNull(viewRef)
        val controller = WindowCompat.getInsetsController(composeRule.activity.window, view)
        assertEquals(false, controller.isAppearanceLightStatusBars)
        assertEquals(false, controller.isAppearanceLightNavigationBars)

        // Change theme in Settings -> updates immediately without recreating Activity.
        composeRule.runOnUiThread { currentChoice = ThemeChoice.LIGHT }
        composeRule.waitForIdle()
        assertEquals(true, controller.isAppearanceLightStatusBars)
        assertEquals(true, controller.isAppearanceLightNavigationBars)

        // Simulate external system/ad activity flipping bars back, then returning to app (ON_RESUME).
        composeRule.runOnUiThread {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            customOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            customOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeRule.waitForIdle()
        assertEquals(true, controller.isAppearanceLightStatusBars)
        assertEquals(true, controller.isAppearanceLightNavigationBars)
    }
}
