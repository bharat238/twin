package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.RunSummary
import com.example.twin.engine.GameMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TwinDatabaseTest {

    private lateinit var db: TwinDatabase
    private lateinit var repo: TwinRepositoryImpl

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TwinRepositoryImpl(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `applyRunSummary updates run best profile missions and achievements atomically and idempotently`() = runTest {
        val dayKey = "2026-12-01"
        repo.ensureInitialized(dayKey)

        val summary = RunSummary(
            runId = "run-abc",
            mode = GameMode.CLASSIC,
            seed = 42,
            score = 15,
            passes = 15,
            nearMisses = 2,
            perfects = 3,
            maxSync = 2,
            durationMs = 14_000L,
            continued = false,
            modifier = null,
            deathLane = 0,
            deathX = 12.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L,
            ghostBlob = byteArrayOf(0, 1, 100, 0)
        )

        val first = repo.applyRunSummary(summary, dayKey, 0L)
        assertTrue(first.newBest)
        assertTrue(first.coinBreakdown.totalAwarded > 0)
        assertTrue("first_run" in first.newlyUnlockedAchievements)
        assertTrue("score_10" in first.newlyUnlockedAchievements)

        // Idempotent replay with same runId does not double-count
        val second = repo.applyRunSummary(summary, dayKey, 0L)
        assertEquals(0, second.coinBreakdown.totalAwarded)

        val profile = repo.observeProfile().first()
        assertEquals(15L, profile.lifetimePasses)
        assertEquals(1, profile.lifetimeRuns)
        assertEquals(15, repo.observeBestScore(GameMode.CLASSIC).first())
    }
}
