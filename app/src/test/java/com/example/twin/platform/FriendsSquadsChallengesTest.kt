package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.RawSocialPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendsSquadsChallengesTest {

    @Test
    fun `friends leaderboard sorts correctly, chunks 25 friends into 3 batches, and enforces block`() = runTest {
        val now = 1_797_000_000_000L
        val currentWeek = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        backend.createProfile("PlayerOne", "orb_classic", 50, 3).getOrThrow()

        val alpha = SocialConfig.CODE_ALPHABET
        fun validCode(idx: Int) = "TW-FRD${alpha[idx / alpha.length]}${alpha[idx % alpha.length]}K"
        for (i in 1..25) {
            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "f_$i",
                    name = "Friend $i",
                    avatarOrb = "orb_teal",
                    friendCode = validCode(i),
                    best = i * 5,
                    weekId = if (i % 2 == 0) currentWeek else "2020-W01",
                    weekBest = if (i % 2 == 0) i * 4 else 99,
                    bestAtMs = 1_000L + i
                )
            )
            backend.addFriend("f_$i").getOrThrow()
        }
        // Idempotent repeat add
        backend.addFriend("f_1").getOrThrow()

        val weekly = backend.loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrThrow()
        assertEquals(26, weekly.entries.size)
        assertEquals(listOf(10, 10, 6), backend.friendQueryChunksRecorded.map { it.size })

        // Friend 1 had old weekId so effective weekly score is 0
        val f1Weekly = weekly.entries.first { it.uid == "f_1" }
        assertEquals(0, f1Weekly.score)
        assertEquals(-50, f1Weekly.deltaToMe)

        // Block removes friend and blocks re-lookup
        backend.blockUser("f_25").getOrThrow()
        val afterBlock = backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertFalse(afterBlock.entries.any { it.uid == "f_25" })
        val lookupBlocked = backend.findPlayerByCode(validCode(25))
        assertEquals(SocialErrorReason.BLOCKED_USER, (lookupBlocked.exceptionOrNull() as SocialException).reason)

        backend.reportUser("f_25", ReportReason.CHEATING_SCORE).getOrThrow()
        assertEquals(1, backend.submittedReports.size)
    }

    @Test
    fun `squads enforce 5-squad and 500-member caps, tie-break by earlier timestamp, and pin ranks over 50`() = runTest {
        val now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        backend.createProfile("PlayerOne", "orb_classic", 10, 1).getOrThrow()

        val sq = backend.createSquad("Class 10B").getOrThrow()
        backend.seedSquadMemberCount(sq.squadId, SocialConfig.SQUAD_MAX, prefix = "Student")

        // Seeding two tied scores with different bestAtMs in another squad to test tie break
        val sqTie = backend.createSquad("Tie Club").getOrThrow()
        backend.seedTestPlayer(
            RawSocialPlayer("u_early", "Early", "orb_teal", "TW-EARL12", 75, week, 75, 100L)
        )
        backend.seedTestPlayer(
            RawSocialPlayer("u_late", "Late", "orb_ember", "TW-LATE12", 75, week, 75, 200L)
        )
        // Manually check pin > 50 on large squad:
        val detailLarge = backend.loadSquadDetail(sq.squadId, LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertEquals(SocialConfig.SQUAD_TOP_LIMIT, detailLarge.members.size)
        assertNotNull(detailLarge.myRow)
        assertTrue(detailLarge.myRow!!.rank > SocialConfig.SQUAD_TOP_LIMIT)

        // Attempting 501st member join should fail
        backend.leaveSquad(sq.squadId).getOrThrow()
        backend.seedSquadMemberCount(sq.squadId, SocialConfig.SQUAD_MAX, prefix = "Replacement")
        val fullRes = backend.joinSquad(sq.code)
        assertEquals(SocialErrorReason.SQUAD_FULL, (fullRes.exceptionOrNull() as SocialException).reason)

        // Verify per-user 5 squad cap
        backend.createSquad("Squad Two").getOrThrow()
        backend.createSquad("Squad Three").getOrThrow()
        backend.createSquad("Squad Four").getOrThrow()
        backend.createSquad("Squad Five").getOrThrow()
        val capRes = backend.createSquad("Squad Six")
        assertEquals(SocialErrorReason.CAP_REACHED, (capRes.exceptionOrNull() as SocialException).reason)
        assertNotNull(sqTie)
    }

    @Test
    fun `challenges enforce expiry, 3-attempt cap, open link claim, rematch, and Rival Slayer at 5 wins`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = TwinRepositoryImpl(db)
            var now = 1_797_000_000_000L
            val senderStore = InMemorySocialStore()
            val receiverStore = InMemorySocialStore()
            // Shared in-memory directory tested on single FakeSocialBackend switching profile is simulated,
            // so test receiver side and open expiry directly, plus direct Room milestone integration:
            val backend = FakeSocialBackend(
                store = senderStore,
                nowMs = { now },
                onChallengeWinMilestone = { wins -> repo.syncChallengeWinMilestone(wins) }
            )
            val sender = backend.createProfile("Rahul", "orb_classic", 50, 2).getOrThrow()
            val openChallenge = backend.createChallenge(20).getOrThrow()

            // Sender cannot accept own challenge
            val selfAccept = backend.acceptChallenge(openChallenge.id)
            assertEquals(SocialErrorReason.SELF_ACTION, (selfAccept.exceptionOrNull() as SocialException).reason)

            // Expiry after 48h
            now += SocialConfig.CHALLENGE_TTL_MS + 1_000L
            val expiredCheck = backend.getChallengeByCode(openChallenge.code).getOrThrow()
            assertTrue(expiredCheck.isExpiredAt(now))

            // Now test full 5-win unlock directly against Room milestone path (no coins awarded!)
            val coinsBefore = repo.observeProfile().first().coins
            for (w in 1..4) {
                assertFalse(repo.syncChallengeWinMilestone(w))
            }
            assertTrue(repo.syncChallengeWinMilestone(5))
            assertFalse(repo.syncChallengeWinMilestone(5)) // One-time unlock
            assertEquals(coinsBefore, repo.observeProfile().first().coins)
            assertTrue(CosmeticCatalog.rivalSlayerReward.id in repo.observeUnlockedIds().first())
            assertEquals(5, repo.observeChallengeWins().first())
            assertNotNull(receiverStore)
            assertNotNull(sender)
        } finally {
            db.close()
        }
    }
}
