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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DailyScoredOnceTest {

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

    private fun dailySummary(runId: String, scored: Boolean, score: Int = 10) = RunSummary(
        runId = runId,
        mode = GameMode.DAILY,
        seed = 987654,
        score = score,
        passes = score,
        nearMisses = 0,
        perfects = 0,
        maxSync = 1,
        durationMs = 10_000L,
        continued = false,
        modifier = null,
        deathLane = 0,
        deathX = 10.0,
        requiredSlewAtDeath = 0.2,
        timestampUtcMs = 1796136800000L,
        ghostBlob = null,
        isDailyScoredAttempt = scored
    )

    @Test
    fun `second scored daily run pays no daily bonus`() = runTest {
        val todayKey = "2026-12-03"
        repo.ensureInitialized(todayKey)

        val first = repo.applyRunSummary(dailySummary("daily-1", scored = true, score = 12), todayKey, 0L)
        val second = repo.applyRunSummary(dailySummary("daily-2", scored = true, score = 20), todayKey, 0L)

        assertEquals(25 + min(25, 5 * 1), first.coinBreakdown.dailyBonusCoins)
        assertEquals(0, second.coinBreakdown.dailyBonusCoins)
        assertEquals(1, db.dailyDao().get(todayKey)?.attemptsUsed)
        assertEquals(1, repo.observeProfile().first().dailyStreak)
    }

    @Test
    fun `non scored daily practice pays no bonus`() = runTest {
        val todayKey = "2026-12-03"
        repo.ensureInitialized(todayKey)

        val result = repo.applyRunSummary(dailySummary("daily-practice-1", scored = false, score = 12), todayKey, 0L)

        assertEquals(0, result.coinBreakdown.dailyBonusCoins)
        assertNull(db.dailyDao().get(todayKey))
    }
}
