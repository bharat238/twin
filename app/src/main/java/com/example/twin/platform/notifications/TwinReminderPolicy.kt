package com.example.twin.platform.notifications

import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.ChallengeWaitingFor
import com.example.twin.domain.social.ChallengeWinner
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.challengeView
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ReminderKind {
    CHALLENGE_EXPIRING,
    CHALLENGE_RESULT_READY,
    FRIEND_PASSED,
    SQUAD_SUNDAY_FINALE,
    WORLD_RANK,
    FRIEND_REQUESTS_WAITING,
    GIFT_RECEIVED,
    COMEBACK_IDLE
}

enum class ReminderChannel {
    CHALLENGES,
    FRIENDS,
    REMINDERS
}

data class ReminderCandidate(
    val kind: ReminderKind,
    val channel: ReminderChannel,
    val title: String,
    val body: String,
    val deepLinkUri: String
)

data class ReminderDecision(
    val candidate: ReminderCandidate?,
    val updatedIgnoredStreak: Int,
    val autoDisabledByStreak: Boolean,
    val suppressReason: String? = null
)

object TwinReminderPolicy {

    fun localDayKey(nowMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId)
        return "%04d-%02d-%02d".format(zdt.year, zdt.monthValue, zdt.dayOfMonth)
    }

    fun isQuietHour(localHour24: Int): Boolean {
        val h = ((localHour24 % 24) + 24) % 24
        return h >= SocialConfig.REMINDER_QUIET_START_HOUR || h < SocialConfig.REMINDER_QUIET_END_HOUR
    }

    fun evaluate(
        state: SocialLocalState,
        localHour24: Int,
        nowMs: Long,
        cachedWorldRank: Long,
        bestFriendAheadName: String? = null,
        bestFriendAheadScore: Int? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        pendingRequestCount: Int = state.pendingRequestCount
    ): ReminderDecision {
        // Update ignored streak if last notification was sent on an earlier day and never opened
        val effectiveStreak = if (
            state.lastNotificationSentDayIst.isNotBlank() &&
            !state.lastNotificationOpenedConfirmed
        ) {
            state.ignoredNotificationsStreak + 1
        } else {
            state.ignoredNotificationsStreak
        }

        if (!state.notificationsEnabled) {
            return ReminderDecision(null, effectiveStreak, false, "master_disabled")
        }
        if (effectiveStreak >= SocialConfig.REMINDER_MAX_IGNORED_STREAK) {
            return ReminderDecision(null, effectiveStreak, true, "ignored_streak")
        }
        if (isQuietHour(localHour24)) {
            return ReminderDecision(null, effectiveStreak, false, "quiet_hours")
        }

        val todayLocal = localDayKey(nowMs, zoneId)
        if (state.lastNotificationSentDayIst == todayLocal) {
            return ReminderDecision(null, effectiveStreak, false, "daily_cap")
        }
        if (state.lastAppOpenedDayIst == todayLocal) {
            return ReminderDecision(null, effectiveStreak, false, "played_today")
        }

        val candidate = pickHighestPriorityCandidate(
            state = state,
            nowMs = nowMs,
            cachedWorldRank = cachedWorldRank,
            bestFriendAheadName = bestFriendAheadName,
            bestFriendAheadScore = bestFriendAheadScore,
            pendingRequestCount = pendingRequestCount
        ) ?: return ReminderDecision(null, effectiveStreak, false, "no_eligible_content")

        return ReminderDecision(candidate, effectiveStreak, false, null)
    }

    private fun pickHighestPriorityCandidate(
        state: SocialLocalState,
        nowMs: Long,
        cachedWorldRank: Long,
        bestFriendAheadName: String?,
        bestFriendAheadScore: Int?,
        pendingRequestCount: Int
    ): ReminderCandidate? {
        // Priority 1: Incoming challenge with tries left (expiring soonest first)
        if (state.notifyChallenges && state.hasProfile()) {
            val activeChallenge = findPriorityChallenge(state.challengesCache, state.uid, nowMs)
            if (activeChallenge != null) {
                val msLeft = (activeChallenge.expiresAtMs - nowMs).coerceAtLeast(0L)
                val hoursLeft = (msLeft / 3_600_000L).coerceAtLeast(1L)
                val triesLeft = activeChallenge.attemptsRemainingFor(state.uid)
                return ReminderCandidate(
                    kind = ReminderKind.CHALLENGE_EXPIRING,
                    channel = ReminderChannel.CHALLENGES,
                    title = "${activeChallenge.fromName} challenged you: beat ${activeChallenge.targetScore}",
                    body = "$triesLeft tries left · ${hoursLeft}h remaining.",
                    deepLinkUri = "twin://compete?tab=friends"
                )
            }

            val finishedSent = findFinishedSentChallenge(state.challengesCache, state.uid, nowMs)
            if (finishedSent != null) {
                val (ch, view) = finishedSent
                val oppName = ch.toName ?: "Your friend"
                val detail = when (view.winner) {
                    ChallengeWinner.ME -> "You won (${view.myBest ?: ch.targetScore} vs ${view.theirBest ?: 0})."
                    ChallengeWinner.THEM -> "$oppName beat your ${view.myBest ?: ch.targetScore} with ${view.theirBest ?: 0}."
                    ChallengeWinner.TIE -> "Tied at ${view.myBest ?: ch.targetScore}."
                    ChallengeWinner.NONE -> "Tap to view the challenge result."
                }
                return ReminderCandidate(
                    kind = ReminderKind.CHALLENGE_RESULT_READY,
                    channel = ReminderChannel.CHALLENGES,
                    title = "$oppName finished your challenge",
                    body = detail,
                    deepLinkUri = "twin://compete?tab=friends"
                )
            }
        }

        // Priority 2: Friend passed your score (fresh data within 48h)
        if (state.notifyFriendsSquads &&
            state.hasProfile() &&
            state.friendsCacheUpdatedAtMs > 0L &&
            nowMs - state.friendsCacheUpdatedAtMs <= SocialConfig.REMINDER_STALE_DATA_MS
        ) {
            val friendRival = if (bestFriendAheadName != null && bestFriendAheadScore != null) {
                bestFriendAheadName to bestFriendAheadScore
            } else {
                val topAhead = state.friendsCache
                    .filter { !it.isMe && it.score > state.best }
                    .minByOrNull { it.score }
                topAhead?.let { it.name to it.score }
            }
            if (friendRival != null) {
                return ReminderCandidate(
                    kind = ReminderKind.FRIEND_PASSED,
                    channel = ReminderChannel.FRIENDS,
                    title = "${friendRival.first} set ${friendRival.second}",
                    body = "You only need ${friendRival.second - state.best + 1} more to take the lead.",
                    deepLinkUri = "twin://compete?tab=friends"
                )
            }
        }

        // Priority 3: Squad Sunday finale (within 14h of Monday 00:00 IST reset, fresh squad cache < 48h)
        if (state.notifyFriendsSquads &&
            state.hasProfile() &&
            state.squadsCache.isNotEmpty() &&
            state.squadsCacheUpdatedAtMs > 0L &&
            nowMs - state.squadsCacheUpdatedAtMs <= SocialConfig.REMINDER_STALE_DATA_MS
        ) {
            val msToReset = WeekClock.msUntilNextMondayIst(nowMs)
            if (msToReset in 1L..(14L * 60L * 60L * 1000L)) {
                val sq = state.squadsCache.first()
                val rankPart = sq.myRank?.let { "You're #$it in ${sq.name}." } ?: "Post a score in ${sq.name}."
                return ReminderCandidate(
                    kind = ReminderKind.SQUAD_SUNDAY_FINALE,
                    channel = ReminderChannel.REMINDERS,
                    title = "Weekly squad reset tonight",
                    body = rankPart,
                    deepLinkUri = "twin://compete?tab=squads"
                )
            }
        }

        // Priority 4: World rank
        if (state.notifyWorldRank && cachedWorldRank > 0L) {
            return ReminderCandidate(
                kind = ReminderKind.WORLD_RANK,
                channel = ReminderChannel.REMINDERS,
                title = "World Rank #$cachedWorldRank",
                body = "One clean run could move you up the board today.",
                deepLinkUri = "twin://compete?tab=world"
            )
        }

        // Priority 5: Low-priority pending friend requests
        if (state.notifyFriendsSquads && state.hasProfile() && pendingRequestCount > 0) {
            val pluralLabel = if (pendingRequestCount == 1) "friend request" else "friend requests"
            return ReminderCandidate(
                kind = ReminderKind.FRIEND_REQUESTS_WAITING,
                channel = ReminderChannel.FRIENDS,
                title = "$pendingRequestCount $pluralLabel waiting",
                body = "Accept or decline in Compete → Friends.",
                deepLinkUri = "twin://compete?tab=friends"
            )
        }

        // Priority 6: Comeback after 3+ days away
        if (state.lastAppOpenedMs > 0L &&
            nowMs - state.lastAppOpenedMs >= SocialConfig.REMINDER_COMEBACK_IDLE_MS
        ) {
            return ReminderCandidate(
                kind = ReminderKind.COMEBACK_IDLE,
                channel = ReminderChannel.REMINDERS,
                title = "Ready for a quick Twin run?",
                body = "Your best is ${state.best.takeIf { it > 0 } ?: "waiting"} — see how far you can push it.",
                deepLinkUri = "twin://compete?tab=world"
            )
        }

        return null
    }

    private fun findPriorityChallenge(
        challenges: List<ChallengeRecord>,
        myUid: String,
        nowMs: Long
    ): ChallengeRecord? {
        return challenges
            .filter { ch ->
                !ch.isExpiredAt(nowMs) &&
                    ch.status != ChallengeStatus.DONE &&
                    ch.fromUid != myUid &&
                    ch.attemptsRemainingFor(myUid) > 0 &&
                    !ch.hasBeatenTarget(myUid)
            }
            .minByOrNull { it.expiresAtMs }
    }

    private fun findFinishedSentChallenge(
        challenges: List<ChallengeRecord>,
        myUid: String,
        nowMs: Long
    ): Pair<ChallengeRecord, com.example.twin.domain.social.ChallengeView>? {
        return challenges
            .asSequence()
            .filter { ch ->
                ch.fromUid == myUid &&
                    ch.toUid != null &&
                    nowMs - ch.createdAtMs <= SocialConfig.CHALLENGE_TTL_MS + SocialConfig.REMINDER_STALE_DATA_MS
            }
            .map { ch -> ch to challengeView(ch, myUid, nowMs) }
            .firstOrNull { (_, view) ->
                view.waitingFor == ChallengeWaitingFor.DONE &&
                    view.winner != ChallengeWinner.NONE
            }
    }
}
