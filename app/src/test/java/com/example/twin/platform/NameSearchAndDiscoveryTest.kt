package com.example.twin.platform

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PendingInvite
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSearchAndDiscoveryTest {

    @Test
    fun `normalizeSearchQuery enforces minimum length, whitespace collapse, and lowercase`() {
        assertNull(NicknameValidator.normalizeSearchQuery(""))
        assertNull(NicknameValidator.normalizeSearchQuery("  ra "))
        assertNull(NicknameValidator.normalizeSearchQuery("a   b"))
        assertNull(NicknameValidator.normalizeSearchQuery("ra@ul"))
        assertEquals("rahul", NicknameValidator.normalizeSearchQuery("  RaHul  "))
        assertEquals("ra hul", NicknameValidator.normalizeSearchQuery("Ra   HuL"))
    }

    @Test
    fun `CountryUtils normalizes codes and generates flag emoji`() {
        assertEquals("IN", CountryUtils.normalizeCountryCode("in"))
        assertEquals("US", CountryUtils.normalizeCountryCode("us"))
        assertEquals("\uD83C\uDDEE\uD83C\uDDF3", CountryUtils.flagEmoji("IN"))
        assertTrue(CountryUtils.selectableCountries().any { it.first == "IN" })
    }

    @Test
    fun `searchPlayersByName filters self, blocked, hidden users, marks friend and pending flags, and enforces rate limit`() = runBlocking {
        var now = 10_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val rahul = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val rahulFriend = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val hiddenPlayer = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)
        val blockedPlayer = FakeSocialBackend(store = InMemorySocialStore(), nowMs = { now }, world = world)

        val aliceProf = alice.createProfile("Alice", "orb_classic", 70, 5, country = "IN", discoverable = true).getOrThrow()
        val rahulProf = rahul.createProfile("Rahul", "orb_teal", 85, 6, country = "US", discoverable = true).getOrThrow()
        val friendProf = rahulFriend.createProfile("Raha", "orb_ember", 45, 3, country = "GB", discoverable = true).getOrThrow()
        hiddenPlayer.createProfile("Rahim", "orb_classic", 90, 4, country = "IN", discoverable = false).getOrThrow()
        val blockedProf = blockedPlayer.createProfile("Rakesh", "orb_classic", 20, 1, country = "IN", discoverable = true).getOrThrow()

        // Make Alice and Raha friends, and block Rakesh
        alice.sendFriendRequest(friendProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = rahulFriend.loadFriendRequests(forceRefresh = true).getOrThrow()
        rahulFriend.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        alice.blockUser(blockedProf.uid).getOrThrow()
        alice.sendFriendRequest(rahulProf.uid, FriendRequestSource.NAME_SEARCH).getOrThrow()

        val found = alice.searchPlayersByName("rah").getOrThrow()
        assertEquals(listOf(friendProf.uid, rahulProf.uid), found.map { it.uid })
        assertTrue(found[0].isFriend)
        assertFalse(found[0].isPendingOutgoing)
        assertFalse(found[1].isFriend)
        assertTrue(found[1].isPendingOutgoing)
        assertEquals("US", found[1].country)
        assertEquals(rahulProf.friendCode.takeLast(4), found[1].codeSuffix)

        // Discoverable toggle hides Rahul immediately
        rahul.setDiscoverable(false).getOrThrow()
        val afterHide = alice.searchPlayersByName("rah").getOrThrow()
        assertEquals(listOf(friendProf.uid), afterHide.map { it.uid })

        // Self is excluded even when query matches
        val selfSearch = alice.searchPlayersByName("ali").getOrThrow()
        assertTrue(selfSearch.none { it.uid == aliceProf.uid })

        // Rate limit enforced after 10 calls within window
        alice.enforceRateLimit = true
        repeat(SocialConfig.NAME_SEARCH_RATE_LIMIT_PER_MIN) {
            assertTrue(alice.searchPlayersByName("rah").isSuccess)
        }
        val throttled = alice.searchPlayersByName("rah")
        assertTrue(throttled.isFailure)
        assertEquals(SocialErrorReason.RATE_LIMITED, (throttled.exceptionOrNull() as? SocialException)?.reason)
    }

    @Test
    fun `UnavailableSocialBackend rejects name search and setDiscoverable cleanly`() = runBlocking {
        val unavailable = UnavailableSocialBackend(InMemorySocialStore())
        assertTrue(unavailable.searchPlayersByName("rahul").isFailure)
        assertTrue(unavailable.setDiscoverable(false).isFailure)
    }

    @Test
    fun `CodeUtils parses twin join deep link with code query parameter`() {
        val parsed = CodeUtils.parseInviteFromInput("twin://join?code=TW-7K3Q9X")
        assertEquals(PendingInvite.Friend("TW-7K3Q9X"), parsed)
    }
}
