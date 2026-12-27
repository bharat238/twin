package com.example.twin.domain

import androidx.compose.ui.text.font.FontFamily
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.countActionableIncomingChallenges
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.ui.theme.ArchivoBlackFamily
import com.example.twin.ui.theme.ArchivoFamily
import com.example.twin.ui.theme.TwinTypography
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SixBugsLogicTest {

    @Test
    fun `part3_allMaterial3TypographyStylesUseArchivoFamilies`() {
        val styles = listOf(
            "displayLarge" to TwinTypography.displayLarge,
            "displayMedium" to TwinTypography.displayMedium,
            "displaySmall" to TwinTypography.displaySmall,
            "headlineLarge" to TwinTypography.headlineLarge,
            "headlineMedium" to TwinTypography.headlineMedium,
            "headlineSmall" to TwinTypography.headlineSmall,
            "titleLarge" to TwinTypography.titleLarge,
            "titleMedium" to TwinTypography.titleMedium,
            "titleSmall" to TwinTypography.titleSmall,
            "bodyLarge" to TwinTypography.bodyLarge,
            "bodyMedium" to TwinTypography.bodyMedium,
            "bodySmall" to TwinTypography.bodySmall,
            "labelLarge" to TwinTypography.labelLarge,
            "labelMedium" to TwinTypography.labelMedium,
            "labelSmall" to TwinTypography.labelSmall
        )
        val allowed = setOf<FontFamily?>(ArchivoBlackFamily, ArchivoFamily)
        val bad = styles.filter { (_, style) -> style.fontFamily !in allowed }.map { it.first }
        assertTrue(
            "Material styles must use Archivo families, unset/default styles: $bad",
            bad.isEmpty()
        )
    }

    @Test
    fun `part6_countActionableIncomingChallengesExcludesStartedChallenges`() {
        val now = 1_800_000_000_000L
        val exp = now + SocialConfig.CHALLENGE_TTL_MS
        val unstarted = ChallengeRecord(
            id = "ch_unstarted",
            code = "TW-CH-UNST",
            fromUid = "alice",
            fromName = "Alice",
            fromOrb = "orb_classic",
            targetScore = 40,
            toUid = "bob",
            status = ChallengeStatus.OPEN,
            createdAtMs = now - 5_000L,
            expiresAtMs = exp
        )
        val started = ChallengeRecord(
            id = "ch_started",
            code = "TW-CH-STRT",
            fromUid = "carol",
            fromName = "Carol",
            fromOrb = "orb_teal",
            targetScore = 40,
            toUid = "bob",
            status = ChallengeStatus.ACCEPTED,
            createdAtMs = now - 5_000L,
            expiresAtMs = exp,
            attemptsByUid = mapOf("bob" to listOf(12)),
            attemptTimestampsByUid = mapOf("bob" to listOf(now - 1_000L))
        )
        val count = countActionableIncomingChallenges(
            challenges = listOf(unstarted, started),
            myUid = "bob",
            nowMs = now
        )
        assertEquals("Badge count must include only NOT yet started challenges", 1, count)
    }

    @Test
    fun `part6_createOrReuseChallengeReusesSingleUnclaimedShareCodeEvenWhenScoreChanges`() = runTest {
        val now = 1_800_000_000_000L
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        backend.createProfile("Alice", "orb_classic", 50, 5).getOrThrow()

        val first = backend.createOrReuseChallenge(20).getOrThrow()
        val second = backend.createOrReuseChallenge(35).getOrThrow()

        assertEquals(
            "Should reuse the one unclaimed open share-code challenge instead of creating duplicates",
            first.id,
            second.id
        )
        assertEquals(1, backend.loadMyChallenges(forceRefresh = true).getOrThrow().size)
    }

    @Test
    fun `part6_onlyOneActiveChallengePerSenderToFriendReusesWhenLowerOrEqual`() = runTest {
        val now = 1_800_000_000_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)

        val aProf = alice.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_teal", 40, 3).getOrThrow()
        alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        bob.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        val first = alice.createChallenge(50, bProf.uid).getOrThrow()
        val lower = alice.createChallenge(30, bProf.uid).getOrThrow()
        assertEquals(
            "Sending lower/equal target to same friend must reuse existing active challenge",
            first.id,
            lower.id
        )
        val allSent = alice.loadMyChallenges(forceRefresh = true).getOrThrow()
            .filter { it.fromUid == aProf.uid && it.toUid == bProf.uid }
        assertEquals(1, allSent.size)
        val week = WeekClock.weekId(now)
        assertTrue(week.isNotBlank())
    }

    @Test
    fun `part6_replaceExistingReplacesActiveFriendChallengeWhenTargetIsHigher`() = runTest {
        val now = 1_800_000_000_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)

        val aProf = alice.createProfile("Alice", "orb_classic", 80, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_teal", 40, 3).getOrThrow()
        alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        bob.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        val first = alice.createChallenge(30, bProf.uid).getOrThrow()
        val existing = alice.findActiveChallengeForFriend(bProf.uid)
        assertEquals(first.id, existing?.id)

        val replaced = alice.createChallenge(75, bProf.uid, replaceExisting = true).getOrThrow()
        assertTrue("Replaced challenge must have a new id", replaced.id != first.id)
        assertEquals(75, replaced.targetScore)

        val allActive = alice.loadMyChallenges(forceRefresh = true).getOrThrow()
            .filter { it.fromUid == aProf.uid && it.toUid == bProf.uid }
        assertEquals(1, allActive.size)
    }

    @Test
    fun `part6_consumeChallengeAttemptStartCountsQuitAndFinalizesReservedSlotWithoutDoubleCharge`() = runTest {
        val now = 1_800_000_000_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)

        alice.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_teal", 40, 3).getOrThrow()
        alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        bob.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        val ch = alice.createChallenge(50, bProf.uid).getOrThrow()
        bob.loadIncomingChallenges(forceRefresh = true).getOrThrow()
        assertEquals(1, bob.incomingChallengeCount.value)

        // Attempt 1: start and quit mid-run -> still consumes 1 try, drops unstarted badge count
        bob.startChallengeRun(ch)
        bob.consumeChallengeAttemptStart().getOrThrow()
        bob.clearActiveChallenge()
        assertEquals(0, bob.incomingChallengeCount.value)
        val afterQuit = bob.loadIncomingChallenges(forceRefresh = true).getOrThrow().first()
        assertEquals(2, afterQuit.attemptsRemainingFor(bProf.uid))

        // Attempt 2: start and finish with score 25 -> updates reserved slot (does NOT burn 2 tries)
        bob.startChallengeRun(afterQuit)
        bob.consumeChallengeAttemptStart().getOrThrow()
        val outcome = bob.recordChallengeAttempt(25).getOrThrow()!!
        assertEquals(1, outcome.attemptsLeft)
        assertEquals(25, outcome.bestAttemptScore)
    }

    @Test
    fun `part6_giveUpChallengeMarksDoneAndRemovesFromBadge`() = runTest {
        val now = 1_800_000_000_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bob = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)

        alice.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_teal", 40, 3).getOrThrow()
        alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        bob.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        val ch = alice.createChallenge(50, bProf.uid).getOrThrow()
        bob.loadIncomingChallenges(forceRefresh = true).getOrThrow()
        assertEquals(1, bob.incomingChallengeCount.value)

        val done = bob.giveUpChallenge(ch.id).getOrThrow()
        assertEquals(ChallengeStatus.DONE, done.status)
        assertEquals(0, bob.incomingChallengeCount.value)
    }

    @Test
    fun `pendingChallengeAttempt_survivesRestartAndRetriesReservedSlotWithoutLeakingToOtherAccount`() = runTest {
        val now = 1_800_000_000_000L
        val world = FakeSocialWorld()
        val alice = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = world)
        val bobStore = InMemorySocialStore()
        val bob = FakeSocialBackend(bobStore, nowMs = { now }, world = world)

        alice.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val bProf = bob.createProfile("Bob", "orb_teal", 40, 3).getOrThrow()
        alice.sendFriendRequest(bProf.uid, FriendRequestSource.CODE).getOrThrow()
        val reqs = bob.loadFriendRequests(forceRefresh = true).getOrThrow()
        bob.respondToFriendRequest(reqs.incoming.first().id, accept = true, block = false).getOrThrow()
        alice.loadFriendRequests(forceRefresh = true).getOrThrow()

        val ch = alice.createChallenge(50, bProf.uid).getOrThrow()
        bob.startChallengeRun(ch)
        bob.consumeChallengeAttemptStart().getOrThrow()

        // Simulate offline failure while finalizing score 44
        bob.simulateNetworkError = true
        assertTrue(bob.recordChallengeAttempt(44).isFailure)
        assertEquals(1, bobStore.current().pendingChallengeAttempts.size)
        assertEquals(44, bobStore.current().pendingChallengeAttempts.first().score)

        // Simulate app restart with a fresh backend instance sharing only persisted store & world
        val bobRestarted = FakeSocialBackend(bobStore, nowMs = { now }, world = world)
        bobRestarted.flushPendingChallengeAttempts().getOrThrow()

        assertTrue(bobStore.current().pendingChallengeAttempts.isEmpty())
        val refreshed = bobRestarted.loadIncomingChallenges(forceRefresh = true).getOrThrow().first()
        assertEquals(listOf(44), refreshed.attemptsFor(bProf.uid))
        assertEquals(2, refreshed.attemptsRemainingFor(bProf.uid))

        // Account isolation: pending entry for Bob survives clearIdentityAndCaches and is NOT flushed by Charlie
        bobRestarted.startChallengeRun(refreshed)
        bobRestarted.consumeChallengeAttemptStart().getOrThrow()
        bobRestarted.simulateNetworkError = true
        assertTrue(bobRestarted.recordChallengeAttempt(55).isFailure)
        bobRestarted.simulateNetworkError = false
        bobStore.clearIdentityAndCaches()
        assertEquals(1, bobStore.current().pendingChallengeAttempts.size)
        assertEquals(bProf.uid, bobStore.current().pendingChallengeAttempts.first().uid)

        val charlie = FakeSocialBackend(bobStore, nowMs = { now }, world = world)
        charlie.createProfile("Charlie", "orb_classic", 10, 1).getOrThrow()
        charlie.flushPendingChallengeAttempts().getOrThrow()
        // Still pending for Bob, untouched by Charlie
        assertEquals(1, bobStore.current().pendingChallengeAttempts.size)
    }
}
