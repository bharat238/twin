package com.example.twin.platform.social

import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.PassedRivalInfo
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadMemberRow
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import kotlin.math.abs

data class RawSocialPlayer(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val best: Int,
    val weekId: String,
    val weekBest: Int,
    val bestAtMs: Long,
    val bestDurationMs: Long = 0L
)

object SocialLeaderboardSorter {

    fun chunkUids(uids: List<String>, chunkSize: Int = SocialConfig.FIRESTORE_IN_CHUNK_SIZE): List<List<String>> {
        if (uids.isEmpty()) return emptyList()
        return uids.distinct().chunked(chunkSize.coerceAtLeast(1))
    }

    fun effectiveScore(player: RawSocialPlayer, metric: LeaderboardMetric, currentWeekId: String): Int =
        when (metric) {
            LeaderboardMetric.ALL_TIME -> player.best
            LeaderboardMetric.THIS_WEEK -> if (player.weekId == currentWeekId) player.weekBest else 0
        }

    fun buildFriendsEntries(
        meUid: String,
        players: List<RawSocialPlayer>,
        metric: LeaderboardMetric,
        currentWeekId: String = WeekClock.weekId(),
        nowMs: Long = System.currentTimeMillis()
    ): List<FriendEntry> {
        val sorted = players.sortedWith(
            compareByDescending<RawSocialPlayer> { effectiveScore(it, metric, currentWeekId) }
                .thenBy { it.bestDurationMs.takeIf { dur -> dur > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.bestAtMs.takeIf { ts -> ts > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.name.lowercase() }
        )
        val myScore = players.firstOrNull { it.uid == meUid }
            ?.let { effectiveScore(it, metric, currentWeekId) } ?: 0

        return sorted.map { p ->
            val score = effectiveScore(p, metric, currentWeekId)
            FriendEntry(
                uid = p.uid,
                name = p.name,
                avatarOrb = p.avatarOrb,
                friendCode = p.friendCode,
                score = score,
                isMe = p.uid == meUid,
                deltaToMe = score - myScore,
                bestAtMs = p.bestAtMs,
                updatedAtMs = nowMs,
                bestDurationMs = p.bestDurationMs
            )
        }
    }

    fun buildSquadDetail(
        squadId: String,
        name: String,
        code: String,
        ownerUid: String,
        memberCount: Int,
        meUid: String,
        rawMembers: List<RawSocialPlayer>,
        metric: LeaderboardMetric,
        currentWeekId: String = WeekClock.weekId(),
        previousWeekId: String = WeekClock.previousWeekId(),
        topLimit: Int = SocialConfig.SQUAD_TOP_LIMIT,
        nowMs: Long = System.currentTimeMillis(),
        fromCache: Boolean = false
    ): SquadDetail {
        val sorted = rawMembers.sortedWith(
            compareByDescending<RawSocialPlayer> { effectiveScore(it, metric, currentWeekId) }
                .thenBy { it.bestDurationMs.takeIf { dur -> dur > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.bestAtMs.takeIf { ts -> ts > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.name.lowercase() }
        )

        val ranked = sorted.mapIndexed { idx, p ->
            SquadMemberRow(
                uid = p.uid,
                name = p.name,
                avatarOrb = p.avatarOrb,
                score = effectiveScore(p, metric, currentWeekId),
                weekId = p.weekId,
                bestAtMs = p.bestAtMs,
                rank = idx + 1,
                isMe = p.uid == meUid,
                bestDurationMs = p.bestDurationMs
            )
        }

        val myIdx = ranked.indexOfFirst { it.isMe }
        val myRow = if (myIdx >= 0) ranked[myIdx] else null
        val aboveRow = if (myIdx > 0) ranked[myIdx - 1] else null
        val pointsToAbove = if (myRow != null && aboveRow != null) {
            (aboveRow.score - myRow.score + 1).coerceAtLeast(1)
        } else null

        val lastWeekWinner = rawMembers
            .filter { it.weekId == previousWeekId && it.weekBest > 0 }
            .maxWithOrNull(
                compareBy<RawSocialPlayer> { it.weekBest }
                    .thenByDescending { -(it.bestAtMs.takeIf { ts -> ts > 0L } ?: Long.MAX_VALUE) }
            )

        return SquadDetail(
            squadId = squadId,
            name = name,
            code = code,
            ownerUid = ownerUid,
            memberCount = maxOf(memberCount, ranked.size),
            weekId = currentWeekId,
            metric = metric,
            members = ranked.take(topLimit),
            myRow = myRow,
            pointsToAbove = pointsToAbove,
            aboveRank = aboveRow?.rank,
            lastWeekWinnerName = lastWeekWinner?.name,
            lastWeekWinnerScore = lastWeekWinner?.weekBest,
            fromCache = fromCache,
            updatedAtMs = nowMs
        )
    }

    fun pickBestFriendRival(
        friends: List<FriendEntry>,
        myBest: Int
    ): RivalPromptInfo? {
        val ahead = friends.filter { !it.isMe && it.score > myBest }
        val closestAhead = ahead.minByOrNull { it.score - myBest }
        if (closestAhead != null) {
            return RivalPromptInfo(
                rivalName = closestAhead.name,
                rivalScore = closestAhead.score,
                pointsNeeded = (closestAhead.score - myBest + 1).coerceAtLeast(1),
                sourceLabel = "Friend"
            )
        }
        val closestPeer = friends.filter { !it.isMe && it.score > 0 }
            .minByOrNull { abs(it.score - myBest) }
            ?: return null
        return RivalPromptInfo(
            rivalName = closestPeer.name,
            rivalScore = closestPeer.score,
            pointsNeeded = (closestPeer.score - myBest + 1).coerceAtLeast(1),
            sourceLabel = "Friend"
        )
    }

    fun computePassedSquadRival(
        previousRanks: Map<String, Int>,
        squads: List<SquadSummary>,
        squadTopPlayerById: Map<String, SquadMemberRow?> = emptyMap()
    ): PassedRivalInfo? {
        for (sq in squads) {
            val prev = previousRanks[sq.squadId] ?: continue
            val cur = sq.myRank ?: continue
            if (cur in 1 until prev) {
                val passedName = squadTopPlayerById[sq.squadId]?.name
                    ?: sq.topPlayerName
                    ?: continue
                return PassedRivalInfo(
                    passedName = passedName,
                    placesGained = prev - cur,
                    squadName = sq.name
                )
            }
        }
        return null
    }
}
