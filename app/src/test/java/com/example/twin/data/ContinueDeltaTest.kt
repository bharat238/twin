package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.engine.GameMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ContinueDeltaTest {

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
    fun `continue death saves only delta and counts once`() = runTest {
        val dayKey = "2026-12-03"
        repo.ensureInitialized(dayKey)

        val summary1 = RunSummary(
            runId = "r1",
            mode = GameMode.CLASSIC,
            seed = 100,
            score = 20,
            passes = 20,
            nearMisses = 3,
            perfects = 5,
            maxSync = 2,
            durationMs = 30_000L,
            continued = false,
            modifier = null,
            deathLane = 0,
            deathX = 12.0,
            requiredSlewAtDeath = 0.3,
            timestampUtcMs = 1796136800000L,
            ghostBlob = null
        )

        val summary2 = RunSummary(
            runId = "r2",
            mode = GameMode.CLASSIC,
            seed = 100,
            score = 30,
            passes = 10,
            nearMisses = 2,
            perfects = 1,
            maxSync = 3,
            durationMs = 12_000L,
            continued = true,
            modifier = null,
            deathLane = 1,
            deathX = 62.0,
            requiredSlewAtDeath = 0.4,
            timestampUtcMs = 1796136812000L,
            ghostBlob = null,
            isContinuation = true
        )

        repo.applyRunSummary(summary1, dayKey, 0L)
        repo.applyRunSummary(summary2, dayKey, 0L)

        val profile = repo.observeProfile().first()
        assertEquals(1, profile.lifetimeRuns)
        assertEquals(30L, profile.lifetimePasses)
        assertEquals(5, profile.lifetimeNearMisses)
        assertEquals(6, profile.lifetimePerfects)
        assertEquals(42_000L, profile.playTimeMs)
        assertEquals(20, repo.observeBestScore(GameMode.CLASSIC).first())
    }

    @Test
    fun `continuation delta skips completion coin floor`() {
        val deltaSummary = RunSummary(
            runId = "r-cont",
            mode = GameMode.CLASSIC,
            seed = 100,
            score = 30,
            passes = 2,
            nearMisses = 0,
            perfects = 0,
            maxSync = 0,
            durationMs = 2_000L,
            continued = true,
            modifier = null,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L,
            ghostBlob = null,
            isContinuation = true
        )
        val breakdown = ComputeCoins.calculate(deltaSummary, dailyCoinsEarnedAlready = 0, dailyStreakAfterRun = 0)
        assertFalse(breakdown.floorApplied)
        assertEquals(1, breakdown.totalAwarded)
    }
}
