package com.example.twin.platform

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.WorldScope
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.platform.social.SocialLeaderboardSorter
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorldBoardTest {

    private fun player(
        uid: String,
        name: String,
        best: Int,
        weekBest: Int = best,
        weekId: String = WeekClock.weekId(1_700_000_000_000L),
        bestDurationMs: Long = 0L,
        bestAtMs: Long = 1_700_000_000_000L,
        country: String = "IN",
        discoverable: Boolean = true,
        showOnWorldBoard: Boolean = true
    ) = RawSocialPlayer(
        uid = uid,
        name = name,
        avatarOrb = "orb_classic",
        friendCode = "TW-${uid.take(6).uppercase().padEnd(6, '2')}",
        best = best,
        weekId = weekId,
        weekBest = weekBest,
        bestAtMs = bestAtMs,
        bestDurationMs = bestDurationMs,
        discoverable = discoverable,
        showOnWorldBoard = showOnWorldBoard,
        country = country
    )

    @Test
    fun buildWorldEntries_sortsByScoreThenDurationThenTimeAndDecouplesWorldBoardVisibility() {
        val now = 1_700_000_000_000L
        val week = WeekClock.weekId(now)
        val players = listOf(
            player("p1", "SlowMaster", best = 1000, bestDurationMs = 90_000L, bestAtMs = 100L, weekId = week),
            player("p2", "FastMaster", best = 1000, bestDurationMs = 60_000L, bestAtMs = 200L, weekId = week),
            player("p3", "EarlierTie", best = 50, bestDurationMs = 0L, bestAtMs = 50L, weekId = week, discoverable = false, showOnWorldBoard = true),
            player("p4", "LaterTie", best = 50, bestDurationMs = 0L, bestAtMs = 80L, weekId = week),
            player("hidden", "Secret", best = 999, weekId = week, discoverable = true, showOnWorldBoard = false),
            player("blocked", "Troll", best = 998, weekId = week, discoverable = true, showOnWorldBoard = true)
        )

        val snap = SocialLeaderboardSorter.buildWorldEntries(
            meUid = "p4",
            myProfileScore = 50,
            myDiscoverable = true,
            myShowOnWorldBoard = true,
            players = players,
            metric = LeaderboardMetric.ALL_TIME,
            scope = WorldScope.GLOBAL,
            blockedUids = setOf("blocked"),
            currentWeekId = week,
            nowMs = now
        )

        // p3 has discoverable=false but showOnWorldBoard=true so it stays on World Board;
        // hidden has discoverable=true but showOnWorldBoard=false so it is excluded.
        assertEquals(listOf("p2", "p1", "p3", "p4"), snap.entries.map { it.uid })
        assertEquals(listOf(1, 2, 3, 4), snap.entries.map { it.rank })
        assertEquals(4, snap.myRow?.rank)
        assertEquals(4, snap.myExactRank)
        assertTrue(snap.myRow?.isMe == true)
        assertNull(snap.pointsToTop50)
    }

    @Test
    fun buildWorldEntries_capsAt50AndComputesPointsToTop50AndExactRankWhenOutside() {
        val now = 1_700_000_000_000L
        val week = WeekClock.weekId(now)
        val topPlayers = (1..55).map { idx ->
            player(
                uid = "u$idx",
                name = "Player$idx",
                best = 200 - idx, // u50 has 150, u55 has 145
                weekId = week
            )
        }

        val snap = SocialLeaderboardSorter.buildWorldEntries(
            meUid = "u55",
            myProfileScore = 145,
            myDiscoverable = true,
            myShowOnWorldBoard = true,
            players = topPlayers,
            metric = LeaderboardMetric.ALL_TIME,
            scope = WorldScope.GLOBAL,
            currentWeekId = week,
            limit = SocialConfig.WORLD_BOARD_LIMIT,
            nowMs = now,
            myExactRank = 55,
            totalRankedPlayers = 55L
        )

        assertEquals(50, snap.entries.size)
        assertEquals("u1", snap.entries.first().uid)
        assertEquals("u50", snap.entries.last().uid)
        assertNull(snap.myRow)
        assertEquals(55, snap.myExactRank)
        assertEquals(55L, snap.totalRankedPlayers)
        // Cutoff is u50 (150); my score is 145 -> need 6 pts to beat cutoff (151)
        assertEquals(6, snap.pointsToTop50)
    }

    @Test
    fun fakeBackend_filtersCountryAndWeekAndDecoupledVisibilityWithOfflineCacheFallback() = runTest {
        var clock = 1_700_000_000_000L
        val thisWeek = WeekClock.weekId(clock)
        val prevWeek = WeekClock.previousWeekId(clock)
        val world = FakeSocialWorld()

        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { clock }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { clock }, world = world)
        val carol = FakeSocialBackend(InMemorySocialStore(), nowMs = { clock }, world = world)
        val dave = FakeSocialBackend(InMemorySocialStore(), nowMs = { clock }, world = world)

        alice.createProfile("Alice", "orb_classic", localBestScore = 80, lifetimeRuns = 5, country = "IN", discoverable = true, showOnWorldBoard = true).getOrThrow()
        bob.createProfile("Bob", "orb_classic", localBestScore = 120, lifetimeRuns = 5, country = "US", discoverable = true, showOnWorldBoard = true).getOrThrow()
        // Carol is discoverable in name search, hidden from World Board
        carol.createProfile("Carol", "orb_classic", localBestScore = 200, lifetimeRuns = 5, country = "IN", discoverable = true, showOnWorldBoard = false).getOrThrow()
        // Dave is hidden from name search, visible on World Board
        dave.createProfile("Dave", "orb_classic", localBestScore = 150, lifetimeRuns = 5, country = "IN", discoverable = false, showOnWorldBoard = true).getOrThrow()

        // Put a stale previous-week player directly in world
        world.usersByUid["stale"] = player(
            uid = "stale",
            name = "StalePro",
            best = 500,
            weekBest = 500,
            weekId = prevWeek,
            country = "IN",
            discoverable = true,
            showOnWorldBoard = true
        )

        // Global All-Time excludes board-hidden Carol, keeps name-hidden Dave
        val globalAll = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertEquals(listOf("StalePro", "Dave", "Bob", "Alice"), globalAll.entries.map { it.name })
        assertEquals(4, globalAll.myRow?.rank)
        assertEquals(4L, globalAll.totalRankedPlayers)
        assertFalse(globalAll.fromCache)

        // Name search finds board-hidden Carol and excludes name-hidden Dave
        val foundCarol = alice.searchPlayersByName("carol").getOrThrow()
        assertTrue(foundCarol.any { it.name == "Carol" })
        val foundDave = alice.searchPlayersByName("dave").getOrThrow()
        assertTrue(foundDave.isEmpty())

        // Global This Week excludes stale previous-week player and board-hidden Carol
        val globalWeek = alice.loadWorldLeaderboard(LeaderboardMetric.THIS_WEEK, countryCode = null, forceRefresh = true).getOrThrow()
        assertEquals(listOf("Dave", "Bob", "Alice"), globalWeek.entries.map { it.name })
        assertEquals(thisWeek, WeekClock.weekId(clock))

        // Country All-Time ("IN") excludes US Bob and board-hidden Carol
        val countryIn = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = "IN", forceRefresh = true).getOrThrow()
        assertEquals(listOf("StalePro", "Dave", "Alice"), countryIn.entries.map { it.name })
        assertEquals(WorldScope.COUNTRY, countryIn.scope)
        assertEquals("IN", countryIn.countryCode)

        // Board-hidden user gets myShowOnWorldBoard = false and is omitted from entries
        val carolView = carol.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertFalse(carolView.myShowOnWorldBoard)
        assertTrue(carolView.myDiscoverable)
        assertNull(carolView.myRow)
        assertFalse(carolView.entries.any { it.name == "Carol" })

        // Toggling setShowOnWorldBoard(false) on Alice hides her from World Board without changing discoverable
        alice.setShowOnWorldBoard(false).getOrThrow()
        val aliceHiddenBoard = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertFalse(aliceHiddenBoard.myShowOnWorldBoard)
        assertTrue(aliceHiddenBoard.myDiscoverable)
        assertFalse(aliceHiddenBoard.entries.any { it.name == "Alice" })
        alice.setShowOnWorldBoard(true).getOrThrow()

        // Toggling setDiscoverable(false) on Alice keeps her on World Board
        alice.setDiscoverable(false).getOrThrow()
        val aliceNoSearch = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertTrue(aliceNoSearch.myShowOnWorldBoard)
        assertFalse(aliceNoSearch.myDiscoverable)
        assertTrue(aliceNoSearch.entries.any { it.name == "Alice" })

        // Offline fallback serves cached snapshot with fromCache = true
        alice.simulateNetworkError = true
        val offlineSnap = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertTrue(offlineSnap.fromCache)
        assertEquals(listOf("StalePro", "Dave", "Bob", "Alice"), offlineSnap.entries.map { it.name })

        // Blocking Bob clears cache; offline request for blocked-invalidated cache now fails with NETWORK_ERROR
        alice.blockUser(bob.profile.value!!.uid).getOrThrow()
        val offlineAfterBlock = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true)
        assertTrue(offlineAfterBlock.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (offlineAfterBlock.exceptionOrNull() as? SocialException)?.reason)

        // Once back online, Bob is excluded
        alice.simulateNetworkError = false
        val afterBlock = alice.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertEquals(listOf("StalePro", "Dave", "Alice"), afterBlock.entries.map { it.name })
        assertNotNull(afterBlock.myRow)
    }

    @Test
    fun fakeBackend_computesTruthfulExactRankAndTotalWhenOutsideTop50() = runTest {
        val clock = 1_700_000_000_000L
        val week = WeekClock.weekId(clock)
        val world = FakeSocialWorld()
        val me = FakeSocialBackend(InMemorySocialStore(), nowMs = { clock }, world = world)
        me.createProfile("Runner55", "orb_classic", localBestScore = 145, lifetimeRuns = 3, country = "IN", discoverable = false, showOnWorldBoard = true).getOrThrow()
        (1..54).forEach { idx ->
            world.usersByUid["u$idx"] = player(
                uid = "u$idx",
                name = "Top$idx",
                best = 200 - idx, // u50=150, u54=146
                weekId = week,
                discoverable = false,
                showOnWorldBoard = true
            )
        }

        val snap = me.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true).getOrThrow()
        assertEquals(50, snap.entries.size)
        assertNull(snap.myRow)
        assertEquals(55, snap.myExactRank)
        assertEquals(55L, snap.totalRankedPlayers)
        assertEquals(6, snap.pointsToTop50)
    }

    @Test
    fun unavailableBackend_returnsNetworkErrorForWorldLeaderboard() = runTest {
        val unavailable = UnavailableSocialBackend(InMemorySocialStore())
        val res = unavailable.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, countryCode = null, forceRefresh = true)
        assertTrue(res.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (res.exceptionOrNull() as? SocialException)?.reason)
    }
}
