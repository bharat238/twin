package com.example.twin.platform.social

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.BackendStatusInfo
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.countActionableIncomingChallenges
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequest
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestStatus
import com.example.twin.domain.social.FriendRequestsSnapshot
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
 * Enforces the exact same security invariants as `firestore.rules` (owner-only friend edges & blocks,
 * challenge immutability, bounded subcollection attempts, squad memberCount +-1, directory limits)
 * so tests cannot pass where real Firebase would deny the operation.
 */
/**
 * Shared in-memory backend state so multiple [FakeSocialBackend] instances (e.g., two simulated
 * players A and B) can interact through the same virtual Firestore database in unit tests.
 */
class FakeSocialWorld {
    internal val mutex = Mutex()
    internal val usersByUid = LinkedHashMap<String, RawSocialPlayer>()
    internal val friendCodeToUid = LinkedHashMap<String, String>()
    internal val friendEdges = LinkedHashMap<String, MutableSet<String>>()
    internal val blockedEdges = LinkedHashMap<String, MutableSet<String>>()
    internal val friendRequests = LinkedHashMap<String, FriendRequest>()
    internal val squads = LinkedHashMap<String, FakeSquadData>()
    internal val squadCodeToId = LinkedHashMap<String, String>()
    internal val challenges = LinkedHashMap<String, ChallengeRecord>()
    internal val challengeCodeToId = LinkedHashMap<String, String>()
    internal val challengeAttempts = LinkedHashMap<String, LinkedHashMap<String, ChallengeAttemptEntry>>()
    val submittedReports = mutableListOf<Triple<String, String, ReportReason>>()

    internal data class ChallengeAttemptEntry(
        val uid: String,
        val score: Int,
        val atMs: Long
    )

    internal data class FakeSquadData(
        val squadId: String,
        var name: String,
        val code: String,
        val ownerUid: String,
        val createdAtMs: Long,
        var memberCount: Int = 1,
        val members: LinkedHashMap<String, RawSocialPlayer> = LinkedHashMap()
    )
}

class FakeSocialBackend(
    private val store: SocialStore = InMemorySocialStore(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val onChallengeWinMilestone: (suspend (Int) -> Boolean)? = null,
    val world: FakeSocialWorld = FakeSocialWorld()
) : SocialBackend {

    override val isRealBackend: Boolean = false
    override val isAvailable: Boolean = true

    private val _backendStatus = MutableStateFlow(
        BackendStatusInfo(
            backendLabel = "FAKE",
            isRealBackend = false,
            firebaseProjectId = null,
            uidPrefix = null,
            appCheckStatus = "Not active (Fake)",
            lastError = null
        )
    )
    override val backendStatus: StateFlow<BackendStatusInfo> = _backendStatus.asStateFlow()

    private var lastBackendError: String? = null
    private var lastSuccessfulReadAtMs: Long? = null

    private val mutex get() = world.mutex

    private val _profile = MutableStateFlow<SocialProfile?>(null)
    override val profile: StateFlow<SocialProfile?> = _profile.asStateFlow()

    override val localState: Flow<SocialLocalState> = store.state

    private val _pendingInvite = MutableStateFlow<PendingInvite?>(null)
    override val pendingInvite: StateFlow<PendingInvite?> = _pendingInvite.asStateFlow()

    private val _pendingRequestCount = MutableStateFlow(0)
    override val pendingRequestCount: StateFlow<Int> = _pendingRequestCount.asStateFlow()

    private val _pendingRequestPreviewName = MutableStateFlow<String?>(null)
    override val pendingRequestPreviewName: StateFlow<String?> = _pendingRequestPreviewName.asStateFlow()

    private val _outgoingPendingUids = MutableStateFlow<Set<String>>(emptySet())
    override val outgoingPendingUids: StateFlow<Set<String>> = _outgoingPendingUids.asStateFlow()

    private val _incomingChallengeCount = MutableStateFlow(0)
    override val incomingChallengeCount: StateFlow<Int> = _incomingChallengeCount.asStateFlow()

    private val _activeChallenge = MutableStateFlow<ActiveChallengeRun?>(null)
    override val activeChallenge: StateFlow<ActiveChallengeRun?> = _activeChallenge.asStateFlow()

    private val _lastChallengeOutcome = MutableStateFlow<ChallengeAttemptOutcome?>(null)
    override val lastChallengeOutcome: StateFlow<ChallengeAttemptOutcome?> = _lastChallengeOutcome.asStateFlow()

    private val _lastPassedRival = MutableStateFlow<PassedRivalInfo?>(null)
    override val lastPassedRival: StateFlow<PassedRivalInfo?> = _lastPassedRival.asStateFlow()

    // Delegated in-memory directory simulating Firestore collections
    private val usersByUid get() = world.usersByUid
    private val friendCodeToUid get() = world.friendCodeToUid
    private val friendEdges get() = world.friendEdges
    private val blockedEdges get() = world.blockedEdges
    private val friendRequests get() = world.friendRequests
    private val squads get() = world.squads
    private val squadCodeToId get() = world.squadCodeToId
    private val challenges get() = world.challenges
    private val challengeCodeToId get() = world.challengeCodeToId
    private val challengeAttempts get() = world.challengeAttempts
    val submittedReports: MutableList<Triple<String, String, ReportReason>> get() = world.submittedReports

    private var memoryFriendsCache: FriendsLeaderboardSnapshot? = null
    private var lastWriteAtMs: Long = 0L

    // Test hooks & rule-audit log
    var simulateNetworkError: Boolean = false
    var nextCodeOverrideQueue: ArrayDeque<String> = ArrayDeque()
    var forcedCodeCollisionsRemaining: Int = 0
    var enforceRateLimit: Boolean = false
    var friendQueryChunksRecorded: MutableList<List<String>> = mutableListOf()
    val recordedFriendEdgeMutations: MutableList<Pair<String, String>> = mutableListOf() // (actorUid, edgeOwnerUid)

    private fun refreshIncomingChallengeCount(
        challengesList: List<ChallengeRecord>,
        uid: String,
        now: Long = nowMs()
    ) {
        _incomingChallengeCount.value = countActionableIncomingChallenges(challengesList, uid, now)
    }

    // Rule-parity helpers mirroring firestore.rules

    private fun writeOwnFriendEdge(actorUid: String, edgeOwnerUid: String, friendUid: String) {
        recordedFriendEdgeMutations.add(actorUid to edgeOwnerUid)
        if (actorUid != edgeOwnerUid) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF2: cannot write another user's friend edge")
        }
        friendEdges.getOrPut(edgeOwnerUid) { LinkedHashSet() }.add(friendUid)
    }

    private fun deleteOwnFriendEdge(actorUid: String, edgeOwnerUid: String, friendUid: String) {
        recordedFriendEdgeMutations.add(actorUid to edgeOwnerUid)
        if (actorUid != edgeOwnerUid) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF2: cannot delete another user's friend edge")
        }
        friendEdges[edgeOwnerUid]?.remove(friendUid)
    }

    /** Exposed for unit tests verifying firestore.rules parity directly. */
    fun testRuleWriteFriendEdge(actorUid: String, edgeOwnerUid: String, friendUid: String): Result<Unit> =
        runCatching { writeOwnFriendEdge(actorUid, edgeOwnerUid, friendUid) }

    fun testRuleMutateChallengeField(actorUid: String, challengeId: String, newTargetScore: Int): Result<Unit> = runCatching {
        val ch = challenges[challengeId] ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Missing challenge")
        if (ch.targetScore != newTargetScore) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF3: targetScore is immutable")
        }
        if (actorUid != ch.toUid) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF3: unauthorized")
        }
    }

    fun testRuleMutateSquadMemberCount(squadId: String, newCount: Int): Result<Unit> = runCatching {
        val sq = squads[squadId] ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Missing squad")
        val delta = newCount - sq.memberCount
        if (delta != 1 && delta != -1) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF4: memberCount may only change by +-1")
        }
        if (newCount < 0 || newCount > SocialConfig.SQUAD_MAX) {
            throw SocialException(SocialErrorReason.PERMISSION_DENIED, "firestore.rules BF4: memberCount out of bounds")
        }
    }

    private fun updateBackendStatus(
        uid: String? = _profile.value?.uid,
        error: String? = lastBackendError,
        clearError: Boolean = false
    ) {
        if (clearError) lastBackendError = null else if (error != null) lastBackendError = error
        _backendStatus.value = BackendStatusInfo(
            backendLabel = "FAKE",
            isRealBackend = false,
            firebaseProjectId = null,
            uidPrefix = uid?.takeIf { it.isNotBlank() }?.take(8),
            appCheckStatus = "Not active (Fake)",
            lastError = lastBackendError,
            lastSuccessfulReadAtMs = lastSuccessfulReadAtMs
        )
    }

    private fun recordSuccessfulRead(uid: String? = _profile.value?.uid, atMs: Long = nowMs()) {
        lastSuccessfulReadAtMs = atMs
        updateBackendStatus(uid = uid, clearError = true)
    }

    override suspend fun restoreLocalSession() {
        mutex.withLock {
            val cur = store.current()
            val prof = cur.toSocialProfile(isLocalOnly = true)
            _profile.value = prof
            _pendingRequestCount.value = cur.pendingRequestCount
            if (prof != null) {
                if (!usersByUid.containsKey(prof.uid)) {
                    usersByUid[prof.uid] = RawSocialPlayer(
                        uid = prof.uid,
                        name = prof.name,
                        avatarOrb = prof.avatarOrb,
                        friendCode = prof.friendCode,
                        best = prof.best,
                        weekId = prof.weekId,
                        weekBest = prof.weekBest,
                        bestAtMs = prof.bestAtMs,
                        bestDurationMs = prof.bestDurationMs
                    )
                    friendCodeToUid[prof.friendCode] = prof.uid
                    friendEdges.getOrPut(prof.uid) { LinkedHashSet() }.addAll(cur.friendUids)
                }
                val remoteBlocked = blockedEdges[prof.uid].orEmpty()
                if (remoteBlocked.isNotEmpty()) {
                    store.update {
                        val merged = it.blockedUids + remoteBlocked
                        it.copy(
                            blockedUids = merged,
                            friendUids = it.friendUids - remoteBlocked,
                            friendsCache = it.friendsCache.filterNot { f -> f.uid in remoteBlocked }
                        )
                    }
                }
            }
            if (cur.pendingInviteRaw.isNotBlank()) {
                _pendingInvite.value = CodeUtils.parseInviteFromInput(cur.pendingInviteRaw)
            }
            refreshIncomingChallengeCount(cur.challengesCache, cur.uid, nowMs())
            updateBackendStatus(uid = prof?.uid ?: cur.uid)
        }
    }

    override suspend fun ensureSignedIn(): Result<String> = mutex.withLock {
        if (simulateNetworkError) {
            updateBackendStatus(error = "Offline")
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val existing = store.current().uid
        if (existing.isNotBlank()) {
            updateBackendStatus(uid = existing, clearError = true)
            return@withLock Result.success(existing)
        }
        val uid = "fake_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        store.update { it.copy(uid = uid) }
        updateBackendStatus(uid = uid, clearError = true)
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
        updateBackendStatus(uid = uid, clearError = true)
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

    override suspend fun submitBest(score: Int, lifetimeRuns: Int?, durationMs: Long): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (!cur.hasProfile()) return@withLock Result.success(Unit)
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val cleanDur = durationMs.coerceAtLeast(0L)
        val now = nowMs()
        if (simulateNetworkError || (enforceRateLimit && now - lastWriteAtMs < SocialConfig.WRITE_COOLDOWN_MS)) {
            store.update { st ->
                val nextScore = maxOf(st.pendingBestScore, clamped)
                val nextDur = when {
                    clamped > st.pendingBestScore -> cleanDur
                    clamped == st.pendingBestScore && cleanDur > 0L &&
                        (st.pendingBestDurationMs == 0L || cleanDur < st.pendingBestDurationMs) -> cleanDur
                    else -> st.pendingBestDurationMs
                }
                st.copy(pendingBestScore = nextScore, pendingBestDurationMs = nextDur)
            }
            val reason = if (simulateNetworkError) SocialErrorReason.NETWORK_ERROR else SocialErrorReason.RATE_LIMITED
            val msg = if (simulateNetworkError) "Offline" else "Queued offline"
            updateBackendStatus(uid = cur.uid, error = msg)
            return@withLock Result.failure(SocialException(reason, "Queued offline"))
        }
        lastWriteAtMs = now
        val week = WeekClock.weekId(now)
        val nextBest = maxOf(cur.best, clamped)
        val nextWeekBest = if (cur.weekId == week) maxOf(cur.weekBest, clamped) else clamped
        val nextRuns = lifetimeRuns ?: (cur.lifetimeRuns + 1)
        val improvedBest = clamped > cur.best
        val tiedBestFaster = clamped == cur.best && clamped > 0 && cleanDur > 0L &&
            (cur.bestDurationMs == 0L || cleanDur < cur.bestDurationMs)
        val nextBestAt = if (improvedBest || cur.bestAtMs == 0L) now else cur.bestAtMs
        val nextBestDurationMs = when {
            improvedBest -> cleanDur
            tiedBestFaster -> cleanDur
            else -> cur.bestDurationMs
        }

        val updatedPlayer = RawSocialPlayer(
            uid = cur.uid,
            name = cur.nickname,
            avatarOrb = cur.avatarOrb,
            friendCode = cur.friendCode,
            best = nextBest,
            weekId = week,
            weekBest = nextWeekBest,
            bestAtMs = nextBestAt,
            bestDurationMs = nextBestDurationMs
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
                bestDurationMs = nextBestDurationMs,
                pendingBestScore = 0,
                pendingBestDurationMs = 0L
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        memoryFriendsCache = null
        updateBackendStatus(uid = cur.uid, clearError = true)
        Result.success(Unit)
    }

    override suspend fun flushPendingBest(): Result<Unit> {
        val cur = store.current()
        val pending = cur.pendingBestScore
        if (pending <= 0) return Result.success(Unit)
        return submitBest(pending, durationMs = cur.pendingBestDurationMs)
    }

    override suspend fun deleteProfile(): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (cur.uid.isNotBlank()) {
            usersByUid.remove(cur.uid)
            friendCodeToUid.remove(cur.friendCode)
            // Owner-only deletes (BF1/BF2): never mutate other users' friendEdges here!
            friendEdges.remove(cur.uid)
            blockedEdges.remove(cur.uid)
            val toDeleteReqs = friendRequests.entries
                .filter { it.value.fromUid == cur.uid }
                .map { it.key }
            toDeleteReqs.forEach { friendRequests.remove(it) }
            cur.squadIds.forEach { sqId ->
                squads[sqId]?.let { sq ->
                    if (sq.members.remove(cur.uid) != null) {
                        sq.memberCount = (sq.memberCount - 1).coerceAtLeast(0)
                    }
                }
            }
        }
        memoryFriendsCache = null
        _profile.value = null
        _pendingInvite.value = null
        _activeChallenge.value = null
        _pendingRequestCount.value = 0
        _pendingRequestPreviewName.value = null
        _outgoingPendingUids.value = emptySet()
        _incomingChallengeCount.value = 0
        store.clearIdentityAndCaches()
        updateBackendStatus(uid = null, clearError = true)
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

    // --- P2: Friends (Consent Flow) ---

    fun seedTestPlayer(player: RawSocialPlayer) {
        usersByUid[player.uid] = player
        friendCodeToUid[player.friendCode] = player.uid
    }

    /** Seeds a deleted/missing player cleanly for testing stale-user edge cleanup. */
    fun removeTestPlayer(uid: String) {
        val existing = usersByUid.remove(uid)
        if (existing != null) friendCodeToUid.remove(existing.friendCode)
    }

    /** Simulates a remote player creating a profile, request, or accepting a request (another phone!). */
    fun seedIncomingFriendRequest(
        fromUid: String,
        source: FriendRequestSource = FriendRequestSource.CODE,
        createdAtMs: Long = nowMs()
    ) {
        val meUid = _profile.value?.uid ?: return
        val from = usersByUid[fromUid] ?: return
        val reqId = "${fromUid}_$meUid"
        friendRequests[reqId] = FriendRequest(
            id = reqId,
            fromUid = fromUid,
            toUid = meUid,
            fromName = from.name,
            fromOrb = from.avatarOrb,
            fromBest = from.best,
            source = source,
            createdAtMs = createdAtMs,
            status = FriendRequestStatus.PENDING
        )
        refreshPendingIndicatorsSync(meUid)
    }

    fun seedRemoteAcceptRequest(targetUid: String) {
        val meUid = _profile.value?.uid ?: return
        val reqId = "${meUid}_$targetUid"
        val existing = friendRequests[reqId] ?: return
        friendEdges.getOrPut(targetUid) { LinkedHashSet() }.add(meUid)
        friendRequests[reqId] = existing.copy(status = FriendRequestStatus.ACCEPTED)
    }

    fun seedRemoteDeclineRequest(targetUid: String) {
        val meUid = _profile.value?.uid ?: return
        val reqId = "${meUid}_$targetUid"
        val existing = friendRequests[reqId] ?: return
        friendRequests[reqId] = existing.copy(status = FriendRequestStatus.DECLINED)
    }

    /** Directly seeds an existing mutual friendship on both sides (legacy setup helper in tests). */
    fun seedMutualFriendship(uidA: String, uidB: String) {
        friendEdges.getOrPut(uidA) { LinkedHashSet() }.add(uidB)
        friendEdges.getOrPut(uidB) { LinkedHashSet() }.add(uidA)
        refreshPendingIndicatorsSync(uidA)
    }

    fun getAllFriendRequests(): List<FriendRequest> = friendRequests.values.toList()
    fun getFriendEdgesFor(uid: String): Set<String> = friendEdges[uid].orEmpty().toSet()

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
            sq.memberCount = sq.members.size
        }
    }

    fun seedChallenge(record: ChallengeRecord) {
        challenges[record.id] = record
        challengeCodeToId[record.code] = record.id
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
        recordSuccessfulRead(cur.uid)
        Result.success(
            FriendLookupResult(
                uid = player.uid,
                name = player.name,
                avatarOrb = player.avatarOrb,
                friendCode = player.friendCode,
                best = player.best,
                weekBest = player.weekBest,
                weekId = player.weekId,
                bestDurationMs = player.bestDurationMs
            )
        )
    }

    override suspend fun sendFriendRequest(
        targetUid: String,
        source: FriendRequestSource
    ): Result<Unit> = mutex.withLock {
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
        if (targetUid in cur.friendUids || targetUid in friendEdges[cur.uid].orEmpty()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.ALREADY_ADDED, "You are already friends"))
        }
        if (!usersByUid.containsKey(targetUid)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "That player is gone"))
        }
        val myFriends = friendEdges.getOrPut(cur.uid) { LinkedHashSet() }
        if (myFriends.size >= SocialConfig.FRIENDS_MAX || cur.friendUids.size >= SocialConfig.FRIENDS_MAX) {
            return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Friend list full"))
        }

        val now = nowMs()
        // Crossing incoming request auto-accept: targetUid_uid PENDING -> cur.uid accepts
        val reverseReqId = "${targetUid}_${cur.uid}"
        val reverseReq = friendRequests[reverseReqId]
        if (reverseReq != null && reverseReq.status == FriendRequestStatus.PENDING) {
            writeOwnFriendEdge(cur.uid, cur.uid, targetUid)
            friendRequests[reverseReqId] = reverseReq.copy(status = FriendRequestStatus.ACCEPTED)
            store.update {
                it.copy(
                    friendUids = it.friendUids + targetUid,
                    hasCompletedSocialAction = true
                )
            }
            memoryFriendsCache = null
            refreshPendingIndicatorsSync(cur.uid)
            return@withLock Result.success(Unit)
        }

        // Check deterministic outgoing request uid_targetUid
        val reqId = "${cur.uid}_$targetUid"
        val existing = friendRequests[reqId]
        if (existing != null) {
            when (existing.status) {
                FriendRequestStatus.PENDING -> {
                    _outgoingPendingUids.value = _outgoingPendingUids.value + targetUid
                    return@withLock Result.failure(
                        SocialException(SocialErrorReason.ALREADY_REQUESTED, "Request pending")
                    )
                }
                FriendRequestStatus.ACCEPTED -> {
                    writeOwnFriendEdge(cur.uid, cur.uid, targetUid)
                    friendRequests.remove(reqId)
                    store.update {
                        it.copy(
                            friendUids = it.friendUids + targetUid,
                            hasCompletedSocialAction = true
                        )
                    }
                    memoryFriendsCache = null
                    return@withLock Result.success(Unit)
                }
                FriendRequestStatus.DECLINED -> {
                    if (now - existing.createdAtMs < SocialConfig.FRIEND_REQUEST_DECLINE_COOLDOWN_MS) {
                        return@withLock Result.failure(
                            SocialException(
                                SocialErrorReason.RATE_LIMITED,
                                "Please wait 24 hours before requesting again"
                            )
                        )
                    }
                    friendRequests.remove(reqId)
                }
            }
        }

        friendRequests[reqId] = FriendRequest(
            id = reqId,
            fromUid = cur.uid,
            toUid = targetUid,
            fromName = cur.nickname,
            fromOrb = cur.avatarOrb,
            fromBest = cur.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
            source = source,
            createdAtMs = now,
            status = FriendRequestStatus.PENDING
        )
        _outgoingPendingUids.value = _outgoingPendingUids.value + targetUid
        store.update { it.copy(hasCompletedSocialAction = true) }
        Result.success(Unit)
    }

    override suspend fun loadFriendRequests(forceRefresh: Boolean): Result<FriendRequestsSnapshot> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            val empty = FriendRequestsSnapshot(emptyList(), emptySet())
            _pendingRequestCount.value = 0
            _pendingRequestPreviewName.value = null
            _outgoingPendingUids.value = emptySet()
            return@withLock Result.success(empty)
        }

        val uid = cur.uid
        val remoteBlocked = blockedEdges[uid].orEmpty()
        val blocked = cur.blockedUids + remoteBlocked
        var currentFriends = (cur.friendUids + friendEdges[uid].orEmpty()) - blocked
        var finalizedCount = 0
        var capBlockedCount = 0
        val outgoingPending = LinkedHashSet<String>()

        val outgoing = friendRequests.values.filter { it.fromUid == uid }.toList()
        outgoing.forEach { req ->
            when (req.status) {
                FriendRequestStatus.PENDING -> outgoingPending.add(req.toUid)
                FriendRequestStatus.ACCEPTED -> {
                    if (req.toUid in blocked || req.toUid in currentFriends) {
                        friendRequests.remove(req.id)
                    } else if (currentFriends.size < SocialConfig.FRIENDS_MAX) {
                        writeOwnFriendEdge(uid, uid, req.toUid)
                        friendRequests.remove(req.id)
                        currentFriends = currentFriends + req.toUid
                        finalizedCount++
                    } else {
                        capBlockedCount++
                    }
                }
                FriendRequestStatus.DECLINED -> Unit
            }
        }

        val incomingPending = friendRequests.values
            .filter { req ->
                req.toUid == uid &&
                    req.status == FriendRequestStatus.PENDING &&
                    req.fromUid !in blocked &&
                    req.fromUid !in currentFriends
            }
            .sortedByDescending { it.createdAtMs }

        if (finalizedCount > 0) memoryFriendsCache = null
        _pendingRequestCount.value = incomingPending.size
        _pendingRequestPreviewName.value = incomingPending.firstOrNull()?.fromName
        _outgoingPendingUids.value = outgoingPending
        store.update {
            it.copy(
                blockedUids = blocked,
                friendUids = currentFriends,
                pendingRequestCount = incomingPending.size
            )
        }

        recordSuccessfulRead(uid, nowMs())
        Result.success(
            FriendRequestsSnapshot(
                incoming = incomingPending,
                outgoingPendingUids = outgoingPending,
                finalizedCount = finalizedCount,
                capBlockedCount = capBlockedCount
            )
        )
    }

    override suspend fun respondToFriendRequest(
        requestId: String,
        accept: Boolean,
        block: Boolean
    ): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val req = friendRequests[requestId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Request no longer exists"))
        if (req.toUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Not authorized"))
        }

        when {
            block -> {
                blockedEdges.getOrPut(cur.uid) { LinkedHashSet() }.add(req.fromUid)
                deleteOwnFriendEdge(cur.uid, cur.uid, req.fromUid)
                friendRequests.remove(requestId)
                store.update {
                    it.copy(
                        blockedUids = it.blockedUids + req.fromUid,
                        friendUids = it.friendUids - req.fromUid,
                        friendsCache = it.friendsCache.filterNot { f -> f.uid == req.fromUid }
                    )
                }
                memoryFriendsCache = null
            }
            accept -> {
                val curFriends = cur.friendUids + friendEdges[cur.uid].orEmpty()
                if (req.fromUid !in curFriends && curFriends.size >= SocialConfig.FRIENDS_MAX) {
                    return@withLock Result.failure(
                        SocialException(SocialErrorReason.CAP_REACHED, "Friend list full")
                    )
                }
                if (!usersByUid.containsKey(req.fromUid)) {
                    friendRequests.remove(requestId)
                    refreshPendingIndicatorsSync(cur.uid)
                    return@withLock Result.failure(
                        SocialException(SocialErrorReason.NOT_FOUND, "That player is gone")
                    )
                }
                writeOwnFriendEdge(cur.uid, cur.uid, req.fromUid)
                friendRequests[requestId] = req.copy(status = FriendRequestStatus.ACCEPTED)
                store.update {
                    it.copy(
                        friendUids = it.friendUids + req.fromUid,
                        hasCompletedSocialAction = true
                    )
                }
                memoryFriendsCache = null
            }
            else -> {
                friendRequests[requestId] = req.copy(status = FriendRequestStatus.DECLINED)
            }
        }
        refreshPendingIndicatorsSync(cur.uid)
        store.update { it.copy(pendingRequestCount = _pendingRequestCount.value) }
        Result.success(Unit)
    }

    private fun refreshPendingIndicatorsSync(uid: String) {
        val blocked = blockedEdges[uid].orEmpty()
        val myFriends = friendEdges[uid].orEmpty()
        val incoming = friendRequests.values
            .filter {
                it.toUid == uid &&
                    it.status == FriendRequestStatus.PENDING &&
                    it.fromUid !in blocked &&
                    it.fromUid !in myFriends
            }
            .sortedByDescending { it.createdAtMs }
        _pendingRequestCount.value = incoming.size
        _pendingRequestPreviewName.value = incoming.firstOrNull()?.fromName
        _outgoingPendingUids.value = friendRequests.values
            .filter { it.fromUid == uid && it.status == FriendRequestStatus.PENDING }
            .map { it.toUid }
            .toSet()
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
        val blocked = cur.blockedUids + blockedEdges[cur.uid].orEmpty()
        val allFriendIds = (cur.friendUids + friendEdges[cur.uid].orEmpty())
            .filter { it !in blocked && it != cur.uid }
            .distinct()
        val uidsToFetch = (listOf(cur.uid) + allFriendIds).distinct()
        val chunks = SocialLeaderboardSorter.chunkUids(uidsToFetch)
        friendQueryChunksRecorded = chunks.toMutableList()
        val fetched = chunks.flatMap { chunk -> chunk.mapNotNull { usersByUid[it] } }
        val presentUids = fetched.map { it.uid }.toSet()
        val missingIds = allFriendIds.filter { it !in presentUids }.toSet()
        missingIds.forEach { missing ->
            deleteOwnFriendEdge(cur.uid, cur.uid, missing)
        }
        val liveFriends = allFriendIds.filterNot { it in missingIds }.toSet()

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
                blockedUids = blocked,
                friendUids = liveFriends,
                friendsCache = entries,
                friendsCacheMetric = metric,
                friendsCacheUpdatedAtMs = now
            )
        }
        recordSuccessfulRead(cur.uid, now)
        Result.success(snap)
    }

    override suspend fun removeFriend(targetUid: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        deleteOwnFriendEdge(cur.uid, cur.uid, targetUid)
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
        if (cur.uid.isNotBlank()) {
            blockedEdges.getOrPut(cur.uid) { LinkedHashSet() }.add(targetUid)
            deleteOwnFriendEdge(cur.uid, cur.uid, targetUid)
            friendRequests.remove("${targetUid}_${cur.uid}")
            friendRequests.remove("${cur.uid}_$targetUid")
            refreshPendingIndicatorsSync(cur.uid)
        }
        store.update {
            it.copy(
                blockedUids = it.blockedUids + targetUid,
                friendUids = it.friendUids - targetUid,
                friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid },
                pendingRequestCount = _pendingRequestCount.value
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
            bestAtMs = cur.bestAtMs,
            bestDurationMs = cur.bestDurationMs
        )
        val sq = FakeSocialWorld.FakeSquadData(sqId, cleanName, finalCode, cur.uid, now, memberCount = 1).apply {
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
        val alreadyMember = sq.members.containsKey(cur.uid)
        if (!alreadyMember) {
            if (cur.squadIds.size >= SocialConfig.SQUADS_PER_USER_MAX) {
                return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Max ${SocialConfig.SQUADS_PER_USER_MAX} squads per user"))
            }
            if (sq.members.size >= SocialConfig.SQUAD_MAX || sq.memberCount >= SocialConfig.SQUAD_MAX) {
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
            bestAtMs = cur.bestAtMs,
            bestDurationMs = cur.bestDurationMs
        )
        if (!alreadyMember) sq.memberCount += 1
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
        recordSuccessfulRead(cur.uid, now)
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
        val blocked = cur.blockedUids + blockedEdges[cur.uid].orEmpty()
        val visibleMembers = sq.members.values.filter { it.uid !in blocked }
        val detail = SocialLeaderboardSorter.buildSquadDetail(
            squadId = sq.squadId,
            name = sq.name,
            code = sq.code,
            ownerUid = sq.ownerUid,
            memberCount = sq.memberCount,
            meUid = cur.uid,
            rawMembers = visibleMembers,
            metric = metric,
            currentWeekId = WeekClock.weekId(now),
            previousWeekId = WeekClock.previousWeekId(now),
            nowMs = now
        )
        recordSuccessfulRead(cur.uid, now)
        Result.success(detail)
    }

    override suspend fun leaveSquad(squadId: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        squads[squadId]?.let { sq ->
            if (sq.members.remove(cur.uid) != null) {
                sq.memberCount = (sq.memberCount - 1).coerceAtLeast(0)
            }
        }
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
        if (sq.members.remove(memberUid) != null) {
            sq.memberCount = (sq.memberCount - 1).coerceAtLeast(0)
        }
        Result.success(Unit)
    }

    private fun buildSquadSummary(
        sq: FakeSocialWorld.FakeSquadData,
        meUid: String,
        weekId: String,
        nowMs: Long
    ): SquadSummary {
        val detail = SocialLeaderboardSorter.buildSquadDetail(
            squadId = sq.squadId,
            name = sq.name,
            code = sq.code,
            ownerUid = sq.ownerUid,
            memberCount = sq.memberCount,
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
            memberCount = sq.memberCount,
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

    // --- P4 / v7 Challenges ---

    override suspend fun createOrReuseChallenge(score: Int): Result<ChallengeRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        if (clamped < SocialConfig.CHALLENGE_MIN_SCORE) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.INVALID_CODE, "Score must be at least ${SocialConfig.CHALLENGE_MIN_SCORE}")
            )
        }
        val now = nowMs()
        val reusable = cur.challengesCache.firstOrNull { ch ->
            val live = challenges[ch.id] ?: ch
            live.fromUid == cur.uid &&
                live.toUid == null &&
                live.status == ChallengeStatus.OPEN &&
                live.targetScore == clamped &&
                !live.isExpiredAt(now)
        }?.let { challenges[it.id] ?: it }
        if (reusable != null) {
            return@withLock Result.success(reusable)
        }

        val recentCreates = cur.challengeCreateTimestampsMs.filter { now - it < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS }
        if (recentCreates.size >= SocialConfig.CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.RATE_LIMITED, "Too many challenges. Try again later")
            )
        }
        createChallengeLocked(cur, clamped, now, toUid = null)
    }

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
        val now = nowMs()
        val targetUid = toUid?.takeIf { it.isNotBlank() }
        if (targetUid != null) {
            if (targetUid == cur.uid) {
                return@withLock Result.failure(SocialException(SocialErrorReason.SELF_ACTION, "Cannot challenge yourself"))
            }
            if (targetUid in cur.blockedUids || targetUid in blockedEdges[cur.uid].orEmpty()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "User is blocked"))
            }
            if (targetUid !in friendEdges[cur.uid].orEmpty()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.FRIEND_REQUIRED, "Add as friend first or share a link"))
            }
            // Mirror firestore.rules BF6: receiver must also list sender in their friends list
            if (cur.uid !in friendEdges[targetUid].orEmpty()) {
                return@withLock Result.failure(
                    SocialException(
                        SocialErrorReason.FRIEND_REQUIRED,
                        "Friend hasn't added you yet — share a challenge link instead"
                    )
                )
            }
        }
        val recentCreates = cur.challengeCreateTimestampsMs.filter { now - it < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS }
        if (recentCreates.size >= SocialConfig.CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.RATE_LIMITED, "Too many challenges. Try again later")
            )
        }
        createChallengeLocked(cur, clamped, now, toUid = targetUid)
    }

    private suspend fun createChallengeLocked(
        cur: SocialLocalState,
        clampedScore: Int,
        now: Long,
        toUid: String?
    ): Result<ChallengeRecord> {
        var code = CodeUtils.generateChallengeCode()
        repeat(SocialConfig.CODE_COLLISION_RETRIES) {
            if (!challengeCodeToId.containsKey(code)) return@repeat
            code = CodeUtils.generateChallengeCode()
        }
        val id = "ch_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val record = ChallengeRecord(
            id = id,
            code = code,
            fromUid = cur.uid,
            fromName = cur.nickname,
            fromOrb = cur.avatarOrb,
            targetScore = clampedScore,
            toUid = toUid,
            toName = null,
            toOrb = null,
            status = ChallengeStatus.OPEN,
            createdAtMs = now,
            expiresAtMs = now + SocialConfig.CHALLENGE_TTL_MS,
            attemptsByUid = emptyMap(),
            attemptTimestampsByUid = emptyMap()
        )
        challenges[id] = record
        challengeCodeToId[code] = id
        challengeAttempts[id] = LinkedHashMap()
        store.update {
            val pruned = it.challengeCreateTimestampsMs
                .filter { ts -> now - ts < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS } + now
            it.copy(
                challengesCache = listOf(record) + it.challengesCache.filterNot { c -> c.id == id },
                challengeCreateTimestampsMs = pruned,
                hasCompletedSocialAction = true
            )
        }
        return Result.success(record)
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
        recordSuccessfulRead(store.current().uid, now)
        Result.success(materializeWithAttempts(rec, now))
    }

    override suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> {
        val claimed = mutex.withLock {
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
            val full = materializeWithAttempts(updated, now)
            val updatedCache = listOf(full) + cur.challengesCache.filterNot { c -> c.id == challengeId }
            store.update {
                it.copy(
                    challengesCache = listOf(full) + it.challengesCache.filterNot { c -> c.id == challengeId },
                    hasCompletedSocialAction = true
                )
            }
            refreshIncomingChallengeCount(updatedCache, cur.uid, now)
            Result.success(full)
        }
        val accepted = claimed.getOrElse { return Result.failure(it) }

        // Consent flow: claim succeeds first; then send friend request (NO direct friend edge write!)
        val cur = store.current()
        if (alsoAddFriend && accepted.fromUid !in cur.blockedUids && accepted.fromUid !in cur.friendUids) {
            runCatching { sendFriendRequest(accepted.fromUid, FriendRequestSource.CHALLENGE) }
        }
        return Result.success(accepted)
    }

    override suspend fun startChallengeRun(challenge: ChallengeRecord) {
        val cur = store.current()
        val isCreator = cur.uid == challenge.fromUid
        val opponentUid = if (isCreator) challenge.toUid else challenge.fromUid
        val opponentName = if (isCreator) challenge.toName ?: "Rival" else challenge.fromName
        val opponentOrb = if (isCreator) challenge.toOrb ?: "orb_classic" else challenge.fromOrb
        _activeChallenge.value = ActiveChallengeRun(
            challengeId = challenge.id,
            code = challenge.code,
            targetScore = challenge.targetScore,
            opponentName = opponentName,
            opponentOrb = opponentOrb,
            attemptsUsedBefore = challenge.attemptsFor(cur.uid).size,
            opponentUid = opponentUid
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
            val rawRec = challenges[active.challengeId]
                ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge missing"))
            val now = nowMs()
            val rec = materializeWithAttempts(rawRec, now)
            if (rec.isExpiredAt(now)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.EXPIRED, "Challenge expired"))
            }
            if (!rec.isParticipant(cur.uid)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Not a participant"))
            }
            val prevAttempts = rec.attemptsFor(cur.uid)
            if (prevAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left"))
            }
            val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val n = prevAttempts.size + 1
            val attemptDocId = "${cur.uid}_$n"
            val attemptsMap = challengeAttempts.getOrPut(rec.id) { LinkedHashMap() }
            if (attemptsMap.containsKey(attemptDocId)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Attempt doc immutable"))
            }
            attemptsMap[attemptDocId] = FakeSocialWorld.ChallengeAttemptEntry(uid = cur.uid, score = clamped, atMs = now)

            val receiverUpdated = if (cur.uid == rawRec.toUid) {
                rawRec.copy(
                    toName = cur.nickname,
                    toOrb = cur.avatarOrb,
                    status = ChallengeStatus.ACCEPTED
                )
            } else rawRec
            val updatedRec = materializeWithAttempts(receiverUpdated, now)
            challenges[rawRec.id] = updatedRec

            val nextAttempts = updatedRec.attemptsFor(cur.uid)
            val bestScore = nextAttempts.maxOrNull() ?: clamped
            val won = clamped > rec.targetScore || bestScore > rec.targetScore
            val attemptsLeft = (SocialConfig.CHALLENGE_MAX_ATTEMPTS - nextAttempts.size).coerceAtLeast(0)
            val firstWinForChallenge = won && (prevAttempts.maxOrNull() ?: -1) <= rec.targetScore
            val newWinsCount = if (firstWinForChallenge) cur.challengeWinsCount + 1 else cur.challengeWinsCount

            val nextCache = listOf(updatedRec) + cur.challengesCache.filterNot { c -> c.id == updatedRec.id }
            store.update {
                it.copy(
                    challengesCache = listOf(updatedRec) + it.challengesCache.filterNot { c -> c.id == updatedRec.id },
                    challengeWinsCount = newWinsCount
                )
            }
            refreshIncomingChallengeCount(nextCache, cur.uid, now)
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
                totalChallengeWins = newWinsCount,
                opponentUid = active.opponentUid ?: if (cur.uid == rec.fromUid) rec.toUid else rec.fromUid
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

    private fun materializeWithAttempts(rec: ChallengeRecord, now: Long): ChallengeRecord {
        val entries = challengeAttempts[rec.id].orEmpty().values
        val subMap: Map<String, List<Int>>
        val timeMap: Map<String, List<Long>>
        if (entries.isEmpty()) {
            subMap = rec.attemptsByUid
            timeMap = rec.attemptTimestampsByUid
        } else {
            val grouped = entries.groupBy { it.uid }.mapValues { (_, list) -> list.sortedBy { it.atMs } }
            subMap = grouped.mapValues { (_, list) -> list.map { it.score } }
            timeMap = grouped.mapValues { (_, list) -> list.map { it.atMs } }
        }
        val toUid = rec.toUid
        val receiverAttempts = if (toUid != null) subMap[toUid].orEmpty() else emptyList()
        val receiverDone = receiverAttempts.any { it > rec.targetScore } ||
            receiverAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS
        val status = when {
            rec.status == ChallengeStatus.DONE || receiverDone -> ChallengeStatus.DONE
            now >= rec.expiresAtMs || rec.status == ChallengeStatus.EXPIRED -> ChallengeStatus.EXPIRED
            toUid != null && (rec.status == ChallengeStatus.ACCEPTED || receiverAttempts.isNotEmpty()) -> ChallengeStatus.ACCEPTED
            else -> rec.status
        }
        return rec.copy(
            attemptsByUid = subMap,
            attemptTimestampsByUid = timeMap,
            status = status
        )
    }

    override suspend fun loadIncomingChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = mutex.withLock {
        val cur = store.current()
        if (simulateNetworkError) {
            val cachedIncoming = cur.challengesCache.filter { it.toUid == cur.uid && it.fromUid != cur.uid }
            refreshIncomingChallengeCount(cur.challengesCache, cur.uid, nowMs())
            return@withLock Result.success(cachedIncoming)
        }
        val now = nowMs()
        val incoming = challenges.values
            .filter { it.toUid == cur.uid && it.fromUid != cur.uid }
            .map { materializeWithAttempts(it, now) }
            .sortedByDescending { it.createdAtMs }
        val incomingIds = incoming.map { it.id }.toSet()
        var mergedCache: List<ChallengeRecord> = incoming
        store.update { state ->
            val keptSent = state.challengesCache.filter { c ->
                c.id !in incomingIds && !(c.toUid == cur.uid && c.fromUid != cur.uid)
            }
            mergedCache = (incoming + keptSent).sortedByDescending { it.createdAtMs }
            state.copy(challengesCache = mergedCache)
        }
        refreshIncomingChallengeCount(mergedCache, cur.uid, now)
        recordSuccessfulRead(cur.uid, now)
        Result.success(incoming)
    }

    override suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = mutex.withLock {
        val cur = store.current()
        if (simulateNetworkError) {
            refreshIncomingChallengeCount(cur.challengesCache, cur.uid, nowMs())
            return@withLock Result.success(cur.challengesCache)
        }
        val now = nowMs()
        val mine = challenges.values
            .filter { it.fromUid == cur.uid || it.toUid == cur.uid }
            .map { materializeWithAttempts(it, now) }
            .sortedByDescending { it.createdAtMs }
        store.update { it.copy(challengesCache = mine) }
        refreshIncomingChallengeCount(mine, cur.uid, now)
        recordSuccessfulRead(cur.uid, now)
        Result.success(mine)
    }

    override suspend fun deleteChallenge(challengeId: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val existing = challenges[challengeId]
        if (existing != null) {
            if (existing.fromUid != cur.uid) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Only creator can delete challenge"))
            }
            challenges.remove(challengeId)
            challengeCodeToId.remove(existing.code)
            challengeAttempts.remove(challengeId)
        }
        var nextCache: List<ChallengeRecord> = emptyList()
        store.update { state ->
            nextCache = state.challengesCache.filterNot { it.id == challengeId }
            state.copy(challengesCache = nextCache)
        }
        refreshIncomingChallengeCount(nextCache, cur.uid, nowMs())
        Result.success(Unit)
    }

    override suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> {
        val cur = store.current()
        val myBestAttempt = previous.bestAttemptFor(cur.uid) ?: cur.best
        val higherScore = maxOf(previous.targetScore, myBestAttempt).coerceAtLeast(SocialConfig.CHALLENGE_MIN_SCORE)
        val rawOpponentUid = if (cur.uid == previous.fromUid) previous.toUid else previous.fromUid
        val targetUid = rawOpponentUid?.takeIf { it in cur.friendUids && it !in cur.blockedUids }
        return createChallenge(higherScore, targetUid)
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
