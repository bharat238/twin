package com.example.twin.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.social.CredentialManagerGoogleIdTokenProvider
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.platform.social.GoogleIdTokenProvider
import com.example.twin.platform.social.RawSocialPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class RestoreBestScoreUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setup() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
        app.container.twinRepository.resetLocalProgress()
        val fake = app.container.socialBackend as FakeSocialBackend
        fake.deleteProfile()
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()
    }

    @After
    fun tearDown() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
        app.container.twinRepository.resetLocalProgress()
        val fake = app.container.socialBackend as FakeSocialBackend
        fake.deleteProfile()
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        composeRule.awaitTag(tag, timeoutMs = timeoutMs, stepMs = 80L, settleFrames = 4)
    }

    @Test
    fun `reinstall and Google sign in with cloud 83 shows Best 83 on Home with unchanged coins and runs`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        fake.seedTestPlayer(
            RawSocialPlayer(
                uid = "u_ui_cloud_83",
                name = "ReturningHero",
                avatarOrb = "orb_classic",
                friendCode = "TW-UIC083",
                best = 83,
                weekId = WeekClock.weekId(now),
                weekBest = 15,
                bestAtMs = now
            )
        )
        fake.world.googleTokenToUid["tok_ui_cloud_83"] = "u_ui_cloud_83"
        fake.world.uidToGoogleToken["u_ui_cloud_83"] = "tok_ui_cloud_83"
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_ui_cloud_83")

            override suspend fun clearCredentialState(context: Context) = Unit
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_google_button")
        composeRule.onNodeWithTag("account_entry_google_button").performClick()

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performClick()

        awaitTag("menu_play_button")
        composeRule.pumpFrames(6, 16L)
        val bestChip = composeRule.onNodeWithText("Best 83", ignoreCase = true)
        bestChip.assertIsDisplayed()
        val bestSubNodes = composeRule.onAllNodesWithText("Best 83", substring = true, ignoreCase = true)
        assertTrue(
            "Expected Best 83 in header, RankHero, and challenge card",
            bestSubNodes.fetchSemanticsNodes().size >= 2
        )
        bestSubNodes[0].assertIsDisplayed()
        bestSubNodes[1].assertIsDisplayed()

        runBlocking {
            val profile = app.container.twinRepository.observeProfile().first()
            assertEquals(83, profile.bestScore)
            assertEquals(0, profile.coins)
            assertEquals(0, profile.lifetimeRuns)
        }
    }

    @Test
    fun `guest mode opens Home with zero backend profile or social calls`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_guest_button")
        composeRule.onNodeWithTag("account_entry_guest_button").performClick()

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performClick()

        awaitTag("menu_play_button")
        composeRule.pumpFrames(6, 16L)
        composeRule.onNodeWithText("Best 0", ignoreCase = true).assertIsDisplayed()

        runBlocking {
            val settings = app.container.settingsRepository.settings.first()
            assertTrue(settings.isGuestMode)
            assertNull(app.container.socialBackend.profile.value)
            assertEquals("", app.container.socialStore.current().uid)
            assertTrue(fake.friendGetsRecorded.isEmpty())
            assertEquals(0, app.container.twinRepository.observeBestScore().first())
        }
    }
}
