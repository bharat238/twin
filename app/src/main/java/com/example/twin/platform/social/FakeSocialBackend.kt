package com.example.twin.platform.social

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendsLeaderboardSnapshot
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PassedRivalInfo
import com.example.twin.domain.social.PendingInvite
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Deterministic, offline-safe in-memory + [SocialStore] social backend for tests and local/default mode.
 */
class FakeSocialBackend(
    private val store: SocialStore = InMemorySocialStore(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val onChallengeWinMilestone: (suspend (Int) -> Boolean)? = null
) : SocialBackend {

    override val isRealBackend: Boolean = false

    private val mutex = Mutex()

    private val _profile = MutableStateFlow<SocialProfile?>(null)
    override val profile: StateFlow<SocialProfile?> = _profile.asStateFlow()

    override val localState: Flow<SocialLocalState> = store.state

    private val _pendingInvite = MutableStateFlow<PendingInvite?>(null)
    override val pendingInvite: StateFlow<PendingInvite?> = _pendingInvite.asStateFlow()

    private val _activeChallenge = MutableStateFlow<ActiveChallengeRun?>(null)
    override val activeChallenge: StateFlow<ActiveChallengeRun?> = _activeChallenge.asStateFlow()

    private val _lastChallengeOutcome = MutableStateFlow<ChallengeAttemptOutcome?>(null)
    override val lastChallengeOutcome: StateFlow<ChallengeAttemptOutcome?> = _lastChallengeOutcome.asStateFlow()

    private val _lastPassedRival = MutableStateFlow<PassedRivalInfo?>(null)
    override val lastPassedRival: StateFlow<PassedRivalInfo?> = _lastPassedRival.asStateFlow()

    // In-memory directory simulating Firestore collections
    private val usersByUid = LinkedHashMap<String, RawSocialPlayer>()
    private val friendCodeToUid = LinkedHashMap<String, String>()
    private val friendEdges = LinkedHashMap<String, MutableSet<String>>()
    private val squads = LinkedHashMap<String, FakeSquadData>()
    private val squadCodeToId = LinkedHashMap<String, String>()
    private val challenges = LinkedHashMap<String, ChallengeRecord>()
    private val challengeCodeToId = LinkedHashMap<String, String>()
    val submittedReports = mutableListOf<Triple<String, String, ReportReason>>()

    private var memoryFriendsCache: FriendsLeaderboardSnapshot? = null
    private var lastWriteAtMs: Long = 0L

    // Test hooks
    var simulateNetworkError: Boolean = false
    var nextCodeOverrideQueue: ArrayDeque<String> = ArrayDeque()
    var forcedCodeCollisionsRemaining: Int = 0
    var enforceRateLimit: Boolean = false
    var friendQueryChunksRecorded: MutableList<List<String>> = mutableListOf()

    private data class FakeSquadData(
        val squadId: String,
        var name: String,
        val code: String,
        val ownerUid: String,
        val createdAtMs: Long,
        val members: LinkedHashMap<String, RawSocialPlayer> = LinkedHashMap()
    )

    override suspend fun restoreLocalSession() {
        mutex.withLock {
            val cur = store.current()
            val prof = cur.toSocialProfile(isLocalOnly = true)
            _profile.value = prof
            if (prof != null && !usersByUid.containsKey(prof.uid)) {
                usersByUid[prof.uid] = RawSocialPlayer(
                    uid = prof.uid,
                    name = prof.name,
                    avatarOrb = prof.avatarOrb,
                    friendCode = prof.friendCode,
                    best = prof.best,
                    weekId = prof.weekId,
                    weekBest = prof.weekBest,
                    bestAtMs = prof.bestAtMs
                )
                friendCodeToUid[prof.friendCode] = prof.uid
                friendEdges.getOrPut(prof.uid) { LinkedHashSet() }.addAll(cur.friendUids)
            }
            if (cur.pendingInviteRaw.isNotBlank()) {
                _pendingInvite.value = CodeUtils.parseInviteFromInput(cur.pendingInviteRaw)
            }
        }
    }

    override suspend fun ensureSignedIn(): Result<String> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val existing = store.current().uid
        if (existing.isNotBlank()) return@withLock Result.success(existing)
        val uid = "fake_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        store.update { it.copy(uid = uid) }
        Result.success(uid)
    }

    override suspend fun createProfile(
        nickname: String,
        avatarOrb: String,
        localBestScore: Int,
        lifetimeRuns: Int
    ): Result<SocialProfile> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cleanName = when (val vr = NicknameValidator.validate(nickname)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withLock Result.failure(
                SocialException(SocialErrorReason.INVALID_NICKNAME, "Invalid nickname")
            )
        }
        val cur = store.current()
        val uid = cur.uid.ifBlank { "fake_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
        val code = allocateUniqueFriendCode()
            ?: return@withLock Result.failure(
                SocialException(SocialErrorReason.NETWORK_ERROR, "Friend code collision retry limit reached")
            )

        val now = nowMs()
        val week = WeekClock.weekId(now)
        val clampedBest = localBestScore.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val profile = SocialProfile(
            uid = uid,
            name = cleanName,
            avatarOrb = avatarOrb,
            friendCode = code,
            best = clampedBest,
            weekId = week,
            weekBest = clampedBest,
            lifetimeRuns = lifetimeRuns,
            createdAtMs = now,
            bestAtMs = now,
            isLocalOnly = true
        )
        usersByUid[uid] = RawSocialPlayer(
            uid = uid,
            name = cleanName,
            avatarOrb = avatarOrb,
            friendCode = code,
            best = clampedBest,
            weekId = week,
            weekBest = clampedBest,
            bestAtMs = now
        )
        friendCodeToUid[code] = uid
        store.update {
            it.copy(
                uid = uid,
                friendCode = code,
                nickname = cleanName,
                avatarOrb = avatarOrb,
                best = clampedBest,
                weekId = week,
                weekBest = clampedBest,
                lifetimeRuns = lifetimeRuns,
                createdAtMs = now,
                bestAtMs = now,
                pendingBestScore = 0
            )
        }
        _profile.value = profile
        Result.success(profile)
    }

    private fun allocateUniqueFriendCode(): String? {
        for (attempt in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
            val candidate = if (nextCodeOverrideQueue.isNotEmpty()) {
                nextCodeOverrideQueue.removeFirst()
            } else {
                CodeUtils.generateFriendCode()
            }
            if (forcedCodeCollisionsRemaining > 0) {
                forcedCodeCollisionsRemaining--
                continue
            }
            if (!friendCodeToUid.containsKey(candidate)) {
                return candidate
            }
        }
        return null
    }

    override suspend fun updateProfile(nickname: String, avatarOrb: String): Result<SocialProfile> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cleanName = when (val vr = NicknameValidator.validate(nickname)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withLock Result.failure(
                SocialException(SocialErrorReason.INVALID_NICKNAME, "Invalid nickname")
            )
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create a profile first"))
        }
        val next = cur.toSocialProfile(isLocalOnly = true)!!.copy(name = cleanName, avatarOrb = avatarOrb)
        usersByUid[next.uid]?.let { existing ->
            usersByUid[next.uid] = existing.copy(name = cleanName, avatarOrb = avatarOrb)
        }
        squads.values.forEach { sq ->
            sq.members[next.uid]?.let { m ->
                sq.members[next.uid] = m.copy(name = cleanName, avatarOrb = avatarOrb)
            }
        }
        store.update { it.copy(nickname = cleanName, avatarOrb = avatarOrb) }
        _profile.value = next
        memoryFriendsCache = null
        Result.success(next)
    }

    override suspend fun submitBest(score: Int, lifetimeRuns: Int?): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (!cur.hasProfile()) return@withLock Result.success(Unit)
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val now = nowMs()
        if (simulateNetworkError || (enforceRateLimit && now - lastWriteAtMs < SocialConfig.WRITE_COOLDOWN_MS)) {
            store.update { it.copy(pendingBestScore = maxOf(it.pendingBestScore, clamped)) }
            val reason = if (simulateNetworkError) SocialErrorReason.NETWORK_ERROR else SocialErrorReason.RATE_LIMITED
            return@withLock Result.failure(SocialException(reason, "Queued offline"))
        }
        lastWriteAtMs = now
        val week = WeekClock.weekId(now)
        val nextBest = maxOf(cur.best, clamped)
        val nextWeekBest = if (cur.weekId == week) maxOf(cur.weekBest, clamped) else clamped
        val nextRuns = lifetimeRuns ?: (cur.lifetimeRuns + 1)
        val nextBestAt = if (clamped > cur.best || cur.bestAtMs == 0L) now else cur.bestAtMs

        val updatedPlayer = RawSocialPlayer(
            uid = cur.uid,
            name = cur.nickname,
            avatarOrb = cur.avatarOrb,
            friendCode = cur.friendCode,
            best = nextBest,
            weekId = week,
            weekBest = nextWeekBest,
            bestAtMs = nextBestAt
        )
        usersByUid[cur.uid] = updatedPlayer
        cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { sqId ->
            squads[sqId]?.members?.set(cur.uid, updatedPlayer)
        }
        store.update {
            it.copy(
                best = nextBest,
                weekId = week,
                weekBest = nextWeekBest,
                lifetimeRuns = nextRuns,
                bestAtMs = nextBestAt,
                pendingBestScore = 0
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        memoryFriendsCache = null
        Result.success(Unit)
    }

    override suspend fun flushPendingBest(): Result<Unit> {
        val pending = store.current().pendingBestScore
        if (pending <= 0) return Result.success(Unit)
        return submitBest(pending)
    }

    override suspend fun deleteProfile(): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (cur.uid.isNotBlank()) {
            usersByUid.remove(cur.uid)
            friendCodeToUid.remove(cur.friendCode)
            friendEdges.remove(cur.uid)
            friendEdges.values.forEach { it.remove(cur.uid) }
            squads.values.forEach { it.members.remove(cur.uid) }
        }
        memoryFriendsCache = null
        _profile.value = null
        _pendingInvite.value = null
        _activeChallenge.value = null
        store.clearIdentityAndCaches()
        Result.success(Unit)
    }

    override suspend fun markLocalProfileNoticeSeen() {
        store.update { it.copy(seenLocalProfileNotice = true) }
    }

    override suspend fun queuePendingInvite(raw: String) {
        val parsed = CodeUtils.parseInviteFromInput(raw) ?: return
        store.update { it.copy(pendingInviteRaw = raw) }
        _pendingInvite.value = parsed
    }

    override suspend fun clearPendingInvite() {
        store.update { it.copy(pendingInviteRaw = "") }
        _pendingInvite.value = null
    }

    // --- P2: Friends ---

    fun seedTestPlayer(player: RawSocialPlayer) {
        usersByUid[player.uid] = player
        friendCodeToUid[player.friendCode] = player.uid
    }

    fun seedSquadMemberCount(squadId: String, count: Int, prefix: String = "Bot") {
        val sq = squads[squadId] ?: return
        var i = 0
        while (sq.members.size < count) {
            val uid = "bot_${squadId}_$i"
            i++
            if (sq.members.containsKey(uid)) continue
            sq.members[uid] = RawSocialPlayer(
                uid = uid,
                name = "$prefix $i",
                avatarOrb = "orb_classic",
                friendCode = "TW-B%05d".format(i % 99999),
                best = (i % 180) + 1,
                weekId = WeekClock.weekId(nowMs()),
                weekBest = (i % 150) + 1,
                bestAtMs = 1_000_000L + i
            )
        }
    }

    override suspend fun findPlayerByCode(rawCode: String): Result<FriendLookupResult> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val code = CodeUtils.normalizeFriendCode(rawCode)
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid friend code"))
        val targetUid = friendCodeToUid[code]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "No player found for $code"))
        val cur = store.current()
        if (targetUid == cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.SELF_ACTION, "That is your own code"))
        }
        if (targetUid in cur.blockedUids) {
            return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
        }
        val player = usersByUid[targetUid]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        Result.success(
            FriendLookupResult(
                uid = player.uid,
                name = player.name,
                avatarOrb = player.avatarOrb,
                friendCode = player.friendCode,
                best = player.best,
                weekBest = player.weekBest,
                weekId = player.weekId
            )
        )
    }

    override suspend fun addFriend(targetUid: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        if (targetUid == cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.SELF_ACTION, "Cannot add yourself"))
        }
        if (targetUid in cur.blockedUids) {
            return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "User is blocked"))
        }
        if (!usersByUid.containsKey(targetUid)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        }
        val myFriends = friendEdges.getOrPut(cur.uid) { LinkedHashSet() }
        if (targetUid !in myFriends && myFriends.size >= SocialConfig.FRIENDS_MAX) {
            return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Friend limit (${SocialConfig.FRIENDS_MAX}) reached"))
        }
        myFriends.add(targetUid)
        friendEdges.getOrPut(targetUid) { LinkedHashSet() }.add(cur.uid)
        store.update {
            it.copy(
                friendUids = it.friendUids + targetUid,
                hasCompletedSocialAction = true
            )
        }
        memoryFriendsCache = null
        Result.success(Unit)
    }

    override suspend fun loadFriendsLeaderboard(
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<FriendsLeaderboardSnapshot> = mutex.withLock {
        val now = nowMs()
        val mem = memoryFriendsCache
        if (!forceRefresh && mem != null && mem.metric == metric && now - mem.updatedAtMs < SocialConfig.FRIENDS_CACHE_TTL_MS) {
            return@withLock Result.success(mem)
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.success(FriendsLeaderboardSnapshot(emptyList(), now, false, metric))
        }
        if (simulateNetworkError) {
            return@withLock if (cur.friendsCache.isNotEmpty()) {
                Result.success(
                    FriendsLeaderboardSnapshot(
                        entries = cur.friendsCache,
                        updatedAtMs = cur.friendsCacheUpdatedAtMs,
                        fromCache = true,
                        metric = metric
                    )
                )
            } else {
                Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
        }
        val allFriendIds = (cur.friendUids + friendEdges[cur.uid].orEmpty())
            .filter { it !in cur.blockedUids && it != cur.uid }
        val uidsToFetch = (listOf(cur.uid) + allFriendIds).distinct()
        val chunks = SocialLeaderboardSorter.chunkUids(uidsToFetch)
        friendQueryChunksRecorded = chunks.toMutableList()
        val fetched = chunks.flatMap { chunk -> chunk.mapNotNull { usersByUid[it] } }
        val entries = SocialLeaderboardSorter.buildFriendsEntries(
            meUid = cur.uid,
            players = fetched,
            metric = metric,
            currentWeekId = WeekClock.weekId(now),
            nowMs = now
        )
        val snap = FriendsLeaderboardSnapshot(entries, now, fromCache = false, metric = metric)
        memoryFriendsCache = snap
        store.update {
            it.copy(
                friendsCache = entries,
                friendsCacheMetric = metric,
                friendsCacheUpdatedAtMs = now
            )
        }
        Result.success(snap)
    }

    override suspend fun removeFriend(targetUid: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        friendEdges[cur.uid]?.remove(targetUid)
        friendEdges[targetUid]?.remove(cur.uid)
        store.update {
            it.copy(
                friendUids = it.friendUids - targetUid,
                friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
            )
        }
        memoryFriendsCache = null
        Result.success(Unit)
    }

    override suspend fun blockUser(targetUid: String): Result<Unit> = mutex.withLock {
        val cur = store.current()
        friendEdges[cur.uid]?.remove(targetUid)
        friendEdges[targetUid]?.remove(cur.uid)
        store.update {
            it.copy(
                blockedUids = it.blockedUids + targetUid,
                friendUids = it.friendUids - targetUid,
                friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
            )
        }
        memoryFriendsCache = null
        Result.success(Unit)
    }

    override suspend fun reportUser(targetUid: String, reason: ReportReason): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        submittedReports.add(Triple(cur.uid, targetUid, reason))
        Result.success(Unit)
    }

    // --- P3: Squads ---

    override suspend fun createSquad(name: String): Result<SquadSummary> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cleanName = when (val vr = NicknameValidator.validateSquadName(name)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withLock Result.failure(
                SocialException(SocialErrorReason.INVALID_SQUAD_NAME, "Invalid squad name")
            )
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        if (cur.squadIds.size >= SocialConfig.SQUADS_PER_USER_MAX) {
            return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Max ${SocialConfig.SQUADS_PER_USER_MAX} squads per user"))
        }
        var code: String? = null
        for (i in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
            val c = CodeUtils.generateSquadCode()
            if (!squadCodeToId.containsKey(c)) {
                code = c
                break
            }
        }
        val finalCode = code ?: return@withLock Result.failure(
            SocialException(SocialErrorReason.NETWORK_ERROR, "Could not allocate squad code")
        )
        val now = nowMs()
        val week = WeekClock.weekId(now)
        val sqId = "sq_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val mePlayer = RawSocialPlayer(
            uid = cur.uid,
            name = cur.nickname,
            avatarOrb = cur.avatarOrb,
            friendCode = cur.friendCode,
            best = cur.best,
            weekId = week,
            weekBest = if (cur.weekId == week) cur.weekBest else 0,
            bestAtMs = cur.bestAtMs
        )
        val sq = FakeSquadData(sqId, cleanName, finalCode, cur.uid, now).apply {
            members[cur.uid] = mePlayer
        }
        squads[sqId] = sq
        squadCodeToId[finalCode] = sqId
        val summary = buildSquadSummary(sq, cur.uid, week, now)
        store.update {
            it.copy(
                squadIds = (it.squadIds + sqId).distinct(),
                squadsCache = (it.squadsCache.filterNot { s -> s.squadId == sqId } + summary),
                hasCompletedSocialAction = true
            )
        }
        Result.success(summary)
    }

    override suspend fun joinSquad(rawCode: String): Result<SquadSummary> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val code = CodeUtils.normalizeSquadCode(rawCode)
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid squad code"))
        val sqId = squadCodeToId[code]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Squad not found for $code"))
        val sq = squads[sqId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Squad not found"))
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        if (!sq.members.containsKey(cur.uid)) {
            if (cur.squadIds.size >= SocialConfig.SQUADS_PER_USER_MAX) {
                return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Max ${SocialConfig.SQUADS_PER_USER_MAX} squads per user"))
            }
            if (sq.members.size >= SocialConfig.SQUAD_MAX) {
                return@withLock Result.failure(SocialException(SocialErrorReason.SQUAD_FULL, "Squad is full (${SocialConfig.SQUAD_MAX})"))
            }
        }
        val now = nowMs()
        val week = WeekClock.weekId(now)
        sq.members[cur.uid] = RawSocialPlayer(
            uid = cur.uid,
            name = cur.nickname,
            avatarOrb = cur.avatarOrb,
            friendCode = cur.friendCode,
            best = cur.best,
            weekId = week,
            weekBest = if (cur.weekId == week) cur.weekBest else 0,
            bestAtMs = cur.bestAtMs
        )
        val summary = buildSquadSummary(sq, cur.uid, week, now)
        store.update {
            it.copy(
                squadIds = (it.squadIds + sqId).distinct(),
                squadsCache = (it.squadsCache.filterNot { s -> s.squadId == sqId } + summary),
                hasCompletedSocialAction = true
            )
        }
        Result.success(summary)
    }

    override suspend fun loadMySquads(forceRefresh: Boolean): Result<List<SquadSummary>> = mutex.withLock {
        val cur = store.current()
        if (simulateNetworkError) {
            return@withLock if (cur.squadsCache.isNotEmpty()) {
                Result.success(cur.squadsCache)
            } else {
                Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
        }
        val now = nowMs()
        val week = WeekClock.weekId(now)
        val list = cur.squadIds.mapNotNull { sqId -> squads[sqId]?.let { buildSquadSummary(it, cur.uid, week, now) } }
        store.update { it.copy(squadsCache = list, squadsCacheUpdatedAtMs = now) }
        Result.success(list)
    }

    override suspend fun loadSquadDetail(
        squadId: String,
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<SquadDetail> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        val sq = squads[squadId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Squad not found"))
        val now = nowMs()
        val detail = SocialLeaderboardSorter.buildSquadDetail(
            squadId = sq.squadId,
            name = sq.name,
            code = sq.code,
            ownerUid = sq.ownerUid,
            memberCount = sq.members.size,
            meUid = cur.uid,
            rawMembers = sq.members.values.toList(),
            metric = metric,
            currentWeekId = WeekClock.weekId(now),
            previousWeekId = WeekClock.previousWeekId(now),
            nowMs = now
        )
        Result.success(detail)
    }

    override suspend fun leaveSquad(squadId: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        squads[squadId]?.members?.remove(cur.uid)
        store.update {
            it.copy(
                squadIds = it.squadIds.filterNot { id -> id == squadId },
                squadsCache = it.squadsCache.filterNot { s -> s.squadId == squadId }
            )
        }
        Result.success(Unit)
    }

    override suspend fun renameSquad(squadId: String, newName: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cleanName = when (val vr = NicknameValidator.validateSquadName(newName)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withLock Result.failure(SocialException(SocialErrorReason.INVALID_SQUAD_NAME, "Invalid squad name"))
        }
        val cur = store.current()
        val sq = squads[squadId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Squad not found"))
        if (sq.ownerUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Only squad owner can rename"))
        }
        sq.name = cleanName
        store.update { st ->
            st.copy(squadsCache = st.squadsCache.map { if (it.squadId == squadId) it.copy(name = cleanName) else it })
        }
        Result.success(Unit)
    }

    override suspend fun removeSquadMember(squadId: String, memberUid: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        val sq = squads[squadId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Squad not found"))
        if (sq.ownerUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Only squad owner can remove members"))
        }
        sq.members.remove(memberUid)
        Result.success(Unit)
    }

    private fun buildSquadSummary(
        sq: FakeSquadData,
        meUid: String,
        weekId: String,
        nowMs: Long
    ): SquadSummary {
        val detail = SocialLeaderboardSorter.buildSquadDetail(
            squadId = sq.squadId,
            name = sq.name,
            code = sq.code,
            ownerUid = sq.ownerUid,
            memberCount = sq.members.size,
            meUid = meUid,
            rawMembers = sq.members.values.toList(),
            metric = LeaderboardMetric.THIS_WEEK,
            currentWeekId = weekId,
            previousWeekId = WeekClock.previousWeekId(nowMs),
            nowMs = nowMs
        )
        val top = detail.members.firstOrNull()
        return SquadSummary(
            squadId = sq.squadId,
            name = sq.name,
            code = sq.code,
            ownerUid = sq.ownerUid,
            memberCount = sq.members.size,
            myRank = detail.myRow?.rank,
            myScore = detail.myRow?.score ?: 0,
            topPlayerName = top?.name,
            topPlayerScore = top?.score,
            weekId = weekId,
            lastWeekWinnerName = detail.lastWeekWinnerName,
            lastWeekWinnerScore = detail.lastWeekWinnerScore,
            cachedAtMs = nowMs
        )
    }

    // --- P4: Challenges ---

    override suspend fun createChallenge(score: Int, toUid: String?): Result<ChallengeRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        if (clamped < SocialConfig.CHALLENGE_MIN_SCORE) {
            return@withLock Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Score must be at least ${SocialConfig.CHALLENGE_MIN_SCORE}"))
        }
        var code = CodeUtils.generateChallengeCode()
        repeat(SocialConfig.CODE_COLLISION_RETRIES) {
            if (!challengeCodeToId.containsKey(code)) return@repeat
            code = CodeUtils.generateChallengeCode()
        }
        val now = nowMs()
        val id = "ch_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val targetPlayer = toUid?.let { usersByUid[it] }
        val record = ChallengeRecord(
            id = id,
            code = code,
            fromUid = cur.uid,
            fromName = cur.nickname,
            fromOrb = cur.avatarOrb,
            targetScore = clamped,
            toUid = toUid,
            toName = targetPlayer?.name,
            toOrb = targetPlayer?.avatarOrb,
            status = ChallengeStatus.OPEN,
            createdAtMs = now,
            expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS,
            attemptsByUid = emptyMap()
        )
        challenges[id] = record
        challengeCodeToId[code] = id
        store.update {
            it.copy(
                challengesCache = listOf(record) + it.challengesCache.filterNot { c -> c.id == id },
                hasCompletedSocialAction = true
            )
        }
        Result.success(record)
    }

    override suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val norm = CodeUtils.normalizeChallengeCode(rawCode)
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid challenge code"))
        val id = challengeCodeToId[norm]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found"))
        val rec = challenges[id]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found"))
        val now = nowMs()
        val effective = if (rec.isExpiredAt(now) && rec.status != ChallengeStatus.DONE) {
            rec.copy(status = ChallengeStatus.EXPIRED).also { challenges[id] = it }
        } else rec
        Result.success(effective)
    }

    override suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val rec = challenges[challengeId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found"))
        val now = nowMs()
        if (rec.isExpiredAt(now)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.EXPIRED, "Challenge expired"))
        }
        if (rec.fromUid == cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.SELF_ACTION, "Cannot accept your own challenge"))
        }
        if (rec.toUid != null && rec.toUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.ALREADY_ADDED, "Challenge already claimed"))
        }
        val updated = rec.copy(
            toUid = cur.uid,
            toName = cur.nickname,
            toOrb = cur.avatarOrb,
            status = ChallengeStatus.ACCEPTED
        )
        challenges[challengeId] = updated
        if (alsoAddFriend && rec.fromUid !in cur.blockedUids) {
            friendEdges.getOrPut(cur.uid) { LinkedHashSet() }.add(rec.fromUid)
            friendEdges.getOrPut(rec.fromUid) { LinkedHashSet() }.add(cur.uid)
        }
        store.update {
            it.copy(
                friendUids = if (alsoAddFriend && rec.fromUid !in it.blockedUids) it.friendUids + rec.fromUid else it.friendUids,
                challengesCache = listOf(updated) + it.challengesCache.filterNot { c -> c.id == challengeId },
                hasCompletedSocialAction = true
            )
        }
        Result.success(updated)
    }

    override suspend fun startChallengeRun(challenge: ChallengeRecord) {
        val cur = store.current()
        val opponentName = if (cur.uid == challenge.fromUid) challenge.toName ?: "Rival" else challenge.fromName
        val opponentOrb = if (cur.uid == challenge.fromUid) challenge.toOrb ?: "orb_classic" else challenge.fromOrb
        _activeChallenge.value = ActiveChallengeRun(
            challengeId = challenge.id,
            code = challenge.code,
            targetScore = challenge.targetScore,
            opponentName = opponentName,
            opponentOrb = opponentOrb,
            attemptsUsedBefore = challenge.attemptsFor(cur.uid).size
        )
    }

    override fun clearActiveChallenge() {
        _activeChallenge.value = null
    }

    override suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> {
        val active = _activeChallenge.value ?: return Result.success(null)
        var newlyUnlockedRivalSlayer = false
        var updatedOutcome: ChallengeAttemptOutcome? = null

        val result = mutex.withLock {
            val cur = store.current()
            val rec = challenges[active.challengeId]
                ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge missing"))
            val now = nowMs()
            val prevAttempts = rec.attemptsFor(cur.uid)
            if (rec.isExpiredAt(now)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.EXPIRED, "Challenge expired"))
            }
            if (prevAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left"))
            }
            val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val nextAttempts = prevAttempts + clamped
            val bestScore = nextAttempts.maxOrNull() ?: clamped
            val won = clamped > rec.targetScore || bestScore > rec.targetScore
            val attemptsLeft = (SocialConfig.CHALLENGE_MAX_ATTEMPTS - nextAttempts.size).coerceAtLeast(0)
            val nextStatus = if (won || attemptsLeft == 0) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED
            val updatedRec = rec.copy(
                status = nextStatus,
                attemptsByUid = rec.attemptsByUid + (cur.uid to nextAttempts)
            )
            challenges[rec.id] = updatedRec
            val firstWinForChallenge = won && (prevAttempts.maxOrNull() ?: -1) <= rec.targetScore
            val newWinsCount = if (firstWinForChallenge) cur.challengeWinsCount + 1 else cur.challengeWinsCount

            store.update {
                it.copy(
                    challengesCache = listOf(updatedRec) + it.challengesCache.filterNot { c -> c.id == updatedRec.id },
                    challengeWinsCount = newWinsCount
                )
            }
            updatedOutcome = ChallengeAttemptOutcome(
                challengeId = updatedRec.id,
                code = updatedRec.code,
                targetScore = updatedRec.targetScore,
                opponentName = active.opponentName,
                scoreAchieved = clamped,
                bestAttemptScore = bestScore,
                won = won,
                attemptsLeft = attemptsLeft,
                expired = false,
                rivalSlayerJustUnlocked = false,
                totalChallengeWins = newWinsCount
            )
            Result.success(updatedOutcome)
        }

        _activeChallenge.value = null
        val outcome = result.getOrNull()
        if (outcome != null) {
            if (outcome.won || outcome.totalChallengeWins >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                newlyUnlockedRivalSlayer = onChallengeWinMilestone?.invoke(outcome.totalChallengeWins) ?: false
            }
            val finalOutcome = outcome.copy(rivalSlayerJustUnlocked = newlyUnlockedRivalSlayer)
            _lastChallengeOutcome.value = finalOutcome
            return Result.success(finalOutcome)
        }
        return result
    }

    override suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = mutex.withLock {
        val cur = store.current()
        if (simulateNetworkError) {
            return@withLock Result.success(cur.challengesCache)
        }
        val now = nowMs()
        val mine = challenges.values
            .filter { it.fromUid == cur.uid || it.toUid == cur.uid }
            .map { if (it.isExpiredAt(now) && it.status != ChallengeStatus.DONE) it.copy(status = ChallengeStatus.EXPIRED) else it }
            .sortedByDescending { it.createdAtMs }
        store.update { it.copy(challengesCache = mine) }
        Result.success(mine)
    }

    override suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> {
        val cur = store.current()
        val myBestAttempt = previous.bestAttemptFor(cur.uid) ?: cur.best
        val higherScore = maxOf(previous.targetScore, myBestAttempt).coerceAtLeast(SocialConfig.CHALLENGE_MIN_SCORE)
        val opponentUid = if (cur.uid == previous.fromUid) previous.toUid else previous.fromUid
        return createChallenge(higherScore, opponentUid)
    }

    override fun clearLastChallengeOutcome() {
        _lastChallengeOutcome.value = null
    }

    override suspend fun bestFriendRival(myBest: Int): RivalPromptInfo? {
        val cached = store.current().friendsCache
        return SocialLeaderboardSorter.pickBestFriendRival(cached, myBest)
    }

    override suspend fun checkAndRecordRankImprovement(newScore: Int): PassedRivalInfo? {
        val cur = store.current()
        if (!cur.hasProfile() || cur.squadIds.isEmpty()) return null
        val prevRanks = cur.lastSquadRanks
        val refreshed = loadMySquads(forceRefresh = true).getOrNull() ?: return null
        val newRanks = refreshed.mapNotNull { sq -> sq.myRank?.let { sq.squadId to it } }.toMap()
        val passed = if (prevRanks.isNotEmpty()) {
            SocialLeaderboardSorter.computePassedSquadRival(prevRanks, refreshed)
        } else null
        store.update { it.copy(lastSquadRanks = newRanks) }
        _lastPassedRival.value = passed
        return passed
    }

    override fun clearPassedRival() {
        _lastPassedRival.value = null
    }
}
