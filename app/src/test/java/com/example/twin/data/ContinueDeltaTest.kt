package com.example.twin.data

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.usecase.ComputeCoins
import com.example.twin.domain.usecase.EconomyConfig
import com.example.twin.platform.games.FakePlayGamesManager
import com.example.twin.ui.game.GameUiState
import com.example.twin.ui.game.GameViewModel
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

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
    fun `continue death saves delta and updates best to final score`() = runTest {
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
            priorScoreBeforeContinue = 20,
            priorNewBestBonusPaid = true
        )

        val r1 = repo.applyRunSummary(summary1)
        val r2 = repo.applyRunSummary(summary2)

        val profile = repo.observeProfile().first()
        assertEquals(1, profile.lifetimeRuns)
        assertEquals(40L, profile.lifetimePasses)
        assertEquals(5, profile.lifetimeNearMisses)
        assertEquals(6, profile.lifetimePerfects)
        assertEquals(42_000L, profile.playTimeMs)
        assertEquals(40, repo.observeBestScore().first())
        assertTrue(r1.newBest)
        assertTrue(r2.newBest)
        assertEquals(ComputeCoins.coinsForRun(20, true), r1.coinsAwarded)
        assertEquals(ComputeCoins.coinsDeltaForContinuation(20, 40), r2.coinsAwarded)
        assertEquals(ComputeCoins.coinsForRun(40, isNewBest = true), profile.coins)
    }

    @Test
    fun `case a and d - die 40 continue die 120 old best 0 sets best 120 and pays bonus once`() = runTest {
        repo.ensureInitialized()

        val firstDeath = RunSummary(
            runId = "a1",
            seed = 200,
            score = 40,
            passes = 40,
            nearMisses = 1,
            perfects = 2,
            maxSync = 2,
            durationMs = 35_000L,
            continued = false,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L
        )
        val r1 = repo.applyRunSummary(firstDeath)
        assertTrue(r1.newBest)

        val continuedDeath = firstDeath.copy(
            runId = "a2",
            score = 120,
            passes = 80,
            durationMs = 55_000L,
            continued = true,
            isContinuation = true,
            priorScoreBeforeContinue = 40,
            priorNewBestBonusPaid = r1.newBest && firstDeath.score >= EconomyConfig.NEW_BEST_MIN_SCORE
        )
        val r2 = repo.applyRunSummary(continuedDeath)
        assertTrue(r2.newBest)

        val profile = repo.observeProfile().first()
        assertEquals(120, profile.bestScore)
        assertEquals(ComputeCoins.coinsForRun(120, isNewBest = true), profile.coins)
        assertEquals(ComputeCoins.coinsForRun(120, isNewBest = true), r1.coinsAwarded + r2.coinsAwarded)
    }

    @Test
    fun `only continuation beats old best pays bonus once on continuation`() = runTest {
        repo.ensureInitialized()
        // Establish prior best = 80
        repo.applyRunSummary(
            RunSummary(
                runId = "seed_best",
                seed = 1,
                score = 80,
                passes = 80,
                nearMisses = 0,
                perfects = 0,
                maxSync = 1,
                durationMs = 70_000L,
                continued = false,
                deathLane = 0,
                deathX = 10.0,
                requiredSlewAtDeath = 0.2,
                timestampUtcMs = 1796136700000L
            )
        )
        val coinsBefore = repo.observeProfile().first().coins

        val firstDeath = RunSummary(
            runId = "b_first",
            seed = 2,
            score = 40,
            passes = 40,
            nearMisses = 0,
            perfects = 0,
            maxSync = 1,
            durationMs = 35_000L,
            continued = false,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L
        )
        val r1 = repo.applyRunSummary(firstDeath)
        assertFalse(r1.newBest)

        val contDeath = firstDeath.copy(
            runId = "b_cont",
            score = 120,
            passes = 80,
            durationMs = 55_000L,
            continued = true,
            isContinuation = true,
            priorScoreBeforeContinue = 40,
            priorNewBestBonusPaid = false
        )
        val r2 = repo.applyRunSummary(contDeath)
        assertTrue(r2.newBest)

        val profile = repo.observeProfile().first()
        assertEquals(120, profile.bestScore)
        assertEquals(ComputeCoins.coinsForRun(120, isNewBest = true), profile.coins - coinsBefore)
    }

    @Test
    fun `case b - die 40 sets best continue die 90 sets best 90 without second bonus`() = runTest {
        repo.ensureInitialized()

        val firstDeath = RunSummary(
            runId = "c1",
            seed = 300,
            score = 40,
            passes = 40,
            nearMisses = 1,
            perfects = 1,
            maxSync = 1,
            durationMs = 35_000L,
            continued = false,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L
        )
        val r1 = repo.applyRunSummary(firstDeath)
        val contDeath = firstDeath.copy(
            runId = "c2",
            score = 90,
            passes = 50,
            durationMs = 40_000L,
            continued = true,
            isContinuation = true,
            priorScoreBeforeContinue = 40,
            priorNewBestBonusPaid = r1.newBest && firstDeath.score >= EconomyConfig.NEW_BEST_MIN_SCORE
        )
        val r2 = repo.applyRunSummary(contDeath)

        val profile = repo.observeProfile().first()
        assertTrue(r1.newBest)
        assertTrue(r2.newBest)
        assertEquals(90, profile.bestScore)
        assertEquals(ComputeCoins.coinsForRun(90, isNewBest = true), profile.coins)
    }

    @Test
    fun `case c - die 40 continue die 45 with old best 100 keeps best 100 and no bonus`() = runTest {
        repo.ensureInitialized()
        repo.applyRunSummary(
            RunSummary(
                runId = "best100",
                seed = 10,
                score = 100,
                passes = 100,
                nearMisses = 0,
                perfects = 0,
                maxSync = 2,
                durationMs = 80_000L,
                continued = false,
                deathLane = 0,
                deathX = 10.0,
                requiredSlewAtDeath = 0.2,
                timestampUtcMs = 1796136700000L
            )
        )
        val coinsBefore = repo.observeProfile().first().coins

        val firstDeath = RunSummary(
            runId = "d1",
            seed = 400,
            score = 40,
            passes = 40,
            nearMisses = 0,
            perfects = 0,
            maxSync = 1,
            durationMs = 35_000L,
            continued = false,
            deathLane = 0,
            deathX = 10.0,
            requiredSlewAtDeath = 0.2,
            timestampUtcMs = 1796136800000L
        )
        val r1 = repo.applyRunSummary(firstDeath)
        val contDeath = firstDeath.copy(
            runId = "d2",
            score = 45,
            passes = 5,
            durationMs = 5_000L,
            continued = true,
            isContinuation = true,
            priorScoreBeforeContinue = 40,
            priorNewBestBonusPaid = false
        )
        val r2 = repo.applyRunSummary(contDeath)

        val profile = repo.observeProfile().first()
        assertFalse(r1.newBest)
        assertFalse(r2.newBest)
        assertEquals(100, profile.bestScore)
        assertEquals(ComputeCoins.coinsForRun(45, isNewBest = false), profile.coins - coinsBefore)
    }

    @Test
    fun `case e - fake PlayGamesManager receives leaderboard submit for continued new best run`() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        val app = ApplicationProvider.getApplicationContext<com.example.TwinApplication>()
        val container = app.container
        val fakeGames = container.playGamesManager as FakePlayGamesManager
        val wasSignedIn = fakeGames.signedIn.value
        val prevSubmitted = fakeGames.submittedScores.toList()
        fakeGames.submittedScores.clear()
        fakeGames.setTestSignedIn(true, "Tester")

        val vm = GameViewModel(container, SavedStateHandle())
        try {
            val firstApply = kotlinx.coroutines.runBlocking {
                repo.ensureInitialized()
                repo.applyRunSummary(
                    RunSummary(
                        runId = "e1",
                        seed = 500,
                        score = 40,
                        passes = 40,
                        nearMisses = 1,
                        perfects = 1,
                        maxSync = 2,
                        durationMs = 35_000L,
                        continued = false,
                        deathLane = 0,
                        deathX = 12.0,
                        requiredSlewAtDeath = 0.2,
                        timestampUtcMs = 1796136800000L
                    )
                )
            }
            val continuedSummary = RunSummary(
                runId = "e2",
                seed = 500,
                score = 120,
                passes = 80,
                nearMisses = 2,
                perfects = 2,
                maxSync = 3,
                durationMs = 95_000L,
                continued = true,
                deathLane = 1,
                deathX = 64.0,
                requiredSlewAtDeath = 0.3,
                timestampUtcMs = 1796136860000L,
                isContinuation = true,
                priorScoreBeforeContinue = 40,
                priorNewBestBonusPaid = firstApply.newBest
            )
            val contApply = kotlinx.coroutines.runBlocking {
                repo.applyRunSummary(continuedSummary)
            }

            val field = GameViewModel::class.java.getDeclaredField("_uiState")
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val uiFlow = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<GameUiState>
            uiFlow.value = uiFlow.value.copy(
                lastDeathSummary = continuedSummary,
                runApplyResult = contApply
            )

            vm.syncLeaderboardAfterRun(activity = null)
            val start = System.currentTimeMillis()
            while (!fakeGames.submittedScores.contains(120) && System.currentTimeMillis() - start < 5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
                Thread.sleep(10)
            }

            assertTrue(fakeGames.submittedScores.contains(120))
        } finally {
            fakeGames.submittedScores.clear()
            fakeGames.submittedScores.addAll(prevSubmitted)
            fakeGames.setTestSignedIn(wasSignedIn, null)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun `stored score above SCORE_CAP is clamped and saturating counters never wrap negative`() = runTest {
        repo.ensureInitialized()
        // Simulate tampered Room row with huge bestScore and near-overflow coins
        db.profileDao().upsert(
            com.example.twin.data.db.ProfileEntity(
                id = 1,
                bestScore = 999_999,
                coins = Int.MAX_VALUE - 5,
                lifetimePasses = Long.MAX_VALUE - 10L,
                lifetimeRuns = Int.MAX_VALUE,
                lifetimeNearMisses = Int.MAX_VALUE,
                lifetimePerfects = Int.MAX_VALUE,
                playTimeMs = Long.MAX_VALUE - 100L
            )
        )

        assertEquals(com.example.twin.engine.Config.SCORE_CAP, repo.observeBestScore().first())
        assertEquals(com.example.twin.engine.Config.SCORE_CAP, repo.observeProfile().first().bestScore)

        val result = repo.applyRunSummary(
            RunSummary(
                runId = "tamper_clamp_test",
                seed = 9,
                score = 50_000,
                passes = 50_000,
                nearMisses = 10,
                perfects = 10,
                maxSync = 5,
                durationMs = 400_000L,
                continued = false,
                deathLane = 0,
                deathX = 10.0,
                requiredSlewAtDeath = 0.2,
                timestampUtcMs = 1796136900000L
            )
        )
        assertFalse(result.newBest)
        val after = repo.observeProfile().first()
        assertEquals(com.example.twin.engine.Config.SCORE_CAP, after.bestScore)
        assertEquals(Int.MAX_VALUE, after.coins)
        assertEquals(Long.MAX_VALUE, after.lifetimePasses)
        assertEquals(Int.MAX_VALUE, after.lifetimeRuns)
        assertEquals(Long.MAX_VALUE, after.playTimeMs)
    }
}
