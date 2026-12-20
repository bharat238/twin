package com.example.twin.domain

import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.example.TwinApplication
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PendingInvite
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.social.FakeSocialBackend
import com.example.twin.platform.social.FirebaseSocialBackend
import com.example.twin.platform.social.UnavailableSocialBackend
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocialIdentityAndValidationTest {

    @Test
    fun `nickname validator enforces length, blocked words, and repetition`() {
        assertEquals(NicknameValidationResult.Empty, NicknameValidator.validate("   "))
        assertEquals(NicknameValidationResult.TooShort, NicknameValidator.validate("ab"))
        assertEquals(NicknameValidationResult.TooLong, NicknameValidator.validate("ABCDEFGHIJKLMNOPQ"))
        assertEquals(NicknameValidationResult.RepeatedChars, NicknameValidator.validate("aaaa"))
        assertEquals(NicknameValidationResult.BlockedWord, NicknameValidator.validate("bad_chutiya_1"))
        assertEquals(NicknameValidationResult.InvalidChars, NicknameValidator.validate("Rahul@123"))

        val ok = NicknameValidator.validate("  Rahul  K  ")
        assertEquals(NicknameValidationResult.Valid("Rahul K"), ok)
    }

    @Test
    fun `code generator and normalizer support safe alphabet, explicit prefixes, and reject ambiguous bare codes`() {
        val allowed = SocialConfig.CODE_ALPHABET.toSet()
        repeat(30) {
            val fc = CodeUtils.generateFriendCode()
            assertTrue(fc.startsWith("TW-") && fc.length == 9)
            assertTrue(fc.removePrefix("TW-").all { it in allowed })

            val sq = CodeUtils.generateSquadCode()
            assertTrue(sq.startsWith("TW-") && sq.length == 7)

            val ch = CodeUtils.generateChallengeCode()
            assertTrue(ch.startsWith("TW-CH-") && ch.length == 10)
        }

        // Typed single-purpose lookups accept bare codes of their own type
        assertEquals("TW-7K3Q9X", CodeUtils.normalizeFriendCode(" 7k3q 9x "))
        assertEquals("TW-7K3Q9X", CodeUtils.normalizeFriendCode("tw-7k3q9x"))
        assertNull(CodeUtils.normalizeFriendCode("TW-CH-9F2K"))

        assertEquals("TW-K7Q2", CodeUtils.normalizeSquadCode("k7q2"))
        assertEquals("TW-CH-9F2K", CodeUtils.normalizeChallengeCode("9f2k"))
        assertEquals("TW-CH-9F2K", CodeUtils.normalizeChallengeCode("ch-9f2k"))

        // Generic invite parser requires explicit prefix/link/referrer for 4-char codes (BF11)
        assertNull(CodeUtils.parseInviteFromInput("K7Q2"))
        assertNull(CodeUtils.parseInviteFromInput("9F2K"))
        assertEquals(PendingInvite.Friend("TW-7K3Q9X"), CodeUtils.parseInviteFromInput("7K3Q9X"))

        assertEquals(
            PendingInvite.Friend("TW-7K3Q9X"),
            CodeUtils.parseInviteFromInput("https://play.google.com/store/apps/details?id=com.example.twin&referrer=twin_TW-7K3Q9X")
        )
        assertEquals(
            PendingInvite.Squad("TW-K7Q2"),
            CodeUtils.parseInviteFromInput("twin_sq_K7Q2")
        )
        assertEquals(
            PendingInvite.Challenge("TW-CH-9F2K"),
            CodeUtils.parseInviteFromInput("twin_ch_9F2K")
        )
        assertEquals(
            PendingInvite.Challenge("TW-CH-9F2K"),
            CodeUtils.parseInviteFromInput("TW-CH-9F2K")
        )
        assertEquals(
            PendingInvite.Squad("TW-K7Q2"),
            CodeUtils.parseInviteFromInput("twin://join/TW-K7Q2")
        )
    }

    @Test
    fun `weekId flips cleanly at Monday 00_00 IST`() {
        val sundayLate = ZonedDateTime.of(2026, 12, 13, 23, 59, 0, 0, WeekClock.IST_ZONE)
            .toInstant().toEpochMilli()
        val mondayEarly = ZonedDateTime.of(2026, 12, 14, 0, 0, 1, 0, WeekClock.IST_ZONE)
            .toInstant().toEpochMilli()

        val sunWeek = WeekClock.weekId(sundayLate)
        val monWeek = WeekClock.weekId(mondayEarly)
        assertNotEquals(sunWeek, monWeek)
        assertEquals(sunWeek, WeekClock.previousWeekId(mondayEarly))
    }

    @Test
    fun `fake social backend handles profile CRUD, code collision retry, offline queue flush, and delete`() = runTest {
        var now = 1_797_000_000_000L
        val store = InMemorySocialStore()
        val backend = FakeSocialBackend(store = store, nowMs = { now })

        // Collision retry exhaustion -> fails after CODE_COLLISION_RETRIES
        backend.forcedCodeCollisionsRemaining = SocialConfig.CODE_COLLISION_RETRIES
        val failedCreate = backend.createProfile("Rahul", "orb_classic", 25, 4)
        assertTrue(failedCreate.isFailure)

        // Recover when collision clears before limit
        backend.forcedCodeCollisionsRemaining = SocialConfig.CODE_COLLISION_RETRIES - 1
        val created = backend.createProfile("Rahul", "orb_classic", 25, 4).getOrThrow()
        assertEquals("Rahul", created.name)
        assertEquals(25, created.best)

        val updated = backend.updateProfile("Rahul V", "orb_teal").getOrThrow()
        assertEquals("Rahul V", updated.name)
        assertEquals("orb_teal", updated.avatarOrb)

        // Offline best queues locally and flushes once online
        backend.simulateNetworkError = true
        val offlineRes = backend.submitBest(88, 5, durationMs = 30_000L)
        assertTrue(offlineRes.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (offlineRes.exceptionOrNull() as SocialException).reason)
        assertEquals(88, store.current().pendingBestScore)

        backend.simulateNetworkError = false
        backend.flushPendingBest().getOrThrow()
        assertEquals(0, store.current().pendingBestScore)
        assertEquals(88, backend.profile.value?.best)

        backend.deleteProfile().getOrThrow()
        assertNull(backend.profile.value)
        assertEquals("", store.current().uid)
    }

    @Test
    fun `release container without google services selects UnavailableSocialBackend instead of Fake`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<TwinApplication>()
        val debugContainer = AppContainer(ctx, useRealSdks = false)
        assertTrue(debugContainer.socialBackend is FakeSocialBackend)
        assertTrue(debugContainer.socialBackend.isAvailable)

        val releaseFallbackContainer = AppContainer(
            context = ctx,
            useRealAds = false,
            useRealBilling = false,
            useRealPlayGames = false,
            useRealSocial = false,
            isReleaseBuild = true
        )
        assertTrue(releaseFallbackContainer.socialBackend is UnavailableSocialBackend)
        assertFalse(releaseFallbackContainer.socialBackend.isAvailable)

        val createRes = releaseFallbackContainer.socialBackend.createProfile("Player", "orb_classic", 20, 1)
        assertTrue(createRes.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (createRes.exceptionOrNull() as SocialException).reason)

        val challengeRes = releaseFallbackContainer.socialBackend.createOrReuseChallenge(20)
        assertTrue(challengeRes.isFailure)
        assertEquals(SocialErrorReason.NETWORK_ERROR, (challengeRes.exceptionOrNull() as SocialException).reason)
    }

    @Test
    fun `backendStatus tracks FAKE, UNAVAILABLE, and REAL states accurately and allowBackup is disabled`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<TwinApplication>()
        assertEquals(0, ctx.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)

        val store = InMemorySocialStore()
        val fake = FakeSocialBackend(store = store, nowMs = { 1_797_000_000_000L })
        assertEquals("FAKE", fake.backendStatus.value.backendLabel)
        assertFalse(fake.backendStatus.value.isRealBackend)
        assertNull(fake.backendStatus.value.uidPrefix)
        assertNull(fake.backendStatus.value.lastError)
        assertNull(fake.backendStatus.value.lastSuccessfulReadAtMs)

        val created = fake.createProfile("Rahul", "orb_classic", 25, 4).getOrThrow()
        assertEquals(created.uid.take(8), fake.backendStatus.value.uidPrefix)

        fake.simulateNetworkError = true
        fake.submitBest(40, 5, durationMs = 15_000L)
        assertEquals("Offline", fake.backendStatus.value.lastError)

        fake.simulateNetworkError = false
        fake.flushPendingBest().getOrThrow()
        assertNull(fake.backendStatus.value.lastError)
        fake.loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrThrow()
        assertEquals(1_797_000_000_000L, fake.backendStatus.value.lastSuccessfulReadAtMs)

        val unavailable = UnavailableSocialBackend(store = InMemorySocialStore())
        assertEquals("UNAVAILABLE", unavailable.backendStatus.value.backendLabel)
        assertFalse(unavailable.backendStatus.value.isRealBackend)
        assertEquals("Disabled", unavailable.backendStatus.value.appCheckStatus)
        assertEquals("Online features unavailable", unavailable.backendStatus.value.lastError)
        assertNull(unavailable.backendStatus.value.lastSuccessfulReadAtMs)

        val real = FirebaseSocialBackend(context = ctx, store = InMemorySocialStore())
        assertEquals("REAL", real.backendStatus.value.backendLabel)
        assertTrue(real.backendStatus.value.isRealBackend)
        assertNull(real.backendStatus.value.lastSuccessfulReadAtMs)
    }
}
