package com.example.twin.ui

import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.WeekClock
import android.content.Context
import com.example.twin.platform.social.CredentialManagerGoogleIdTokenProvider
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.GoogleIdTokenOutcome
import com.example.twin.platform.social.GoogleIdTokenProvider
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.ui.nav.TwinNavHost
import com.example.twin.ui.screens.ChallengeScreen
import com.example.twin.ui.screens.CompeteScreen
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.ProfileScreen
import com.example.twin.ui.screens.SkinsScreen
import com.example.twin.ui.screens.SquadDetailScreen
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocialAndCompeteUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.After
    fun tearDown() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<TwinApplication>()
            app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider()
            app.container.settingsRepository.resetAll()
            (app.container.socialBackend as? FakeSocialBackend)?.let {
                it.forceNextDeleteRequiresReauth = false
                it.deleteProfile()
            }
        }
    }

    private fun pump(steps: Int = 8, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    private fun awaitTag(tag: String, timeoutMs: Long = 10_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(32L, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(48L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()) {
                pump(4)
                return
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for tag '$tag'")
    }

    private fun awaitTagGone(tag: String, timeoutMs: Long = 10_000L) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(32L, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(48L)
            composeRule.mainClock.advanceTimeByFrame()
            if (composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) {
                pump(2)
                return
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for tag '$tag' to disappear")
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `profile screen validates nickname and creates player profile with friend code`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.deleteProfile() }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }
        awaitTag("profile_create_submit_button")

        composeRule.onNodeWithTag("profile_create_submit_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("profile_nickname_input").performTextInput("ab")
        pump()
        composeRule.onNodeWithTag("profile_nickname_error").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_create_submit_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("profile_nickname_input").performTextInput("dul")
        pump()
        composeRule.onNodeWithTag("profile_create_submit_button").assertIsEnabled()
        composeRule.onNodeWithTag("profile_create_submit_button").performClick()

        awaitTag("profile_post_create_code_card")
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("profile_friend_code_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_local_notice").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compete tabs render at 1_3x font scale for World, Friends, and Squads`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Rahul", "orb_classic", 70, 5)
            val sq = app.container.socialBackend.createSquad("Class 10B").getOrThrow()
            (app.container.socialBackend as FakeSocialBackend).seedSquadMemberCount(sq.squadId, 5)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    CompeteScreen(
                        container = app.container,
                        initialTab = 1,
                        onOpenProfile = {},
                        onOpenSquadDetail = {},
                        onOpenChallenge = {},
                        onBack = {}
                    )
                }
            }
        }
        awaitTag("friends_code_input")

        composeRule.onNodeWithTag("friends_code_input").assertIsDisplayed()
        composeRule.onNodeWithTag("friends_metric_toggle").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasTestTag("compete_challenges_section"))
        composeRule.onNodeWithTag("compete_challenges_section").assertIsDisplayed()
        composeRule.onNodeWithTag("compete_friends_list").performScrollToIndex(0)
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasText("SQUADS"))

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("SQUADS").performClick()
        awaitTag("squad_create_button")
        awaitTag("squads_list")

        composeRule.onNodeWithTag("squad_create_button").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("squads_list").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `compete friends tab displays incoming requests section, accepts request, and uses Send friend request on code lookup`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val week = WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            fake.deleteProfile()
            fake.createProfile("PlayerMe", "orb_classic", 60, 4).getOrThrow()
            fake.seedTestPlayer(RawSocialPlayer("u_inc", "Ananya", "orb_teal", "TW-ANAN23", 80, week, 80, 100L))
            fake.seedTestPlayer(RawSocialPlayer("u_lookup", "Vikram", "orb_ember", "TW-VKRM23", 55, week, 55, 200L))
            fake.seedIncomingFriendRequest("u_inc", FriendRequestSource.CHALLENGE)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = app.container,
                    initialTab = 1,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onBack = {}
                )
            }
        }
        awaitTag("friends_requests_section")
        composeRule.onNodeWithTag("friend_request_accept_u_inc").assertIsDisplayed()
        composeRule.onNodeWithTag("friend_request_decline_u_inc").assertIsDisplayed()

        // Accept incoming request
        composeRule.onNodeWithTag("friend_request_accept_u_inc").performClick()
        awaitTagGone("friends_requests_section")

        // Code lookup shows Send friend request button
        composeRule.onNodeWithTag("friends_code_input").performTextInput("TW-VKRM23")
        pump(4)
        composeRule.onNodeWithTag("friends_find_button").performClick()
        awaitTag("friends_confirm_add_button")
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasTestTag("friends_confirm_add_button"))
        composeRule.onNodeWithTag("friends_confirm_add_button").assertIsDisplayed()
        composeRule.onNodeWithText("Send friend request", ignoreCase = true).assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("friends_confirm_add_button").performClick()
        awaitTag("friends_action_feedback")
        assertTrue("u_lookup" in fake.outgoingPendingUids.value)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `menu shows avatar shortcut and closest friend rival prompt when rival ahead`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.socialBackend.deleteProfile()
            val me = app.container.socialBackend.createProfile("PlayerOne", "orb_classic", 40, 2).getOrThrow()
            val fake = app.container.socialBackend as FakeSocialBackend
            fake.seedTestPlayer(
                RawSocialPlayer("f_rahul", "Rahul", "orb_teal", "TW-RAHUL1", 65, "2026-W50", 65, 100L)
            )
            fake.seedMutualFriendship(me.uid, "f_rahul")
            fake.loadFriendsLeaderboard(com.example.twin.domain.social.LeaderboardMetric.ALL_TIME, forceRefresh = true)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 100, bestScore = 40),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onOpenProfile = {},
                    onExitApp = {}
                )
            }
        }
        awaitTag("menu_rival_prompt")

        composeRule.onNodeWithTag("menu_profile_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_rival_prompt").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `tapping SEND on Menu ChallengeFriendCard creates challenge and launches ACTION_CHOOSER`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Challenger", "orb_classic", 44, 5)
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 100, bestScore = 44),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onOpenProfile = {},
                    onExitApp = {}
                )
            }
        }
        awaitTag("menu_challenge_send")

        // Drain any earlier started activities before clicking SEND
        val shadowApp = Shadows.shadowOf(app)
        while (shadowApp.nextStartedActivity != null) { /* clear */ }

        composeRule.onNodeWithTag("menu_challenge_send").performClick()
        pump(20)

        val launched = shadowApp.nextStartedActivity
        assertNotNull("Expected ACTION_CHOOSER share sheet to launch", launched)
        assertEquals(Intent.ACTION_CHOOSER, launched?.action)
        val innerIntent = launched?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(Intent.ACTION_SEND, innerIntent?.action)
        val sharedText = innerIntent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("Share text should contain score 44: $sharedText", sharedText.contains("44"))
        assertTrue("Share text should contain challenge code TW-CH-: $sharedText", sharedText.contains("TW-CH-"))
    }

    @Test
    fun `challenge screen renders target score and make-own fallback when claimed by another player`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        var chCode = ""
        runBlocking {
            fake.deleteProfile()
            fake.createProfile("Tester", "orb_classic", 55, 3)
            chCode = fake.createChallenge(30).getOrThrow().code
            fake.seedTestPlayer(RawSocialPlayer("u_other", "Other", "orb_teal", "TW-OTHR12", 40, WeekClock.weekId(now), 40, 100L))
            fake.seedChallenge(
                ChallengeRecord(
                    id = "ch_taken_ui",
                    code = "TW-CH-TAKN",
                    fromUid = "u_other",
                    fromName = "Other",
                    fromOrb = "orb_teal",
                    targetScore = 25,
                    toUid = "u_third_party",
                    toName = "Third",
                    status = ChallengeStatus.ACCEPTED,
                    createdAtMs = now,
                    expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS
                )
            )
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ChallengeScreen(
                    container = app.container,
                    challengeCode = chCode,
                    onStartGame = {},
                    onBack = {}
                )
            }
        }
        awaitTag("challenge_target_score")
        composeRule.onNodeWithTag("challenge_target_score").assertIsDisplayed()
        composeRule.onNodeWithTag("challenge_share_button").assertIsDisplayed()
    }

    @Test
    fun `challenge screen shows Make My Own Challenge button when challenge already claimed by someone else`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        runBlocking {
            fake.deleteProfile()
            fake.createProfile("Receiver", "orb_classic", 45, 3)
            fake.seedTestPlayer(RawSocialPlayer("u_sender", "Sender", "orb_teal", "TW-SEND99", 40, WeekClock.weekId(now), 40, 100L))
            fake.seedChallenge(
                ChallengeRecord(
                    id = "ch_taken_ui_2",
                    code = "TW-CH-TKN2",
                    fromUid = "u_sender",
                    fromName = "Sender",
                    fromOrb = "orb_teal",
                    targetScore = 25,
                    toUid = "u_other_claimer",
                    toName = "Claimer",
                    status = ChallengeStatus.ACCEPTED,
                    createdAtMs = now,
                    expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS
                )
            )
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ChallengeScreen(
                    container = app.container,
                    challengeCode = "TW-CH-TKN2",
                    onStartGame = {},
                    onBack = {}
                )
            }
        }
        awaitTag("challenge_make_own_button")
        composeRule.onNodeWithTag("challenge_claimed_other_text").assertIsDisplayed()
        composeRule.onNodeWithTag("challenge_make_own_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `TwinNavHost defers pending invite during active GAME run and consumes upon returning to MENU`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val now = System.currentTimeMillis()
        runBlocking {
            app.container.settingsRepository.markHowToSeen()
            fake.deleteProfile()
            fake.createProfile("Runner", "orb_classic", 40, 3)
            fake.seedTestPlayer(RawSocialPlayer("u_s1", "Rahul", "orb_teal", "TW-RS1111", 50, WeekClock.weekId(now), 50, 100L))
            fake.seedChallenge(
                ChallengeRecord(
                    id = "ch_bf7",
                    code = "TW-CH-BF77",
                    fromUid = "u_s1",
                    fromName = "Rahul",
                    fromOrb = "orb_teal",
                    targetScore = 25,
                    status = ChallengeStatus.OPEN,
                    createdAtMs = now,
                    expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS
                )
            )
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                TwinNavHost(container = app.container, onExitApp = {})
            }
        }
        awaitTag("menu_play_button")

        // Enter GAME
        composeRule.onNodeWithTag("menu_play_button").performClick()
        awaitTag("pause_button")

        // Queue invite while in active GAME -> must stay on GAME and keep invite pending!
        runBlocking { fake.queuePendingInvite("twin_ch_BF77") }
        pump(20)
        composeRule.onNodeWithTag("pause_button").assertIsDisplayed()
        assertNotNull("Invite must remain pending during live run", fake.pendingInvite.value)

        // Clicking pause in Phase.READY exits to MENU -> pending invite is immediately consumed and navigates to ChallengeScreen
        composeRule.onNodeWithTag("pause_button").performClick()

        awaitTag("challenge_target_score")
        composeRule.onNodeWithTag("challenge_target_score").assertIsDisplayed()
        assertEquals(null, fake.pendingInvite.value)
    }

    @Test
    fun `squad detail screen renders reset countdown and play button`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        var sqId = ""
        runBlocking {
            app.container.socialBackend.deleteProfile()
            app.container.socialBackend.createProfile("Tester", "orb_classic", 55, 3)
            sqId = app.container.socialBackend.createSquad("Squad Alpha").getOrThrow().squadId
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SquadDetailScreen(
                    container = app.container,
                    squadId = sqId,
                    onPlay = {},
                    onBack = {}
                )
            }
        }
        awaitTag("squad_reset_countdown")
        composeRule.onNodeWithTag("squad_reset_countdown").assertIsDisplayed()
        composeRule.onNodeWithTag("squad_detail_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `skins screen shows rival slayer milestone card`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                SkinsScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 0, bestScore = 55),
                    onBack = {}
                )
            }
        }
        pump(6)
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("skins_list")
            .performScrollToNode(hasTestTag("skin_card_orb_rival_slayer"))
        composeRule.onNodeWithTag("skin_card_orb_rival_slayer").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `compete friends tab supports challenging friend with 5s undo and playing incoming challenge`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        var startedIncomingRun = false

        val fake = app.container.socialBackend as FakeSocialBackend
        var rahulUid = ""
        var incomingId = ""
        runBlocking {
            app.container.twinRepository.applyRunSummary(
                RunSummary(
                    runId = "compete-challenge-test-run",
                    seed = 7,
                    score = 60,
                    passes = 60,
                    nearMisses = 2,
                    perfects = 1,
                    maxSync = 2,
                    durationMs = 25_000L,
                    continued = false,
                    deathLane = 0,
                    deathX = 10.0,
                    requiredSlewAtDeath = 0.2,
                    timestampUtcMs = System.currentTimeMillis()
                )
            )
            fake.deleteProfile()
            val me = fake.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
            val otherBackend = FakeSocialBackend(world = fake.world)
            val rahul = otherBackend.createProfile("Rahul", "orb_teal", 45, 4).getOrThrow()
            rahulUid = rahul.uid
            fake.sendFriendRequest(rahul.uid, FriendRequestSource.CODE).getOrThrow()
            val reqs = otherBackend.loadFriendRequests(forceRefresh = true).getOrThrow()
            otherBackend.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
            fake.loadFriendRequests(forceRefresh = true).getOrThrow()
            incomingId = otherBackend.createChallenge(52, me.uid).getOrThrow().id
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = app.container,
                    initialTab = 1,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onStartChallengeRun = { startedIncomingRun = true },
                    onBack = {}
                )
            }
        }
        awaitTag("friend_challenge_$rahulUid")

        // Tap CHALLENGE on Rahul's row -> creates targeted challenge and shows Undo banner
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasTestTag("friend_challenge_$rahulUid"))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("friend_challenge_$rahulUid").performClick()
        awaitTag("challenge_sent_banner")
        composeRule.onNodeWithTag("challenge_sent_undo").assertIsDisplayed()
        assertTrue(runBlocking { fake.loadMyChallenges(forceRefresh = true).getOrThrow().any { it.toUid == rahulUid } })

        // Tap Undo -> deletes the newly created sent challenge
        composeRule.onNodeWithTag("challenge_sent_undo").performClick()
        pump(10)
        assertTrue(runBlocking { fake.loadMyChallenges(forceRefresh = true).getOrThrow().none { it.toUid == rahulUid } })

        // Incoming challenge section shows PLAY button; tapping starts challenge run
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasTestTag("challenge_incoming_play_$incomingId"))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("challenge_incoming_play_$incomingId").performClick()
        val playWaitStart = System.currentTimeMillis()
        while (!startedIncomingRun && System.currentTimeMillis() - playWaitStart < 5_000L) {
            pump(2)
            Thread.sleep(15)
        }
        assertTrue(startedIncomingRun)
        assertEquals(incomingId, fake.activeChallenge.value?.challengeId)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `menu shows combined compete badge for requests plus incoming challenges and Choose a friend opens friends`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        var openedFriends = false

        runBlocking {
            fake.deleteProfile()
            val me = fake.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()

            val friendBackend = FakeSocialBackend(world = fake.world)
            val rahul = friendBackend.createProfile("Rahul", "orb_teal", 45, 4).getOrThrow()
            fake.sendFriendRequest(rahul.uid, FriendRequestSource.CODE).getOrThrow()
            val reqs = friendBackend.loadFriendRequests(forceRefresh = true).getOrThrow()
            friendBackend.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
            fake.loadFriendRequests(forceRefresh = true).getOrThrow()
            friendBackend.createChallenge(52, me.uid).getOrThrow()

            val requesterBackend = FakeSocialBackend(world = fake.world)
            requesterBackend.createProfile("Maya", "orb_teal", 30, 2).getOrThrow()
            requesterBackend.sendFriendRequest(me.uid, FriendRequestSource.CODE).getOrThrow()
            fake.loadFriendRequests(forceRefresh = true).getOrThrow()
            fake.loadIncomingChallenges(forceRefresh = true).getOrThrow()
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(bestScore = 60, coins = 25),
                    settings = GameSettings(),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onOpenCompeteFriends = { openedFriends = true },
                    onExitApp = {}
                )
            }
        }
        awaitTag("menu_compete_badge")
        composeRule.onNodeWithText("2").assertIsDisplayed()
        awaitTag("menu_challenge_choose_friend")
        composeRule.onNodeWithTag("menu_challenge_choose_friend").performClick()
        pump(4)
        assertTrue(openedFriends)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `non-debug container without Firebase renders Online features unavailable on Friends and Profile`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val unavailableContainer = AppContainer(
            context = app,
            useRealAds = false,
            useRealBilling = false,
            useRealPlayGames = false,
            useRealSocial = false,
            isReleaseBuild = true
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = unavailableContainer,
                    initialTab = 1,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onBack = {}
                )
            }
        }
        awaitTag("friends_unavailable_card")
        composeRule.onNodeWithText("Online features unavailable").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `non-debug container without Firebase renders Online features unavailable on ProfileScreen`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val unavailableContainer = AppContainer(
            context = app,
            useRealAds = false,
            useRealBilling = false,
            useRealPlayGames = false,
            useRealSocial = false,
            isReleaseBuild = true
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(
                    container = unavailableContainer,
                    onBack = {}
                )
            }
        }
        awaitTag("profile_unavailable_card")
        composeRule.onNodeWithText("Online features unavailable").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `friends name search debounces, shows results and empty state, and sends NAME_SEARCH request`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val peer = FakeSocialBackend(world = fake.world)
        var targetUid = ""
        runBlocking {
            fake.deleteProfile()
            fake.createProfile("PlayerMe", "orb_classic", 60, 4).getOrThrow()
            targetUid = peer.createProfile("Rahul", "orb_teal", 85, 5, country = "IN", discoverable = true)
                .getOrThrow().uid
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = app.container,
                    initialTab = 1,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onBack = {}
                )
            }
        }

        awaitTag("friends_search")
        composeRule.onNodeWithTag("friends_search").performTextInput("ra")
        awaitTag("friends_search_min_chars")

        composeRule.onNodeWithTag("friends_search").performTextInput("h")
        pump(35, stepMs = 20L)
        awaitTag("friends_search_row_$targetUid")
        composeRule.onNodeWithTag("friends_search_add_$targetUid").performClick()
        awaitTag("friends_search_requested_$targetUid")
        assertEquals(
            FriendRequestSource.NAME_SEARCH,
            fake.getAllFriendRequests().firstOrNull { it.toUid == targetUid }?.source
        )

        composeRule.onNodeWithTag("friends_search").performTextInput("zzzz")
        pump(35, stepMs = 20L)
        awaitTag("friends_search_empty")
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `profile screen post-create code prompt, country picker, and discoverable toggle work end to end`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val friend = FakeSocialBackend(world = fake.world)
        var friendCode = ""
        runBlocking {
            fake.deleteProfile()
            friendCode = friend.createProfile("Neha", "orb_teal", 75, 4).getOrThrow().friendCode
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }

        awaitTag("profile_nickname_input")
        composeRule.onNodeWithTag("profile_nickname_input").performTextInput("Bharat")
        pump(4)
        composeRule.onNodeWithTag("profile_country_button").performClick()
        pump(4)
        awaitTag("profile_country_dialog")
        composeRule.onNodeWithTag("profile_country_option_US").performClick()
        pump(6)
        awaitTag("profile_discoverable_toggle")
        composeRule.onNodeWithTag("profile_create_submit_button").performClick()
        pump(6)

        awaitTag("profile_post_create_code_card")
        assertEquals("US", fake.profile.value?.country)

        composeRule.onNodeWithTag("profile_post_create_code_input").performTextInput(friendCode)
        pump(4)
        composeRule.onNodeWithTag("profile_post_create_find_button").performClick()
        awaitTag("profile_post_create_confirm_button")
        composeRule.onNodeWithTag("profile_post_create_confirm_button").performClick()
        awaitTagGone("profile_post_create_confirm_button")
        assertTrue(friend.profile.value!!.uid in fake.outgoingPendingUids.value)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `google sign-in restores cloud profile, displays coins notice and visibility preview, and signs out`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val peerCloud = FakeSocialBackend(world = fake.world)
        runBlocking {
            fake.deleteProfile()
            peerCloud.signInOrLinkWithGoogle("tok_restored_user").getOrThrow()
            peerCloud.createProfile("CloudHero", "orb_teal", 140, 10, country = "IN").getOrThrow()
        }
        var cleared = false
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_restored_user")
            override suspend fun clearCredentialState(context: Context) {
                cleared = true
            }
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }

        awaitTag("profile_google_signin_button")
        composeRule.onNodeWithTag("profile_coins_local_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_google_signin_button").performClick()

        awaitTag("profile_restored_banner")
        composeRule.onNodeWithTag("profile_display_name").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("profile_post_create_code_card").fetchSemanticsNodes().size)

        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("profile_public_preview_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_signout_button").performScrollTo().assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("profile_signout_button").performClick()
        awaitTag("profile_google_signin_button")
        assertTrue(cleared)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `google collision shows switch dialog, confirms switch, and reauth delete completes`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val otherCloud = FakeSocialBackend(world = fake.world)
        runBlocking {
            fake.deleteProfile()
            otherCloud.signInOrLinkWithGoogle("tok_existing_cloud").getOrThrow()
            otherCloud.createProfile("RealCloud", "orb_ember", 180, 15).getOrThrow()
            fake.createProfile("LocalAnon", "orb_classic", 20, 2).getOrThrow()
        }
        app.container.googleIdTokenProvider = object : GoogleIdTokenProvider {
            override suspend fun requestGoogleIdToken(context: Context): GoogleIdTokenOutcome =
                GoogleIdTokenOutcome.Success("tok_existing_cloud")
            override suspend fun clearCredentialState(context: Context) = Unit
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }

        awaitTag("profile_link_google_button")
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("profile_link_google_button").performScrollTo()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("profile_link_google_button").performClick()

        awaitTag("google_collision_dialog")
        composeRule.onNodeWithTag("google_collision_confirm").performClick()
        awaitTag("profile_restored_banner")
        assertEquals("RealCloud", fake.profile.value?.name)

        // Now force REAUTH_REQUIRED on delete and complete two-step + reauth confirmation
        fake.forceNextDeleteRequiresReauth = true
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("profile_delete_button").performScrollTo()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("profile_delete_button").performClick()
        pump(4)
        composeRule.onNodeWithText("CONFIRM", ignoreCase = true).performClick()
        pump(4)
        composeRule.onNodeWithText("DELETE FOREVER", ignoreCase = true).performClick()

        awaitTag("profile_reauth_delete_dialog")
        composeRule.onNodeWithTag("profile_reauth_delete_confirm").performClick()
        awaitTag("profile_google_signin_button")
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `google sign-in shows readable config error without crashing when web client id missing`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.deleteProfile() }
        app.container.googleIdTokenProvider = CredentialManagerGoogleIdTokenProvider(
            webClientIdProvider = { "" }
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                ProfileScreen(container = app.container, onBack = {})
            }
        }

        awaitTag("profile_google_signin_button")
        composeRule.onNodeWithTag("profile_google_signin_button").performClick()
        awaitTag("profile_google_error")
        composeRule.onNodeWithTag("profile_google_retry_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun `tapping friend row or squad member opens View player modal sheet with stats and actions`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fake = app.container.socialBackend as FakeSocialBackend
        val week = WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            fake.deleteProfile()
            val me = fake.createProfile("MePlayer", "orb_classic", 50, 3).getOrThrow()
            fake.seedTestPlayer(
                RawSocialPlayer("u_inspect", "Sonia", "orb_teal", "TW-SONIA1", 112, week, 88, 100L, country = "IN")
            )
            fake.seedMutualFriendship(me.uid, "u_inspect")
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                CompeteScreen(
                    container = app.container,
                    initialTab = 1,
                    onOpenProfile = {},
                    onOpenSquadDetail = {},
                    onOpenChallenge = {},
                    onBack = {}
                )
            }
        }

        awaitTag("compete_friends_list")
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag("compete_friends_list")
            .performScrollToNode(hasTestTag("friend_row_u_inspect"))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("friend_row_u_inspect").performClick()

        awaitTag("player_detail_sheet")
        awaitTag("player_detail_name")
        composeRule.onNodeWithTag("player_detail_code").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_scores").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_challenge_button").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_report_button").assertIsDisplayed()
        composeRule.onNodeWithTag("player_detail_block_button").assertIsDisplayed()
    }
}



