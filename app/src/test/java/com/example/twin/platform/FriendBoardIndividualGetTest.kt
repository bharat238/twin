package com.example.twin.platform

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.BackendSelfTestStatus
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FriendDocFetchResult
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.platform.social.SocialLeaderboardSorter
import com.example.twin.platform.social.fetchFriendProfilesIndividually
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class FriendBoardIndividualGetTest {

    private fun player(uid: String, best: Int, discoverable: Boolean = true, weekId: String = "2026-W51") =
        RawSocialPlayer(
            uid = uid,
            name = "User_$uid",
            avatarOrb = "orb_classic",
            friendCode = "TW-AA22BB",
            best = best,
            weekId = weekId,
            weekBest = best,
            bestAtMs = 1_000L,
            discoverable = discoverable
        )

    @Test
    fun `fetchFriendProfilesIndividually caps concurrency at 5, batches at 50 friends, and includes discoverable=false`() = runTest {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val friends = (1..65).map { "f_$it" }

        val res = fetchFriendProfilesIndividually(
            meUid = "me",
            friendIds = friends,
            maxFriends = SocialConfig.FRIENDS_FETCH_BATCH_LIMIT,
            concurrency = SocialConfig.FRIENDS_FETCH_CONCURRENCY,
            perCallTimeoutMs = 3_000L
        ) { targetUid ->
            val nowActive = active.incrementAndGet()
            maxActive.accumulateAndGet(nowActive, ::maxOf)
            try {
                delay(15L)
                when (targetUid) {
                    "me" -> FriendDocFetchResult.Found(player("me", best = 50))
                    "f_2" -> FriendDocFetchResult.Found(player("f_2", best = 90, discoverable = false))
                    "f_3" -> FriendDocFetchResult.Missing
                    "f_4" -> FriendDocFetchResult.Failed(
                        SocialException(SocialErrorReason.NETWORK_ERROR, "timeout")
                    )
                    else -> FriendDocFetchResult.Found(player(targetUid, best = 20))
                }
            } finally {
                active.decrementAndGet()
            }
        }

        // me + max 50 friends
        assertEquals(51, res.fetchedIds.size)
        assertTrue(maxActive.get() in 1..5)
        // Missing doc pruned; transient failure NOT pruned
        assertEquals(setOf("f_3"), res.missingFriendIds)
        assertEquals(setOf("f_4"), res.failedFriendIds)
        assertFalse("f_4" in res.missingFriendIds)
        // Friend with discoverable == false still shows on friend board
        val board = SocialLeaderboardSorter.buildFriendsEntries(
            meUid = "me",
            players = res.players,
            metric = LeaderboardMetric.ALL_TIME,
            currentWeekId = "2026-W51"
        )
        assertTrue(board.any { it.uid == "f_2" && it.score == 90 })
    }

    @Test
    fun `fake refusing documentId-in still loads discoverable=false friend via individual get and keeps timed-out edges`() = runTest {
        val now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val me = backend.createProfile("Alice", "orb_classic", 40, 2).getOrThrow()

        backend.seedTestPlayer(
            RawSocialPlayer(
                uid = "hidden_bob",
                name = "Bob",
                avatarOrb = "orb_teal",
                friendCode = "TW-BBBB22",
                best = 77,
                weekId = week,
                weekBest = 77,
                bestAtMs = now,
                discoverable = false
            )
        )
        backend.seedTestPlayer(
            RawSocialPlayer(
                uid = "flaky_carl",
                name = "Carl",
                avatarOrb = "orb_classic",
                friendCode = "TW-CCCC33",
                best = 33,
                weekId = week,
                weekBest = 33,
                bestAtMs = now
            )
        )
        backend.seedTestPlayer(
            RawSocialPlayer(
                uid = "deleted_dan",
                name = "Dan",
                avatarOrb = "orb_classic",
                friendCode = "TW-DDDD44",
                best = 10,
                weekId = week,
                weekBest = 10,
                bestAtMs = now
            )
        )
        backend.seedMutualFriendship(me.uid, "hidden_bob")
        backend.seedMutualFriendship(me.uid, "flaky_carl")
        backend.seedMutualFriendship(me.uid, "deleted_dan")

        backend.simulateFriendGetFailures["flaky_carl"] =
            SocialException(SocialErrorReason.PERMISSION_DENIED, "PERMISSION_DENIED on simulated blip")
        backend.friendDocsMissingIds.add("deleted_dan")

        val snap = backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        // Zero whereIn(documentId) chunks ever issued
        assertTrue(backend.friendQueryChunksRecorded.isEmpty())
        // discoverable=false friend appears on my friend board
        assertTrue(snap.entries.any { it.uid == "hidden_bob" && it.score == 77 })
        // Missing doc pruned, transient failure retained
        assertFalse(snap.entries.any { it.uid == "deleted_dan" })
        assertTrue(backend.friendGetsRecorded.contains("hidden_bob"))

        // Verify Self-test runs cleanly and does not change score
        val beforeBest = backend.profile.value?.best
        val steps = backend.runBackendSelfTest()
        assertEquals(4, steps.size)
        assertEquals(BackendSelfTestStatus.PASS, steps[0].status)
        assertEquals(BackendSelfTestStatus.PASS, steps[1].status)
        assertEquals(BackendSelfTestStatus.PASS, steps[2].status)
        assertEquals(beforeBest, backend.profile.value?.best)
    }

    @Test
    fun `fetchFriendProfilesIndividually treats hung call as Failed after timeout and does not prune`() = runTest {
        val res = fetchFriendProfilesIndividually(
            meUid = "me",
            friendIds = listOf("slow_friend"),
            perCallTimeoutMs = 50L
        ) { targetUid ->
            if (targetUid == "slow_friend") {
                delay(500L)
            }
            FriendDocFetchResult.Found(player(targetUid, best = 10))
        }
        assertEquals(emptySet<String>(), res.missingFriendIds)
        assertEquals(setOf("slow_friend"), res.failedFriendIds)
    }
}
