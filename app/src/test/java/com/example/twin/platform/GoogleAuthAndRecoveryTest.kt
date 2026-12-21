package com.example.twin.platform

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAuthAndRecoveryTest {

    @Test
    fun `linking anonymous profile preserves uid, code, friends, and squads`() = runBlocking {
        val world = FakeSocialWorld()
        val now = 1_760_000_000_000L
        val backend = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)

        val created = backend.createProfile("Aarav", "orb_teal", 45, 3, country = "IN", discoverable = true).getOrThrow()
        val squad = backend.createSquad("Team Alpha").getOrThrow()
        backend.seedTestPlayer(
            RawSocialPlayer("u_friend", "Riya", "orb_ember", "TW-RIYA01", 80, WeekClock.weekId(now), 80, 100L)
        )
        backend.seedMutualFriendship(created.uid, "u_friend")

        val linkRes = backend.signInOrLinkWithGoogle("google_token_aarav").getOrThrow()
        assertTrue(linkRes is GoogleSignInResult.LinkedExistingProfile)
        val linked = (linkRes as GoogleSignInResult.LinkedExistingProfile).profile
        assertEquals(created.uid, linked.uid)
        assertEquals(created.friendCode, linked.friendCode)
        assertTrue(linked.isGoogleLinked)

        val friends = backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertEquals(2, friends.entries.size)
        val squads = backend.loadMySquads(forceRefresh = true).getOrThrow()
        assertEquals(listOf(squad.squadId), squads.map { it.squadId })
    }

    @Test
    fun `google collision returns CollisionNeedsSwitch, keeps local profile until confirmSwitch, then restores cloud profile`() = runBlocking {
        val world = FakeSocialWorld()
        val now = 1_760_000_000_000L
        val week = WeekClock.weekId(now)

        // Phone A creates a Google-backed profile + friend + squad + block + challenge
        val phoneAStore = InMemorySocialStore()
        val phoneA = FakeSocialBackend(store = phoneAStore, nowMs = { now }, world = world)
        assertTrue(phoneA.signInOrLinkWithGoogle("google_token_cloud").getOrThrow() is GoogleSignInResult.NeedsNewProfile)
        val cloudProf = phoneA.createProfile("CloudPro", "orb_ember", 120, 12, country = "JP", discoverable = false).getOrThrow()
        val squad = phoneA.createSquad("Tokyo Club").getOrThrow()
        phoneA.seedTestPlayer(RawSocialPlayer("u_mate", "Kenji", "orb_teal", "TW-KENJI1", 99, week, 99, 100L))
        phoneA.seedTestPlayer(RawSocialPlayer("u_blk", "Troll", "orb_classic", "TW-TROLL1", 10, week, 10, 100L))
        phoneA.seedMutualFriendship(cloudProf.uid, "u_mate")
        phoneA.blockUser("u_blk").getOrThrow()
        phoneA.createChallenge(80, "u_mate").getOrThrow()

        // Phone B has a local anonymous profile, attempts to link Phone A's Google account -> CollisionNeedsSwitch
        val phoneBStore = InMemorySocialStore()
        val phoneB = FakeSocialBackend(store = phoneBStore, nowMs = { now }, world = world)
        val localProf = phoneB.createProfile("TempAnon", "orb_classic", 25, 2, country = "US").getOrThrow()

        val attempt = phoneB.signInOrLinkWithGoogle("google_token_cloud", confirmSwitch = false).getOrThrow()
        assertTrue(attempt is GoogleSignInResult.CollisionNeedsSwitch)
        val col = attempt as GoogleSignInResult.CollisionNeedsSwitch
        assertEquals("TempAnon", col.currentName)
        assertEquals(25, col.currentBest)
        // Before confirmSwitch, local profile is untouched (never merged silently!)
        assertEquals(localProf.uid, phoneB.profile.value?.uid)

        // Confirm switch -> wipes local caches & restores Phone A's cloud state
        val switched = phoneB.signInOrLinkWithGoogle("google_token_cloud", confirmSwitch = true).getOrThrow()
        assertTrue(switched is GoogleSignInResult.RestoredProfile)
        val restored = (switched as GoogleSignInResult.RestoredProfile)
        assertEquals(cloudProf.uid, restored.profile.uid)
        assertEquals("CloudPro", restored.profile.name)
        assertEquals("JP", restored.profile.country)
        assertFalse(restored.profile.discoverable)
        assertEquals(cloudProf.friendCode, restored.profile.friendCode)
        assertEquals(120, restored.profile.best)
        assertEquals(1, restored.friendsCount)
        assertEquals(1, restored.squadsCount)

        val stateB = phoneBStore.current()
        assertTrue("u_mate" in stateB.friendUids)
        assertTrue("u_blk" in stateB.blockedUids)
        assertEquals(listOf(squad.squadId), stateB.squadIds)
        assertEquals(1, backendChallengeCount(phoneB))
    }

    @Test
    fun `signOutSocial preserves cloud data and fresh install restores via Google sign-in`() = runBlocking {
        val world = FakeSocialWorld()
        val now = 1_760_000_000_000L
        val store1 = InMemorySocialStore()
        val device1 = FakeSocialBackend(store = store1, nowMs = { now }, world = world)
        device1.createProfile("Maya", "orb_teal", 77, 9, country = "CA").getOrThrow()
        val sq = device1.createSquad("North").getOrThrow()
        device1.signInOrLinkWithGoogle("google_token_maya").getOrThrow()

        var credCleared = false
        device1.signOutSocial { credCleared = true }.getOrThrow()
        assertTrue(credCleared)
        assertNull(device1.profile.value)
        assertFalse(store1.current().hasProfile())

        // Fresh install on new phone restores Maya and her squad
        val freshStore = InMemorySocialStore()
        val freshDevice = FakeSocialBackend(store = freshStore, nowMs = { now }, world = world)
        val res = freshDevice.signInOrLinkWithGoogle("google_token_maya").getOrThrow()
        assertTrue(res is GoogleSignInResult.RestoredProfile)
        val restored = (res as GoogleSignInResult.RestoredProfile)
        assertEquals("Maya", restored.profile.name)
        assertEquals(77, restored.profile.best)
        assertEquals(listOf(sq.squadId), freshStore.current().squadIds)
    }

    @Test
    fun `deleteProfile handles REAUTH_REQUIRED and reauthenticateWithGoogleAndDelete wipes cloud and local`() = runBlocking {
        val world = FakeSocialWorld()
        val now = 1_760_000_000_000L
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store = store, nowMs = { now }, world = world)
        val prof = backend.createProfile("Zara", "orb_classic", 55, 4).getOrThrow()
        backend.signInOrLinkWithGoogle("google_token_zara").getOrThrow()

        backend.forceNextDeleteRequiresReauth = true
        val firstDelete = backend.deleteProfile()
        assertTrue(firstDelete.isFailure)
        assertEquals(SocialErrorReason.REAUTH_REQUIRED, (firstDelete.exceptionOrNull() as? SocialException)?.reason)
        // Profile still present until re-auth completes
        assertNotNull(backend.profile.value)

        backend.reauthenticateWithGoogleAndDelete("google_token_zara").getOrThrow()
        assertNull(backend.profile.value)
        assertFalse(store.current().hasProfile())
        // Re-signing with same token treats it as a new account now
        val after = backend.signInOrLinkWithGoogle("google_token_zara").getOrThrow()
        assertTrue(after is GoogleSignInResult.NeedsNewProfile)
        assertTrue((after as GoogleSignInResult.NeedsNewProfile).uid != prof.uid)
    }

    @Test
    fun `getPlayerPublicProfile returns real stats and rejects blocked or missing users`() = runBlocking {
        val world = FakeSocialWorld()
        val now = 1_760_000_000_000L
        val curWeek = WeekClock.weekId(now)
        val prevWeek = WeekClock.previousWeekId(now)
        val backend = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val me = backend.createProfile("Viewer", "orb_classic", 40, 2).getOrThrow()

        backend.seedTestPlayer(
            RawSocialPlayer("u_1", "Nikhil", "orb_teal", "TW-NIKH11", 110, prevWeek, 95, 100L, country = "IN")
        )
        backend.seedTestPlayer(
            RawSocialPlayer("u_blk", "Spammer", "orb_classic", "TW-SPAM00", 20, curWeek, 20, 100L)
        )
        backend.seedMutualFriendship(me.uid, "u_1")
        backend.blockUser("u_blk").getOrThrow()

        val pub = backend.getPlayerPublicProfile("u_1").getOrThrow()
        assertEquals("Nikhil", pub.name)
        assertEquals(110, pub.best)
        // prevWeek score does not show as current weekBest
        assertEquals(0, pub.weekBest)
        assertEquals("TW-NIKH11", pub.friendCode)
        assertEquals("IN", pub.country)
        assertTrue(pub.isFriend)
        assertFalse(pub.isMe)

        val blockedRes = backend.getPlayerPublicProfile("u_blk")
        assertEquals(SocialErrorReason.BLOCKED_USER, (blockedRes.exceptionOrNull() as? SocialException)?.reason)

        val missingRes = backend.getPlayerPublicProfile("non_existent")
        assertEquals(SocialErrorReason.NOT_FOUND, (missingRes.exceptionOrNull() as? SocialException)?.reason)
    }

    @Test
    fun `UnavailableSocialBackend fails cleanly on all M2 methods`() = runBlocking {
        val unavail = UnavailableSocialBackend(InMemorySocialStore())
        assertTrue(unavail.signInOrLinkWithGoogle("tok").isFailure)
        assertTrue(unavail.reauthenticateWithGoogleAndDelete("tok").isFailure)
        assertTrue(unavail.getPlayerPublicProfile("uid").isFailure)
        assertTrue(unavail.signOutSocial().isFailure)
    }

    @Test
    fun `P4 failed confirmSwitch keeps existing local profile and caches intact`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store = store, nowMs = { 1_760_000_000_000L }, world = world)
        val local = backend.createProfile("KeepMe", "orb_classic", 42, 5, country = "US").getOrThrow()

        backend.simulateNetworkError = true
        val offlineRes = backend.signInOrLinkWithGoogle("google_token_other", confirmSwitch = true)
        assertTrue(offlineRes.isFailure)
        assertEquals(local.uid, backend.profile.value?.uid)
        assertEquals("KeepMe", store.current().nickname)

        backend.simulateNetworkError = false
        val blankRes = backend.signInOrLinkWithGoogle("   ", confirmSwitch = true)
        assertTrue(blankRes.isFailure)
        assertEquals(local.uid, backend.profile.value?.uid)
        assertEquals("KeepMe", store.current().nickname)
    }

    @Test
    fun `P4 reauthenticateWithGoogleAndDelete rejects wrong Google account without deleting profile`() = runBlocking {
        val world = FakeSocialWorld()
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store = store, nowMs = { 1_760_000_000_000L }, world = world)
        val prof = backend.createProfile("LinkedOwner", "orb_teal", 88, 7).getOrThrow()
        backend.signInOrLinkWithGoogle("google_token_owner").getOrThrow()

        backend.forceNextDeleteRequiresReauth = true
        val wrongAccount = backend.reauthenticateWithGoogleAndDelete("google_token_someone_else")
        assertTrue(wrongAccount.isFailure)
        assertEquals(SocialErrorReason.REAUTH_REQUIRED, (wrongAccount.exceptionOrNull() as? SocialException)?.reason)
        assertEquals(prof.uid, backend.profile.value?.uid)
        assertTrue(store.current().hasProfile())

        backend.reauthenticateWithGoogleAndDelete("google_token_owner").getOrThrow()
        assertNull(backend.profile.value)
        assertFalse(store.current().hasProfile())
    }

    private suspend fun backendChallengeCount(backend: FakeSocialBackend): Int =
        backend.loadMyChallenges(forceRefresh = true).getOrDefault(emptyList()).size
}

