package com.example.twin.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.twin.data.prefs.SettingsStore
import com.example.twin.domain.model.GameSettings
import com.example.twin.engine.Config
import com.example.twin.engine.InputMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class SettingsStoreTest {

    private class FakePreferencesDataStore(
        initial: Preferences = emptyPreferences()
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state
        val editCount = AtomicInteger(0)
        val writtenKeyCounts = mutableListOf<Int>()

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val prev = state.value
            val prevMap = prev.asMap()
            val next = transform(prev)
            val nextMap = next.asMap()
            var changed = 0
            for ((k, v) in nextMap) {
                if (prevMap[k] != v) changed++
            }
            for (k in prevMap.keys) {
                if (k !in nextMap) changed++
            }
            synchronized(writtenKeyCounts) {
                writtenKeyCounts.add(changed)
            }
            if (changed > 0) {
                editCount.incrementAndGet()
                state.value = next
            }
            return next
        }
    }

    @Test
    fun settings_decodesOnceAcrossMultipleCollectors() = runBlocking {
        val fakeDs = FakePreferencesDataStore()
        val decodes = AtomicInteger(0)
        val store = SettingsStore(
            dataStore = fakeDs,
            onDecode = { decodes.incrementAndGet() }
        )

        val results = (1..5).map {
            async { store.settings.first() }
        }.awaitAll()

        assertEquals(1, decodes.get())
        results.forEach { assertEquals(GameSettings(), it) }
    }

    @Test
    fun update_writesOnlyChangedKeyAndSkipsNoOpAndExtraDecode() = runBlocking {
        val fakeDs = FakePreferencesDataStore()
        val decodes = AtomicInteger(0)
        val store = SettingsStore(
            dataStore = fakeDs,
            onDecode = { decodes.incrementAndGet() }
        )

        val initial = store.settings.first()
        assertEquals(0, initial.sessionCount)
        assertEquals(1, decodes.get())

        store.incrementSessionCount()
        assertEquals(1, store.settings.first().sessionCount)
        assertEquals(1, fakeDs.writtenKeyCounts.last())
        assertEquals(1, decodes.get())

        // No-op update must write 0 keys
        store.update { it }
        assertEquals(0, fakeDs.writtenKeyCounts.last())
        assertEquals(1, fakeDs.editCount.get())
        assertEquals(1, decodes.get())
    }

    @Test
    fun update_clampsScoresAndResetAllClearsToDefaults() = runBlocking {
        val fakeDs = FakePreferencesDataStore()
        val store = SettingsStore(dataStore = fakeDs)

        store.update {
            it.copy(
                inputMode = InputMode.RELATIVE,
                pendingLeaderboardScore = Config.SCORE_CAP + 500,
                pendingLeaderboardDurationMs = -10L,
                lastSubmittedBestScore = -5,
                cachedWorldRankScore = Config.SCORE_CAP.toLong() + 99L
            )
        }
        val updated = store.settings.first()
        assertEquals(InputMode.RELATIVE, updated.inputMode)
        assertEquals(Config.SCORE_CAP, updated.pendingLeaderboardScore)
        assertEquals(0L, updated.pendingLeaderboardDurationMs)
        assertEquals(0, updated.lastSubmittedBestScore)
        assertEquals(Config.SCORE_CAP.toLong(), updated.cachedWorldRankScore)

        store.resetAll()
        assertEquals(GameSettings(), store.settings.first())
    }

    @Test
    fun externalWrite_decodesOnceAndSkipsDuplicateStateEmissions() = runBlocking {
        val fakeDs = FakePreferencesDataStore()
        val decodes = AtomicInteger(0)
        val store = SettingsStore(
            dataStore = fakeDs,
            onDecode = { decodes.incrementAndGet() }
        )

        val emissions = Collections.synchronizedList(mutableListOf<GameSettings>())
        val firstReceived = CompletableDeferred<Unit>()
        val secondReceived = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            store.settings.collect { value ->
                emissions.add(value)
                if (emissions.size == 1) firstReceived.complete(Unit)
                if (emissions.size == 2) secondReceived.complete(Unit)
            }
        }

        try {
            withTimeout(5_000L) { firstReceived.await() }
            assertEquals(1, decodes.get())
            assertEquals(GameSettings(), emissions[0])

            // External write of an unrelated unknown key decodes once but must not emit a duplicate GameSettings
            val unknownKey = stringPreferencesKey("unrelated_unknown_key")
            fakeDs.updateData { prefs ->
                prefs.toMutablePreferences().apply { this[unknownKey] = "v1" }.toPreferences()
            }
            withTimeout(5_000L) {
                while (decodes.get() < 2) delay(5L)
            }
            delay(25L)
            assertEquals(1, emissions.size)

            // External write of a real key decodes once and emits the 2nd state
            val muteKey = booleanPreferencesKey("master_mute")
            fakeDs.updateData { prefs ->
                prefs.toMutablePreferences().apply { this[muteKey] = true }.toPreferences()
            }
            withTimeout(5_000L) { secondReceived.await() }

            assertEquals(2, emissions.size)
            assertEquals(true, emissions[1].masterMute)
            assertEquals(3, decodes.get())
        } finally {
            job.cancel()
        }
    }
}
