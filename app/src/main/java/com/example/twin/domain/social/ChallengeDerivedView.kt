package com.example.twin.domain.social

enum class ChallengeRole {
    SENDER,
    RECEIVER,
    UNCLAIMED_VIEWER,
    OTHER
}

enum class ChallengeWinner {
    ME,
    THEM,
    TIE,
    NONE
}

enum class ChallengeWaitingFor {
    ME,
    THEM,
    DONE,
    EXPIRED
}

data class ChallengeView(
    val record: ChallengeRecord,
    val role: ChallengeRole,
    val triesLeft: Int,
    val expired: Boolean,
    val winner: ChallengeWinner,
    val waitingFor: ChallengeWaitingFor,
    val myBest: Int?,
    val theirBest: Int?
)

/**
 * Pure presentation projection for a [ChallengeRecord] relative to [myUid] at [nowMs].
 * Handles role classification, remaining attempts, expiry, tie-breaking by earlier timestamp,
 * and whether the challenge is waiting on me, waiting on opponent, done, or expired.
 */
fun challengeView(record: ChallengeRecord, myUid: String, nowMs: Long): ChallengeView {
    val role = when {
        myUid.isNotEmpty() && myUid == record.fromUid -> ChallengeRole.SENDER
        myUid.isNotEmpty() && myUid == record.toUid -> ChallengeRole.RECEIVER
        record.toUid == null && myUid != record.fromUid -> ChallengeRole.UNCLAIMED_VIEWER
        else -> ChallengeRole.OTHER
    }

    val expired = record.isExpiredAt(nowMs)
    val senderScore = maxOf(record.targetScore, record.bestAttemptFor(record.fromUid) ?: record.targetScore)
    val senderAtMs = record.bestAttemptTimeFor(record.fromUid) ?: record.createdAtMs

    val receiverUid = when (role) {
        ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER -> record.toUid ?: myUid.takeIf { it.isNotEmpty() }
        ChallengeRole.SENDER, ChallengeRole.OTHER -> record.toUid
    }
    val receiverAttempts = receiverUid?.let { record.attemptsFor(it) }.orEmpty()
    val receiverBest = receiverAttempts.maxOrNull()
    val receiverAtMs = receiverUid?.let { record.bestAttemptTimeFor(it) }
    val receiverTriesLeft = (SocialConfig.CHALLENGE_MAX_ATTEMPTS - receiverAttempts.size)
        .coerceIn(0, SocialConfig.CHALLENGE_MAX_ATTEMPTS)

    val triesLeft = when (role) {
        ChallengeRole.SENDER -> receiverTriesLeft
        ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER -> receiverTriesLeft
        ChallengeRole.OTHER -> 0
    }

    val myBest: Int? = when (role) {
        ChallengeRole.SENDER -> senderScore
        ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER -> receiverBest
        ChallengeRole.OTHER -> null
    }
    val theirBest: Int? = when (role) {
        ChallengeRole.SENDER -> receiverBest
        ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER, ChallengeRole.OTHER -> senderScore
    }

    // Internal outcome from perspective of RECEIVER vs SENDER before mapping to ME / THEM
    val (winner, waitingFor) = computeOutcome(
        role = role,
        expired = expired,
        status = record.status,
        senderScore = senderScore,
        senderAtMs = senderAtMs,
        receiverAttemptsCount = receiverAttempts.size,
        receiverBest = receiverBest,
        receiverAtMs = receiverAtMs
    )

    return ChallengeView(
        record = record,
        role = role,
        triesLeft = triesLeft,
        expired = expired,
        winner = winner,
        waitingFor = waitingFor,
        myBest = myBest,
        theirBest = theirBest
    )
}

private enum class SideResult {
    SENDER_WON,
    RECEIVER_WON,
    TIED,
    UNDECIDED
}

private fun computeOutcome(
    role: ChallengeRole,
    expired: Boolean,
    status: ChallengeStatus,
    senderScore: Int,
    senderAtMs: Long,
    receiverAttemptsCount: Int,
    receiverBest: Int?,
    receiverAtMs: Long?
): Pair<ChallengeWinner, ChallengeWaitingFor> {
    val exhausted = receiverAttemptsCount >= SocialConfig.CHALLENGE_MAX_ATTEMPTS

    val sideResult = when {
        receiverBest != null && receiverBest > senderScore -> SideResult.RECEIVER_WON
        receiverBest != null && (exhausted || expired || status == ChallengeStatus.DONE) -> {
            when {
                receiverBest < senderScore -> SideResult.SENDER_WON
                receiverBest > senderScore -> SideResult.RECEIVER_WON
                else -> resolveTieByTime(senderAtMs = senderAtMs, receiverAtMs = receiverAtMs)
            }
        }
        receiverBest == null && (exhausted || status == ChallengeStatus.DONE) -> SideResult.SENDER_WON
        else -> SideResult.UNDECIDED
    }

    val winner = when (sideResult) {
        SideResult.UNDECIDED -> ChallengeWinner.NONE
        SideResult.TIED -> ChallengeWinner.TIE
        SideResult.SENDER_WON -> when (role) {
            ChallengeRole.SENDER -> ChallengeWinner.ME
            ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER -> ChallengeWinner.THEM
            ChallengeRole.OTHER -> ChallengeWinner.NONE
        }
        SideResult.RECEIVER_WON -> when (role) {
            ChallengeRole.SENDER -> ChallengeWinner.THEM
            ChallengeRole.RECEIVER, ChallengeRole.UNCLAIMED_VIEWER -> ChallengeWinner.ME
            ChallengeRole.OTHER -> ChallengeWinner.NONE
        }
    }

    val waitingFor = when {
        sideResult != SideResult.UNDECIDED -> ChallengeWaitingFor.DONE
        expired -> ChallengeWaitingFor.EXPIRED
        role == ChallengeRole.SENDER -> ChallengeWaitingFor.THEM
        role == ChallengeRole.RECEIVER || role == ChallengeRole.UNCLAIMED_VIEWER -> ChallengeWaitingFor.ME
        else -> ChallengeWaitingFor.DONE
    }

    return winner to waitingFor
}

private fun resolveTieByTime(senderAtMs: Long, receiverAtMs: Long?): SideResult {
    if (receiverAtMs == null || senderAtMs <= 0L || receiverAtMs <= 0L) {
        return SideResult.TIED
    }
    return when {
        senderAtMs < receiverAtMs -> SideResult.SENDER_WON
        receiverAtMs < senderAtMs -> SideResult.RECEIVER_WON
        else -> SideResult.TIED
    }
}

fun countActionableIncomingChallenges(
    challenges: List<ChallengeRecord>,
    myUid: String,
    nowMs: Long
): Int {
    if (myUid.isBlank()) return 0
    return challenges
        .asSequence()
        .distinctBy { it.id }
        .count { record ->
            val view = challengeView(record, myUid, nowMs)
            view.role == ChallengeRole.RECEIVER &&
                view.waitingFor == ChallengeWaitingFor.ME &&
                view.myBest == null
        }
}

