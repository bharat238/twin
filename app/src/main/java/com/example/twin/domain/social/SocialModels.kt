package com.example.twin.domain.social

enum class LeaderboardMetric {
    THIS_WEEK,
    ALL_TIME
}

enum class SocialErrorReason {
    NOT_SIGNED_IN,
    PROFILE_REQUIRED,
    INVALID_NICKNAME,
    INVALID_SQUAD_NAME,
    INVALID_CODE,
    NOT_FOUND,
    ALREADY_ADDED,
    ALREADY_REQUESTED,
    BLOCKED_USER,
    SELF_ACTION,
    CAP_REACHED,
    SQUAD_FULL,
    RATE_LIMITED,
    EXPIRED,
    NO_ATTEMPTS_LEFT,
    FRIEND_REQUIRED,
    PERMISSION_DENIED,
    REAUTH_REQUIRED,
    AUTH_CANCELLED,
    MISSING_CONFIG,
    NETWORK_ERROR
}

class SocialException(
    val reason: SocialErrorReason,
    message: String
) : Exception(message)

data class SocialProfile(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val best: Int = 0,
    val weekId: String = WeekClock.weekId(),
    val weekBest: Int = 0,
    val lifetimeRuns: Int = 0,
    val createdAtMs: Long = 0L,
    val bestAtMs: Long = 0L,
    val bestDurationMs: Long = 0L,
    val isLocalOnly: Boolean = false,
    val nameLower: String = name.trim().lowercase(),
    val discoverable: Boolean = true,
    val showOnWorldBoard: Boolean = true,
    val country: String = SocialConfig.DEFAULT_COUNTRY_CODE,
    val isGoogleLinked: Boolean = false
)

sealed interface GoogleSignInResult {
    data class LinkedExistingProfile(val profile: SocialProfile) : GoogleSignInResult
    data class RestoredProfile(
        val profile: SocialProfile,
        val friendsCount: Int,
        val squadsCount: Int
    ) : GoogleSignInResult
    data class NeedsNewProfile(val uid: String) : GoogleSignInResult
    data class CollisionNeedsSwitch(
        val pendingIdToken: String,
        val currentName: String,
        val currentBest: Int,
        val currentFriendsCount: Int
    ) : GoogleSignInResult
}

data class PlayerPublicProfile(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val best: Int,
    val weekBest: Int,
    val weekId: String,
    val bestDurationMs: Long = 0L,
    val country: String = SocialConfig.DEFAULT_COUNTRY_CODE,
    val isFriend: Boolean = false,
    val isPendingOutgoing: Boolean = false,
    val isBlocked: Boolean = false,
    val isMe: Boolean = false
)

sealed interface PendingInvite {
    val code: String

    data class Friend(override val code: String) : PendingInvite
    data class Squad(override val code: String) : PendingInvite
    data class Challenge(override val code: String) : PendingInvite
}

enum class FriendRequestSource {
    CODE,
    CHALLENGE,
    SQUAD,
    NAME_SEARCH
}

enum class FriendRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED
}

data class FriendRequest(
    val id: String,
    val fromUid: String,
    val toUid: String,
    val fromName: String,
    val fromOrb: String,
    val fromBest: Int,
    val source: FriendRequestSource,
    val createdAtMs: Long,
    val status: FriendRequestStatus
)

data class FriendRequestsSnapshot(
    val incoming: List<FriendRequest>,
    val outgoingPendingUids: Set<String>,
    val finalizedCount: Int = 0,
    val capBlockedCount: Int = 0,
    val offlineQueuedCount: Int = 0
)

data class FriendLookupResult(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val best: Int,
    val weekBest: Int,
    val weekId: String,
    val bestDurationMs: Long = 0L,
    val country: String = SocialConfig.DEFAULT_COUNTRY_CODE
)

data class PlayerSearchResult(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val codeSuffix: String,
    val country: String,
    val best: Int,
    val isFriend: Boolean = false,
    val isPendingOutgoing: Boolean = false
)

data class FriendEntry(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val score: Int,
    val isMe: Boolean,
    val deltaToMe: Int,
    val bestAtMs: Long,
    val updatedAtMs: Long = 0L,
    val bestDurationMs: Long = 0L,
    val country: String = SocialConfig.DEFAULT_COUNTRY_CODE
)

data class FriendsLeaderboardSnapshot(
    val entries: List<FriendEntry>,
    val updatedAtMs: Long,
    val fromCache: Boolean,
    val metric: LeaderboardMetric
)

enum class WorldScope {
    GLOBAL,
    COUNTRY
}

data class WorldBoardEntry(
    val uid: String,
    val rank: Int,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val country: String,
    val score: Int,
    val bestDurationMs: Long = 0L,
    val bestAtMs: Long = 0L,
    val isMe: Boolean = false
)

data class WorldLeaderboardSnapshot(
    val entries: List<WorldBoardEntry>,
    val scope: WorldScope,
    val countryCode: String?,
    val metric: LeaderboardMetric,
    val myRow: WorldBoardEntry? = null,
    val pointsToTop50: Int? = null,
    val myDiscoverable: Boolean = true,
    val myShowOnWorldBoard: Boolean = true,
    val myExactRank: Int? = null,
    val totalRankedPlayers: Long? = null,
    val updatedAtMs: Long = 0L,
    val fromCache: Boolean = false
)

enum class ReportReason {
    OFFENSIVE_NAME,
    CHEATING_SCORE,
    SPAM
}

data class SquadSummary(
    val squadId: String,
    val name: String,
    val code: String,
    val ownerUid: String,
    val memberCount: Int,
    val myRank: Int?,
    val myScore: Int,
    val topPlayerName: String?,
    val topPlayerScore: Int?,
    val weekId: String,
    val lastWeekWinnerName: String? = null,
    val lastWeekWinnerScore: Int? = null,
    val cachedAtMs: Long = 0L
)

data class SquadMemberRow(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val score: Int,
    val weekId: String,
    val bestAtMs: Long,
    val rank: Int,
    val isMe: Boolean,
    val bestDurationMs: Long = 0L
)

data class SquadDetail(
    val squadId: String,
    val name: String,
    val code: String,
    val ownerUid: String,
    val memberCount: Int,
    val weekId: String,
    val metric: LeaderboardMetric,
    val members: List<SquadMemberRow>,
    val myRow: SquadMemberRow?,
    val pointsToAbove: Int?,
    val aboveRank: Int?,
    val lastWeekWinnerName: String? = null,
    val lastWeekWinnerScore: Int? = null,
    val fromCache: Boolean = false,
    val updatedAtMs: Long = 0L
)

enum class ChallengeStatus {
    OPEN,
    ACCEPTED,
    DONE,
    EXPIRED
}

data class ChallengeRecord(
    val id: String,
    val code: String,
    val fromUid: String,
    val fromName: String,
    val fromOrb: String,
    val targetScore: Int,
    val toUid: String? = null,
    val toName: String? = null,
    val toOrb: String? = null,
    val status: ChallengeStatus = ChallengeStatus.OPEN,
    val createdAtMs: Long,
    val expiresAtMs: Long,
    val attemptsByUid: Map<String, List<Int>> = emptyMap(),
    val attemptTimestampsByUid: Map<String, List<Long>> = emptyMap()
) {
    fun attemptsFor(uid: String): List<Int> = attemptsByUid[uid].orEmpty()

    fun attemptTimesFor(uid: String): List<Long> = attemptTimestampsByUid[uid].orEmpty()

    fun attemptsRemainingFor(uid: String): Int =
        (SocialConfig.CHALLENGE_MAX_ATTEMPTS - attemptsFor(uid).size).coerceAtLeast(0)

    fun bestAttemptFor(uid: String): Int? = attemptsFor(uid).maxOrNull()

    fun bestAttemptTimeFor(uid: String): Long? {
        val attempts = attemptsFor(uid)
        val times = attemptTimesFor(uid)
        if (attempts.isEmpty() || times.isEmpty()) return null
        val best = attempts.maxOrNull() ?: return null
        val idx = attempts.indexOfFirst { it == best }
        return if (idx in times.indices) times[idx] else times.minOrNull()
    }

    fun isParticipant(uid: String): Boolean = uid == fromUid || uid == toUid

    fun isExpiredAt(nowMs: Long): Boolean = nowMs >= expiresAtMs || status == ChallengeStatus.EXPIRED

    fun hasBeatenTarget(uid: String): Boolean {
        if (uid == fromUid) return false
        return (bestAttemptFor(uid) ?: -1) > targetScore
    }
}

data class ActiveChallengeRun(
    val challengeId: String,
    val code: String,
    val targetScore: Int,
    val opponentName: String,
    val opponentOrb: String,
    val attemptsUsedBefore: Int,
    val opponentUid: String? = null,
    val reservedAttemptDocId: String? = null
)

data class PendingChallengeAttempt(
    val uid: String,
    val challengeId: String,
    val attemptDocId: String,
    val score: Int,
    val atMs: Long
)

data class ChallengeAttemptOutcome(
    val challengeId: String,
    val code: String,
    val targetScore: Int,
    val opponentName: String,
    val scoreAchieved: Int,
    val bestAttemptScore: Int,
    val won: Boolean,
    val attemptsLeft: Int,
    val expired: Boolean,
    val rivalSlayerJustUnlocked: Boolean,
    val totalChallengeWins: Int,
    val opponentUid: String? = null
)

data class RivalPromptInfo(
    val rivalName: String,
    val rivalScore: Int,
    val pointsNeeded: Int,
    val sourceLabel: String,
    val rivalUid: String? = null,
    val rivalOrb: String? = null
)

data class PassedRivalInfo(
    val passedName: String,
    val placesGained: Int,
    val squadName: String,
    val passedUid: String? = null,
    val passedScore: Int = 0,
    val isFriend: Boolean = false
)

data class BackendStatusInfo(
    val backendLabel: String,
    val isRealBackend: Boolean,
    val firebaseProjectId: String? = null,
    val uidPrefix: String? = null,
    val appCheckStatus: String = "Not initialized",
    val lastError: String? = null,
    val lastSuccessfulReadAtMs: Long? = null
)

enum class GiftStatus {
    PENDING,
    CLAIMED
}

data class GiftRecord(
    val id: String,
    val fromUid: String,
    val toUid: String,
    val fromName: String,
    val fromOrb: String,
    val dayKey: String,
    val coinAmount: Int,
    val status: GiftStatus,
    val createdAtMs: Long,
    val claimedAtMs: Long? = null
)

object UtcDayClock {
    fun dayKey(nowMs: Long = System.currentTimeMillis()): String {
        val date = java.time.Instant.ofEpochMilli(nowMs)
            .atZone(java.time.ZoneOffset.UTC)
            .toLocalDate()
        return "%04d-%02d-%02d".format(java.util.Locale.US, date.year, date.monthValue, date.dayOfMonth)
    }

    fun giftId(fromUid: String, toUid: String, dayKey: String): String =
        "${fromUid}_${toUid}_${dayKey}"
}


enum class BackendSelfTestStatus {
    PASS,
    FAIL,
    SKIP
}

data class BackendSelfTestStep(
    val label: String,
    val status: BackendSelfTestStatus,
    val detail: String
)

