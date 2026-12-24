package com.example.twin.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.RunEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialIdentityStore
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClaimLocalBestTest {

    private class MemoryPrefsDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        private val mutex = Mutex()
        private val flow = MutableStateFlow(initial.toPreferences())
        override val data: Flow<Preferences> = flow

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val next = transform(flow.value).toPreferences()
                flow.value = next
                next
            }
    }

    @Test
    fun `113 is claimed to users world and squad member and clears caches`() = runTest {
        var now = 1_000_000L
        val store = InMemorySocialStore()
        val world = FakeSocialWorld()
        val backend = FakeSocialBackend(store = store, nowMs = { now }, world = world)

        val profile = backend.createProfile(
            nickname = "Alpha",
            avatarOrb = "orb_classic",
            localBestScore = 0,
            lifetimeRuns = 10
        ).getOrThrow()
        assertEquals(0, world.usersByUid[profile.uid]?.best)

        val squad = backend.createSquad("Crew").getOrThrow()
        backend.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        backend.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertTrue(store.current().friendsCache.isNotEmpty())

        now += 60_000L
        val result = backend.claimLocalBest(score = 113, durationMs = 45_000L)
        assertTrue(result.isSuccess)

        val cloudUser = world.usersByUid[profile.uid]
        assertNotNull(cloudUser)
        assertEquals(113, cloudUser?.best)
        assertEquals(45_000L, cloudUser?.bestDurationMs)
        assertEquals(now, world.bestServerAtMsByUid[profile.uid])

        val squadMember = world.squads[squad.squadId]?.members?.get(profile.uid)
        assertEquals(113, squadMember?.best)
        assertEquals(45_000L, squadMember?.bestDurationMs)

        val st = store.current()
        assertEquals(113, st.best)
        assertEquals(45_000L, st.bestDurationMs)
        assertEquals(profile.uid, st.legacyClaimUid)
        assertTrue(st.legacyClaimDone)
        assertTrue(st.friendsCache.isEmpty())
        assertEquals(0L, st.friendsCacheUpdatedAtMs)

        val worldAll = backend.loadWorldLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = false).getOrThrow()
        assertEquals(113, worldAll.entries.firstOrNull { it.uid == profile.uid }?.score)
    }

    @Test
    fun `claimLocalBest keeps weekBest and weekId unchanged`() = runTest {
        var now = 2_000_000L
        val store = InMemorySocialStore()
        val world = FakeSocialWorld()
        val backend = FakeSocialBackend(store = store, nowMs = { now }, world = world)

        val profile = backend.createProfile(
            nickname = "Weekly",
            avatarOrb = "orb_classic",
            localBestScore = 0,
            lifetimeRuns = 5
        ).getOrThrow()
        val squad = backend.createSquad("WeekCrew").getOrThrow()
        val initialWeekId = world.usersByUid[profile.uid]?.weekId
        assertNotNull(initialWeekId)

        now += 10_000L
        backend.submitBest(score = 12, durationMs = 6_000L).getOrThrow()
        val expectedWeekId = world.usersByUid[profile.uid]?.weekId
        assertEquals(12, world.usersByUid[profile.uid]?.weekBest)

        // Advance server time enough for 12 -> 113 (101 * 300ms = 30_300ms).
        now += 60_000L
        val result = backend.claimLocalBest(score = 113, durationMs = 45_000L)
        assertTrue(result.isSuccess)

        val cloudUser = world.usersByUid[profile.uid]
        assertEquals(113, cloudUser?.best)
        assertEquals(12, cloudUser?.weekBest)
        assertEquals(expectedWeekId, cloudUser?.weekId)

        val member = world.squads[squad.squadId]?.members?.get(profile.uid)
        assertEquals(113, member?.best)
        assertEquals(12, member?.weekBest)
        assertEquals(expectedWeekId, member?.weekId)

        val st = store.current()
        assertEquals(113, st.best)
        assertEquals(12, st.weekBest)
        assertEquals(expectedWeekId, st.weekId)

        val worldWeek = backend.loadWorldLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrThrow()
        assertEquals(12, worldWeek.entries.firstOrNull { it.uid == profile.uid }?.score)
    }

    @Test
    fun `second account gets nothing after clearIdentityAndCaches in memory and DataStore`() = runBlocking {
        val decodeExec = Executors.newSingleThreadExecutor()
        val ioExec = Executors.newSingleThreadExecutor()
        try {
            val dataStore = MemoryPrefsDataStore()
            val dsStore = SocialIdentityStore(
                dataStore = dataStore,
                decodeDispatcher = decodeExec.asCoroutineDispatcher(),
                ioDispatcher = ioExec.asCoroutineDispatcher()
            )
            val world = FakeSocialWorld()
            var now = 3_000_000L
            val backend = FakeSocialBackend(store = dsStore, nowMs = { now }, world = world)

            val first = backend.createProfile(
                nickname = "First",
                avatarOrb = "orb_classic",
                localBestScore = 0,
                lifetimeRuns = 4
            ).getOrThrow()
            now += 10_000L
            assertTrue(backend.claimLocalBest(score = 113, durationMs = 45_000L).isSuccess)
            assertEquals(113, world.usersByUid[first.uid]?.best)
            assertEquals(first.uid, dsStore.current().legacyClaimUid)
            assertTrue(dsStore.current().legacyClaimDone)

            dsStore.clearIdentityAndCaches()
            assertEquals(first.uid, dsStore.current().legacyClaimUid)
            assertTrue(dsStore.current().legacyClaimDone)

            val second = backend.createProfile(
                nickname = "Second",
                avatarOrb = "orb_classic",
                localBestScore = 0,
                lifetimeRuns = 4
            ).getOrThrow()
            assertTrue(second.uid != first.uid)
            now += 10_000L
            assertTrue(backend.claimLocalBest(score = 113, durationMs = 45_000L).isSuccess)

            assertEquals(0, world.usersByUid[second.uid]?.best)
            assertEquals(0, dsStore.current().best)
            assertEquals(first.uid, dsStore.current().legacyClaimUid)

            // Also verify InMemorySocialStore preserves both fields across clearIdentityAndCaches.
            val memStore = InMemorySocialStore()
            memStore.update { it.copy(uid = "u_first", legacyClaimUid = "u_first", legacyClaimDone = true) }
            memStore.clearIdentityAndCaches()
            assertEquals("", memStore.current().uid)
            assertEquals("u_first", memStore.current().legacyClaimUid)
            assertTrue(memStore.current().legacyClaimDone)
        } finally {
            decodeExec.shutdownNow()
            ioExec.shutdownNow()
        }
    }

    @Test
    fun `higher cloud best is not lowered and marks claim done`() = runTest {
        var now = 4_000_000L
        val store = InMemorySocialStore()
        val world = FakeSocialWorld()
        val backend = FakeSocialBackend(store = store, nowMs = { now }, world = world)

        val profile = backend.createProfile(
            nickname = "High",
            avatarOrb = "orb_classic",
            localBestScore = 0,
            lifetimeRuns = 10
        ).getOrThrow()
        now += 10_000L
        backend.submitBest(score = 140, durationMs = 50_000L).getOrThrow()
        assertEquals(140, world.usersByUid[profile.uid]?.best)
        assertEquals(140, world.usersByUid[profile.uid]?.weekBest)

        now += 10_000L
        val result = backend.claimLocalBest(score = 113, durationMs = 45_000L)
        assertTrue(result.isSuccess)
        assertEquals(140, world.usersByUid[profile.uid]?.best)
        assertEquals(140, world.usersByUid[profile.uid]?.weekBest)
        assertEquals(profile.uid, store.current().legacyClaimUid)
        assertTrue(store.current().legacyClaimDone)
    }

    @Test
    fun `offline failure keeps claim undone and retries successfully later`() = runTest {
        var now = 5_000_000L
        val store = InMemorySocialStore()
        val world = FakeSocialWorld()
        val backend = FakeSocialBackend(store = store, nowMs = { now }, world = world)

        val profile = backend.createProfile(
            nickname = "Retry",
            avatarOrb = "orb_classic",
            localBestScore = 0,
            lifetimeRuns = 3
        ).getOrThrow()

        backend.simulateNetworkError = true
        now += 10_000L
        val offlineResult = backend.claimLocalBest(score = 113, durationMs = 45_000L)
        assertTrue(offlineResult.isFailure)
        assertEquals(profile.uid, store.current().legacyClaimUid)
        assertFalse(store.current().legacyClaimDone)
        assertEquals(0, world.usersByUid[profile.uid]?.best)

        backend.simulateNetworkError = false
        now += 10_000L
        val retryResult = backend.claimLocalBest(score = 113, durationMs = 45_000L)
        assertTrue(retryResult.isSuccess)
        assertTrue(store.current().legacyClaimDone)
        assertEquals(113, world.usersByUid[profile.uid]?.best)
    }

    @Test
    fun `pruneOldRuns keeps highest eligible legacy run and skips implausible or over 150 runs`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()

            // Eligible legacy best (oldest run).
            db.runDao().insertIfAbsent(
                RunEntity(
                    id = "legacy-113",
                    seed = 1,
                    score = 113,
                    passes = 113,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 45_000L,
                    continued = false,
                    timestampUtc = 1L
                )
            )
            // Higher score but implausibly short duration -> must be ignored.
            db.runDao().insertIfAbsent(
                RunEntity(
                    id = "too-fast-145",
                    seed = 2,
                    score = 145,
                    passes = 145,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 1_000L,
                    continued = false,
                    timestampUtc = 2L
                )
            )
            // Above 150 -> requires runHash, must be ignored for legacy claim.
            db.runDao().insertIfAbsent(
                RunEntity(
                    id = "over-cap-155",
                    seed = 3,
                    score = 155,
                    passes = 155,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 60_000L,
                    continued = false,
                    timestampUtc = 3L
                )
            )

            // Insert 55 newer lower-score runs; each triggers pruneOldRuns(keep = 50).
            for (i in 1..55) {
                repo.applyRunSummary(
                    RunSummary(
                        runId = "recent-$i",
                        seed = 100 + i,
                        score = i,
                        passes = i,
                        nearMisses = 0,
                        perfects = 0,
                        maxSync = 0,
                        durationMs = i * 500L,
                        continued = false,
                        deathLane = 0,
                        deathX = 10.0,
                        requiredSlewAtDeath = 0.2,
                        timestampUtcMs = 1_000L + i
                    )
                )
            }

            assertEquals(113 to 45_000L, repo.getBestClaimableLegacyRun())
            assertEquals(51, db.runDao().count())
        } finally {
            db.close()
        }
    }
}
