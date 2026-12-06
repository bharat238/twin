package com.example.twin.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.usecase.ComputeCoins
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
        repo.ensureInitialized()

        val summary1 = RunSummary(
            runId = "r1",
            seed = 100,
            score = 20,
            passes = 20,
            nearMisses = 3,
            perfects = 5,
            maxSync = 2,
            durationMs = 30_000L,
            continued = false,
            deathLane = 0,
            deathX = 12.0,
            requiredSlewAtDeath = 0.3,
            timestampUtcMs = 1796136800000L
        )

        val summary2 = RunSummary(
            runId = "r2",
            seed = 100,
            score = 40,
            passes = 20,
            nearMisses = 2,
            perfects = 1,
            maxSync = 3,
            durationMs = 12_000L,
            continued = true,
            deathLane = 1,
            deathX = 62.0,
            requiredSlewAtDeath = 0.4,
            timestampUtcMs = 1796136812000L,
            isContinuation = true,
            priorScoreBeforeContinue = 20
        )

        val r1 = repo.applyRunSummary(summary1)
        val r2 = repo.applyRunSummary(summary2)

        val profile = repo.observeProfile().first()
        assertEquals(1, profile.lifetimeRuns)
        assertEquals(40L, profile.lifetimePasses)
        assertEquals(5, profile.lifetimeNearMisses)
        assertEquals(6, profile.lifetimePerfects)
        assertEquals(42_000L, profile.playTimeMs)
        assertEquals(20, repo.observeBestScore().first())
        assertEquals(ComputeCoins.coinsForRun(20, true), r1.coinsAwarded)
        assertEquals(ComputeCoins.coinsDeltaForContinuation(20, 40), r2.coinsAwarded)
    }
}
