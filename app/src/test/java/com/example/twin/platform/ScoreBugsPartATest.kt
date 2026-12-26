package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScoreBugsPartATest {

    private lateinit var db: TwinDatabase
    private lateinit var repo: TwinRepositoryImpl

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TwinRepositoryImpl(db)
        repo.ensureInitialized()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun playRun(id: String, score: Int, durationMs: Long = score.toLong() * 450L) {
        repo.applyRunSummary(
            RunSummary(
                runId = id,
                seed = 7,
                score = score,
                passes = score,
                nearMisses = 1,
                perfects = 1,
                maxSync = 2,
                durationMs = durationMs,
                continued = false,
                timestampUtcMs = 1_700_000_000_000L + score,
                deathLane = 0,
                deathX = 0.0,
                requiredSlewAtDeath = 0.0
            )
        )
    }

    @Test
    fun `A1 sign out clears Room best score runs coins and non-starter skins and restores them on sign in`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        var now = 1_700_000_000_000L
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            nowMs = { now },
            onCloudBestRestored = { repo.restoreBestScore(it) },
            onLocalIdentityCleared = { repo.clearScoreAndRuns() },
            walletSyncBridge = repo
        )

        playRun("r1", score = 95, durationMs = 45_000L)
        val coinsBefore = db.profileDao().get()!!.coins
        val unlockedBefore = db.unlockDao().getIds().toSet()

        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        assertTrue(backend.createProfile("Alpha", "orb_classic", 0, 1).isSuccess)
        assertTrue(backend.submitBest(score = 95, lifetimeRuns = 1, durationMs = 45_000L).isSuccess)
        assertEquals(95, db.profileDao().get()!!.bestScore)
        assertEquals(1, db.runDao().count())

        assertTrue(backend.signOutSocial().isSuccess)

        assertEquals(0, db.profileDao().get()!!.bestScore)
        assertEquals(0, db.runDao().count())
        assertEquals(0, db.profileDao().get()!!.coins)
        assertEquals(com.example.twin.domain.model.CosmeticCatalog.starterIds, db.unlockDao().getIds().toSet())

        // Sign back in -> cloud best 95, coins, and skins restored.
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        assertEquals(95, db.profileDao().get()!!.bestScore)
        assertEquals(coinsBefore, db.profileDao().get()!!.coins)
        assertEquals(unlockedBefore, db.unlockDao().getIds().toSet())
    }

    @Test
    fun `backing out before creating profile keeps local best runs and pre-sign-in best unlinked`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        var clearedCalls = 0
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            onCloudBestRestored = { repo.restoreBestScore(it) },
            onLocalIdentityCleared = {
                clearedCalls++
                repo.clearScoreAndRuns()
            }
        )
        val validHash = "b".repeat(64)

        playRun("pre_r1", score = 95, durationMs = 45_000L)
        assertTrue(backend.submitBest(score = 95, lifetimeRuns = 1, durationMs = 45_000L, runHash = validHash).isSuccess)
        assertEquals(95, db.profileDao().get()!!.bestScore)
        assertEquals(1, db.runDao().count())
        assertEquals(95, store.current().preProfileBestScore)

        // Start Google sign-in for a brand-new account (NeedsNewProfile, no profile created yet).
        val signInRes = backend.signInOrLinkWithGoogle("tok_backout").getOrThrow()
        assertTrue(signInRes is com.example.twin.domain.social.GoogleSignInResult.NeedsNewProfile)
        val abandonedUid = (signInRes as com.example.twin.domain.social.GoogleSignInResult.NeedsNewProfile).uid

        // User backs out from Google profile step -> calls signOutSocial().
        assertTrue(backend.signOutSocial().isSuccess)

        assertEquals(0, clearedCalls)
        assertEquals(95, db.profileDao().get()!!.bestScore)
        assertEquals(1, db.runDao().count())
        assertEquals(95, store.current().preProfileBestScore)
        assertEquals(validHash, store.current().preProfileBestRunHash)
        assertEquals("", store.current().legacyClaimUid)
        assertEquals("", store.current().pendingBestUid)
        assertFalse(world.usersByUid.containsKey(abandonedUid))
    }

    @Test
    fun `A1 deleteProfile clears Room best score and run rows while keeping coins and skins`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            onCloudBestRestored = { repo.restoreBestScore(it) },
            onLocalIdentityCleared = { repo.clearScoreAndRuns() }
        )

        playRun("r1", score = 88, durationMs = 40_000L)
        val coinsBefore = db.profileDao().get()!!.coins
        val unlockedBefore = db.unlockDao().getIds().toSet()

        assertTrue(backend.signInOrLinkWithGoogle("tok_del").isSuccess)
        assertTrue(backend.createProfile("DelUser", "orb_classic", 0, 1).isSuccess)
        assertEquals(88, db.profileDao().get()!!.bestScore)
        assertEquals(1, db.runDao().count())

        assertTrue(backend.deleteProfile().isSuccess)

        assertEquals(0, db.profileDao().get()!!.bestScore)
        assertEquals(0, db.runDao().count())
        assertEquals(coinsBefore, db.profileDao().get()!!.coins)
        assertEquals(unlockedBefore, db.unlockDao().getIds().toSet())
    }

    @Test
    fun `A2 submitBest success does not clear a higher pendingBestScore and uploads it after cooldown`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        var now = 1_700_000_000_000L
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            nowMs = { now }
        )
        backend.enforceRateLimit = true

        assertTrue(backend.createProfile("Runner", "orb_classic", 0, 1).isSuccess)
        // First upload succeeds.
        assertTrue(backend.submitBest(score = 40, lifetimeRuns = 1, durationMs = 20_000L).isSuccess)
        // Higher score arrives during cooldown -> queued.
        assertTrue(backend.submitBest(score = 90, lifetimeRuns = 2, durationMs = 40_000L).isFailure)
        assertEquals(90, store.current().pendingBestScore)

        // Advance past cooldown & server-time plausibility window, then upload a LOWER score 60.
        now += 60_000L
        assertTrue(backend.submitBest(score = 60, lifetimeRuns = 3, durationMs = 25_000L).isSuccess)

        // Higher pending score 90 MUST still be queued!
        assertEquals(90, store.current().pendingBestScore)

        // After cooldown, flushPendingBest uploads 90 and clears it.
        now += 60_000L
        assertTrue(backend.flushPendingBest().isSuccess)
        assertEquals(90, backend.profile.first()!!.best)
        assertEquals(0, store.current().pendingBestScore)
    }

    @Test
    fun `A3 signOutSocial uploads pending score when online and keeps pending only for same uid when offline`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        var now = 1_700_000_000_000L
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            nowMs = { now },
            onCloudBestRestored = { repo.restoreBestScore(it) },
            onLocalIdentityCleared = { repo.clearScoreAndRuns() }
        )

        // Case 1: online sign-out flushes pending score before clearing session.
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        val profileA = backend.createProfile("Alpha", "orb_classic", 0, 1).getOrThrow()
        backend.simulateNetworkError = true
        assertTrue(backend.submitBest(score = 75, lifetimeRuns = 2, durationMs = 35_000L).isFailure)
        assertEquals(75, store.current().pendingBestScore)

        backend.simulateNetworkError = false
        now += 60_000L
        assertTrue(backend.signOutSocial().isSuccess)
        assertEquals(0, store.current().pendingBestScore)
        assertEquals(75, world.usersByUid[profileA.uid]!!.best)

        // Case 2: offline sign-out keeps pending score for A only; B must not receive it.
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        backend.simulateNetworkError = true
        now += 60_000L
        assertTrue(backend.submitBest(score = 82, lifetimeRuns = 3, durationMs = 38_000L).isFailure)
        assertTrue(backend.signOutSocial().isSuccess)
        assertEquals(82, store.current().pendingBestScore)

        // Sign in as B online -> B must NOT get A's pending score 82.
        backend.simulateNetworkError = false
        assertTrue(backend.signInOrLinkWithGoogle("tok_b").isSuccess)
        val profileB = backend.createProfile("Beta", "orb_classic", 0, 1).getOrThrow()
        assertTrue(backend.flushPendingBest().isSuccess)
        assertTrue(backend.submitBest(score = 50, lifetimeRuns = 2, durationMs = 22_000L).isSuccess)
        assertEquals(50, world.usersByUid[profileB.uid]!!.best)
        assertEquals(75, world.usersByUid[profileA.uid]!!.best)

        // Sign back in as A -> flush uploads A's 82 to A.
        assertTrue(backend.signOutSocial().isSuccess)
        assertTrue(backend.signInOrLinkWithGoogle("tok_a").isSuccess)
        now += 60_000L
        assertTrue(backend.flushPendingBest().isSuccess)
        assertEquals(82, world.usersByUid[profileA.uid]!!.best)
        assertEquals(0, store.current().pendingBestScore)
    }

    @Test
    fun `A4 validated run above 150 made with no profile is preserved with runHash and uploaded only to first account`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        var now = 1_700_000_000_000L
        val backend = FakeSocialBackend(
            store = store,
            world = world,
            nowMs = { now },
            onCloudBestRestored = { repo.restoreBestScore(it) }
        )
        val validHash = "a".repeat(64)

        // Play validated run with NO profile yet.
        assertTrue(backend.submitBest(score = 180, lifetimeRuns = 1, durationMs = 70_000L, runHash = validHash).isSuccess)

        // First sign-in creates profile with cloud best 0.
        assertTrue(backend.signInOrLinkWithGoogle("tok_first").isSuccess)
        val first = backend.createProfile("First", "orb_classic", 0, 1).getOrThrow()

        // Claim offline fails -> must remain unclaimed for retry.
        backend.simulateNetworkError = true
        assertTrue(backend.claimLocalBest(180, 70_000L).isFailure)
        assertFalse(store.current().legacyClaimDone)

        // Retry online -> succeeds with runHash attached.
        backend.simulateNetworkError = false
        assertTrue(backend.claimLocalBest(180, 70_000L).isSuccess)
        assertEquals(180, world.usersByUid[first.uid]!!.best)
        assertEquals(validHash, world.bestRunHashByUid[first.uid])
        assertTrue(store.current().legacyClaimDone)

        // Switch to 2nd account -> never receives the first account's pre-profile run.
        assertTrue(backend.signOutSocial().isSuccess)
        assertTrue(backend.signInOrLinkWithGoogle("tok_second").isSuccess)
        val second = backend.createProfile("Second", "orb_classic", 0, 1).getOrThrow()
        assertTrue(backend.claimLocalBest(180, 70_000L).isSuccess)
        assertEquals(0, world.usersByUid[second.uid]!!.best)
    }

    @Test
    fun `Part D deleteProfile removes outgoing and incoming friend requests, gifts, and outgoing challenges while anonymising incoming challenges`() = runBlocking {
        val world = FakeSocialWorld()
        val storeA = InMemorySocialStore()
        val storeB = InMemorySocialStore()
        val storeC = InMemorySocialStore()
        val now = System.currentTimeMillis()
        val alice = FakeSocialBackend(store = storeA, world = world, nowMs = { now })
        val bob = FakeSocialBackend(store = storeB, world = world, nowMs = { now })
        val charlie = FakeSocialBackend(store = storeC, world = world, nowMs = { now })

        val aProf = alice.createProfile("Alice", "orb_classic", 50, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_classic", 40, 5).getOrThrow()
        val cProf = charlie.createProfile("Charlie", "orb_classic", 30, 5).getOrThrow()

        // Make Alice <-> Bob friends so they can challenge & gift each other.
        assertTrue(alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).isSuccess)
        val abReqId = "${aProf.uid}_${bProf.uid}"
        assertTrue(bob.respondToFriendRequest(abReqId, accept = true).isSuccess)
        assertTrue(alice.loadFriendRequests(forceRefresh = true).isSuccess)

        // Incoming friend request from Charlie -> Alice.
        assertTrue(charlie.sendFriendRequest(aProf.uid, FriendRequestSource.CODE).isSuccess)
        val caReqId = "${cProf.uid}_${aProf.uid}"

        // Gift from Alice -> Bob and Bob -> Alice.
        val sentGift = alice.sendGift(bProf.uid).getOrThrow()
        val recvGift = bob.sendGift(aProf.uid).getOrThrow()
        assertTrue(alice.claimGift(recvGift.id).isSuccess)

        // Challenge from Alice -> Bob (outgoing) and Bob -> Alice (incoming).
        val outCh = alice.createChallenge(score = 30, toUid = bProf.uid).getOrThrow()
        val inCh = bob.createChallenge(score = 25, toUid = aProf.uid).getOrThrow()

        // Alice deletes her profile.
        assertTrue(alice.deleteProfile().isSuccess)

        // Incoming & outgoing friend requests involving Alice are gone.
        assertFalse(world.friendRequests.containsKey(caReqId))
        assertFalse(world.friendRequests.containsKey(abReqId))

        // Sent & received gifts (including CLAIMED) involving Alice are gone.
        assertFalse(world.gifts.containsKey(sentGift.id))
        assertFalse(world.gifts.containsKey(recvGift.id))

        // Alice's outgoing challenge and its code are deleted.
        assertFalse(world.challenges.containsKey(outCh.id))
        assertFalse(world.challengeCodeToId.containsKey(outCh.code))

        // Bob's challenge targeting Alice stays for Bob, but Alice's recipient identity is anonymised.
        val anonymized = world.challenges[inCh.id]!!
        assertEquals("Deleted player", anonymized.toName)
        assertEquals("orb_classic", anonymized.toOrb)
    }
}
