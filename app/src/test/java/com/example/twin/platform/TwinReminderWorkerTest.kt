package com.example.twin.platform

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.notifications.ReminderKind
import com.example.twin.platform.notifications.TwinReminderPolicy
import com.example.twin.platform.notifications.TwinReminderWorker
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TwinReminderWorkerTest {

    private fun baseState(nowMs: Long): SocialLocalState {
        val currentWeek = WeekClock.weekId(nowMs)
        return SocialLocalState(
            uid = "u_me",
            friendCode = "TW-ME1234",
            nickname = "Me",
            best = 50,
            notificationsEnabled = true,
            notifyChallenges = true,
            notifyFriendsSquads = true,
            notifyWorldRank = true,
            friendsCacheUpdatedAtMs = nowMs - 60_000L,
            friendsCache = listOf(
                FriendEntry("u_f1", "Rahul", "orb_teal", "TW-FR1234", 58, false, 8, 100L)
            ),
            squadsCacheUpdatedAtMs = nowMs - 60_000L,
            squadsCache = listOf(
                SquadSummary("sq1", "Class 10B", "TW-K7Q2", "u_f1", 10, 2, 50, "Rahul", 58, currentWeek)
            ),
            challengesCache = listOf(
                ChallengeRecord(
                    id = "ch1",
                    code = "TW-CH-9F2K",
                    fromUid = "u_f1",
                    fromName = "Rahul",
                    fromOrb = "orb_teal",
                    targetScore = 58,
                    toUid = "u_me",
                    status = ChallengeStatus.ACCEPTED,
                    createdAtMs = nowMs - 10_000L,
                    expiresAtMs = nowMs + 2 * 60 * 60 * 1000L
                )
            ),
            lastAppOpenedDayIst = "2026-12-01",
            lastAppOpenedMs = nowMs - (4L * 24L * 60L * 60L * 1000L)
        )
    }

    @Test
    fun `priority selector picks expiring challenge over friend over squad reset over world over pending requests over idle`() {
        val sundayNight = ZonedDateTime.of(2026, 12, 13, 20, 0, 0, 0, WeekClock.IST_ZONE)
            .toInstant().toEpochMilli()
        val full = baseState(sundayNight).copy(pendingRequestCount = 2)

        val p1 = TwinReminderPolicy.evaluate(full, localHour24 = 18, nowMs = sundayNight, cachedWorldRank = 420L)
        assertEquals(ReminderKind.CHALLENGE_EXPIRING, p1.candidate?.kind)

        val p2 = TwinReminderPolicy.evaluate(
            full.copy(challengesCache = emptyList()),
            localHour24 = 18,
            nowMs = sundayNight,
            cachedWorldRank = 420L
        )
        assertEquals(ReminderKind.FRIEND_PASSED, p2.candidate?.kind)

        val p3 = TwinReminderPolicy.evaluate(
            full.copy(challengesCache = emptyList(), friendsCache = emptyList()),
            localHour24 = 18,
            nowMs = sundayNight,
            cachedWorldRank = 420L
        )
        assertEquals(ReminderKind.SQUAD_SUNDAY_FINALE, p3.candidate?.kind)

        val p4 = TwinReminderPolicy.evaluate(
            full.copy(challengesCache = emptyList(), friendsCache = emptyList(), squadsCache = emptyList()),
            localHour24 = 18,
            nowMs = sundayNight,
            cachedWorldRank = 420L
        )
        assertEquals(ReminderKind.WORLD_RANK, p4.candidate?.kind)

        val p5 = TwinReminderPolicy.evaluate(
            full.copy(challengesCache = emptyList(), friendsCache = emptyList(), squadsCache = emptyList()),
            localHour24 = 18,
            nowMs = sundayNight,
            cachedWorldRank = 0L
        )
        assertEquals(ReminderKind.FRIEND_REQUESTS_WAITING, p5.candidate?.kind)
        assertEquals("2 friend requests waiting", p5.candidate?.title)

        val p6 = TwinReminderPolicy.evaluate(
            full.copy(
                challengesCache = emptyList(),
                friendsCache = emptyList(),
                squadsCache = emptyList(),
                pendingRequestCount = 0
            ),
            localHour24 = 18,
            nowMs = sundayNight,
            cachedWorldRank = 0L
        )
        assertEquals(ReminderKind.COMEBACK_IDLE, p6.candidate?.kind)
    }

    @Test
    fun `quiet hours, daily cap, played today, stale data, and 3-ignored streak suppress notifications`() {
        val now = 1_797_000_000_000L
        val full = baseState(now)

        assertTrue(TwinReminderPolicy.isQuietHour(22))
        assertTrue(TwinReminderPolicy.isQuietHour(2))
        assertFalse(TwinReminderPolicy.isQuietHour(8))

        val quiet = TwinReminderPolicy.evaluate(full, localHour24 = 23, nowMs = now, cachedWorldRank = 100L)
        assertNull(quiet.candidate)
        assertEquals("quiet_hours", quiet.suppressReason)

        val dailyCap = TwinReminderPolicy.evaluate(
            full.copy(lastNotificationSentDayIst = TwinReminderPolicy.localDayKey(now)),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 100L
        )
        assertEquals("daily_cap", dailyCap.suppressReason)

        val playedToday = TwinReminderPolicy.evaluate(
            full.copy(lastAppOpenedDayIst = TwinReminderPolicy.localDayKey(now)),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 100L
        )
        assertEquals("played_today", playedToday.suppressReason)

        val staleOnly = TwinReminderPolicy.evaluate(
            full.copy(
                challengesCache = emptyList(),
                friendsCacheUpdatedAtMs = now - SocialConfig.REMINDER_STALE_DATA_MS - 1_000L,
                squadsCacheUpdatedAtMs = now - SocialConfig.REMINDER_STALE_DATA_MS - 1_000L,
                lastAppOpenedMs = now - 60_000L
            ),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 0L
        )
        assertNull(staleOnly.candidate)

        val ignored = TwinReminderPolicy.evaluate(
            full.copy(
                lastNotificationSentDayIst = "2026-12-05",
                lastNotificationOpenedConfirmed = false,
                ignoredNotificationsStreak = SocialConfig.REMINDER_MAX_IGNORED_STREAK - 1
            ),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 100L
        )
        assertTrue(ignored.autoDisabledByStreak)
        assertEquals("ignored_streak", ignored.suppressReason)
    }

    @Test
    fun `localDayKey respects device timezone for Asia_Kolkata and America_Los_Angeles`() {
        val instantMs = Instant.parse("2026-12-13T03:00:00Z").toEpochMilli()
        val ist = ZoneId.of("Asia/Kolkata") // 2026-12-13 08:30 IST
        val la = ZoneId.of("America/Los_Angeles") // 2026-12-12 19:30 PST

        assertEquals("2026-12-13", TwinReminderPolicy.localDayKey(instantMs, ist))
        assertEquals("2026-12-12", TwinReminderPolicy.localDayKey(instantMs, la))

        val stateOpenedOn12th = baseState(instantMs).copy(lastAppOpenedDayIst = "2026-12-12")
        val laEval = TwinReminderPolicy.evaluate(
            stateOpenedOn12th,
            localHour24 = 19,
            nowMs = instantMs,
            cachedWorldRank = 100L,
            zoneId = la
        )
        assertEquals("played_today", laEval.suppressReason)

        val istEval = TwinReminderPolicy.evaluate(
            stateOpenedOn12th,
            localHour24 = 9,
            nowMs = instantMs,
            cachedWorldRank = 100L,
            zoneId = ist
        )
        assertEquals(ReminderKind.CHALLENGE_EXPIRING, istEval.candidate?.kind)
    }

    @Test
    fun `reminder worker executes cleanly with WorkManager test builder and records send day`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val now = 1_797_000_000_000L
        val store = InMemorySocialStore(baseState(now))
        val delivered = mutableListOf<ReminderKind>()

        val worker = TestListenableWorkerBuilder<TwinReminderWorker>(ctx)
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters
                ): ListenableWorker = TwinReminderWorker(
                    appContext = appContext,
                    params = workerParameters,
                    socialStoreOverride = store,
                    socialBackendOverride = null,
                    localHourOverride = 15,
                    nowMsOverride = now,
                    zoneIdOverride = ZoneId.of("America/Los_Angeles"),
                    postNotificationOverride = { candidate ->
                        delivered.add(candidate.kind)
                        true
                    }
                )
            })
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(listOf(ReminderKind.CHALLENGE_EXPIRING), delivered)
        assertEquals(
            TwinReminderPolicy.localDayKey(now, ZoneId.of("America/Los_Angeles")),
            store.current().lastNotificationSentDayIst
        )
        assertFalse(store.current().lastNotificationOpenedConfirmed)
    }

    @Test
    fun `targeted incoming challenge copy includes challenger target tries and hours and result ready fires second`() {
        val now = 1_797_000_000_000L
        val incomingCh = ChallengeRecord(
            id = "ch_in_1",
            code = "TW-CH-IN01",
            fromUid = "u_rahul",
            fromName = "Rahul",
            fromOrb = "orb_classic",
            targetScore = 44,
            toUid = "u_me",
            status = ChallengeStatus.OPEN,
            createdAtMs = now - 60_000L,
            expiresAtMs = now + 5L * 3_600_000L
        )
        val doneSentCh = ChallengeRecord(
            id = "ch_done_1",
            code = "TW-CH-DN01",
            fromUid = "u_me",
            fromName = "Tester",
            fromOrb = "orb_classic",
            targetScore = 40,
            toUid = "u_rahul",
            toName = "Rahul",
            status = ChallengeStatus.DONE,
            createdAtMs = now - 3_600_000L,
            expiresAtMs = now + 40L * 3_600_000L,
            attemptsByUid = mapOf("u_rahul" to listOf(52)),
            attemptTimestampsByUid = mapOf("u_rahul" to listOf(now - 60_000L))
        )

        val withIncoming = TwinReminderPolicy.evaluate(
            baseState(now).copy(challengesCache = listOf(doneSentCh, incomingCh)),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 500L
        )
        assertEquals(ReminderKind.CHALLENGE_EXPIRING, withIncoming.candidate?.kind)
        assertEquals("Rahul challenged you: beat 44", withIncoming.candidate?.title)
        assertTrue(withIncoming.candidate?.body.orEmpty().contains("3 tries left"))
        assertEquals("twin://compete?tab=friends", withIncoming.candidate?.deepLinkUri)

        val resultOnly = TwinReminderPolicy.evaluate(
            baseState(now).copy(challengesCache = listOf(doneSentCh)),
            localHour24 = 12,
            nowMs = now,
            cachedWorldRank = 500L
        )
        assertEquals(ReminderKind.CHALLENGE_RESULT_READY, resultOnly.candidate?.kind)
        assertEquals("Rahul finished your challenge", resultOnly.candidate?.title)
        assertEquals("twin://compete?tab=friends", resultOnly.candidate?.deepLinkUri)
    }
}

