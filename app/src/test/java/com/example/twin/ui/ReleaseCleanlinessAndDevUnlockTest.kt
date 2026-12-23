package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.ui.debug.NoOpDeveloperTools
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.SettingsScreen
import com.example.twin.ui.theme.TwinTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReleaseCleanlinessAndDevUnlockTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun locateRepoFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.exists() }
            ?: error("Could not locate any of: ${candidates.joinToString()}")

    @Test
    fun mainStringsXml_containsNoDeveloperOrTestCopy() {
        val file = locateRepoFile(
            "src/main/res/values/strings.xml",
            "app/src/main/res/values/strings.xml"
        )
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val forbidden = listOf(
            "debug",
            "test notification",
            "local test mode",
            "self-test",
            "backend status",
            "lorem ipsum",
            "todo"
        )
        val violations = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            val name = el.attributes?.getNamedItem("name")?.nodeValue ?: "?"
            val value = el.textContent ?: ""
            val lower = value.lowercase()
            for (term in forbidden) {
                if (lower.contains(term)) {
                    violations.add("$name contains '$term': \"$value\"")
                }
            }
        }
        assertTrue(
            "Release/main strings.xml contains developer/test strings:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun mainUiSources_containNoHardcodedDeveloperBannerText() {
        val uiDir = locateRepoFile(
            "src/main/java/com/example/twin/ui",
            "app/src/main/java/com/example/twin/ui"
        )
        val forbidden = listOf(
            "DEBUG HUD",
            "Local test mode",
            "Send test notification",
            "Backend Status (Debug)",
            "lorem ipsum"
        )
        val violations = mutableListOf<String>()
        uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val content = f.readText()
            for (term in forbidden) {
                if (content.contains(term, ignoreCase = true)) {
                    violations.add("${f.path} contains '$term'")
                }
            }
        }
        assertTrue(
            "Main UI sources contain hardcoded developer strings:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun settings_withNonDebugContainer_showsNoDeveloperCardsEvenAfterSevenTaps() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val releaseContainer = AppContainer(
            context = app,
            useRealAds = false,
            useRealBilling = false,
            useRealPlayGames = false,
            useRealSocial = false,
            isReleaseBuild = true,
            developerTools = NoOpDeveloperTools
        )

        composeRule.setContent {
            TwinTheme {
                SettingsScreen(
                    container = releaseContainer,
                    settings = GameSettings(),
                    showDebugOverlay = false,
                    onToggleDebugOverlay = {},
                    onOpenPremium = {},
                    onBack = {}
                )
            }
        }
        pump(8)

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_version_label"))
        val versionNode = composeRule.onNodeWithTag("settings_version_label")
        repeat(7) { versionNode.performClick() }
        pump(8)

        assertFalse(releaseContainer.developerTools.unlocked.value)
        assertTrue(
            composeRule.onAllNodesWithTag("settings_developer_options_card", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("settings_backend_status_card", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("settings_backend_selftest_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("settings_notif_test_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun compete_withNonDebugUnavailableContainer_showsNoLocalTestBannerAndFriendlyUnavailableState() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val releaseContainer = AppContainer(
            context = app,
            useRealAds = false,
            useRealBilling = false,
            useRealPlayGames = false,
            useRealSocial = false,
            isReleaseBuild = true,
            developerTools = NoOpDeveloperTools
        )

        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = releaseContainer,
                    initialTab = 1,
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
            composeRule.onAllNodesWithTag("local_test_mode_banner", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("friends_unavailable_card").assertIsDisplayed()
    }
}
