package com.example.twin.platform.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.TwinApplication
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.platform.social.SocialBackend
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Local WorkManager worker that checks cached / single-bounded social state and sends at most
 * one reminder per local day outside 22:00-08:00 local quiet hours.
 */
class TwinReminderWorker(
    appContext: Context,
    params: WorkerParameters,
    private val socialStoreOverride: SocialStore? = null,
    private val socialBackendOverride: SocialBackend? = null,
    private val localHourOverride: Int? = null,
    private val nowMsOverride: Long? = null,
    private val postNotificationOverride: ((ReminderCandidate) -> Boolean)? = null,
    private val zoneIdOverride: ZoneId? = null
) : CoroutineWorker(appContext, params) {

    constructor(appContext: Context, params: WorkerParameters) : this(
        appContext = appContext,
        params = params,
        socialStoreOverride = null,
        socialBackendOverride = null,
        localHourOverride = null,
        nowMsOverride = null,
        postNotificationOverride = null,
        zoneIdOverride = null
    )

    override suspend fun doWork(): Result {
        val app = applicationContext as? TwinApplication
        val store = socialStoreOverride ?: app?.container?.socialStore ?: return Result.success()
        val backend = socialBackendOverride ?: app?.container?.socialBackend
        val settingsRepo = app?.container?.settingsRepository

        val state = store.current()
        if (!state.notificationsEnabled) return Result.success()

        // Refresh one bounded fetch if profile exists & not quiet hours (best-effort)
        if (state.hasProfile() && backend != null) {
            runCatching {
                backend.loadFriendRequests(forceRefresh = true)
                backend.loadMyChallenges(forceRefresh = true)
                backend.loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true)
            }
        }

        val refreshedState = store.current()
        val nowMs = nowMsOverride ?: System.currentTimeMillis()
        val zone = zoneIdOverride ?: ZoneId.systemDefault()
        val localHour = localHourOverride ?: ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone).hour
        val cachedWorldRank = settingsRepo?.settings?.first()?.cachedWorldRank ?: 0L

        val decision = TwinReminderPolicy.evaluate(
            state = refreshedState,
            localHour24 = localHour,
            nowMs = nowMs,
            cachedWorldRank = cachedWorldRank,
            zoneId = zone,
            pendingRequestCount = backend?.pendingRequestCount?.value ?: refreshedState.pendingRequestCount
        )

        if (decision.autoDisabledByStreak) {
            store.update {
                it.copy(
                    ignoredNotificationsStreak = decision.updatedIgnoredStreak,
                    notificationsEnabled = false
                )
            }
            return Result.success()
        }

        val candidate = decision.candidate ?: return Result.success()
        val posted = postNotificationOverride?.invoke(candidate)
            ?: TwinNotificationHelper.postReminder(applicationContext, candidate)

        if (posted) {
            val todayLocal = TwinReminderPolicy.localDayKey(nowMs, zone)
            store.update {
                it.copy(
                    lastNotificationSentDayIst = todayLocal,
                    ignoredNotificationsStreak = decision.updatedIgnoredStreak,
                    lastNotificationOpenedConfirmed = false
                )
            }
        }
        return Result.success()
    }
}
