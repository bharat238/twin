package com.example.twin.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class AccountEntryUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setup() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
        val fake = app.container.socialBackend as FakeSocialBackend
        fake.deleteProfile()
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()
    }

    @After
    fun tearDown() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
        val fake = app.container.socialBackend as FakeSocialBackend
        fake.deleteProfile()
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        composeRule.awaitTag(tag, timeoutMs = timeoutMs, stepMs = 80L, settleFrames = 4)
    }

    @Test
    fun `first launch shows account entry card and guest stays local only before howto`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_screen")
        composeRule.onNodeWithTag("account_entry_google_button").assertIsDisplayed()
        composeRule.onNodeWithTag("account_entry_guest_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("howto_overlay").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("account_entry_guest_button").performClick()

        awaitTag("howto_overlay")
        composeRule.onNodeWithTag("howto_overlay").assertIsDisplayed()

        runBlocking {
            val settings = app.container.settingsRepository.settings.first()
            assertTrue(settings.accountOnboardingDone)
            assertTrue(settings.isGuestMode)
            assertNull(app.container.socialBackend.profile.value)
        }
    }

    @Test
    fun `google sign in needing new profile creates cloud profile and proceeds to howto`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_new_account_entry")

            override suspend fun clearCredentialState(context: Context) = Unit
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_google_button")
        composeRule.onNodeWithTag("account_entry_google_button").performClick()

        awaitTag("account_entry_nickname_input")
        composeRule.pumpFrames(10, 40L)
        composeRule.onNodeWithTag("account_entry_google_linked_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("account_entry_nickname_input").performTextInput("Nova")
        composeRule.pumpFrames(4, 16L)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("account_entry_create_submit_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.mainClock.autoAdvance = false

        awaitTag("howto_overlay")

        runBlocking {
            val settings = app.container.settingsRepository.settings.first()
            assertTrue(settings.accountOnboardingDone)
            assertFalse(settings.isGuestMode)
            val created = app.container.socialBackend.profile.value
            assertNotNull(created)
            assertEquals("Nova", created?.name)
            assertTrue(created?.isGoogleLinked == true)
        }
    }

    @Test
    fun `google sign in restoring existing profile skips profile form and opens howto`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        fake.seedTestPlayer(
            RawSocialPlayer(
                uid = "u_existing_entry",
                name = "Returning",
                avatarOrb = "orb_classic",
                friendCode = "TW-ENT001",
                best = 77,
                weekId = WeekClock.weekId(now),
                weekBest = 15,
                bestAtMs = now
            )
        )
        fake.world.googleTokenToUid["tok_existing_account_entry"] = "u_existing_entry"
        fake.world.uidToGoogleToken["u_existing_entry"] = "tok_existing_account_entry"
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_existing_account_entry")

            override suspend fun clearCredentialState(context: Context) = Unit
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_google_button")
        composeRule.onNodeWithTag("account_entry_google_button").performClick()

        awaitTag("howto_overlay")

        runBlocking {
            val settings = app.container.settingsRepository.settings.first()
            assertTrue(settings.accountOnboardingDone)
            assertFalse(settings.isGuestMode)
            assertEquals("Returning", app.container.socialBackend.profile.value?.name)
        }
    }

    @Test
    fun `google sign in missing config error shows retry and allows guest fallback`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider(
            webClientIdProvider = { "" }
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_google_button")
        composeRule.onNodeWithTag("account_entry_google_button").performClick()

        awaitTag("account_entry_google_error")
        composeRule.pumpFrames(4, 16L)
        composeRule.onNodeWithTag("account_entry_google_retry_button").assertIsDisplayed()

        composeRule.onNodeWithTag("account_entry_guest_button").performClick()
        awaitTag("howto_overlay")
        runBlocking {
            assertTrue(app.container.settingsRepository.settings.first().isGuestMode)
            assertNull(app.container.socialBackend.profile.value)
        }
    }

    @Test
    fun `back from new google profile step returns to account choice without creating profile`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_back_out")

            override suspend fun clearCredentialState(context: Context) = Unit
        }
        composeRule.mainClock.autoAdvance = false
        composeRule.pumpFrames(25, 40L)

        awaitTag("account_entry_google_button")
        composeRule.onNodeWithTag("account_entry_google_button").performClick()

        awaitTag("account_entry_back_button")
        composeRule.pumpFrames(10, 40L)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("account_entry_back_button").performScrollTo().performClick()
        composeRule.mainClock.autoAdvance = false

        awaitTag("account_entry_guest_button")
        assertNull(app.container.socialBackend.profile.value)
    }
}
