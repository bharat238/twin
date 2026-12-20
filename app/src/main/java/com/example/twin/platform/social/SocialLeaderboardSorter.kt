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
import com.example.twin.domain.social.WorldBoardEntry
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import com.example.twin.domain.social.WorldScope

data class RawSocialPlayer(
    val uid: String,
    val name: String,
    val avatarOrb: String,
    val friendCode: String,
    val best: Int,
    val weekId: String,
    val weekBest: Int,
    val bestAtMs: Long,
    val bestDurationMs: Long = 0L,
    val nameLower: String = name.trim().lowercase(),
    val discoverable: Boolean = true,
    val showOnWorldBoard: Boolean = true,
    val country: String = SocialConfig.DEFAULT_COUNTRY_CODE,
    val squadIds: List<String> = emptyList(),
    val hidden: Boolean = false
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
        val visible = players.filter { !it.hidden || it.uid == meUid }
        val sorted = visible.sortedWith(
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
                bestDurationMs = p.bestDurationMs,
                country = p.country
            )
        }
    }

    fun buildWorldEntries(
        meUid: String?,
        myProfileScore: Int,
        myDiscoverable: Boolean,
        players: List<RawSocialPlayer>,
        metric: LeaderboardMetric,
        scope: WorldScope,
        countryCode: String? = null,
        blockedUids: Set<String> = emptySet(),
        currentWeekId: String = WeekClock.weekId(),
        limit: Int = SocialConfig.WORLD_BOARD_LIMIT,
        nowMs: Long = System.currentTimeMillis(),
        fromCache: Boolean = false,
        myShowOnWorldBoard: Boolean = true,
        myExactRank: Int? = null,
        totalRankedPlayers: Long? = null
    ): WorldLeaderboardSnapshot {
        val normalizedCountry = countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 }
        val eligible = players.filter { p ->
            p.showOnWorldBoard &&
                !p.hidden &&
                p.uid !in blockedUids &&
                (scope == WorldScope.GLOBAL || normalizedCountry == null || p.country.uppercase() == normalizedCountry)
        }
        val sorted = eligible.sortedWith(
            compareByDescending<RawSocialPlayer> { effectiveScore(it, metric, currentWeekId) }
                .thenBy { it.bestDurationMs.takeIf { dur -> dur > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.bestAtMs.takeIf { ts -> ts > 0L } ?: Long.MAX_VALUE }
                .thenBy { it.name.lowercase() }
        )
        val ranked = sorted
            .take(limit.coerceAtLeast(1))
            .mapIndexed { idx, p ->
                WorldBoardEntry(
                    uid = p.uid,
                    rank = idx + 1,
                    name = p.name,
                    avatarOrb = p.avatarOrb,
                    friendCode = p.friendCode,
                    country = p.country,
                    score = effectiveScore(p, metric, currentWeekId),
                    bestDurationMs = p.bestDurationMs,
                    bestAtMs = p.bestAtMs,
                    isMe = meUid != null && p.uid == meUid
                )
            }
        val myRow = ranked.firstOrNull { it.isMe }
        val pointsToTop50 = if (myRow == null && ranked.size >= limit && myShowOnWorldBoard) {
            val cutoffScore = ranked.last().score
            (cutoffScore - myProfileScore + 1).coerceAtLeast(1)
        } else {
            null
        }
        val resolvedRank = myRow?.rank ?: myExactRank
        return WorldLeaderboardSnapshot(
            entries = ranked,
            scope = scope,
            countryCode = if (scope == WorldScope.COUNTRY) normalizedCountry else null,
            metric = metric,
            myRow = myRow,
            pointsToTop50 = pointsToTop50,
            myDiscoverable = myDiscoverable,
            myShowOnWorldBoard = myShowOnWorldBoard,
            myExactRank = resolvedRank,
            totalRankedPlayers = totalRankedPlayers,
            updatedAtMs = nowMs,
            fromCache = fromCache
        )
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
        val visibleMembers = rawMembers.filter { !it.hidden || it.uid == meUid }
        val sorted = visibleMembers.sortedWith(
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

        val lastWeekWinner = visibleMembers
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
        val closestAhead = friends
            .filter { !it.isMe && it.score > myBest }
            .minWithOrNull(
                compareBy<FriendEntry> { it.score }
                    .thenBy { it.bestDurationMs.takeIf { d -> d > 0L } ?: Long.MAX_VALUE }
                    .thenBy { it.name.lowercase() }
            )
            ?: return null
        return RivalPromptInfo(
            rivalName = closestAhead.name,
            rivalScore = closestAhead.score,
            pointsNeeded = (closestAhead.score - myBest + 1).coerceAtLeast(1),
            sourceLabel = "Friend",
            rivalUid = closestAhead.uid,
            rivalOrb = closestAhead.avatarOrb
        )
    }

    fun computePassedFriendRival(
        previousEntries: List<FriendEntry>,
        refreshedEntries: List<FriendEntry>,
        previousBest: Int,
        newScore: Int
    ): PassedRivalInfo? {
        if (newScore <= previousBest || newScore <= 0) return null
        val nonMeRefreshed = refreshedEntries.filter { !it.isMe && it.score > 0 }
        if (nonMeRefreshed.isEmpty()) return null

        val prevMyIdx = previousEntries.indexOfFirst { it.isMe }
        val newMyIdx = refreshedEntries.indexOfFirst { it.isMe }
        if (prevMyIdx > 0 && newMyIdx in 0 until prevMyIdx) {
            val prevAheadUids = previousEntries.take(prevMyIdx).map { it.uid }.toSet()
            val nowBehind = refreshedEntries.drop(newMyIdx + 1)
                .filter { !it.isMe && it.uid in prevAheadUids && it.score > 0 && it.score <= newScore }
            if (nowBehind.isNotEmpty()) {
                val topPassed = nowBehind.maxByOrNull { it.score }!!
                return PassedRivalInfo(
                    passedName = topPassed.name,
                    placesGained = nowBehind.size,
                    squadName = "Friends",
                    passedUid = topPassed.uid,
                    passedScore = topPassed.score,
                    isFriend = true
                )
            }
        }

        val passedByScore = nonMeRefreshed.filter { entry ->
            entry.score > previousBest && entry.score < newScore
        }
        if (passedByScore.isEmpty()) return null
        val topPassed = passedByScore.maxByOrNull { it.score }!!
        return PassedRivalInfo(
            passedName = topPassed.name,
            placesGained = passedByScore.size,
            squadName = "Friends",
            passedUid = topPassed.uid,
            passedScore = topPassed.score,
            isFriend = true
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
                val member = squadTopPlayerById[sq.squadId]
                val passedName = member?.name
                    ?: sq.topPlayerName
                    ?: continue
                return PassedRivalInfo(
                    passedName = passedName,
                    placesGained = prev - cur,
                    squadName = sq.name,
                    passedUid = member?.uid,
                    passedScore = member?.score ?: sq.topPlayerScore ?: 0,
                    isFriend = false
                )
            }
        }
        return null
    }
}
