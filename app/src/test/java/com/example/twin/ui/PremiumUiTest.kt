package com.example.twin.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.TwinApplication
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class PremiumUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        app.container.settingsRepository.resetAll()
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 15_000L) {
        composeRule.awaitTag(tag, timeoutMs = timeoutMs, stepMs = 80L, settleFrames = 4)
    }

    private fun awaitGone(tag: String, timeoutMs: Long = 10_000L) {
        composeRule.awaitTagGone(tag, timeoutMs = timeoutMs, stepMs = 40L, settleFrames = 0)
    }

    @Test
    fun `premium screen displays both Play prices, disclosure, and updates entitlement on purchase`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        repeat(25) {
            composeRule.mainClock.advanceTimeBy(40L)
            composeRule.mainClock.advanceTimeByFrame()
        }

        awaitTag("account_entry_guest_button")
        composeRule.onNodeWithTag("account_entry_guest_button").performClick()

        awaitTag("howto_skip_button")
        composeRule.onNodeWithTag("howto_skip_button").performClick()
        awaitGone("howto_overlay")

        awaitTag("menu_adfree_chip")
        composeRule.onNodeWithTag("menu_adfree_chip").assertIsDisplayed().performClick()

        awaitTag("premium_lifetime_price")
        composeRule.onNodeWithTag("premium_lifetime_price").assertIsDisplayed()
        composeRule.onNodeWithText("$3.99", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag("premium_monthly_price").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("$0.99", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("premium_monthly_disclosure").performScrollTo().assertIsDisplayed()

        // Purchase Lifetime Ad-Free
        composeRule.onNodeWithTag("premium_buy_lifetime_button").performScrollTo().performClick()

        awaitTag("premium_thank_you_card")
        composeRule.onNodeWithTag("premium_thank_you_card").performScrollTo().assertIsDisplayed()
        assertTrue(app.container.billingManager.adFree.value.isAdFree)
        assertEquals(0, composeRule.onAllNodesWithTag("premium_lifetime_card").fetchSemanticsNodes().size)

        // Navigate back to Menu -> Remove ads chip is hidden for Lifetime owners
        composeRule.onNodeWithTag("top_back_button").performClick()
        awaitTag("menu_play_button")
        assertTrue(composeRule.onAllNodesWithTag("menu_adfree_chip").fetchSemanticsNodes().isEmpty())
    }
}
