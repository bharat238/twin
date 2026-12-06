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
import org.junit.Assert.assertFalse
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
    fun `applyRunSummary updates run best and profile atomically and idempotently`() = runTest {
        repo.ensureInitialized()

        val summary = RunSummary(
            runId = "run-abc",
            seed = 42,
            score = 15,
            passes = 15,
            nearMisses = 2,
            perfects = 3,
            maxSync = 2,
            durationMs = 14_000L,
            continued = false,
            deathLane = 0,
            deathX = 12.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L
        )

        val first = repo.applyRunSummary(summary)
        assertTrue(first.newBest)
        assertEquals(ComputeCoins.coinsForRun(15, isNewBest = true), first.coinsAwarded)

        val second = repo.applyRunSummary(summary)
        assertEquals(0, second.coinsAwarded)

        val profile = repo.observeProfile().first()
        assertEquals(15L, profile.lifetimePasses)
        assertEquals(1, profile.lifetimeRuns)
        assertEquals(15, repo.observeBestScore().first())
    }

    @Test
    fun `purchaseOrbSkin deducts coins equips skin and rejects duplicate or unaffordable buys`() = runTest {
        repo.ensureInitialized()
        // Score 100 twice -> >= 183 + 25 + 183 = 391 coins
        repo.applyRunSummary(
            RunSummary(
                runId = "r1",
                seed = 1,
                score = 100,
                passes = 100,
                nearMisses = 0,
                perfects = 0,
                maxSync = 0,
                durationMs = 45_000L,
                continued = false,
                deathLane = 0,
                deathX = 10.0,
                requiredSlewAtDeath = 0.2,
                timestampUtcMs = 1000L
            )
        )
        assertFalse(repo.purchaseOrbSkin("orb_gold")) // 500 coins, insufficient
        assertTrue(repo.purchaseOrbSkin("orb_teal")) // 150 coins
        assertFalse(repo.purchaseOrbSkin("orb_teal")) // already owned

        val profile = repo.observeProfile().first()
        assertEquals("orb_teal", profile.equippedOrbId)
        assertEquals(ComputeCoins.coinsForRun(100, true) - 150, profile.coins)
    }

    @Test
    fun `run table keeps at most 50 recent runs`() = runTest {
        repo.ensureInitialized()
        for (i in 1..60) {
            repo.applyRunSummary(
                RunSummary(
                    runId = "run-$i",
                    seed = i,
                    score = i,
                    passes = i,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 5_000L,
                    continued = false,
                    deathLane = 0,
                    deathX = 10.0,
                    requiredSlewAtDeath = 0.2,
                    timestampUtcMs = i.toLong() * 1000L
                )
            )
        }
        assertEquals(50, repo.observeRecentRuns(100).first().size)
    }
}
