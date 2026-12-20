package com.example.twin.platform

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.FairnessGenerator
import com.example.twin.engine.Phase
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.RawSocialPlayer
import com.example.twin.platform.social.SocialLeaderboardSorter
import com.example.twin.platform.social.UnavailableSocialBackend
import com.example.twin.ui.game.GameViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScoreBeatingTest {

    private fun awaitCondition(label: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!predicate() && System.currentTimeMillis() - start < timeoutMs) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(15, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
        check(predicate()) { "Timed out waiting for condition: $label" }
    }

    @Test
    fun `pickBestFriendRival picks closest friend strictly ahead and returns null when ahead of all`() {
        val entries = listOf(
            FriendEntry(uid = "me", name = "Me", avatarOrb = "orb_classic", friendCode = "TW-ME0001", score = 50, isMe = true, deltaToMe = 0, bestAtMs = 100L),
            FriendEntry(uid = "f_low", name = "Aarav", avatarOrb = "orb_teal", friendCode = "TW-AA0001", score = 40, isMe = false, deltaToMe = -10, bestAtMs = 100L),
            FriendEntry(uid = "f_tie", name = "Mira", avatarOrb = "orb_teal", friendCode = "TW-MI0001", score = 50, isMe = false, deltaToMe = 0, bestAtMs = 100L),
            FriendEntry(uid = "f_far", name = "Zoya", avatarOrb = "orb_ember", friendCode = "TW-ZO0001", score = 120, isMe = false, deltaToMe = 70, bestAtMs = 100L),
            FriendEntry(uid = "f_near", name = "Rahul", avatarOrb = "orb_gold", friendCode = "TW-RA0001", score = 65, isMe = false, deltaToMe = 15, bestAtMs = 100L)
        )

        val picked = SocialLeaderboardSorter.pickBestFriendRival(entries, myBest = 50)
        assertNotNull(picked)
        assertEquals("f_near", picked!!.rivalUid)
        assertEquals("Rahul", picked.rivalName)
        assertEquals(65, picked.rivalScore)
        assertEquals(16, picked.pointsNeeded)
        assertEquals("orb_gold", picked.rivalOrb)

        // Ahead of or tied with every friend -> null (no bogus negative target!)
        assertNull(SocialLeaderboardSorter.pickBestFriendRival(entries, myBest = 120))
        assertNull(SocialLeaderboardSorter.pickBestFriendRival(entries, myBest = 150))
    }

    @Test
    fun `bestFriendRival hydrates ALL_TIME friends when cache is empty or holds THIS_WEEK`() = runTest {
        val now = 1_797_000_000_000L
        val oldWeek = "2020-W01"
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val me = backend.createProfile("PlayerOne", "orb_classic", 30, 2).getOrThrow()

        // Friend has ALL_TIME best = 80 from an old week (weekly score = 0)
        backend.seedTestPlayer(
            RawSocialPlayer("u_old_pro", "Rahul", "orb_teal", "TW-RAH001", best = 80, weekId = oldWeek, weekBest = 80, bestAtMs = 500L)
        )
        backend.seedMutualFriendship(me.uid, "u_old_pro")

        // Even with THIS_WEEK cached first, bestFriendRival must hydrate ALL_TIME
        backend.loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrThrow()
        val rival = backend.bestFriendRival(myBest = 30)
        assertNotNull(rival)
        assertEquals("Rahul", rival!!.rivalName)
        assertEquals(80, rival.rivalScore)
        assertEquals(51, rival.pointsNeeded)
    }

    @Test
    fun `checkAndRecordRankImprovement detects friend overtake with zero squads and enriches squad friend`() = runTest {
        var now = 1_797_000_000_000L
        val week = WeekClock.weekId(now)
        val backend = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val me = backend.createProfile("PlayerOne", "orb_classic", 20, 2).getOrThrow()

        backend.seedTestPlayer(
            RawSocialPlayer("u_f1", "Rahul", "orb_teal", "TW-RAH002", best = 35, weekId = week, weekBest = 35, bestAtMs = 100L)
        )
        backend.seedTestPlayer(
            RawSocialPlayer("u_f2", "Anya", "orb_ember", "TW-ANY002", best = 60, weekId = week, weekBest = 60, bestAtMs = 200L)
        )
        backend.seedMutualFriendship(me.uid, "u_f1")
        backend.seedMutualFriendship(me.uid, "u_f2")
        backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()

        // No squads joined yet -> still detects passing Rahul on Friends board
        backend.submitBest(score = 45, lifetimeRuns = 3, durationMs = 25_000L).getOrThrow()
        val passedFriend = backend.checkAndRecordRankImprovement(newScore = 45, previousBest = 20)
        assertNotNull(passedFriend)
        assertEquals("Rahul", passedFriend!!.passedName)
        assertEquals("u_f1", passedFriend.passedUid)
        assertEquals(35, passedFriend.passedScore)
        assertEquals("Friends", passedFriend.squadName)
        assertTrue(passedFriend.isFriend)

        // Now create a squad and join Anya (60) + Stranger (55)
        val sq = backend.createSquad("Club One").getOrThrow()
        backend.seedTestPlayer(
            RawSocialPlayer("u_str", "Vikram", "orb_classic", "TW-VIK002", best = 55, weekId = week, weekBest = 55, bestAtMs = 300L, squadIds = listOf(sq.squadId))
        )
        backend.seedTestPlayer(
            RawSocialPlayer("u_f2", "Anya", "orb_ember", "TW-ANY002", best = 60, weekId = week, weekBest = 60, bestAtMs = 200L, squadIds = listOf(sq.squadId))
        )
        // Add members to squad via friend B joining using another FakeSocialBackend sharing world
        val friendB = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = backend.world)
        friendB.restoreLocalSession()
        friendB.createProfile("Kabir", "orb_gold", 58, 1).getOrThrow()
        friendB.joinSquad(sq.code).getOrThrow()
        val kabirProfile = friendB.profile.value!!
        backend.seedMutualFriendship(me.uid, kabirProfile.uid)

        // loadMySquads seeds lastSquadRanks so first overtake after loading is detected
        backend.loadMySquads(forceRefresh = true).getOrThrow()
        now += 10_000L
        backend.submitBest(score = 70, lifetimeRuns = 4, durationMs = 35_000L).getOrThrow()
        val passedSquad = backend.checkAndRecordRankImprovement(newScore = 70, previousBest = 45)
        assertNotNull(passedSquad)
        assertEquals("Kabir", passedSquad!!.passedName)
        assertEquals(kabirProfile.uid, passedSquad.passedUid)
        assertEquals("Club One", passedSquad.squadName)
        assertTrue("Friend passed in squad must set isFriend = true", passedSquad.isFriend)
    }

    @Test
    fun `acceptChallenge transitions targeted OPEN challenge to ACCEPTED with receiver name and orb`() = runTest {
        val now = 1_797_000_000_000L
        val storeA = InMemorySocialStore()
        val storeB = InMemorySocialStore()
        val backendA = FakeSocialBackend(storeA, nowMs = { now })
        val backendB = FakeSocialBackend(storeB, nowMs = { now }, world = backendA.world)

        val playerA = backendA.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val playerB = backendB.createProfile("Bob", "orb_gold", 25, 2).getOrThrow()

        backendA.seedMutualFriendship(playerA.uid, playerB.uid)
        val created = backendA.createChallenge(score = 55, toUid = playerB.uid).getOrThrow()
        assertEquals(ChallengeStatus.OPEN, created.status)
        assertEquals(playerB.uid, created.toUid)
        assertNull(created.toName)

        val accepted = backendB.acceptChallenge(created.id, alsoAddFriend = false).getOrThrow()
        assertEquals(ChallengeStatus.ACCEPTED, accepted.status)
        assertEquals(playerB.uid, accepted.toUid)
        assertEquals("Bob", accepted.toName)
        assertEquals("orb_gold", accepted.toOrb)
    }

    @Test
    fun `recordChallengeAttempt preserves activeChallenge on offline error for retry and clears on terminal errors`() = runTest {
        val now = 1_797_000_000_000L
        val backendA = FakeSocialBackend(InMemorySocialStore(), nowMs = { now })
        val backendB = FakeSocialBackend(InMemorySocialStore(), nowMs = { now }, world = backendA.world)

        val playerA = backendA.createProfile("Alice", "orb_classic", 60, 5).getOrThrow()
        val playerB = backendB.createProfile("Bob", "orb_teal", 25, 2).getOrThrow()
        backendA.seedMutualFriendship(playerA.uid, playerB.uid)
        val ch = backendA.createChallenge(score = 20, toUid = playerB.uid).getOrThrow()
        val accepted = backendB.acceptChallenge(ch.id, alsoAddFriend = false).getOrThrow()

        backendB.startChallengeRun(accepted)
        assertNotNull(backendB.activeChallenge.value)

        // Offline attempt failure keeps activeChallenge intact so retry works
        backendB.simulateNetworkError = true
        val offlineRes = backendB.recordChallengeAttempt(score = 25)
        assertTrue(offlineRes.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (offlineRes.exceptionOrNull() as SocialException).reason)
        assertNotNull("Offline error must preserve activeChallenge", backendB.activeChallenge.value)

        // Back online -> retry succeeds and clears activeChallenge
        backendB.simulateNetworkError = false
        val retryRes = backendB.recordChallengeAttempt(score = 25).getOrThrow()!!
        assertTrue(retryRes.won)
        assertEquals(25, retryRes.scoreAchieved)
        assertNull(backendB.activeChallenge.value)

        // UnavailableSocialBackend returns null safely
        val unavail = UnavailableSocialBackend(InMemorySocialStore())
        assertNull(unavail.checkAndRecordRankImprovement(50, 10))
    }

    @Test
    fun `GameViewModel disables continue during challenge and recovers offline challenge sync on retry`() {
        val app = ApplicationProvider.getApplicationContext<TwinApplication>()
        val backend = app.container.socialBackend as FakeSocialBackend
        val resetDone = CompletableDeferred<Unit>()
        app.container.appScope.launch {
            app.container.twinRepository.resetLocalProgress()
            app.container.settingsRepository.resetAll()
            app.container.settingsRepository.update { it.copy(reducedMotion = true) }
            backend.signOutSocial()
            val a = FakeSocialBackend(InMemorySocialStore(), world = backend.world)
            val alice = a.createProfile("Alice", "orb_classic", 50, 5).getOrThrow()
            val me = backend.createProfile("Runner", "orb_teal", 10, 1).getOrThrow()
            a.seedMutualFriendship(alice.uid, me.uid)
            val ch = a.createChallenge(score = SocialConfig.CHALLENGE_MIN_SCORE, toUid = me.uid).getOrThrow()
            val acc = backend.acceptChallenge(ch.id, alsoAddFriend = false).getOrThrow()
            backend.startChallengeRun(acc)
            resetDone.complete(Unit)
        }
        awaitCondition("resetDone") { resetDone.isCompleted }

        try {
            val vm = GameViewModel(app.container, SavedStateHandle())
            vm.initSession()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            vm.startIfReady()

            // Pass >= MIN_SCORE_FOR_CONTINUE (5) so continue would normally be offered
            var guard = 0
            while (vm.uiState.value.score < 6 && vm.engine.phase == Phase.PLAYING && guard < 1200) {
                val snap = vm.snapshot()
                var bestY = Double.NEGATIVE_INFINITY
                var targetU = 0.5
                for (i in 0 until snap.bars.capacity) {
                    val bar = snap.bars.items[i]
                    if (bar.active && !bar.passed && bar.y > bestY) {
                        bestY = bar.y
                        targetU = FairnessGenerator.requiredU(bar.lane, bar.gapCentre)
                    }
                }
                vm.engine.setTarget(targetU)
                vm.stepFrame(1.0 / 60.0)
                guard++
            }
            assertTrue(vm.uiState.value.score >= 6)

            // Simulate offline right before dying
            backend.simulateNetworkError = true
            var crashGuard = 0
            while (vm.engine.phase == Phase.PLAYING && crashGuard < 600) {
                vm.engine.setTarget(if ((crashGuard / 20) % 2 == 0) 0.05 else 0.95)
                vm.stepFrame(1.0 / 60.0)
                crashGuard++
            }
            assertEquals(Phase.DEAD, vm.uiState.value.phase)

            awaitCondition("showGameOverCard") { vm.uiState.value.showGameOverCard }
            val failedState = vm.uiState.value
            assertFalse("Continue must be disabled in Challenge mode", failedState.continueAvailable)
            assertTrue("Offline failure must surface challengeRecordFailed", failedState.challengeRecordFailed)
            assertEquals(failedState.score, failedState.pendingChallengeSyncScore)

            // Reconnect and retry challenge sync
            backend.simulateNetworkError = false
            vm.retryPendingChallengeRecord()
            awaitCondition("challengeOutcome") { vm.uiState.value.challengeOutcome != null }

            val syncedState = vm.uiState.value
            assertFalse(syncedState.challengeRecordFailed)
            assertNull(syncedState.pendingChallengeSyncScore)
            assertEquals("Alice", syncedState.challengeOutcome?.opponentName)
            assertNull(backend.activeChallenge.value)
        } finally {
            backend.simulateNetworkError = false
            runBlocking { backend.signOutSocial() }
        }
    }
}
