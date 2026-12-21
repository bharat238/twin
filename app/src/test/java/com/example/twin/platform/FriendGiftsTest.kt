package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.GiftStatus
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.UtcDayClock
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendGiftsTest {

    private val baseDayMs = 1_767_225_600_000L // 2026-01-01T00:00:00Z

    private suspend fun makeMutualFriends(
        alice: FakeSocialBackend,
        bob: FakeSocialBackend
    ) {
        val aliceProf = alice.profile.value ?: alice.createProfile("Alice", "orb_classic", 40, 3).getOrThrow()
        val bobProf = bob.profile.value ?: bob.createProfile("Bob", "orb_classic", 50, 4).getOrThrow()
        alice.sendFriendRequest(bobProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        val req = reqs.incoming.first { it.fromUid == aliceProf.uid }
        bob.respondToFriendRequest(req.id, accept = true).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()
    }

    @Test
    fun utcDayClock_formatsUtcDateAndDeterministicGiftId() {
        val day = UtcDayClock.dayKey(baseDayMs)
        assertEquals("2026-01-01", day)
        assertEquals("alice_bob_2026-01-01", UtcDayClock.giftId("alice", "bob", day))
        val nextDay = UtcDayClock.dayKey(baseDayMs + 86_400_000L)
        assertEquals("2026-01-02", nextDay)
    }

    @Test
    fun mutualFriends_sendLoadClaimFlow_succeedsAndPreventsDoubleClaim() = runTest {
        var now = baseDayMs + 60_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        makeMutualFriends(alice, bob)

        val aliceProf = alice.profile.value!!
        val bobProf = bob.profile.value!!

        val sent = alice.sendGift(bobProf.uid).getOrThrow()
        assertEquals(SocialConfig.GIFT_COIN_AMOUNT, sent.coinAmount)
        assertEquals(GiftStatus.PENDING, sent.status)
        assertEquals("2026-01-01", sent.dayKey)
        assertEquals(UtcDayClock.giftId(aliceProf.uid, bobProf.uid, "2026-01-01"), sent.id)

        val sentUids = alice.loadSentGiftRecipientUidsToday(forceRefresh = true).getOrThrow()
        assertEquals(setOf(bobProf.uid), sentUids)

        val bobIncoming = bob.loadIncomingGifts(forceRefresh = true).getOrThrow()
        assertEquals(1, bobIncoming.size)
        assertEquals(sent.id, bobIncoming.first().id)
        assertEquals(1, bob.incomingGiftCount.value)

        now += 10_000L
        val claimed = bob.claimGift(sent.id).getOrThrow()
        assertEquals(GiftStatus.CLAIMED, claimed.status)
        assertNotNull(claimed.claimedAtMs)
        assertEquals(0, bob.incomingGiftCount.value)
        assertTrue(bob.loadIncomingGifts(forceRefresh = true).getOrThrow().isEmpty())

        val doubleClaim = bob.claimGift(sent.id)
        assertTrue(doubleClaim.isFailure)
        assertEquals(
            SocialErrorReason.ALREADY_ADDED,
            (doubleClaim.exceptionOrNull() as SocialException).reason
        )
    }

    @Test
    fun sendGift_enforcesNonMutualSelfDuplicateAndBlockedRules() = runTest {
        val now = baseDayMs + 120_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val aliceProf = alice.createProfile("Alice", "orb_classic", 40, 3).getOrThrow()
        val bobProf = bob.createProfile("Bob", "orb_classic", 50, 4).getOrThrow()

        // Self-gift rejected
        val selfRes = alice.sendGift(aliceProf.uid)
        assertEquals(
            SocialErrorReason.PERMISSION_DENIED,
            (selfRes.exceptionOrNull() as SocialException).reason
        )

        // Non-mutual rejected
        val strangerRes = alice.sendGift(bobProf.uid)
        assertEquals(
            SocialErrorReason.FRIEND_REQUIRED,
            (strangerRes.exceptionOrNull() as SocialException).reason
        )

        // Mutual succeeds once, duplicate same day rejected
        makeMutualFriends(alice, bob)
        alice.sendGift(bobProf.uid).getOrThrow()
        val dupRes = alice.sendGift(bobProf.uid)
        assertEquals(
            SocialErrorReason.ALREADY_REQUESTED,
            (dupRes.exceptionOrNull() as SocialException).reason
        )

        // Blocked user rejected
        alice.blockUser(bobProf.uid).getOrThrow()
        val blockedRes = alice.sendGift(bobProf.uid)
        assertEquals(
            SocialErrorReason.BLOCKED_USER,
            (blockedRes.exceptionOrNull() as SocialException).reason
        )
    }

    @Test
    fun sendGift_enforcesDailyCapOfTenAndResetsNextUtcDay() = runTest {
        var now = baseDayMs + 30_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        alice.createProfile("Alice", "orb_classic", 40, 3).getOrThrow()

        val friends = (0..SocialConfig.GIFT_MAX_SENDS_PER_DAY).map { i ->
            val f = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
            f.createProfile("Friend$i", "orb_classic", 20 + i, 2).getOrThrow()
            makeMutualFriends(alice, f)
            f
        }

        // First 10 succeed
        for (i in 0 until SocialConfig.GIFT_MAX_SENDS_PER_DAY) {
            alice.sendGift(friends[i].profile.value!!.uid).getOrThrow()
        }
        // 11th fails with RATE_LIMITED
        val eleventh = alice.sendGift(friends[SocialConfig.GIFT_MAX_SENDS_PER_DAY].profile.value!!.uid)
        assertTrue(eleventh.isFailure)
        assertEquals(
            SocialErrorReason.RATE_LIMITED,
            (eleventh.exceptionOrNull() as SocialException).reason
        )

        // Next UTC day resets cap and allows sending again
        now += 86_400_000L
        assertTrue(alice.loadSentGiftRecipientUidsToday(forceRefresh = true).getOrThrow().isEmpty())
        val nextDayGift = alice.sendGift(friends[SocialConfig.GIFT_MAX_SENDS_PER_DAY].profile.value!!.uid).getOrThrow()
        assertEquals("2026-01-02", nextDayGift.dayKey)
    }

    @Test
    fun claimGift_rejectsSenderAndStranger() = runTest {
        val now = baseDayMs + 60_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val charlie = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        charlie.createProfile("Charlie", "orb_classic", 30, 2).getOrThrow()
        makeMutualFriends(alice, bob)

        val sent = alice.sendGift(bob.profile.value!!.uid).getOrThrow()

        val senderClaim = alice.claimGift(sent.id)
        assertEquals(
            SocialErrorReason.PERMISSION_DENIED,
            (senderClaim.exceptionOrNull() as SocialException).reason
        )

        val strangerClaim = charlie.claimGift(sent.id)
        assertEquals(
            SocialErrorReason.PERMISSION_DENIED,
            (strangerClaim.exceptionOrNull() as SocialException).reason
        )
    }

    @Test
    fun loadIncomingGifts_hidesBlockedSenderAndHandlesOffline() = runTest {
        val now = baseDayMs + 60_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        makeMutualFriends(alice, bob)
        val sent = alice.sendGift(bob.profile.value!!.uid).getOrThrow()

        bob.blockUser(alice.profile.value!!.uid).getOrThrow()
        assertTrue(bob.loadIncomingGifts(forceRefresh = true).getOrThrow().isEmpty())

        bob.simulateNetworkError = true
        assertEquals(
            SocialErrorReason.NETWORK_ERROR,
            (bob.loadIncomingGifts(forceRefresh = true).exceptionOrNull() as SocialException).reason
        )
        assertEquals(
            SocialErrorReason.NETWORK_ERROR,
            (bob.loadSentGiftRecipientUidsToday(forceRefresh = true).exceptionOrNull() as SocialException).reason
        )
        assertEquals(
            SocialErrorReason.NETWORK_ERROR,
            (bob.claimGift(sent.id).exceptionOrNull() as SocialException).reason
        )
        assertEquals(
            SocialErrorReason.NETWORK_ERROR,
            (bob.sendGift(alice.profile.value!!.uid).exceptionOrNull() as SocialException).reason
        )
    }

    @Test
    fun unavailableBackend_rejectsAllGiftOperationsCleanly() = runTest {
        val backend = UnavailableSocialBackend(InMemorySocialStore())
        assertEquals(0, backend.incomingGiftCount.value)
        assertTrue(backend.sendGift("bob").isFailure)
        assertTrue(backend.loadIncomingGifts().isFailure)
        assertTrue(backend.loadSentGiftRecipientUidsToday().isFailure)
        assertTrue(backend.claimGift("alice_bob_2026-01-01").isFailure)
    }

    @Test
    fun twinRepository_addGiftCoins_clampsToGiftAmountAndPersists() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()
            val startCoins = repo.observeProfile().first().coins

            // Negative or zero adds nothing
            assertEquals(0, repo.addGiftCoins(0))
            assertEquals(0, repo.addGiftCoins(-10))
            assertEquals(startCoins, repo.observeProfile().first().coins)

            // Valid gift credits exact amount
            val added = repo.addGiftCoins(SocialConfig.GIFT_COIN_AMOUNT)
            assertEquals(SocialConfig.GIFT_COIN_AMOUNT, added)
            assertEquals(startCoins + SocialConfig.GIFT_COIN_AMOUNT, repo.observeProfile().first().coins)

            // Oversized gift amount is clamped to GIFT_COIN_AMOUNT
            val clamped = repo.addGiftCoins(9999)
            assertEquals(SocialConfig.GIFT_COIN_AMOUNT, clamped)
            assertEquals(startCoins + SocialConfig.GIFT_COIN_AMOUNT * 2, repo.observeProfile().first().coins)
        } finally {
            db.close()
        }
    }
}
