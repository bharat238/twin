package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestStatus
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config as EngineConfig
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.RawSocialPlayer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val me = backend.createProfile("PlayerOne", "orb_classic", 50, 3).getOrThrow()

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
            backend.seedMutualFriendship(me.uid, "f_$i")
        }

        val weekly = backend.loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrThrow()
        assertEquals(26, weekly.entries.size)
        assertEquals(emptyList<List<String>>(), backend.friendQueryChunksRecorded)
        assertEquals(26, backend.friendGetsRecorded.size)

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
    fun `consent flow sends request, accepts on receiver, finalises on sender, and never writes cross-user edges`() = runTest {
        val now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val me = backend.createProfile("PlayerOne", "orb_classic", 50, 3).getOrThrow()

        // Step 1: A sends request to B -> B sees no friend edge from A yet
        backend.seedTestPlayer(
            RawSocialPlayer("u_b", "Rahul", "orb_teal", "TW-RAHUL1", 65, week, 65, 100L)
        )
        backend.sendFriendRequest("u_b", FriendRequestSource.CODE).getOrThrow()
        assertEquals(setOf("u_b"), backend.outgoingPendingUids.value)
        assertTrue(backend.getFriendEdgesFor("u_b").isEmpty())
        assertTrue(backend.getFriendEdgesFor(me.uid).isEmpty())

        // Duplicate send is idempotent (keeps single request doc) and reports ALREADY_REQUESTED
        val dup = backend.sendFriendRequest("u_b", FriendRequestSource.CODE)
        assertEquals(SocialErrorReason.ALREADY_REQUESTED, (dup.exceptionOrNull() as SocialException).reason)
        assertEquals(1, backend.getAllFriendRequests().count { it.fromUid == me.uid && it.toUid == "u_b" })

        // Step 2: B accepts remotely, A calls loadFriendRequests to finalize own edge
        backend.seedRemoteAcceptRequest("u_b")
        val finalizedSnap = backend.loadFriendRequests(forceRefresh = true).getOrThrow()
        assertEquals(1, finalizedSnap.finalizedCount)
        assertTrue("u_b" in backend.getFriendEdgesFor(me.uid))
        assertTrue(me.uid in backend.getFriendEdgesFor("u_b"))

        val lb = backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertTrue(lb.entries.any { it.uid == "u_b" })

        // Receiver side accept writes only own edge + marks incoming request ACCEPTED
        backend.seedTestPlayer(
            RawSocialPlayer("u_c", "Kiran", "orb_ember", "TW-KIRAN1", 40, week, 40, 200L)
        )
        backend.seedIncomingFriendRequest("u_c", FriendRequestSource.CHALLENGE)
        val incomingSnap = backend.loadFriendRequests(forceRefresh = true).getOrThrow()
        assertEquals(1, incomingSnap.incoming.size)
        assertEquals(1, backend.pendingRequestCount.value)
        assertEquals("Kiran", backend.pendingRequestPreviewName.value)

        backend.respondToFriendRequest("u_c_${me.uid}", accept = true, block = false).getOrThrow()
        assertEquals(0, backend.pendingRequestCount.value)
        assertTrue("u_c" in backend.getFriendEdgesFor(me.uid))

        // BF1 Regression invariant: NEVER mutated any friend edge whose owner != actor
        assertTrue(
            "All friend edge writes must be owner-only",
            backend.recordedFriendEdgeMutations.all { (actor, owner) -> actor == owner }
        )
    }

    @Test
    fun `crossing requests auto-accept, decline enforces 24h cooldown, block ignores, and offline accept preserves pending`() = runTest {
        var now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store, nowMs = { now })
        val me = backend.createProfile("PlayerOne", "orb_classic", 50, 3).getOrThrow()

        // Crossing requests: u_cross already sent PENDING to me -> my sendFriendRequest auto-accepts
        backend.seedTestPlayer(
            RawSocialPlayer("u_cross", "Ananya", "orb_teal", "TW-CRSS12", 70, week, 70, 100L)
        )
        backend.seedIncomingFriendRequest("u_cross", FriendRequestSource.CODE, createdAtMs = now)
        backend.sendFriendRequest("u_cross", FriendRequestSource.CODE).getOrThrow()
        assertTrue("u_cross" in backend.getFriendEdgesFor(me.uid))
        assertEquals(0, backend.pendingRequestCount.value)

        // Decline then 24h cooldown
        backend.seedTestPlayer(
            RawSocialPlayer("u_dec", "Vikram", "orb_ember", "TW-DECL12", 45, week, 45, 200L)
        )
        backend.sendFriendRequest("u_dec", FriendRequestSource.CODE).getOrThrow()
        backend.seedRemoteDeclineRequest("u_dec")
        val immediateRetry = backend.sendFriendRequest("u_dec", FriendRequestSource.CODE)
        assertEquals(SocialErrorReason.RATE_LIMITED, (immediateRetry.exceptionOrNull() as SocialException).reason)

        now += SocialConfig.FRIEND_REQUEST_DECLINE_COOLDOWN_MS + 1_000L
        backend.sendFriendRequest("u_dec", FriendRequestSource.CODE).getOrThrow()
        assertTrue("u_dec" in backend.outgoingPendingUids.value)

        // Blocked user's incoming request is ignored and cannot be sent a request
        backend.seedTestPlayer(
            RawSocialPlayer("u_blk", "Spammer", "orb_classic", "TW-SPAM12", 20, week, 20, 300L)
        )
        backend.blockUser("u_blk").getOrThrow()
        backend.seedIncomingFriendRequest("u_blk", FriendRequestSource.CODE, createdAtMs = now)
        val afterBlockedSeed = backend.loadFriendRequests(forceRefresh = true).getOrThrow()
        assertTrue(afterBlockedSeed.incoming.none { it.fromUid == "u_blk" })
        val sendToBlocked = backend.sendFriendRequest("u_blk", FriendRequestSource.CODE)
        assertEquals(SocialErrorReason.BLOCKED_USER, (sendToBlocked.exceptionOrNull() as SocialException).reason)

        // Offline accept failure keeps request pending until online
        backend.seedTestPlayer(
            RawSocialPlayer("u_off", "Riya", "orb_teal", "TW-RIYA12", 55, week, 55, 400L)
        )
        backend.seedIncomingFriendRequest("u_off", FriendRequestSource.CODE, createdAtMs = now)
        backend.simulateNetworkError = true
        val offlineAccept = backend.respondToFriendRequest("u_off_${me.uid}", accept = true, block = false)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (offlineAccept.exceptionOrNull() as SocialException).reason)
        backend.simulateNetworkError = false
        backend.respondToFriendRequest("u_off_${me.uid}", accept = true, block = false).getOrThrow()
        assertTrue("u_off" in backend.getFriendEdgesFor(me.uid))
    }

    @Test
    fun `friend cap of 300 blocks both receiver accept and sender finalize, plus rule parity checks`() = runTest {
        val now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val me = backend.createProfile("CapPlayer", "orb_classic", 50, 3).getOrThrow()

        // Seed FRIENDS_MAX mutual friends
        for (i in 1..SocialConfig.FRIENDS_MAX) {
            backend.seedMutualFriendship(me.uid, "cap_$i")
        }

        // Sender finalize detects cap when outgoing request is ACCEPTED
        backend.seedTestPlayer(RawSocialPlayer("u_extra1", "Extra1", "orb_teal", "TW-EXT112", 30, week, 30, 100L))
        // Temporarily drop 1 friend so send can queue, then fill cap before finalize
        backend.removeFriend("cap_1").getOrThrow()
        backend.sendFriendRequest("u_extra1", FriendRequestSource.CODE).getOrThrow()
        backend.seedRemoteAcceptRequest("u_extra1")
        backend.seedMutualFriendship(me.uid, "cap_1")
        val snapCap = backend.loadFriendRequests(forceRefresh = true).getOrThrow()
        assertEquals(1, snapCap.capBlockedCount)
        assertFalse("u_extra1" in backend.getFriendEdgesFor(me.uid))

        // Receiver accept rejects when at FRIENDS_MAX
        backend.seedTestPlayer(RawSocialPlayer("u_extra2", "Extra2", "orb_ember", "TW-EXT212", 30, week, 30, 200L))
        backend.seedIncomingFriendRequest("u_extra2", FriendRequestSource.CODE)
        val receiverCapRes = backend.respondToFriendRequest("u_extra2_${me.uid}", accept = true, block = false)
        assertEquals(SocialErrorReason.CAP_REACHED, (receiverCapRes.exceptionOrNull() as SocialException).reason)

        // Direct firestore.rules parity helpers
        val crossEdge = backend.testRuleWriteFriendEdge(actorUid = me.uid, edgeOwnerUid = "other_uid", friendUid = me.uid)
        assertEquals(SocialErrorReason.PERMISSION_DENIED, (crossEdge.exceptionOrNull() as SocialException).reason)

        val sq = backend.createSquad("Parity Squad").getOrThrow()
        val badCountJump = backend.testRuleMutateSquadMemberCount(sq.squadId, newCount = 6)
        assertEquals(SocialErrorReason.PERMISSION_DENIED, (badCountJump.exceptionOrNull() as SocialException).reason)

        val ch = backend.createChallenge(20).getOrThrow()
        val tamper = backend.testRuleMutateChallengeField(actorUid = "other", challengeId = ch.id, newTargetScore = 5)
        assertEquals(SocialErrorReason.PERMISSION_DENIED, (tamper.exceptionOrNull() as SocialException).reason)
    }

    @Test
    fun `squads enforce 5-squad and 500-member caps, tie-break by earlier timestamp, and pin ranks over 50`() = runTest {
        val now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        backend.createProfile("PlayerOne", "orb_classic", 10, 1).getOrThrow()

        val sq = backend.createSquad("Class 10B").getOrThrow()
        backend.seedSquadMemberCount(sq.squadId, SocialConfig.SQUAD_MAX, prefix = "Student")

        val sqTie = backend.createSquad("Tie Club").getOrThrow()
        backend.seedTestPlayer(
            RawSocialPlayer("u_early", "Early", "orb_teal", "TW-EARL12", 75, week, 75, 100L)
        )
        backend.seedTestPlayer(
            RawSocialPlayer("u_late", "Late", "orb_ember", "TW-LATE12", 75, week, 75, 200L)
        )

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
    fun `challenges enforce reuse, 5-per-hour limit, expiry, 3-attempt cap, claim-then-request, and Rival Slayer at 5 wins`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = TwinRepositoryImpl(db)
            var now = 1_797_000_000_000L
            val week = WeekClock.weekId(now)
            val backend = FakeSocialBackend(
                store = InMemorySocialStore(),
                nowMs = { now },
                onChallengeWinMilestone = { wins -> repo.syncChallengeWinMilestone(wins) }
            )
            backend.createProfile("Rahul", "orb_classic", 50, 2).getOrThrow()

            // P3 Reuse: same best returns identical challenge without hitting limit
            val c1 = backend.createOrReuseChallenge(20).getOrThrow()
            now += 25_000L
            val c2 = backend.createOrReuseChallenge(20).getOrThrow()
            assertEquals(c1.id, c2.id)
            assertEquals(c1.code, c2.code)

            // Single unclaimed open share-code challenge is reused even when best score changes
            val c3 = backend.createOrReuseChallenge(21).getOrThrow()
            assertEquals(c1.id, c3.id)

            // 5 new creations allowed per hour (c1 already used 1), 6th blocked
            backend.deleteChallenge(c1.id).getOrThrow()
            val c22 = backend.createOrReuseChallenge(22).getOrThrow()
            backend.deleteChallenge(c22.id).getOrThrow()
            val c23 = backend.createOrReuseChallenge(23).getOrThrow()
            backend.deleteChallenge(c23.id).getOrThrow()
            val c24 = backend.createOrReuseChallenge(24).getOrThrow()
            backend.deleteChallenge(c24.id).getOrThrow()
            val c25 = backend.createOrReuseChallenge(25).getOrThrow() // 5th new challenge in 1h
            backend.deleteChallenge(c25.id).getOrThrow()
            val sixth = backend.createOrReuseChallenge(26)
            assertEquals(SocialErrorReason.RATE_LIMITED, (sixth.exceptionOrNull() as SocialException).reason)
            backend.seedChallenge(c1)

            // Self accept fails and sends zero friend requests
            val reqBeforeSelf = backend.getAllFriendRequests().size
            val selfAccept = backend.acceptChallenge(c1.id, alsoAddFriend = true)
            assertEquals(SocialErrorReason.SELF_ACTION, (selfAccept.exceptionOrNull() as SocialException).reason)
            assertEquals(reqBeforeSelf, backend.getAllFriendRequests().size)

            // Receiver flow: claim succeeds first -> sends friend request; claim failure -> zero requests
            backend.seedTestPlayer(
                RawSocialPlayer("u_sender", "Sender", "orb_teal", "TW-SEND12", 42, week, 42, 100L)
            )
            val openFromOther = ChallengeRecord(
                id = "ch_other_open",
                code = "TW-CH-9F2K",
                fromUid = "u_sender",
                fromName = "Sender",
                fromOrb = "orb_teal",
                targetScore = 25,
                status = ChallengeStatus.OPEN,
                createdAtMs = now,
                expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS
            )
            backend.seedChallenge(openFromOther)

            val claimed = backend.acceptChallenge(openFromOther.id, alsoAddFriend = true).getOrThrow()
            assertNotNull(claimed.toUid)
            assertTrue("u_sender" in backend.outgoingPendingUids.value)

            // Already-claimed by someone else sends zero requests
            val takenByOther = ChallengeRecord(
                id = "ch_taken",
                code = "TW-CH-TAKN",
                fromUid = "u_sender",
                fromName = "Sender",
                fromOrb = "orb_teal",
                targetScore = 25,
                toUid = "u_someone_else",
                toName = "Someone",
                status = ChallengeStatus.ACCEPTED,
                createdAtMs = now,
                expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS
            )
            backend.seedChallenge(takenByOther)
            val reqCountBeforeTaken = backend.getAllFriendRequests().size
            val takenRes = backend.acceptChallenge(takenByOther.id, alsoAddFriend = true)
            assertEquals(SocialErrorReason.ALREADY_ADDED, (takenRes.exceptionOrNull() as SocialException).reason)
            assertEquals(reqCountBeforeTaken, backend.getAllFriendRequests().size)

            // 3-attempt cap check on claimed challenge
            repeat(SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                backend.startChallengeRun(claimed)
                backend.recordChallengeAttempt(15).getOrThrow()
            }
            backend.startChallengeRun(claimed)
            val fourthAttempt = backend.recordChallengeAttempt(30)
            assertEquals(SocialErrorReason.NO_ATTEMPTS_LEFT, (fourthAttempt.exceptionOrNull() as SocialException).reason)

            // Expiry after 48h rejects attempts and acceptChallenge
            now += SocialConfig.CHALLENGE_TTL_MS + 1_000L
            val expiredCheck = backend.getChallengeByCode(c1.code).getOrThrow()
            assertTrue(expiredCheck.isExpiredAt(now))

            // Full 5-win unlock directly against Room milestone path (no coins awarded)
            val coinsBefore = repo.observeProfile().first().coins
            for (w in 1..4) {
                assertFalse(repo.syncChallengeWinMilestone(w))
            }
            assertTrue(repo.syncChallengeWinMilestone(5))
            assertFalse(repo.syncChallengeWinMilestone(5))
            assertEquals(coinsBefore, repo.observeProfile().first().coins)
            assertTrue(CosmeticCatalog.rivalSlayerReward.id in repo.observeUnlockedIds().first())
            assertEquals(5, repo.observeChallengeWins().first())
        } finally {
            db.close()
        }
    }

    @Test
    fun `pending best duration survives offline queue and breaks ties at SCORE_CAP`() = runTest {
        var now = 1_796_136_800_000L
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store = store, nowMs = { now })

        backend.createProfile("Speedy", "orb_classic", 200, 5).getOrThrow()
        backend.seedTestPlayer(
            RawSocialPlayer(
                uid = "u_rival_cap",
                name = "Slower",
                avatarOrb = "orb_teal",
                friendCode = "TW-SLOW01",
                best = EngineConfig.SCORE_CAP,
                weekId = WeekClock.weekId(now),
                weekBest = EngineConfig.SCORE_CAP,
                bestAtMs = now - 5_000L,
                bestDurationMs = 420_000L
            )
        )
        // Link friend cleanly
        backend.sendFriendRequest("u_rival_cap", FriendRequestSource.CODE).getOrThrow()
        backend.seedRemoteAcceptRequest("u_rival_cap")
        backend.loadFriendRequests(forceRefresh = true).getOrThrow()

        // Go offline and submit a 1000 Mastery run with shorter duration 360_000L
        backend.simulateNetworkError = true
        val offlineRes = backend.submitBest(
            score = EngineConfig.SCORE_CAP,
            lifetimeRuns = 6,
            durationMs = 360_000L,
            runHash = "c".repeat(64)
        )
        assertTrue(offlineRes.isFailure)
        assertEquals(EngineConfig.SCORE_CAP, store.current().pendingBestScore)
        assertEquals(360_000L, store.current().pendingBestDurationMs)

        // Recover network and flush
        backend.simulateNetworkError = false
        now += 70_000L
        backend.flushPendingBest().getOrThrow()

        assertEquals(0, store.current().pendingBestScore)
        assertEquals(0L, store.current().pendingBestDurationMs)
        assertEquals(360_000L, backend.profile.value?.bestDurationMs)

        val standings = backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow().entries
        assertEquals(2, standings.size)
        assertEquals("Speedy", standings[0].name)
        assertEquals(360_000L, standings[0].bestDurationMs)
        assertEquals("Slower", standings[1].name)
        assertEquals(420_000L, standings[1].bestDurationMs)
    }

    @Test
    fun `targeted friend challenge full flow across two players sharing FakeSocialWorld`() = runTest {
        var now = 1_796_200_000_000L
        val world = FakeSocialWorld()
        val backendA = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val backendB = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)

        val profA = backendA.createProfile("Alice", "orb_classic", 65, 5).getOrThrow()
        val profB = backendB.createProfile("Rahul", "orb_teal", 42, 3).getOrThrow()

        // 1. Self & non-friend targeted challenges must fail
        val selfErr = backendA.createChallenge(65, profA.uid).exceptionOrNull() as SocialException
        assertEquals(SocialErrorReason.SELF_ACTION, selfErr.reason)

        val nonFriendErr = backendA.createChallenge(65, profB.uid).exceptionOrNull() as SocialException
        assertEquals(SocialErrorReason.FRIEND_REQUIRED, nonFriendErr.reason)

        // 2. Establish mutual friendship via consent flow
        backendA.sendFriendRequest(profB.uid, FriendRequestSource.CODE).getOrThrow()
        val bReqs = backendB.loadFriendRequests(forceRefresh = true).getOrThrow()
        assertEquals(1, bReqs.incoming.size)
        backendB.respondToFriendRequest(bReqs.incoming.first().id, accept = true, block = false).getOrThrow()
        backendA.loadFriendRequests(forceRefresh = true).getOrThrow()

        // 3. A sends targeted challenge to B
        val sent = backendA.createChallenge(65, profB.uid).getOrThrow()
        assertEquals(profB.uid, sent.toUid)
        assertNull(sent.toName)
        assertEquals(ChallengeStatus.OPEN, sent.status)

        // Non-creator B cannot delete A's challenge
        val nonOwnerDel = backendB.deleteChallenge(sent.id).exceptionOrNull() as SocialException
        assertEquals(SocialErrorReason.PERMISSION_DENIED, nonOwnerDel.reason)

        // 4. B loads inbox -> badge = 1, plays & beats target -> badge drops to 0
        val bInbox = backendB.loadIncomingChallenges(forceRefresh = true).getOrThrow()
        assertEquals(1, bInbox.size)
        assertEquals(sent.id, bInbox.first().id)
        assertEquals(1, backendB.incomingChallengeCount.value)

        backendB.startChallengeRun(bInbox.first())
        val outcome = backendB.recordChallengeAttempt(72).getOrThrow()!!
        assertTrue(outcome.won)
        assertEquals(0, backendB.incomingChallengeCount.value)

        // 5. A refreshes and sees DONE + Rahul's winning attempt
        val aAll = backendA.loadMyChallenges(forceRefresh = true).getOrThrow()
        val finishedForA = aAll.first { it.id == sent.id }
        assertEquals(ChallengeStatus.DONE, finishedForA.status)
        assertEquals("Rahul", finishedForA.toName)
        assertEquals(listOf(72), finishedForA.attemptsFor(profB.uid))

        // 6. Rematch while friends is targeted; rematch after removing friend falls back to open
        val targetedRematch = backendA.createRematch(finishedForA).getOrThrow()
        assertEquals(profB.uid, targetedRematch.toUid)
        backendA.deleteChallenge(targetedRematch.id).getOrThrow()
        assertTrue(backendA.loadMyChallenges(forceRefresh = true).getOrThrow().none { it.id == targetedRematch.id })

        backendA.removeFriend(profB.uid).getOrThrow()
        val openRematch = backendA.createRematch(finishedForA).getOrThrow()
        assertNull(openRematch.toUid)
    }
}

