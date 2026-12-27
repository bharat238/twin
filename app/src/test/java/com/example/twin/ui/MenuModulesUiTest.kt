package com.example.twin.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.ui.screens.MenuScreen
import com.example.twin.ui.screens.menu.MenuModulesState
import com.example.twin.ui.screens.menu.MenuStreakAndTipStrip
import com.example.twin.ui.screens.menu.RankHero
import com.example.twin.ui.screens.menu.RankHeroState
import com.example.twin.ui.screens.menu.StreakStripState
import com.example.twin.ui.theme.TwinTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MenuModulesUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeGames = app.container.playGamesManager as? FakePlayGamesManager
        fakeGames?.setTestSignedIn(false, null)
        fakeGames?.fakeMyRank = null
        fakeGames?.simulateRankOffline = false
        runBlocking {
            val fakeSocial = app.container.socialBackend as? FakeSocialBackend
            fakeSocial?.removeTestPlayer("u_rank_top_1")
            fakeSocial?.removeTestPlayer("u_rank_top_2")
            app.container.socialBackend.deleteProfile()
        }
    }

    private fun pump(steps: Int = 10, stepMs: Long = 16L) {
        repeat(steps) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(stepMs, TimeUnit.MILLISECONDS)
            composeRule.mainClock.advanceTimeBy(stepMs)
            composeRule.mainClock.advanceTimeByFrame()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compact 360x640 at 1_3x font scale keeps PLAY centered within 8 percent and shows RankHero and ChallengeFriendCard`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeSocial = app.container.socialBackend as FakeSocialBackend
        val week = WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            fakeSocial.signInOrLinkWithGoogle("fake_id_token_menu_test").getOrThrow()
            fakeSocial.createProfile("Player", "orb_classic", 81, 5).getOrThrow()
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_1", "TopOne", "orb_teal", "TW-TOP001", 120, week, 120, 100L))
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_2", "TopTwo", "orb_teal", "TW-TOP002", 100, week, 100, 100L))
        }
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, 1.3f)) {
                TwinTheme {
                    MenuScreen(
                        container = app.container,
                        profile = PlayerProfile(coins = 120, bestScore = 81),
                        settings = GameSettings(
                            reducedMotion = true,
                            hasSeenHowTo = true,
                            lastPlayDayEpoch = today,
                            streakCount = 3,
                            bestStreak = 3,
                            playedDaysMask = 0b111
                        ),
                        onPlay = {},
                        onOpenRanking = {},
                        onOpenSkins = {},
                        onOpenSettings = {},
                        onOpenPremium = {},
                        onExitApp = {}
                    )
                }
            }
        }
        pump(20)

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNode(
            hasText("YOUR BEST") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText("81") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText("World rank #3", substring = true) and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_send").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_skins_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_settings_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("menu_goal_strip").fetchSemanticsNodes().isEmpty())

        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val tilesBounds = composeRule.onNodeWithTag("menu_ranking_button").getUnclippedBoundsInRoot()

        val rootHeight = (rootBounds.bottom - rootBounds.top).value
        val playMidY = ((playBounds.top + playBounds.bottom) / 2f).value
        val rootMidY = ((rootBounds.top + rootBounds.bottom) / 2f).value
        val driftFraction = abs(playMidY - rootMidY) / rootHeight
        assertTrue(
            "PLAY must remain vertically centered within 8% (drift=$driftFraction)",
            driftFraction <= 0.08f
        )
        assertTrue("PLAY must not be clipped at bottom", playBounds.bottom <= rootBounds.bottom)
        assertTrue("Tiles must not be clipped at bottom", tilesBounds.bottom <= rootBounds.bottom)
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp")
    fun `short 360x560 hides streak strip first while keeping RankHero, ChallengeFriendCard, and PLAY visible`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 120, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 3,
                        bestStreak = 3,
                        playedDaysMask = 0b111
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_ranking_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `very short 320x480 hides streak and RankHero while keeping PLAY visible`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 120, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 3,
                        bestStreak = 3,
                        playedDaysMask = 0b111
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("menu_rank_hero").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `new player sees First Run, Daily Tip, and locked ChallengeFriendCard without streak chip, PLAY centered within 8 percent`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        runBlocking { app.container.socialBackend.createProfile("Starter", "orb_classic", 0, 0) }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 0, bestScore = 0),
                    settings = GameSettings(reducedMotion = true, hasSeenHowTo = true),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNodeWithText("Score 10 to enter the ranking").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_challenge_card").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_daily_tip").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("menu_streak_chip").fetchSemanticsNodes().isEmpty())

        // Verify PLAY remains within 8% of vertical center on 411x891
        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val rootHeight = (rootBounds.bottom - rootBounds.top).value
        val driftFraction = abs(((playBounds.top + playBounds.bottom) / 2f).value - ((rootBounds.top + rootBounds.bottom) / 2f).value) / rootHeight
        assertTrue("PLAY drift $driftFraction exceeded 8%", driftFraction <= 0.08f)

        // Clicking locked Challenge card triggers explanation snackbar
        composeRule.onNodeWithTag("menu_challenge_card").performClick()
        composeRule.awaitText("Reach a score of 10 first")
        composeRule.onNodeWithText("Reach a score of 10 first").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `signed out record holder sees sign-in hint, ChallengeFriendCard, and compete badge caps at 9+`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val today = LocalDate.now().toEpochDay()
        val week = WeekClock.weekId(System.currentTimeMillis())
        val fake = app.container.socialBackend as FakeSocialBackend
        runBlocking {
            fake.createProfile("PlayerMe", "orb_classic", 81, 5).getOrThrow()
            for (i in 1..10) {
                val uid = "req_$i"
                fake.seedTestPlayer(RawSocialPlayer(uid, "Player$i", "orb_teal", "TW-REQ23%d%d".format(i / 10 + 2, (i % 8) + 2), 50, week, 50, 100L + i))
                fake.seedIncomingFriendRequest(uid, FriendRequestSource.CODE, createdAtMs = 1000L + i)
            }
            fake.loadFriendRequests(forceRefresh = true).getOrThrow()
        }

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                MenuScreen(
                    container = app.container,
                    profile = PlayerProfile(coins = 200, bestScore = 81),
                    settings = GameSettings(
                        reducedMotion = true,
                        hasSeenHowTo = true,
                        lastPlayDayEpoch = today,
                        streakCount = 1,
                        bestStreak = 1,
                        playedDaysMask = 0b1
                    ),
                    onPlay = {},
                    onOpenRanking = {},
                    onOpenSkins = {},
                    onOpenSettings = {},
                    onOpenPremium = {},
                    onExitApp = {}
                )
            }
        }
        pump(12)

        composeRule.onNodeWithTag("menu_rank_signin").assertIsDisplayed()
        composeRule.onNodeWithText("YOUR RECORD").assertIsDisplayed()
        composeRule.onNode(
            hasText("BEST 81") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("menu_streak_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_compete_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("menu_compete_badge").assertTextEquals("9+")
    }

    private fun getTextLayoutResult(tagOrMatcher: androidx.compose.ui.test.SemanticsNodeInteraction): TextLayoutResult {
        val node = tagOrMatcher.fetchSemanticsNode()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
            ?: error("Node does not expose GetTextLayoutResult: ${node.config}")
        val list = mutableListOf<TextLayoutResult>()
        val ok = action(list)
        assertTrue("GetTextLayoutResult failed", ok && list.isNotEmpty())
        return list.first()
    }

    private fun assertNoTextOverflow(
        matcher: androidx.compose.ui.test.SemanticsNodeInteraction,
        label: String,
        maxLinesAllowed: Int = 2,
        parentBounds: androidx.compose.ui.unit.DpRect? = null
    ) {
        val layout = getTextLayoutResult(matcher)
        assertTrue("$label exceeded $maxLinesAllowed lines (got ${layout.lineCount})", layout.lineCount <= maxLinesAllowed)
        val anyEllipsized = (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
        assertFalse("$label is ellipsized", anyEllipsized)
        if (parentBounds != null) {
            val b = matcher.getUnclippedBoundsInRoot()
            assertTrue(
                "$label clipped outside parent ($b vs $parentBounds)",
                b.left >= parentBounds.left && b.right <= parentBounds.right &&
                    b.top >= parentBounds.top && b.bottom <= parentBounds.bottom
            )
        }
    }

    private fun assertMenuLayout(
        label: String,
        themeChoice: ThemeChoice,
        fontScale: Float,
        bestScore: Int = 110
    ) {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val fakeSocial = app.container.socialBackend as FakeSocialBackend
        val week = WeekClock.weekId(System.currentTimeMillis())
        runBlocking {
            fakeSocial.deleteProfile()
            fakeSocial.removeTestPlayer("u_rank_top_1")
            fakeSocial.removeTestPlayer("u_rank_top_2")
            fakeSocial.signInOrLinkWithGoogle("fake_id_token_layout_$label").getOrThrow()
            fakeSocial.createProfile("Player", "orb_classic", bestScore, 5).getOrThrow()
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_1", "TopOne", "orb_teal", "TW-TOP001", 150, week, 150, 100L))
            fakeSocial.seedTestPlayer(RawSocialPlayer("u_rank_top_2", "TopTwo", "orb_teal", "TW-TOP002", 80, week, 80, 100L))
        }
        val today = LocalDate.now().toEpochDay()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, fontScale)) {
                TwinTheme(themeChoice = themeChoice) {
                    MenuScreen(
                        container = app.container,
                        profile = PlayerProfile(coins = 120, bestScore = bestScore),
                        settings = GameSettings(
                            reducedMotion = true,
                            hasSeenHowTo = true,
                            themeChoice = themeChoice,
                            lastPlayDayEpoch = today,
                            streakCount = 3,
                            bestStreak = 3,
                            playedDaysMask = 0b111
                        ),
                        onPlay = {},
                        onOpenRanking = {},
                        onOpenSkins = {},
                        onOpenSettings = {},
                        onOpenPremium = {},
                        onExitApp = {}
                    )
                }
            }
        }
        pump(20)

        // 1. RankHero ranked state: score is hero, "YOUR BEST" caption, "World rank #2 · Top 67%"
        composeRule.onNodeWithTag("menu_rank_hero").assertIsDisplayed()
        composeRule.onNode(hasText("YOUR BEST") and hasAnyAncestor(hasTestTag("menu_rank_hero"))).assertIsDisplayed()
        val scoreNode = composeRule.onNode(hasText(bestScore.toString()) and hasAnyAncestor(hasTestTag("menu_rank_hero")))
        val rankSubNode = composeRule.onNode(
            hasText("World rank #2 · Top 67%") and hasAnyAncestor(hasTestTag("menu_rank_hero"))
        )
        scoreNode.assertIsDisplayed()
        rankSubNode.assertIsDisplayed()
        val scoreFont = getTextLayoutResult(scoreNode).layoutInput.style.fontSize.value
        val rankSubFont = getTextLayoutResult(rankSubNode).layoutInput.style.fontSize.value
        assertTrue("$label score ($scoreFont) must be larger than rank line ($rankSubFont)", scoreFont > rankSubFont)
        val heroBounds = composeRule.onNodeWithTag("menu_rank_hero").getUnclippedBoundsInRoot()
        assertNoTextOverflow(scoreNode, "$label rank hero score", maxLinesAllowed = 1, parentBounds = heroBounds)
        assertNoTextOverflow(rankSubNode, "$label rank hero subtitle", maxLinesAllowed = 2, parentBounds = heroBounds)

        // 2. ChallengeFriendCard: single row, SEND vertically centered, no overflow
        val cardBounds = composeRule.onNodeWithTag("menu_challenge_card").getUnclippedBoundsInRoot()
        val sendBounds = composeRule.onNodeWithTag("menu_challenge_send").getUnclippedBoundsInRoot()
        val chooseBounds = composeRule.onNodeWithTag("menu_challenge_choose_friend", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val cardMidY = ((cardBounds.top + cardBounds.bottom) / 2f).value
        val sendMidY = ((sendBounds.top + sendBounds.bottom) / 2f).value
        assertTrue(
            "$label SEND must be vertically centered in ChallengeFriendCard (cardMidY=$cardMidY, sendMidY=$sendMidY)",
            abs(cardMidY - sendMidY) <= 4f
        )
        assertTrue(
            "$label Choose a friend must be to the left of SEND (not stacked above)",
            chooseBounds.right <= sendBounds.left
        )
        assertNoTextOverflow(
            composeRule.onNode(hasText("CHALLENGE A FRIEND"), useUnmergedTree = true),
            "$label challenge title",
            parentBounds = cardBounds
        )
        assertNoTextOverflow(
            composeRule.onNodeWithTag("menu_challenge_subtitle", useUnmergedTree = true),
            "$label challenge subtitle",
            parentBounds = cardBounds
        )

        // 3. MenuStreakAndTipStrip: single horizontal row, vertically centered, no overlap/overflow
        val chipBounds = composeRule.onNodeWithTag("menu_streak_chip", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val dotsBounds = composeRule.onNodeWithContentDescription("Played 3 of the last 7 days", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hintNode = composeRule.onNodeWithTag("menu_streak_hint", useUnmergedTree = true)
        val hintBounds = hintNode.getUnclippedBoundsInRoot()
        val chipMidY = ((chipBounds.top + chipBounds.bottom) / 2f).value
        val dotsMidY = ((dotsBounds.top + dotsBounds.bottom) / 2f).value
        val hintMidY = ((hintBounds.top + hintBounds.bottom) / 2f).value
        assertTrue(
            "$label streak chip, dots, and hint must share one horizontal row (chip=$chipMidY, dots=$dotsMidY, hint=$hintMidY)",
            abs(chipMidY - dotsMidY) <= 6f && abs(chipMidY - hintMidY) <= 6f
        )
        assertTrue(
            "$label streak elements must not overlap (chip.right=${chipBounds.right}, dots.left=${dotsBounds.left}, dots.right=${dotsBounds.right}, hint.left=${hintBounds.left})",
            chipBounds.right <= dotsBounds.left && dotsBounds.right <= hintBounds.left
        )
        assertNoTextOverflow(hintNode, "$label streak hint")

        // 4. PLAY stays centered and fully visible
        val rootBounds = composeRule.onRoot().getUnclippedBoundsInRoot()
        val playBounds = composeRule.onNodeWithTag("menu_play_button").getUnclippedBoundsInRoot()
        val rootHeight = (rootBounds.bottom - rootBounds.top).value
        val playMidY = ((playBounds.top + playBounds.bottom) / 2f).value
        val rootMidY = ((rootBounds.top + rootBounds.bottom) / 2f).value
        val driftFraction = abs(playMidY - rootMidY) / rootHeight
        assertTrue("$label PLAY drift $driftFraction exceeded 8%", driftFraction <= 0.08f)
        assertTrue("$label PLAY clipped at bottom", playBounds.bottom <= rootBounds.bottom)
        composeRule.onNodeWithTag("menu_play_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `home layout 360x640 light fontScale 1_0`() = assertMenuLayout("360x640_light_1.0", ThemeChoice.LIGHT, 1.0f)

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `home layout 360x640 dark fontScale 1_3`() = assertMenuLayout("360x640_dark_1.3", ThemeChoice.DARK, 1.3f)

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun `home layout 360x800 light fontScale 1_0`() = assertMenuLayout("360x800_light_1.0", ThemeChoice.LIGHT, 1.0f)

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun `home layout 360x800 dark fontScale 1_3`() = assertMenuLayout("360x800_dark_1.3", ThemeChoice.DARK, 1.3f)

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `home layout 411x891 light fontScale 1_3`() = assertMenuLayout("411x891_light_1.3", ThemeChoice.LIGHT, 1.3f)

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `home layout 411x891 dark fontScale 1_0`() = assertMenuLayout("411x891_dark_1.0", ThemeChoice.DARK, 1.0f)

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `rank hero ranked omits top percent when null and keeps updated ago text`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TwinTheme {
                RankHero(
                    state = RankHeroState.Ranked(
                        rank = 2L,
                        bestScore = 110,
                        topPercent = null,
                        updatedAgoText = "12m ago"
                    ),
                    reducedMotion = true,
                    onSignInClick = {},
                    onRivalClick = {}
                )
            }
        }
        pump(10)
        composeRule.onNodeWithText("YOUR BEST").assertIsDisplayed()
        composeRule.onNodeWithText("110").assertIsDisplayed()
        composeRule.onNodeWithText("World rank #2 · updated 12m ago").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `streak strip stays single row at 320dp fontScale 1_3 and stacks only below 320dp or above 1_3`() {
        val state = MenuModulesState(
            rankHero = RankHeroState.FirstRun(),
            streak = StreakStripState(streakDays = 3, lastSevenDays = listOf(false, false, false, false, true, true, true), playedToday = true),
            dailyTipIndex = null
        )
        // 320dp width with 16dp ScreenPadding each side = 288dp outer strip width
        composeRule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.3f)) {
                TwinTheme {
                    Box(Modifier.width(320.dp).padding(horizontal = 16.dp)) {
                        MenuStreakAndTipStrip(state = state)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val chip320 = composeRule.onNodeWithTag("menu_streak_chip", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hint320 = composeRule.onNodeWithTag("menu_streak_hint", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val chipMid320 = ((chip320.top + chip320.bottom) / 2f).value
        val hintMid320 = ((hint320.top + hint320.bottom) / 2f).value
        assertEquals("At 320dp and 1.3x, streak strip must stay one row", true, abs(chipMid320 - hintMid320) <= 6f)
        assertTrue("At 320dp and 1.3x, chip must be left of hint", chip320.right < hint320.left)
        assertNoTextOverflow(composeRule.onNodeWithTag("menu_streak_hint", useUnmergedTree = true), "320dp 1.3x hint")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `streak strip stacks below 320dp width`() {
        val state = MenuModulesState(
            rankHero = RankHeroState.FirstRun(),
            streak = StreakStripState(streakDays = 3, lastSevenDays = listOf(false, false, false, false, true, true, true), playedToday = true),
            dailyTipIndex = null
        )
        composeRule.setContent {
            TwinTheme {
                Box(Modifier.width(310.dp).padding(horizontal = 16.dp)) {
                    MenuStreakAndTipStrip(state = state)
                }
            }
        }
        composeRule.waitForIdle()
        val chip = composeRule.onNodeWithTag("menu_streak_chip", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hint = composeRule.onNodeWithText("Play today to keep it", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Below 320dp, hint must stack below chip", hint.top >= chip.bottom)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `streak strip stacks above fontScale 1_3`() {
        val state = MenuModulesState(
            rankHero = RankHeroState.FirstRun(),
            streak = StreakStripState(streakDays = 3, lastSevenDays = listOf(false, false, false, false, true, true, true), playedToday = true),
            dailyTipIndex = null
        )
        composeRule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 1.4f)) {
                TwinTheme {
                    Box(Modifier.width(360.dp).padding(horizontal = 16.dp)) {
                        MenuStreakAndTipStrip(state = state)
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val chip = composeRule.onNodeWithTag("menu_streak_chip", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hint = composeRule.onNodeWithText("Play today to keep it", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Above 1.3x font scale, hint must stack below chip", hint.top >= chip.bottom)
    }
}
