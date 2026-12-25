package com.example.twin.platform

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.twin.data.db.ProfileEntity
import com.example.twin.data.db.TwinDatabase
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.repo.TwinRepositoryImpl
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config as GameConfig
import com.example.twin.engine.InputMode
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FakeSocialWorld
import com.example.twin.platform.social.RawSocialPlayer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestoreBestScoreTest {

    private class FakeSettingsRepository(initial: GameSettings = GameSettings()) : SettingsRepository {
        private val flow = MutableStateFlow(initial)
        override val settings: Flow<GameSettings> = flow
        override suspend fun update(transform: (GameSettings) -> GameSettings) {
            flow.value = transform(flow.value)
        }
        override suspend fun setInputMode(mode: InputMode) = update { it.copy(inputMode = mode) }
        override suspend fun markHowToSeen() = update { it.copy(hasSeenHowTo = true) }
        override suspend fun incrementSessionCount() = update { it.copy(sessionCount = it.sessionCount + 1) }
        override suspend fun resetAll() {
            flow.value = GameSettings()
        }
    }

    private fun newDb(): TwinDatabase {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(ctx, TwinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `restoreBestScore updates only bestScore, clamps to SCORE_CAP, and leaves coins runs stats and streak untouched`() = runTest {
        val db = newDb()
        try {
            val settings = FakeSettingsRepository(GameSettings(streakCount = 2, bestStreak = 4))
            val repo = TwinRepositoryImpl(db, settings)
            repo.ensureInitialized()
            db.profileDao().upsert(
                ProfileEntity(
                    id = 1,
                    coins = 250,
                    bestScore = 0,
                    lifetimePasses = 40L,
                    lifetimeRuns = 5,
                    lifetimeNearMisses = 7,
                    lifetimePerfects = 3,
                    playTimeMs = 12_345L,
                    equippedOrbId = "orb_classic"
                )
            )

            repo.restoreBestScore(83)
            val after83 = repo.observeProfile().first()
            assertEquals(83, after83.bestScore)
            assertEquals(250, after83.coins)
            assertEquals(5, after83.lifetimeRuns)
            assertEquals(40L, after83.lifetimePasses)
            assertEquals(7, after83.lifetimeNearMisses)
            assertEquals(3, after83.lifetimePerfects)
            assertEquals(12_345L, after83.playTimeMs)
            assertEquals(0, db.runDao().count())
            assertEquals(2, settings.settings.first().streakCount)
            assertEquals(4, settings.settings.first().bestStreak)

            // Lower cloud value must never reduce local best.
            repo.restoreBestScore(40)
            assertEquals(83, repo.observeBestScore().first())

            // Negative value is clamped to 0 and does not reduce local best.
            repo.restoreBestScore(-50)
            assertEquals(83, repo.observeBestScore().first())

            // Oversized cloud value is clamped to SCORE_CAP.
            repo.restoreBestScore(GameConfig.SCORE_CAP + 999)
            assertEquals(GameConfig.SCORE_CAP, repo.observeBestScore().first())
            assertEquals(250, repo.observeProfile().first().coins)
            assertEquals(5, repo.observeProfile().first().lifetimeRuns)
            assertEquals(0, db.runDao().count())
        } finally {
            db.close()
        }
    }

    @Test
    fun `cloud 83 with local 0 restores Room bestScore to 83 on Google sign in without adding coins or runs`() = runTest {
        val db = newDb()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()
            val store = InMemorySocialStore()
            val world = FakeSocialWorld()
            val now = 1_000_000L
            val backend = FakeSocialBackend(
                store = store,
                nowMs = { now },
                world = world,
                onCloudBestRestored = { repo.restoreBestScore(it) }
            )
            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "u_cloud_83",
                    name = "CloudHero",
                    avatarOrb = "orb_classic",
                    friendCode = "TW-CLD083",
                    best = 83,
                    weekId = WeekClock.weekId(now),
                    weekBest = 20,
                    bestAtMs = now
                )
            )
            world.googleTokenToUid["tok_cloud_83"] = "u_cloud_83"
            world.uidToGoogleToken["u_cloud_83"] = "tok_cloud_83"

            val res = backend.signInOrLinkWithGoogle("tok_cloud_83", confirmSwitch = false).getOrThrow()
            assertTrue(res is GoogleSignInResult.RestoredProfile)
            assertEquals(83, repo.observeBestScore().first())
            assertEquals(0, repo.observeProfile().first().coins)
            assertEquals(0, repo.observeProfile().first().lifetimeRuns)
            assertEquals(0, db.runDao().count())
            assertEquals("u_cloud_83", store.current().legacyClaimUid)
        } finally {
            db.close()
        }
    }

    @Test
    fun `cloud 83 with local 120 stays 120 and still claims 120 to cloud`() = runTest {
        val db = newDb()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()
            val before = repo.applyRunSummary(
                RunSummary(
                    runId = "local-120",
                    seed = 1,
                    score = 120,
                    passes = 120,
                    nearMisses = 2,
                    perfects = 1,
                    maxSync = 3,
                    durationMs = 48_000L,
                    continued = false,
                    deathLane = 0,
                    deathX = 10.0,
                    requiredSlewAtDeath = 0.2,
                    timestampUtcMs = 1_000L
                )
            )
            assertEquals(120, repo.observeBestScore().first())
            val coinsAfterRun = repo.observeProfile().first().coins
            val runsAfterRun = repo.observeProfile().first().lifetimeRuns
            assertEquals(1, runsAfterRun)
            assertTrue(before.newBest)

            val store = InMemorySocialStore()
            val world = FakeSocialWorld()
            val now = 2_000_000L
            val backend = FakeSocialBackend(
                store = store,
                nowMs = { now },
                world = world,
                onCloudBestRestored = { repo.restoreBestScore(it) }
            )
            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "u_local_120",
                    name = "LocalChamp",
                    avatarOrb = "orb_classic",
                    friendCode = "TW-LOC120",
                    best = 83,
                    weekId = WeekClock.weekId(now),
                    weekBest = 12,
                    bestAtMs = now - 60_000L
                )
            )
            world.googleTokenToUid["tok_local_120"] = "u_local_120"
            world.uidToGoogleToken["u_local_120"] = "tok_local_120"

            backend.signInOrLinkWithGoogle("tok_local_120", confirmSwitch = false).getOrThrow()
            assertEquals(120, repo.observeBestScore().first())
            assertEquals(coinsAfterRun, repo.observeProfile().first().coins)
            assertEquals(runsAfterRun, repo.observeProfile().first().lifetimeRuns)

            // Pre-profile legacy run must still claim up to 120 for this first account.
            val legacy = repo.getBestClaimableLegacyRun()
            assertEquals(120 to 48_000L, legacy)
            val claimRes = backend.claimLocalBest(legacy!!.first, legacy.second)
            assertTrue(claimRes.isSuccess)
            assertEquals(120, world.usersByUid["u_local_120"]?.best)
            assertEquals(12, world.usersByUid["u_local_120"]?.weekBest)
            assertTrue(store.current().legacyClaimDone)
        } finally {
            db.close()
        }
    }

    @Test
    fun `switching from account A to account B never uploads A score to B`() = runTest {
        val db = newDb()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()
            val store = InMemorySocialStore()
            val world = FakeSocialWorld()
            var now = 3_000_000L
            val backend = FakeSocialBackend(
                store = store,
                nowMs = { now },
                world = world,
                onCloudBestRestored = { repo.restoreBestScore(it) }
            )
            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "u_acct_a",
                    name = "AccountA",
                    avatarOrb = "orb_classic",
                    friendCode = "TW-ACCTA1",
                    best = 83,
                    weekId = WeekClock.weekId(now),
                    weekBest = 83,
                    bestAtMs = now
                )
            )
            world.googleTokenToUid["tok_a"] = "u_acct_a"
            world.uidToGoogleToken["u_acct_a"] = "tok_a"

            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "u_acct_b",
                    name = "AccountB",
                    avatarOrb = "orb_classic",
                    friendCode = "TW-ACCTB1",
                    best = 0,
                    weekId = WeekClock.weekId(now),
                    weekBest = 0,
                    bestAtMs = now
                )
            )
            world.googleTokenToUid["tok_b"] = "u_acct_b"
            world.uidToGoogleToken["u_acct_b"] = "tok_b"

            // Account A signs in and restores 83 into Room.
            backend.signInOrLinkWithGoogle("tok_a", confirmSwitch = false).getOrThrow()
            assertEquals(83, repo.observeBestScore().first())
            assertEquals("u_acct_a", store.current().legacyClaimUid)

            // Even if Account A plays a run of 15 before signing out:
            repo.applyRunSummary(
                RunSummary(
                    runId = "a-run-15",
                    seed = 2,
                    score = 15,
                    passes = 15,
                    nearMisses = 0,
                    perfects = 0,
                    maxSync = 0,
                    durationMs = 8_000L,
                    continued = false,
                    deathLane = 0,
                    deathX = 10.0,
                    requiredSlewAtDeath = 0.2,
                    timestampUtcMs = now
                )
            )

            // Sign out A and sign in B.
            backend.signOutSocial().getOrThrow()
            assertEquals("u_acct_a", store.current().legacyClaimUid)
            assertEquals(0, store.current().best)

            now += 60_000L
            backend.signInOrLinkWithGoogle("tok_b", confirmSwitch = false).getOrThrow()
            assertEquals(0, world.usersByUid["u_acct_b"]?.best)
            assertEquals(0, store.current().best)

            // Attempt legacy claim as B -> blocked because legacyClaimUid belongs to A.
            val legacy = repo.getBestClaimableLegacyRun()
            assertEquals(15 to 8_000L, legacy)
            backend.claimLocalBest(legacy!!.first, legacy.second).getOrThrow()
            assertEquals(0, world.usersByUid["u_acct_b"]?.best)
            assertEquals(0, store.current().best)

            // Even if B tries to claim 83 directly -> still blocked!
            backend.claimLocalBest(83, 40_000L).getOrThrow()
            assertEquals(0, world.usersByUid["u_acct_b"]?.best)

            // Playing a normal run of 10 on B uploads only 10, never 83.
            now += 60_000L
            backend.submitBest(score = 10, lifetimeRuns = 1, durationMs = 5_000L).getOrThrow()
            assertEquals(10, world.usersByUid["u_acct_b"]?.best)
            assertEquals(10, store.current().best)
        } finally {
            db.close()
        }
    }

    @Test
    fun `app start restoreLocalSession repairs already affected phone and retries after offline failure`() = runTest {
        val db = newDb()
        try {
            val repo = TwinRepositoryImpl(db)
            repo.ensureInitialized()
            assertEquals(0, repo.observeBestScore().first())

            val now = 4_000_000L
            val world = FakeSocialWorld()
            // Simulate a phone already affected by the old bug: SocialIdentityStore has best=83, Room has bestScore=0.
            val store = InMemorySocialStore(
                initial = SocialLocalState(
                    uid = "u_affected",
                    friendCode = "TW-AFF083",
                    nickname = "Affected",
                    avatarOrb = "orb_classic",
                    best = 83,
                    weekId = WeekClock.weekId(now),
                    weekBest = 12,
                    isGoogleLinked = true
                )
            )
            var restoreCalls = 0
            val backend = FakeSocialBackend(
                store = store,
                nowMs = { now },
                world = world,
                onCloudBestRestored = {
                    restoreCalls++
                    repo.restoreBestScore(it)
                }
            )
            backend.seedTestPlayer(
                RawSocialPlayer(
                    uid = "u_affected",
                    name = "Affected",
                    avatarOrb = "orb_classic",
                    friendCode = "TW-AFF083",
                    best = 95,
                    weekId = WeekClock.weekId(now),
                    weekBest = 20,
                    bestAtMs = now
                )
            )

            // First app start is offline: repairs Room immediately to 83 from store, marks retry pending.
            backend.simulateNetworkError = true
            backend.restoreLocalSession()
            assertEquals(83, repo.observeBestScore().first())
            assertEquals(1, restoreCalls)

            // Resume while still offline: fails cleanly and keeps retry pending.
            assertTrue(backend.retryCloudBestRestoreIfNeeded().isFailure)
            assertEquals(83, repo.observeBestScore().first())

            // Resume online: retries, pulls cloud 95, repairs Room to 95, clears retry flag.
            backend.simulateNetworkError = false
            assertTrue(backend.retryCloudBestRestoreIfNeeded().isSuccess)
            assertEquals(95, repo.observeBestScore().first())
            val callsAfterSuccess = restoreCalls

            // Subsequent resumes do nothing (no extra cloud calls).
            assertTrue(backend.retryCloudBestRestoreIfNeeded().isSuccess)
            assertEquals(callsAfterSuccess, restoreCalls)
            assertFalse(backend.profile.value?.best == 0)
        } finally {
            db.close()
        }
    }
}
