package com.example.twin.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialIdentityStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SquadSummary
import com.example.twin.engine.Config
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.Collections
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RoboConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@RoboConfig(sdk = [36])
class SocialIdentityStoreTest {

    private val decodeThreadRef = AtomicReference<String>("")
    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "twin-test-decode").apply { isDaemon = true }
    }
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "twin-test-io").apply { isDaemon = true }
    }
    private val decodeDispatcher = decodeExecutor.asCoroutineDispatcher()
    private val ioDispatcher = ioExecutor.asCoroutineDispatcher()

    @After
    fun tearDown() {
        decodeExecutor.shutdownNow()
        ioExecutor.shutdownNow()
    }

    private class SpyPreferencesDataStore(initial: Preferences) : DataStore<Preferences> {
        private val mutex = Mutex()
        private val flow = MutableStateFlow(initial.toPreferences())
        val writtenKeySets = mutableListOf<Set<String>>()

        override val data: Flow<Preferences> = flow

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val prev = flow.value
                val next = transform(prev).toPreferences()
                val prevMap = prev.asMap()
                val nextMap = next.asMap()
                val changedKeys = (prevMap.keys + nextMap.keys)
                    .filter { prevMap[it] != nextMap[it] }
                    .map { it.name }
                    .toSet()
                writtenKeySets += changedKeys
                flow.value = next
                next
            }
    }

    private fun seedPrefs(): Preferences = mutablePreferencesOf(
        stringPreferencesKey("uid") to "u_hero",
        stringPreferencesKey("friend_code") to "TW-123456",
        stringPreferencesKey("nickname") to "Hero",
        intPreferencesKey("best") to 88,
        stringPreferencesKey("country") to "in",
        stringPreferencesKey("friends_cache_json") to """[{"uid":"f1","name":"Ace","orb":"orb_classic","code":"TW-000001","score":77,"isMe":false,"delta":-11,"bestAt":100,"updAt":200,"country":"IN"}]""",
        stringPreferencesKey("squads_cache_json") to """[{"id":"sq1","name":"Crew","code":"SQ11","owner":"u_hero","cnt":2,"rank":1,"myScore":88,"weekId":"2026-W52","cachedAt":300}]""",
        stringPreferencesKey("challenges_cache_json") to """[{"id":"ch1","code":"CH11","fromUid":"f1","fromName":"Ace","fromOrb":"orb_classic","target":50,"status":"OPEN","createdAt":10,"expiresAt":999999}]""",
        stringPreferencesKey("last_squad_ranks_json") to """{"sq1":1}"""
    ).toPreferences()

    @Test
    fun multipleCollectorsAndCurrent_decodeOnceOffCallerThread_withoutEmptyFlash() = runBlocking {
        val callerThread = Thread.currentThread().name
        val decodeCount = AtomicInteger(0)
        val dataStore = SpyPreferencesDataStore(seedPrefs())
        val store = SocialIdentityStore(dataStore, decodeDispatcher, ioDispatcher) {
            decodeCount.incrementAndGet()
            decodeThreadRef.set(Thread.currentThread().name)
        }

        val collected = List(5) {
            store.state.first()
        }
        val cur = store.current()

        collected.forEach { st ->
            assertEquals("u_hero", st.uid)
            assertEquals("Hero", st.nickname)
            assertEquals("IN", st.country)
            assertEquals(1, st.friendsCache.size)
            assertEquals("f1", st.friendsCache.first().uid)
            assertEquals(1, st.squadsCache.size)
            assertEquals(1, st.challengesCache.size)
            assertEquals(mapOf("sq1" to 1), st.lastSquadRanks)
        }
        assertEquals(collected.first(), cur)
        assertEquals("Expected exactly 1 readState decode across 5 collectors + current()", 1, decodeCount.get())
        assertTrue(
            "Expected decode off caller thread '$callerThread', got '${decodeThreadRef.get()}'",
            decodeThreadRef.get().startsWith("twin-test-decode")
        )
    }

    @Test
    fun updateSingleField_writesOnlyChangedKey_andSkipsNoOpAndExtraDecodes() = runBlocking {
        val decodeCount = AtomicInteger(0)
        val dataStore = SpyPreferencesDataStore(seedPrefs())
        val store = SocialIdentityStore(dataStore, decodeDispatcher, ioDispatcher) {
            decodeCount.incrementAndGet()
        }

        // Ensure initial decode is complete.
        assertEquals("u_hero", store.current().uid)
        assertEquals(1, decodeCount.get())
        dataStore.writtenKeySets.clear()

        // Updating a single scalar field writes ONLY that key and does NOT re-decode caches.
        store.update { it.copy(fcmToken = "tok-xyz") }
        assertEquals(listOf(setOf("fcm_token")), dataStore.writtenKeySets)
        assertEquals(1, decodeCount.get())
        assertEquals("tok-xyz", store.current().fcmToken)
        assertEquals(1, decodeCount.get())

        // Updating with identical state writes zero keys and does NOT decode.
        dataStore.writtenKeySets.clear()
        store.update { it }
        assertEquals(listOf(emptySet<String>()), dataStore.writtenKeySets)
        assertEquals(1, decodeCount.get())
    }

    @Test
    fun updateAndClearIdentityAndCaches_matchesInMemoryStoreAndClampsScores() = runBlocking {
        val dataStore = SpyPreferencesDataStore(mutablePreferencesOf().toPreferences())
        val store = SocialIdentityStore(dataStore, decodeDispatcher, ioDispatcher)
        val mem = InMemorySocialStore()

        val friends = listOf(
            FriendEntry(
                uid = "f1",
                name = "Ace",
                avatarOrb = "orb_classic",
                friendCode = "TW-000001",
                score = Config.SCORE_CAP + 50,
                isMe = false,
                deltaToMe = 5,
                bestAtMs = 100L,
                updatedAtMs = 200L,
                bestDurationMs = -10L,
                country = "us"
            )
        )
        val squads = listOf(
            SquadSummary(
                squadId = "s1",
                name = "Squad One",
                code = "SQ-1",
                ownerUid = "u1",
                memberCount = 3,
                myRank = 2,
                myScore = Config.SCORE_CAP + 20,
                topPlayerName = "Top",
                topPlayerScore = Config.SCORE_CAP + 99,
                weekId = "2026-W52",
                lastWeekWinnerName = "Champ",
                lastWeekWinnerScore = Config.SCORE_CAP + 1,
                cachedAtMs = 500L
            )
        )
        val challenges = listOf(
            ChallengeRecord(
                id = "c1",
                code = "CH-1",
                fromUid = "f1",
                fromName = "Ace",
                fromOrb = "orb_classic",
                targetScore = Config.SCORE_CAP + 5,
                toUid = "u1",
                toName = "Hero",
                toOrb = "orb_classic",
                status = ChallengeStatus.ACCEPTED,
                createdAtMs = 100L,
                expiresAtMs = 999L,
                attemptsByUid = mapOf("u1" to listOf(10, Config.SCORE_CAP + 12)),
                attemptTimestampsByUid = mapOf("u1" to listOf(111L, 222L))
            )
        )

        val transform: (SocialLocalState) -> SocialLocalState = { st ->
            st.copy(
                uid = "u1",
                friendCode = "TW-111111",
                nickname = "Hero",
                best = Config.SCORE_CAP + 99,
                weekBest = Config.SCORE_CAP + 5,
                lifetimeRuns = -3,
                bestDurationMs = -50L,
                pendingBestScore = Config.SCORE_CAP + 1,
                pendingBestDurationMs = -1L,
                installReferrerChecked = true,
                notificationsEnabled = false,
                notifyFriendsSquads = false,
                notifyChallenges = true,
                notifyWorldRank = false,
                lastAppOpenedDayIst = "2026-12-23",
                lastAppOpenedMs = 12345L,
                notificationDeniedCount = 2,
                blockedUids = setOf("b1", "b2"),
                friendUids = setOf("f1"),
                squadIds = listOf("s1"),
                friendsCache = friends,
                friendsCacheMetric = LeaderboardMetric.ALL_TIME,
                squadsCache = squads,
                challengesCache = challenges,
                lastSquadRanks = mapOf("s1" to 2),
                challengeCreateTimestampsMs = listOf(1000L, 2000L),
                country = "in",
                fcmToken = "tok"
            )
        }

        store.update(transform)
        mem.update(transform)

        val afterUpdate = store.current()
        assertEquals(Config.SCORE_CAP, afterUpdate.best)
        assertEquals(Config.SCORE_CAP, afterUpdate.weekBest)
        assertEquals(0, afterUpdate.lifetimeRuns)
        assertEquals(0L, afterUpdate.bestDurationMs)
        assertEquals(Config.SCORE_CAP, afterUpdate.pendingBestScore)
        assertEquals(0L, afterUpdate.pendingBestDurationMs)
        assertEquals("IN", afterUpdate.country)
        assertEquals(Config.SCORE_CAP, afterUpdate.friendsCache.first().score)
        assertEquals(0L, afterUpdate.friendsCache.first().bestDurationMs)
        assertEquals("US", afterUpdate.friendsCache.first().country)
        assertEquals(Config.SCORE_CAP, afterUpdate.squadsCache.first().myScore)
        assertEquals(Config.SCORE_CAP, afterUpdate.squadsCache.first().topPlayerScore)
        assertEquals(Config.SCORE_CAP, afterUpdate.squadsCache.first().lastWeekWinnerScore)
        assertEquals(Config.SCORE_CAP, afterUpdate.challengesCache.first().targetScore)
        assertEquals(listOf(10, Config.SCORE_CAP), afterUpdate.challengesCache.first().attemptsByUid["u1"])
        assertEquals(mapOf("u1" to listOf(111L, 222L)), afterUpdate.challengesCache.first().attemptTimestampsByUid)

        // Verify clearIdentityAndCaches() matches InMemorySocialStore identically.
        store.clearIdentityAndCaches()
        mem.clearIdentityAndCaches()
        assertEquals(mem.current(), store.current())
        assertFalse(store.current().hasProfile())
    }

    @Test
    fun externalWrite_decodesOnceAndDistinctUntilChangedSkipsUnknownKeys() = runBlocking {
        val decodeCount = AtomicInteger(0)
        val dataStore = SpyPreferencesDataStore(seedPrefs())
        val store = SocialIdentityStore(dataStore, decodeDispatcher, ioDispatcher) {
            decodeCount.incrementAndGet()
        }

        val emissions = Collections.synchronizedList(mutableListOf<SocialLocalState>())
        val firstReceived = CompletableDeferred<Unit>()
        val secondReceived = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            store.state.collect { value ->
                emissions.add(value)
                if (emissions.size == 1) firstReceived.complete(Unit)
                if (emissions.size == 2) secondReceived.complete(Unit)
            }
        }

        try {
            // Wait until the first emission actually reaches the collector before mutating DataStore
            withTimeout(5_000L) { firstReceived.await() }
            assertEquals("u_hero", emissions[0].uid)
            assertEquals(1, decodeCount.get())

            // Write an unrelated unknown key -> decodes once, same SocialLocalState, must NOT emit a 2nd time
            dataStore.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    this[stringPreferencesKey("unrelated_unknown_key")] = "value"
                }.toPreferences()
            }
            withTimeout(5_000L) {
                while (decodeCount.get() < 2) delay(5L)
            }
            delay(25L)
            assertEquals(1, emissions.size)

            // External update to a real field -> decodes once and emits the 2nd state
            dataStore.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    this[stringPreferencesKey("nickname")] = "HeroUpdated"
                }.toPreferences()
            }

            withTimeout(5_000L) { secondReceived.await() }
            assertEquals(2, emissions.size)
            assertEquals("Hero", emissions[0].nickname)
            assertEquals("HeroUpdated", emissions[1].nickname)
            assertEquals(3, decodeCount.get()) // initial + unknown key prefs + nickname prefs
        } finally {
            job.cancel()
        }
    }
}
