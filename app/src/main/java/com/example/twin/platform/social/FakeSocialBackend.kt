package com.example.twin.platform.social

import com.example.twin.data.prefs.InMemorySocialStore
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.anticheat.ScorePlausibility
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.repo.CloudWalletSnapshot
import com.example.twin.domain.repo.WALLET_COINS_MAX
import com.example.twin.domain.repo.WALLET_MAX_APPLIED_DEVICES
import com.example.twin.domain.repo.WALLET_MAX_SKINS
import com.example.twin.domain.repo.WALLET_SKIN_ID_MAX_LEN
import com.example.twin.domain.repo.WalletSyncBridge
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.BackendSelfTestStatus
import com.example.twin.domain.social.BackendSelfTestStep
import com.example.twin.domain.social.BackendStatusInfo
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.countActionableIncomingChallenges
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequest
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestStatus
import com.example.twin.domain.social.FriendRequestsSnapshot
import com.example.twin.domain.social.FriendsLeaderboardSnapshot
import com.example.twin.domain.social.GiftRecord
import com.example.twin.domain.social.GiftStatus
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.UtcDayClock
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PassedRivalInfo
import com.example.twin.domain.social.PendingInvite
import com.example.twin.domain.social.PlayerPublicProfile
import com.example.twin.domain.social.PlayerSearchResult
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import com.example.twin.domain.social.WorldScope
import com.example.twin.platform.notifications.TwinNotificationHelper
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    internal val googleTokenToUid = LinkedHashMap<String, String>()
    internal val uidToGoogleToken = LinkedHashMap<String, String>()
    internal val privateFcmByUid = LinkedHashMap<String, FakeFcmDoc>()
    internal val privateDocsByUid = LinkedHashMap<String, LinkedHashMap<String, Map<String, Any?>>>()
    internal val bestServerAtMsByUid = LinkedHashMap<String, Long>()
    internal val bestRunHashByUid = LinkedHashMap<String, String>()
    internal val gifts = LinkedHashMap<String, GiftRecord>()
    internal val walletsByUid = LinkedHashMap<String, FakeWalletDoc>()
    val submittedReports = mutableListOf<Triple<String, String, ReportReason>>()

    internal data class FakeWalletDoc(
        val coins: Int,
        val ownedSkinIds: Set<String>,
        val equippedOrbId: String,
        val applied: LinkedHashMap<String, Long>
    )

    internal data class FakeFcmDoc(
        val token: String,
        val tzOffsetMinutes: Int,
        val notificationsEnabled: Boolean,
        val notifyFriendsSquads: Boolean,
        val notifyChallenges: Boolean,
        val notifyWorldRank: Boolean,
        val updatedAtMs: Long
    )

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
    val world: FakeSocialWorld = FakeSocialWorld(),
    private val onCloudBestRestored: (suspend (Int) -> Unit)? = null,
    private val onLocalIdentityCleared: (suspend () -> Unit)? = null,
    private val walletSyncBridge: WalletSyncBridge? = null
) : SocialBackend {

    override val isRealBackend: Boolean = false
    override val isAvailable: Boolean = true
    @Volatile
    var walletSyncCallCount: Int = 0
        private set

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
    @Volatile
    private var cloudBestRestorePending: Boolean = false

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

    private val _incomingGiftCount = MutableStateFlow(0)
    override val incomingGiftCount: StateFlow<Int> = _incomingGiftCount.asStateFlow()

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
    private val memoryWorldCache = LinkedHashMap<String, WorldLeaderboardSnapshot>()
    private var lastWriteAtMs: Long = 0L
    private val searchTimestampsMs = ArrayDeque<Long>()

    // Test hooks & rule-audit log
    var simulateNetworkError: Boolean = false
    var simulateWalletSyncError: Boolean = false
    var nextCodeOverrideQueue: ArrayDeque<String> = ArrayDeque()
    var forcedCodeCollisionsRemaining: Int = 0
    var enforceRateLimit: Boolean = false
    var forceNextDeleteRequiresReauth: Boolean = false
    var friendQueryChunksRecorded: MutableList<List<String>> = mutableListOf()
    var friendGetsRecorded: MutableList<String> = mutableListOf()
    var friendDocsMissingIds: MutableSet<String> = mutableSetOf()
    var simulateFriendGetFailures: MutableMap<String, Throwable> = mutableMapOf()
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
            var cur = store.current()
            if (cur.isGoogleLinked && cur.uid.isNotBlank()) {
                if (cur.hasProfile() && cur.best > 0) {
                    onCloudBestRestored?.invoke(cur.best)
                }
                if (simulateNetworkError) {
                    cloudBestRestorePending = true
                    updateBackendStatus(uid = cur.uid, error = "Offline")
                } else {
                    val cloudPlayer = usersByUid[cur.uid]
                    if (cloudPlayer != null) {
                        if (!cur.hasProfile()) {
                            hydrateFromWorldLocked(cur.uid, cloudPlayer, isGoogleLinked = true)
                        } else {
                            syncRemoteBestFromWorldLocked(cur.uid, cloudPlayer)
                        }
                        cur = store.current()
                        if (cur.canSyncWallet()) {
                            runCatching { syncWalletLocked() }
                        }
                    } else {
                        cloudBestRestorePending = false
                        if (cur.canSyncWallet()) {
                            runCatching { syncWalletLocked() }
                        }
                    }
                }
            }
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
                        bestDurationMs = prof.bestDurationMs,
                        nameLower = prof.nameLower,
                        discoverable = prof.discoverable,
                        showOnWorldBoard = prof.showOnWorldBoard,
                        country = prof.country,
                        squadIds = cur.squadIds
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

    override suspend fun retryCloudBestRestoreIfNeeded(): Result<Unit> {
        if (!cloudBestRestorePending) return Result.success(Unit)
        return mutex.withLock {
            if (!cloudBestRestorePending) return@withLock Result.success(Unit)
            val cur = store.current()
            if (!cur.isGoogleLinked || cur.uid.isBlank()) {
                cloudBestRestorePending = false
                return@withLock Result.success(Unit)
            }
            if (simulateNetworkError) {
                updateBackendStatus(uid = cur.uid, error = "Offline")
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
            val cloudPlayer = usersByUid[cur.uid]
            if (cloudPlayer != null) {
                if (!cur.hasProfile()) {
                    hydrateFromWorldLocked(cur.uid, cloudPlayer, isGoogleLinked = true)
                } else {
                    syncRemoteBestFromWorldLocked(cur.uid, cloudPlayer)
                }
            } else {
                cloudBestRestorePending = false
            }
            if (store.current().canSyncWallet()) {
                runCatching { syncWalletLocked() }
            }
            recordSuccessfulRead(cur.uid, nowMs())
            Result.success(Unit)
        }
    }

    private suspend fun syncRemoteBestFromWorldLocked(uid: String, cloud: RawSocialPlayer) {
        val remoteBest = cloud.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        store.update { cur ->
            cur.copy(
                best = maxOf(cur.best, remoteBest),
                bestDurationMs = if (remoteBest > cur.best && cloud.bestDurationMs > 0L) cloud.bestDurationMs else cur.bestDurationMs,
                bestAtMs = if (remoteBest > cur.best && cloud.bestAtMs > 0L) cloud.bestAtMs else cur.bestAtMs,
                legacyClaimUid = cur.legacyClaimUid.ifBlank { uid }
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        cloudBestRestorePending = false
        if (remoteBest > 0) {
            onCloudBestRestored?.invoke(remoteBest)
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
        lifetimeRuns: Int,
        country: String,
        discoverable: Boolean,
        showOnWorldBoard: Boolean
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
        val cleanNameLower = cleanName.lowercase()
        val cleanCountry = CountryUtils.normalizeCountryCode(country)
        val cur = store.current()
        val uid = cur.uid.ifBlank { "fake_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
        val code = allocateUniqueFriendCode()
            ?: return@withLock Result.failure(
                SocialException(SocialErrorReason.NETWORK_ERROR, "Friend code collision retry limit reached")
            )

        val now = nowMs()
        val week = WeekClock.weekId(now)
        val clampedBest = localBestScore.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val preservedSquads = cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX)
        val isLinked = cur.isGoogleLinked || world.uidToGoogleToken.containsKey(uid)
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
            isLocalOnly = true,
            nameLower = cleanNameLower,
            discoverable = discoverable,
            showOnWorldBoard = showOnWorldBoard,
            country = cleanCountry,
            isGoogleLinked = isLinked
        )
        usersByUid[uid] = RawSocialPlayer(
            uid = uid,
            name = cleanName,
            avatarOrb = avatarOrb,
            friendCode = code,
            best = clampedBest,
            weekId = week,
            weekBest = clampedBest,
            bestAtMs = now,
            nameLower = cleanNameLower,
            discoverable = discoverable,
            showOnWorldBoard = showOnWorldBoard,
            country = cleanCountry,
            squadIds = preservedSquads
        )
        friendCodeToUid[code] = uid
        store.update {
            val keepOtherPending = it.pendingBestScore > 0 &&
                it.pendingBestUid.isNotBlank() && it.pendingBestUid != uid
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
                pendingBestScore = if (keepOtherPending) it.pendingBestScore else 0,
                pendingBestDurationMs = if (keepOtherPending) it.pendingBestDurationMs else 0L,
                pendingBestRunHash = if (keepOtherPending) it.pendingBestRunHash else "",
                pendingBestUid = if (keepOtherPending) it.pendingBestUid else "",
                discoverable = discoverable,
                showOnWorldBoard = showOnWorldBoard,
                country = cleanCountry,
                isGoogleLinked = isLinked
            )
        }
        _profile.value = profile
        if (isLinked) {
            runCatching { syncWalletLocked() }
        }
        updateBackendStatus(uid = uid, clearError = true)
        Result.success(profile)
    }

    override suspend fun syncWallet(): Result<Unit> = mutex.withLock {
        syncWalletLocked()
    }

    private suspend fun syncWalletLocked(): Result<Unit> {
        val bridge = walletSyncBridge ?: return Result.success(Unit)
        val cur = store.current()
        if (!cur.canSyncWallet()) return Result.success(Unit)
        walletSyncCallCount++
        if (simulateNetworkError || simulateWalletSyncError) {
            return Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val uid = cur.uid
        repeat(WALLET_MAX_APPLIED_DEVICES) {
            val snap = bridge.prepareSyncBatch(uid)
            val batch = snap.pendingBatch
            val existing = world.walletsByUid[uid]
            val cloudCoins = existing?.coins ?: 0
            val applied = LinkedHashMap<String, Long>(existing?.applied.orEmpty())
            val nextCoins = if (batch != null) {
                val lastApplied = applied[batch.deviceId] ?: 0L
                if (lastApplied < batch.seq) {
                    applied[batch.deviceId] = batch.seq
                    (cloudCoins.toLong() + batch.delta).coerceIn(0L, WALLET_COINS_MAX.toLong()).toInt()
                } else {
                    cloudCoins.coerceIn(0, WALLET_COINS_MAX)
                }
            } else {
                cloudCoins.coerceIn(0, WALLET_COINS_MAX)
            }
            val cappedApplied = LinkedHashMap(capWalletAppliedMap(applied, batch?.deviceId ?: snap.deviceId))
            val mergedSkins = (existing?.ownedSkinIds.orEmpty() + snap.ownedSkinIds + CosmeticCatalog.starterIds)
                .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                .take(WALLET_MAX_SKINS)
                .toSet()
            val nextEquipped = when {
                existing == null -> snap.equippedOrbId.takeIf { it in mergedSkins } ?: "orb_classic"
                snap.equippedDirty && snap.equippedOrbId in mergedSkins -> snap.equippedOrbId
                existing.equippedOrbId in mergedSkins -> existing.equippedOrbId
                snap.equippedOrbId in mergedSkins -> snap.equippedOrbId
                else -> "orb_classic"
            }
            world.walletsByUid[uid] = FakeSocialWorld.FakeWalletDoc(
                coins = nextCoins,
                ownedSkinIds = mergedSkins,
                equippedOrbId = nextEquipped,
                applied = cappedApplied
            )
            bridge.applySyncResult(
                uid = uid,
                appliedBatchSeq = batch?.seq,
                cloud = CloudWalletSnapshot(
                    coins = nextCoins,
                    ownedSkinIds = mergedSkins,
                    equippedOrbId = nextEquipped
                ),
                syncedEquippedOrbId = snap.equippedOrbId
            )
            if (batch == null) return Result.success(Unit)
        }
        return Result.success(Unit)
    }

    private fun capWalletAppliedMap(applied: Map<String, Long>, keepKey: String): Map<String, Long> {
        if (applied.size <= WALLET_MAX_APPLIED_DEVICES) return applied
        val sortedToDrop = applied.entries
            .filter { it.key != keepKey }
            .sortedBy { it.value }
        val out = LinkedHashMap(applied)
        var idx = 0
        while (out.size > WALLET_MAX_APPLIED_DEVICES && idx < sortedToDrop.size) {
            out.remove(sortedToDrop[idx].key)
            idx++
        }
        return out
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

    override suspend fun updateProfile(
        nickname: String,
        avatarOrb: String,
        discoverable: Boolean?,
        country: String?,
        showOnWorldBoard: Boolean?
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
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create a profile first"))
        }
        val cleanNameLower = cleanName.lowercase()
        val nextDiscoverable = discoverable ?: cur.discoverable
        val nextShowOnWorldBoard = showOnWorldBoard ?: cur.showOnWorldBoard
        val nextCountry = CountryUtils.normalizeCountryCode(country ?: cur.country)
        val next = cur.toSocialProfile(isLocalOnly = true)!!.copy(
            name = cleanName,
            nameLower = cleanNameLower,
            avatarOrb = avatarOrb,
            discoverable = nextDiscoverable,
            showOnWorldBoard = nextShowOnWorldBoard,
            country = nextCountry
        )
        usersByUid[next.uid]?.let { existing ->
            usersByUid[next.uid] = existing.copy(
                name = cleanName,
                nameLower = cleanNameLower,
                avatarOrb = avatarOrb,
                discoverable = nextDiscoverable,
                showOnWorldBoard = nextShowOnWorldBoard,
                country = nextCountry
            )
        }
        squads.values.forEach { sq ->
            sq.members[next.uid]?.let { m ->
                sq.members[next.uid] = m.copy(name = cleanName, avatarOrb = avatarOrb)
            }
        }
        store.update {
            it.copy(
                nickname = cleanName,
                avatarOrb = avatarOrb,
                discoverable = nextDiscoverable,
                showOnWorldBoard = nextShowOnWorldBoard,
                country = nextCountry
            )
        }
        _profile.value = next
        memoryFriendsCache = null
        memoryWorldCache.clear()
        Result.success(next)
    }

    override suspend fun setDiscoverable(discoverable: Boolean): Result<SocialProfile> {
        val cur = store.current()
        if (!cur.hasProfile()) {
            store.update { it.copy(discoverable = discoverable) }
            return Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        return updateProfile(
            nickname = cur.nickname,
            avatarOrb = cur.avatarOrb,
            discoverable = discoverable,
            country = cur.country,
            showOnWorldBoard = cur.showOnWorldBoard
        )
    }

    override suspend fun setShowOnWorldBoard(showOnWorldBoard: Boolean): Result<SocialProfile> {
        val cur = store.current()
        if (!cur.hasProfile()) {
            store.update { it.copy(showOnWorldBoard = showOnWorldBoard) }
            return Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        return updateProfile(
            nickname = cur.nickname,
            avatarOrb = cur.avatarOrb,
            discoverable = cur.discoverable,
            country = cur.country,
            showOnWorldBoard = showOnWorldBoard
        )
    }

    override suspend fun submitBest(
        score: Int,
        lifetimeRuns: Int?,
        durationMs: Long,
        runHash: String?
    ): Result<Unit> = mutex.withLock {
        val cur = store.current()
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val cleanDur = durationMs.coerceAtLeast(0L)
        if (!ScorePlausibility.isStrictlyPlausible(clamped, cleanDur)) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.PERMISSION_DENIED, "Implausible score duration")
            )
        }
        val validIncomingHash = runHash?.takeIf { ScorePlausibility.isValidRunHash(it) }
        if (runHash != null && validIncomingHash == null) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.PERMISSION_DENIED, "Invalid run hash")
            )
        }
        if (clamped > ScorePlausibility.RUN_HASH_REQUIRED_ABOVE && validIncomingHash == null) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.PERMISSION_DENIED, "Run hash required above ${ScorePlausibility.RUN_HASH_REQUIRED_ABOVE}")
            )
        }
        if (!cur.hasProfile()) {
            if (cur.legacyClaimUid.isBlank() && !cur.legacyClaimDone && clamped > 0) {
                store.update { st ->
                    val replace = clamped > st.preProfileBestScore || (
                        clamped == st.preProfileBestScore && cleanDur > 0L &&
                            (st.preProfileBestDurationMs == 0L || cleanDur < st.preProfileBestDurationMs)
                        )
                    if (!replace) st
                    else st.copy(
                        preProfileBestScore = clamped,
                        preProfileBestDurationMs = cleanDur,
                        preProfileBestRunHash = validIncomingHash.orEmpty()
                    )
                }
            }
            return@withLock Result.success(Unit)
        }
        val now = nowMs()
        if (simulateNetworkError || (enforceRateLimit && now - lastWriteAtMs < SocialConfig.WRITE_COOLDOWN_MS)) {
            store.update { st -> queuePendingBestLocked(st, cur.uid, clamped, cleanDur, validIncomingHash.orEmpty()) }
            val reason = if (simulateNetworkError) SocialErrorReason.NETWORK_ERROR else SocialErrorReason.RATE_LIMITED
            val msg = if (simulateNetworkError) "Offline" else "Queued offline"
            updateBackendStatus(uid = cur.uid, error = msg)
            return@withLock Result.failure(SocialException(reason, "Queued offline"))
        }
        val week = WeekClock.weekId(now)
        val nextBest = maxOf(cur.best, clamped)
        val nextWeekBest = if (cur.weekId == week) maxOf(cur.weekBest, clamped) else clamped
        val improvedBest = clamped > cur.best
        val tiedBestFaster = clamped == cur.best && clamped > 0 && cleanDur > 0L &&
            (cur.bestDurationMs == 0L || cleanDur < cur.bestDurationMs)
        val prevBestServerAt = world.bestServerAtMsByUid[cur.uid]
        if (prevBestServerAt != null) {
            if (cur.best > 0 && nextBest > cur.best) {
                val minElapsedMs = (nextBest - cur.best).toLong() * ScorePlausibility.MIN_MS_PER_POINT
                if (now - prevBestServerAt < minElapsedMs) {
                    return@withLock Result.failure(
                        SocialException(SocialErrorReason.PERMISSION_DENIED, "Score jumped faster than server time allows")
                    )
                }
            }
            if (cur.weekBest > 0 && nextWeekBest > cur.weekBest) {
                val minElapsedMs = (nextWeekBest - cur.weekBest).toLong() * ScorePlausibility.MIN_MS_PER_POINT
                if (now - prevBestServerAt < minElapsedMs) {
                    return@withLock Result.failure(
                        SocialException(SocialErrorReason.PERMISSION_DENIED, "Weekly score jumped faster than server time allows")
                    )
                }
            }
        }
        val nextRuns = lifetimeRuns ?: (cur.lifetimeRuns + 1)
        val nextBestAt = if (improvedBest || cur.bestAtMs == 0L) now else cur.bestAtMs
        val nextBestDurationMs = when {
            improvedBest -> cleanDur
            tiedBestFaster -> cleanDur
            else -> cur.bestDurationMs
        }
        val nextBestRunHash = when {
            improvedBest -> validIncomingHash.orEmpty()
            tiedBestFaster && validIncomingHash != null -> validIncomingHash
            else -> cur.bestRunHash
        }
        if (nextBest > ScorePlausibility.RUN_HASH_REQUIRED_ABOVE && !ScorePlausibility.isValidRunHash(nextBestRunHash)) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.PERMISSION_DENIED, "Run hash required above ${ScorePlausibility.RUN_HASH_REQUIRED_ABOVE}")
            )
        }
        lastWriteAtMs = now
        if (nextBest > cur.best || nextWeekBest > cur.weekBest || (cur.weekId != week && nextWeekBest > 0)) {
            world.bestServerAtMsByUid[cur.uid] = now
        }
        if (ScorePlausibility.isValidRunHash(nextBestRunHash)) {
            world.bestRunHashByUid[cur.uid] = nextBestRunHash
        }

        val existingHidden = usersByUid[cur.uid]?.hidden ?: false
        val updatedPlayer = RawSocialPlayer(
            uid = cur.uid,
            name = cur.nickname,
            avatarOrb = cur.avatarOrb,
            friendCode = cur.friendCode,
            best = nextBest,
            weekId = week,
            weekBest = nextWeekBest,
            bestAtMs = nextBestAt,
            bestDurationMs = nextBestDurationMs,
            nameLower = cur.nickname.trim().lowercase(),
            discoverable = cur.discoverable,
            showOnWorldBoard = cur.showOnWorldBoard,
            country = CountryUtils.normalizeCountryCode(cur.country),
            squadIds = cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX),
            hidden = existingHidden
        )
        usersByUid[cur.uid] = updatedPlayer
        cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { sqId ->
            squads[sqId]?.members?.set(cur.uid, updatedPlayer)
        }
        store.update {
            val keepPending = it.pendingBestScore > nextBest ||
                (it.pendingBestUid.isNotBlank() && it.pendingBestUid != cur.uid)
            it.copy(
                best = nextBest,
                weekId = week,
                weekBest = nextWeekBest,
                lifetimeRuns = nextRuns,
                bestAtMs = nextBestAt,
                bestDurationMs = nextBestDurationMs,
                bestRunHash = nextBestRunHash,
                pendingBestScore = if (keepPending) it.pendingBestScore else 0,
                pendingBestDurationMs = if (keepPending) it.pendingBestDurationMs else 0L,
                pendingBestRunHash = if (keepPending) it.pendingBestRunHash else "",
                pendingBestUid = if (keepPending) it.pendingBestUid else ""
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        memoryFriendsCache = null
        memoryWorldCache.clear()
        updateBackendStatus(uid = cur.uid, clearError = true)
        Result.success(Unit)
    }

    private fun queuePendingBestLocked(
        st: SocialLocalState,
        ownerUid: String,
        score: Int,
        durationMs: Long,
        runHash: String
    ): SocialLocalState {
        if (st.pendingBestUid.isNotBlank() && st.pendingBestUid != ownerUid) {
            return st
        }
        val nextScore = maxOf(st.pendingBestScore, score)
        val replace = score > st.pendingBestScore || (
            score == st.pendingBestScore && durationMs > 0L &&
                (st.pendingBestDurationMs == 0L || durationMs < st.pendingBestDurationMs)
            )
        val nextDur = if (replace) durationMs else st.pendingBestDurationMs
        val nextHash = if (replace && runHash.isNotBlank()) runHash else st.pendingBestRunHash
        return st.copy(
            pendingBestScore = nextScore,
            pendingBestDurationMs = nextDur,
            pendingBestRunHash = nextHash,
            pendingBestUid = if (nextScore > 0) ownerUid else ""
        )
    }

    override suspend fun claimLocalBest(score: Int, durationMs: Long, runHash: String?): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (!cur.hasProfile()) return@withLock Result.success(Unit)
        if (cur.legacyClaimDone) return@withLock Result.success(Unit)
        if (cur.legacyClaimUid.isNotBlank() && cur.legacyClaimUid != cur.uid) {
            return@withLock Result.success(Unit)
        }
        val cleanDur = durationMs.coerceAtLeast(0L)
        val effectiveHash = runHash?.takeIf { ScorePlausibility.isValidRunHash(it) }
            ?: cur.preProfileBestRunHash.takeIf { cur.preProfileBestScore == score && ScorePlausibility.isValidRunHash(it) }
        val maxAllowed = if (effectiveHash != null) SocialConfig.MAX_PLAUSIBLE_SCORE else ScorePlausibility.RUN_HASH_REQUIRED_ABOVE
        if (score !in 1..maxAllowed ||
            cleanDur < score.toLong() * ScorePlausibility.MIN_MS_PER_POINT ||
            cleanDur > ScorePlausibility.MAX_RUN_DURATION_MS
        ) {
            return@withLock Result.success(Unit)
        }
        val uid = cur.uid
        if (cur.legacyClaimUid != uid) {
            store.update { it.copy(legacyClaimUid = uid) }
        }
        if (simulateNetworkError) {
            updateBackendStatus(uid = uid, error = "Offline")
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cloudUser = usersByUid[uid]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Profile not found"))
        if (cloudUser.best >= score) {
            store.update {
                it.copy(
                    legacyClaimUid = uid,
                    legacyClaimDone = true,
                    preProfileBestScore = 0,
                    preProfileBestDurationMs = 0L,
                    preProfileBestRunHash = ""
                )
            }
            return@withLock Result.success(Unit)
        }
        val now = nowMs()
        val prevBestServerAt = world.bestServerAtMsByUid[uid]
        if (cloudUser.best > 0 && prevBestServerAt != null) {
            val minElapsedMs = (score - cloudUser.best).toLong() * ScorePlausibility.MIN_MS_PER_POINT
            if (now - prevBestServerAt < minElapsedMs) {
                return@withLock Result.failure(
                    SocialException(SocialErrorReason.PERMISSION_DENIED, "Score jumped faster than server time allows")
                )
            }
        }
        lastWriteAtMs = now
        val updatedPlayer = cloudUser.copy(
            best = score,
            bestAtMs = now,
            bestDurationMs = cleanDur
        )
        usersByUid[uid] = updatedPlayer
        world.bestServerAtMsByUid[uid] = now
        if (effectiveHash != null) {
            world.bestRunHashByUid[uid] = effectiveHash
        }
        cloudUser.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { sqId ->
            val member = squads[sqId]?.members?.get(uid)
            if (member != null && member.best < score) {
                squads[sqId]?.members?.set(
                    uid,
                    member.copy(
                        best = score,
                        bestAtMs = now,
                        bestDurationMs = cleanDur
                    )
                )
            }
        }
        store.update { st ->
            st.copy(
                best = maxOf(st.best, score),
                bestDurationMs = if (score > st.best) cleanDur else st.bestDurationMs,
                bestAtMs = if (score > st.best || st.bestAtMs == 0L) now else st.bestAtMs,
                bestRunHash = if (score > st.best && effectiveHash != null) effectiveHash else st.bestRunHash,
                legacyClaimUid = uid,
                legacyClaimDone = true,
                preProfileBestScore = 0,
                preProfileBestDurationMs = 0L,
                preProfileBestRunHash = "",
                friendsCache = emptyList(),
                friendsCacheUpdatedAtMs = 0L
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        memoryFriendsCache = null
        memoryWorldCache.clear()
        updateBackendStatus(uid = uid, clearError = true)
        Result.success(Unit)
    }

    override suspend fun flushPendingBest(): Result<Unit> {
        runCatching { flushPendingChallengeAttempts() }
        val cur = store.current()
        val pending = cur.pendingBestScore
        if (pending <= 0) return Result.success(Unit)
        if (cur.pendingBestUid.isNotBlank() && cur.pendingBestUid != cur.uid) {
            return Result.success(Unit)
        }
        return submitBest(
            score = pending,
            durationMs = cur.pendingBestDurationMs,
            runHash = cur.pendingBestRunHash.takeIf { it.isNotBlank() }
        )
    }

    override suspend fun deleteProfile(): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        val isLinked = cur.isGoogleLinked || (cur.uid.isNotBlank() && world.uidToGoogleToken.containsKey(cur.uid))
        if (isLinked && forceNextDeleteRequiresReauth) {
            return@withLock Result.failure(
                SocialException(
                    SocialErrorReason.REAUTH_REQUIRED,
                    "Please confirm with Google to finish deleting your account"
                )
            )
        }
        deleteWorldAndLocalProfileLocked(cur.uid, cur.friendCode, cur.squadIds)
        Result.success(Unit)
    }

    override suspend fun reauthenticateWithGoogleAndDelete(idToken: String): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        if (idToken.isBlank()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Could not re-authenticate account"))
        }
        val cur = store.current()
        val linkedToken = if (cur.uid.isNotBlank()) world.uidToGoogleToken[cur.uid] else null
        if (linkedToken != null && linkedToken != idToken) {
            return@withLock Result.failure(
                SocialException(
                    SocialErrorReason.REAUTH_REQUIRED,
                    "Please choose the same Google account linked to this profile."
                )
            )
        }
        forceNextDeleteRequiresReauth = false
        val resolvedUid = cur.uid.ifBlank { world.googleTokenToUid[idToken].orEmpty() }
        val resolvedPlayer = if (resolvedUid.isNotBlank()) usersByUid[resolvedUid] else null
        val resolvedCode = cur.friendCode.ifBlank { resolvedPlayer?.friendCode.orEmpty() }
        val resolvedSquads = (cur.squadIds + resolvedPlayer?.squadIds.orEmpty()).distinct()
        deleteWorldAndLocalProfileLocked(resolvedUid, resolvedCode, resolvedSquads)
        Result.success(Unit)
    }

    private suspend fun deleteWorldAndLocalProfileLocked(
        uid: String,
        friendCode: String,
        squadIds: List<String>
    ) {
        if (uid.isNotBlank()) {
            usersByUid.remove(uid)
            if (friendCode.isNotBlank()) {
                friendCodeToUid.remove(friendCode)
            }
            val linkedToken = world.uidToGoogleToken.remove(uid)
            if (linkedToken != null && world.googleTokenToUid[linkedToken] == uid) {
                world.googleTokenToUid.remove(linkedToken)
            }
            // Owner-only deletes (BF1/BF2): never mutate other users' friendEdges here!
            friendEdges.remove(uid)
            blockedEdges.remove(uid)
            world.privateFcmByUid.remove(uid)
            world.walletsByUid.remove(uid)
            walletSyncBridge?.deletePendingBatch(uid)
            val toDeleteReqs = friendRequests.entries
                .filter { it.value.fromUid == uid || it.value.toUid == uid }
                .map { it.key }
            toDeleteReqs.forEach { friendRequests.remove(it) }
            val toDeleteGifts = world.gifts.entries
                .filter { it.value.fromUid == uid || it.value.toUid == uid }
                .map { it.key }
            toDeleteGifts.forEach { world.gifts.remove(it) }
            val outgoingChallenges = challenges.entries
                .filter { it.value.fromUid == uid }
                .toList()
            outgoingChallenges.forEach { (chId, rec) ->
                challengeCodeToId.remove(rec.code)
                challengeAttempts.remove(chId)
                challenges.remove(chId)
            }
            val incomingChallenges = challenges.entries
                .filter { it.value.toUid == uid && it.value.fromUid != uid }
                .toList()
            incomingChallenges.forEach { (chId, rec) ->
                challengeAttempts[chId]?.entries?.removeIf { it.value.uid == uid }
                challenges[chId] = rec.copy(
                    toName = "Deleted player",
                    toOrb = "orb_classic",
                    status = ChallengeStatus.DONE
                )
            }
            squadIds.forEach { sqId ->
                squads[sqId]?.let { sq ->
                    if (sq.members.remove(uid) != null) {
                        sq.memberCount = (sq.memberCount - 1).coerceAtLeast(0)
                    }
                }
            }
        }
        store.update { st ->
            val clearPending = st.pendingBestUid.isBlank() || st.pendingBestUid == uid
            val clearPreProfile = st.legacyClaimUid.isBlank() || st.legacyClaimUid == uid
            st.copy(
                pendingBestScore = if (clearPending) 0 else st.pendingBestScore,
                pendingBestDurationMs = if (clearPending) 0L else st.pendingBestDurationMs,
                pendingBestRunHash = if (clearPending) "" else st.pendingBestRunHash,
                pendingBestUid = if (clearPending) "" else st.pendingBestUid,
                preProfileBestScore = if (clearPreProfile) 0 else st.preProfileBestScore,
                preProfileBestDurationMs = if (clearPreProfile) 0L else st.preProfileBestDurationMs,
                preProfileBestRunHash = if (clearPreProfile) "" else st.preProfileBestRunHash,
                pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { it.uid == uid }
            )
        }
        clearInMemoryStateLocked()
        store.clearIdentityAndCaches()
        onLocalIdentityCleared?.invoke()
        updateBackendStatus(uid = null, clearError = true)
    }

    private fun clearInMemoryStateLocked() {
        memoryFriendsCache = null
        memoryWorldCache.clear()
        cloudBestRestorePending = false
        _profile.value = null
        _pendingInvite.value = null
        _activeChallenge.value = null
        _lastChallengeOutcome.value = null
        _lastPassedRival.value = null
        _pendingRequestCount.value = 0
        _pendingRequestPreviewName.value = null
        _outgoingPendingUids.value = emptySet()
        _incomingChallengeCount.value = 0
        _incomingGiftCount.value = 0
    }

    override suspend fun signInOrLinkWithGoogle(
        idToken: String,
        confirmSwitch: Boolean
    ): Result<GoogleSignInResult> {
        if (idToken.isBlank()) {
            return Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Missing Google token"))
        }
        var shouldRefreshAfterLock = false
        val outcome: Result<GoogleSignInResult> = mutex.withLock {
            if (simulateNetworkError) {
                updateBackendStatus(error = "Offline")
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
            val cur = store.current()
            val existingGoogleUid = world.googleTokenToUid[idToken]
            val isCurrentAnonymous = cur.uid.isNotBlank() &&
                !cur.isGoogleLinked &&
                !world.uidToGoogleToken.containsKey(cur.uid)

            if (isCurrentAnonymous && !confirmSwitch) {
                if (existingGoogleUid != null && existingGoogleUid != cur.uid) {
                    return@withLock Result.success(
                        GoogleSignInResult.CollisionNeedsSwitch(
                            pendingIdToken = idToken,
                            currentName = cur.nickname,
                            currentBest = cur.best,
                            currentFriendsCount = cur.friendUids.size
                        )
                    )
                }
                world.googleTokenToUid[idToken] = cur.uid
                world.uidToGoogleToken[cur.uid] = idToken
                store.update { it.copy(isGoogleLinked = true) }
                val latest = store.current()
                val prof = latest.toSocialProfile(isLocalOnly = true)
                _profile.value = prof
                updateBackendStatus(uid = cur.uid, clearError = true)
                return@withLock if (prof != null) {
                    runCatching { syncWalletLocked() }
                    Result.success(GoogleSignInResult.LinkedExistingProfile(prof))
                } else {
                    Result.success(GoogleSignInResult.NeedsNewProfile(cur.uid))
                }
            }

            if (existingGoogleUid == null) {
                if (confirmSwitch || cur.uid.isNotBlank()) {
                    if (cur.canSyncWallet()) {
                        walletSyncBridge?.parkPendingBatchForSignOut(cur.uid)
                        runCatching { syncWalletLocked() }
                        walletSyncBridge?.clearWalletForSignOut()
                    }
                    clearInMemoryStateLocked()
                    store.clearIdentityAndCaches()
                }
                val newUid = "fake_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                world.googleTokenToUid[idToken] = newUid
                world.uidToGoogleToken[newUid] = idToken
                store.update { it.copy(uid = newUid, isGoogleLinked = true) }
                _profile.value = null
                updateBackendStatus(uid = newUid, clearError = true)
                Result.success(GoogleSignInResult.NeedsNewProfile(newUid))
            } else {
                if (confirmSwitch || (cur.uid.isNotBlank() && existingGoogleUid != cur.uid)) {
                    if (cur.canSyncWallet()) {
                        walletSyncBridge?.parkPendingBatchForSignOut(cur.uid)
                        runCatching { syncWalletLocked() }
                        walletSyncBridge?.clearWalletForSignOut()
                    }
                    clearInMemoryStateLocked()
                    store.clearIdentityAndCaches()
                }
                val cloudPlayer = usersByUid[existingGoogleUid]
                if (cloudPlayer == null) {
                    store.update { it.copy(uid = existingGoogleUid, isGoogleLinked = true) }
                    _profile.value = null
                    updateBackendStatus(uid = existingGoogleUid, clearError = true)
                    Result.success(GoogleSignInResult.NeedsNewProfile(existingGoogleUid))
                } else {
                    hydrateFromWorldLocked(existingGoogleUid, cloudPlayer, isGoogleLinked = true)
                    runCatching { syncWalletLocked() }
                    shouldRefreshAfterLock = true
                    val hydrated = store.current()
                    val prof = hydrated.toSocialProfile(isLocalOnly = true)
                    if (prof == null) {
                        Result.success(GoogleSignInResult.NeedsNewProfile(existingGoogleUid))
                    } else {
                        Result.success(
                            GoogleSignInResult.RestoredProfile(
                                profile = prof,
                                friendsCount = hydrated.friendUids.size,
                                squadsCount = hydrated.squadIds.size
                            )
                        )
                    }
                }
            }
        }
        if (shouldRefreshAfterLock) {
            runCatching { loadFriendRequests(forceRefresh = true) }
            runCatching { loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true) }
            runCatching { loadMySquads(forceRefresh = true) }
            runCatching { loadMyChallenges(forceRefresh = true) }
            val latest = store.current()
            val prev = outcome.getOrNull()
            if (prev is GoogleSignInResult.RestoredProfile && latest.hasProfile()) {
                val prof = latest.toSocialProfile(isLocalOnly = true) ?: prev.profile
                return Result.success(
                    GoogleSignInResult.RestoredProfile(
                        profile = prof,
                        friendsCount = latest.friendUids.size,
                        squadsCount = latest.squadIds.size
                    )
                )
            }
        }
        return outcome
    }

    private suspend fun hydrateFromWorldLocked(
        uid: String,
        cloud: RawSocialPlayer,
        isGoogleLinked: Boolean
    ) {
        val remoteBlocked = blockedEdges[uid].orEmpty()
        val remoteFriends = (friendEdges[uid].orEmpty() - remoteBlocked) - uid
        val activeSquads = cloud.squadIds
            .distinct()
            .filter { sqId -> squads[sqId]?.members?.containsKey(uid) == true }
            .take(SocialConfig.SQUADS_PER_USER_MAX)
        store.update { cur ->
            val mergedFriends = (cur.friendUids + remoteFriends) - remoteBlocked
            val mergedSquads = (activeSquads + cur.squadIds)
                .distinct()
                .filter { sqId -> squads[sqId]?.members?.containsKey(uid) == true }
                .take(SocialConfig.SQUADS_PER_USER_MAX)
            cur.copy(
                uid = uid,
                friendCode = cloud.friendCode,
                nickname = cloud.name,
                avatarOrb = cloud.avatarOrb,
                best = maxOf(cur.best, cloud.best),
                weekId = cloud.weekId,
                weekBest = cloud.weekBest,
                bestAtMs = cloud.bestAtMs,
                bestDurationMs = cloud.bestDurationMs,
                discoverable = cloud.discoverable,
                showOnWorldBoard = cloud.showOnWorldBoard,
                country = cloud.country,
                blockedUids = cur.blockedUids + remoteBlocked,
                friendUids = mergedFriends,
                squadIds = mergedSquads,
                seenLocalProfileNotice = true,
                legacyClaimUid = cur.legacyClaimUid.ifBlank { if (isGoogleLinked) uid else "" },
                isGoogleLinked = isGoogleLinked
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = true)
        memoryFriendsCache = null
        cloudBestRestorePending = false
        if (isGoogleLinked && cloud.best > 0) {
            onCloudBestRestored?.invoke(cloud.best)
        }
        updateBackendStatus(uid = uid, clearError = true)
    }

    override suspend fun signOutSocial(
        clearDeviceCredentialState: (suspend () -> Unit)?
    ): Result<Unit> = withContext(NonCancellable) {
        val before = store.current()
        if (before.hasProfile() && before.pendingBestScore > 0 &&
            (before.pendingBestUid.isBlank() || before.pendingBestUid == before.uid)
        ) {
            runCatching { flushPendingBest() }
        }
        mutex.withLock {
            runCatching { clearDeviceCredentialState?.invoke() }
            val latest = store.current()
            val hadProfile = before.hasProfile() || latest.hasProfile()
            val wasGoogleLinked = before.canSyncWallet() || latest.canSyncWallet()
            val uid = latest.uid
            if (wasGoogleLinked && uid.isNotBlank()) {
                walletSyncBridge?.parkPendingBatchForSignOut(uid)
                runCatching { syncWalletLocked() }
                walletSyncBridge?.clearWalletForSignOut()
            }
            if (hadProfile && latest.pendingBestScore > 0 && uid.isNotBlank() &&
                (latest.pendingBestUid.isBlank() || latest.pendingBestUid == uid)
            ) {
                store.update { it.copy(pendingBestUid = uid) }
            }
            if (uid.isNotBlank()) {
                world.privateFcmByUid.remove(uid)
            }
            clearInMemoryStateLocked()
            store.clearIdentityAndCaches()
            if (hadProfile) {
                onLocalIdentityCleared?.invoke()
            }
            updateBackendStatus(uid = null, clearError = true)
            Result.success(Unit)
        }
    }

    override suspend fun getPlayerPublicProfile(targetUid: String): Result<PlayerPublicProfile> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        if (targetUid.isBlank()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        }
        val cur = store.current()
        val blocked = cur.blockedUids + blockedEdges[cur.uid].orEmpty()
        if (targetUid in blocked) {
            return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
        }
        val player = usersByUid[targetUid]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        val now = nowMs()
        val curWeek = WeekClock.weekId(now)
        val friends = cur.friendUids + friendEdges[cur.uid].orEmpty()
        recordSuccessfulRead(cur.uid, now)
        Result.success(
            PlayerPublicProfile(
                uid = player.uid,
                name = player.name,
                avatarOrb = player.avatarOrb,
                friendCode = player.friendCode,
                best = player.best,
                weekBest = if (player.weekId == curWeek) player.weekBest else 0,
                weekId = curWeek,
                bestDurationMs = player.bestDurationMs,
                country = player.country,
                isFriend = player.uid in friends,
                isPendingOutgoing = player.uid in _outgoingPendingUids.value,
                isBlocked = false,
                isMe = player.uid == cur.uid
            )
        )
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
                bestDurationMs = player.bestDurationMs,
                country = player.country
            )
        )
    }

    override suspend fun searchPlayersByName(query: String): Result<List<PlayerSearchResult>> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val q = NicknameValidator.normalizeSearchQuery(query)
            ?: return@withLock Result.failure(
                SocialException(SocialErrorReason.INVALID_NICKNAME, "Enter at least 3 characters")
            )
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val now = nowMs()
        if (enforceRateLimit) {
            while (searchTimestampsMs.isNotEmpty() && now - searchTimestampsMs.first() > SocialConfig.NAME_SEARCH_RATE_WINDOW_MS) {
                searchTimestampsMs.removeFirst()
            }
            if (searchTimestampsMs.size >= SocialConfig.NAME_SEARCH_RATE_LIMIT_PER_MIN) {
                return@withLock Result.failure(
                    SocialException(SocialErrorReason.RATE_LIMITED, "Too many searches. Please wait a minute.")
                )
            }
            searchTimestampsMs.addLast(now)
        }
        val upperBound = q + "\uf8ff"
        val friends = cur.friendUids + friendEdges[cur.uid].orEmpty()
        val outgoing = _outgoingPendingUids.value
        val results = usersByUid.values
            .filter { p ->
                p.discoverable &&
                    !p.hidden &&
                    p.uid != cur.uid &&
                    p.uid !in cur.blockedUids &&
                    p.nameLower >= q &&
                    p.nameLower < upperBound
            }
            .sortedBy { it.nameLower }
            .take(SocialConfig.NAME_SEARCH_LIMIT)
            .map { p ->
                PlayerSearchResult(
                    uid = p.uid,
                    name = p.name,
                    avatarOrb = p.avatarOrb,
                    codeSuffix = p.friendCode.takeLast(4),
                    country = p.country,
                    best = p.best,
                    isFriend = p.uid in friends,
                    isPendingOutgoing = p.uid in outgoing
                )
            }
        recordSuccessfulRead(cur.uid, now)
        Result.success(results)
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
        friendQueryChunksRecorded.clear()
        val recordedGets = java.util.Collections.synchronizedList(mutableListOf<String>())
        val batchResult = fetchFriendProfilesIndividually(
            meUid = cur.uid,
            friendIds = allFriendIds,
            maxFriends = SocialConfig.FRIENDS_FETCH_BATCH_LIMIT,
            concurrency = SocialConfig.FRIENDS_FETCH_CONCURRENCY,
            perCallTimeoutMs = SocialConfig.FRIENDS_FETCH_TIMEOUT_MS
        ) { targetUid ->
            recordedGets.add(targetUid)
            simulateFriendGetFailures[targetUid]?.let { return@fetchFriendProfilesIndividually FriendDocFetchResult.Failed(it) }
            if (targetUid in friendDocsMissingIds) {
                return@fetchFriendProfilesIndividually FriendDocFetchResult.Missing
            }
            val player = usersByUid[targetUid]
            if (player != null) {
                FriendDocFetchResult.Found(player)
            } else {
                FriendDocFetchResult.Missing
            }
        }
        friendGetsRecorded = recordedGets.toMutableList()
        val missingIds = batchResult.missingFriendIds
        missingIds.forEach { missing ->
            deleteOwnFriendEdge(cur.uid, cur.uid, missing)
        }
        val liveFriends = allFriendIds.filterNot { it in missingIds }.toSet()

        val entries = SocialLeaderboardSorter.buildFriendsEntries(
            meUid = cur.uid,
            players = batchResult.players,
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

    override suspend fun loadWorldLeaderboard(
        metric: LeaderboardMetric,
        countryCode: String?,
        forceRefresh: Boolean
    ): Result<WorldLeaderboardSnapshot> = mutex.withLock {
        val now = nowMs()
        val currentWeekId = WeekClock.weekId(now)
        val normalizedCountry = countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 }
        val scope = if (normalizedCountry != null) WorldScope.COUNTRY else WorldScope.GLOBAL
        val cacheKey = "${metric.name}:${normalizedCountry ?: "GLOBAL"}"
        val cached = memoryWorldCache[cacheKey]
        if (!forceRefresh && cached != null && now - cached.updatedAtMs < SocialConfig.WORLD_CACHE_TTL_MS) {
            return@withLock Result.success(cached)
        }
        if (simulateNetworkError) {
            return@withLock if (cached != null) {
                Result.success(cached.copy(fromCache = true))
            } else {
                Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
        }
        val cur = store.current()
        val blocked = cur.blockedUids + blockedEdges[cur.uid].orEmpty()
        // Rules parity: World Board filters by showOnWorldBoard == true (decoupled from discoverable name search)
        val matchingDocs = usersByUid.values.filter { p ->
            p.showOnWorldBoard &&
                (normalizedCountry == null || p.country.uppercase() == normalizedCountry) &&
                (metric == LeaderboardMetric.ALL_TIME || p.weekId == currentWeekId)
        }
        val myScore = when (metric) {
            LeaderboardMetric.ALL_TIME -> cur.best
            LeaderboardMetric.THIS_WEEK -> if (cur.weekId == currentWeekId) cur.weekBest else 0
        }
        val eligibleForCount = matchingDocs.filter { !it.hidden && it.uid !in blocked }
        val totalRankedPlayers = eligibleForCount.size.toLong()
        val exactOutsideRank: Int? = if (cur.showOnWorldBoard && myScore > 0) {
            val higherCount = eligibleForCount.count { p ->
                SocialLeaderboardSorter.effectiveScore(p, metric, currentWeekId) > myScore
            }
            higherCount + 1
        } else {
            null
        }
        val snap = SocialLeaderboardSorter.buildWorldEntries(
            meUid = cur.uid.takeIf { it.isNotBlank() },
            myProfileScore = myScore,
            myDiscoverable = cur.discoverable,
            myShowOnWorldBoard = cur.showOnWorldBoard,
            players = matchingDocs,
            metric = metric,
            scope = scope,
            countryCode = normalizedCountry,
            blockedUids = blocked,
            currentWeekId = currentWeekId,
            limit = SocialConfig.WORLD_BOARD_LIMIT,
            nowMs = now,
            fromCache = false,
            myExactRank = exactOutsideRank,
            totalRankedPlayers = totalRankedPlayers
        )
        memoryWorldCache[cacheKey] = snap
        recordSuccessfulRead(cur.uid.takeIf { it.isNotBlank() } ?: "", now)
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
        memoryWorldCache.clear()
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
        val updatedSquadIds = (cur.squadIds + sqId).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
        usersByUid[cur.uid]?.let { u ->
            usersByUid[cur.uid] = u.copy(squadIds = updatedSquadIds)
        }
        store.update {
            it.copy(
                squadIds = updatedSquadIds,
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
        val updatedSquadIds = (cur.squadIds + sqId).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
        usersByUid[cur.uid]?.let { u ->
            usersByUid[cur.uid] = u.copy(squadIds = updatedSquadIds)
        }
        store.update {
            it.copy(
                squadIds = updatedSquadIds,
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
        store.update { state ->
            val mergedRanks = state.lastSquadRanks.toMutableMap()
            list.forEach { sq ->
                val r = sq.myRank
                if (r != null && sq.squadId !in mergedRanks) {
                    mergedRanks[sq.squadId] = r
                }
            }
            state.copy(squadsCache = list, squadsCacheUpdatedAtMs = now, lastSquadRanks = mergedRanks)
        }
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
        val updatedSquadIds = cur.squadIds.filterNot { id -> id == squadId }
        usersByUid[cur.uid]?.let { u ->
            usersByUid[cur.uid] = u.copy(squadIds = updatedSquadIds)
        }
        store.update {
            it.copy(
                squadIds = updatedSquadIds,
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
        usersByUid[memberUid]?.let { u ->
            usersByUid[memberUid] = u.copy(squadIds = u.squadIds.filterNot { it == squadId })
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
        val reusable = (cur.challengesCache.map { challenges[it.id] ?: it } + challenges.values)
            .distinctBy { it.id }
            .firstOrNull { live ->
                live.fromUid == cur.uid &&
                    live.toUid == null &&
                    live.status == ChallengeStatus.OPEN &&
                    !live.isExpiredAt(now)
            }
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

    override suspend fun findActiveChallengeForFriend(toUid: String): ChallengeRecord? = mutex.withLock {
        val cur = store.current()
        if (!cur.hasProfile() || toUid.isBlank()) return@withLock null
        findActiveChallengeForFriendLocked(cur.uid, toUid, nowMs())
    }

    private fun findActiveChallengeForFriendLocked(
        fromUid: String,
        toUid: String,
        now: Long
    ): ChallengeRecord? = challenges.values
        .map { materializeWithAttempts(it, now) }
        .filter { ch ->
            ch.fromUid == fromUid &&
                ch.toUid == toUid &&
                ch.status != ChallengeStatus.DONE &&
                !ch.isExpiredAt(now) &&
                ch.attemptsRemainingFor(toUid) > 0 &&
                !ch.hasBeatenTarget(toUid)
        }
        .maxByOrNull { it.createdAtMs }

    override suspend fun createChallenge(
        score: Int,
        toUid: String?,
        replaceExisting: Boolean
    ): Result<ChallengeRecord> = mutex.withLock {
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
            val existing = findActiveChallengeForFriendLocked(cur.uid, targetUid, now)
            if (existing != null) {
                if (clamped <= existing.targetScore || !replaceExisting) {
                    return@withLock Result.success(existing)
                }
                challenges.remove(existing.id)
                challengeCodeToId.remove(existing.code)
                challengeAttempts.remove(existing.id)
                store.update { state ->
                    state.copy(challengesCache = state.challengesCache.filterNot { it.id == existing.id })
                }
            }
        }
        val recentCreates = cur.challengeCreateTimestampsMs.filter { now - it < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS }
        if (recentCreates.size >= SocialConfig.CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR) {
            return@withLock Result.failure(
                SocialException(SocialErrorReason.RATE_LIMITED, "Too many challenges. Try again later")
            )
        }
        createChallengeLocked(store.current(), clamped, now, toUid = targetUid)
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
            val nextStatus = if (rec.status == ChallengeStatus.DONE) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED
            val updated = rec.copy(
                toUid = cur.uid,
                toName = cur.nickname,
                toOrb = cur.avatarOrb,
                status = nextStatus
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

    override suspend fun consumeChallengeAttemptStart(): Result<Unit> {
        val active = _activeChallenge.value ?: return Result.success(Unit)
        if (active.reservedAttemptDocId != null) return Result.success(Unit)
        return mutex.withLock {
            if (simulateNetworkError) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
            val cur = store.current()
            val rawRec = challenges[active.challengeId]
                ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge missing"))
            val now = nowMs()
            val rec = materializeWithAttempts(rawRec, now)
            if (rec.isExpiredAt(now)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.EXPIRED, "Challenge expired"))
            }
            if (rec.status == ChallengeStatus.DONE) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "Challenge finished"))
            }
            if (!rec.isParticipant(cur.uid)) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Not a participant"))
            }
            val prevAttempts = rec.attemptsFor(cur.uid)
            if (prevAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left"))
            }
            val attemptsMap = challengeAttempts.getOrPut(rec.id) { LinkedHashMap() }
            val nextSlot = (1..SocialConfig.CHALLENGE_MAX_ATTEMPTS)
                .firstOrNull { !attemptsMap.containsKey("${cur.uid}_$it") }
                ?: return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left"))
            val attemptDocId = "${cur.uid}_$nextSlot"
            attemptsMap[attemptDocId] = FakeSocialWorld.ChallengeAttemptEntry(uid = cur.uid, score = 0, atMs = now)
            val receiverUpdated = if (cur.uid == rawRec.toUid) {
                rawRec.copy(
                    toName = cur.nickname,
                    toOrb = cur.avatarOrb,
                    status = ChallengeStatus.ACCEPTED
                )
            } else rawRec
            val updatedRec = materializeWithAttempts(receiverUpdated, now)
            challenges[rawRec.id] = updatedRec
            val nextCache = listOf(updatedRec) + cur.challengesCache.filterNot { c -> c.id == updatedRec.id }
            store.update {
                it.copy(challengesCache = listOf(updatedRec) + it.challengesCache.filterNot { c -> c.id == updatedRec.id })
            }
            refreshIncomingChallengeCount(nextCache, cur.uid, now)
            _activeChallenge.value = active.copy(reservedAttemptDocId = attemptDocId)
            Result.success(Unit)
        }
    }

    override suspend fun giveUpChallenge(challengeId: String): Result<ChallengeRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val rawRec = challenges[challengeId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found"))
        val now = nowMs()
        if (rawRec.isExpiredAt(now)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.EXPIRED, "Challenge expired"))
        }
        if (rawRec.fromUid == cur.uid || rawRec.toUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Only recipient can give up"))
        }
        val updated = materializeWithAttempts(
            rawRec.copy(
                toName = cur.nickname,
                toOrb = cur.avatarOrb,
                status = ChallengeStatus.DONE
            ),
            now
        )
        challenges[challengeId] = updated
        val nextCache = listOf(updated) + cur.challengesCache.filterNot { c -> c.id == challengeId }
        store.update {
            it.copy(challengesCache = listOf(updated) + it.challengesCache.filterNot { c -> c.id == challengeId })
        }
        refreshIncomingChallengeCount(nextCache, cur.uid, now)
        if (_activeChallenge.value?.challengeId == challengeId) {
            _activeChallenge.value = null
        }
        Result.success(updated)
    }

    override fun clearActiveChallenge() {
        _activeChallenge.value = null
    }

    override suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> {
        val active = _activeChallenge.value ?: return Result.success(null)
        var newlyUnlockedRivalSlayer = false
        var updatedOutcome: ChallengeAttemptOutcome? = null

        val result = mutex.withLock {
            if (simulateNetworkError) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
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
            val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val attemptsMap = challengeAttempts.getOrPut(rec.id) { LinkedHashMap() }
            val reservedId = active.reservedAttemptDocId
            if (reservedId != null && attemptsMap[reservedId]?.let { it.uid == cur.uid && it.score == 0 } == true) {
                attemptsMap[reservedId] = FakeSocialWorld.ChallengeAttemptEntry(uid = cur.uid, score = clamped, atMs = now)
            } else {
                if (prevAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                    return@withLock Result.failure(SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left"))
                }
                val n = prevAttempts.size + 1
                val attemptDocId = "${cur.uid}_$n"
                if (attemptsMap.containsKey(attemptDocId)) {
                    return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Attempt doc immutable"))
                }
                attemptsMap[attemptDocId] = FakeSocialWorld.ChallengeAttemptEntry(uid = cur.uid, score = clamped, atMs = now)
            }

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
                    challengeWinsCount = newWinsCount,
                    pendingChallengeAttempts = it.pendingChallengeAttempts.filterNot { p ->
                        p.uid == cur.uid && p.challengeId == active.challengeId
                    }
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

        val outcome = result.getOrNull()
        if (outcome != null) {
            _activeChallenge.value = null
            if (outcome.won || outcome.totalChallengeWins >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                newlyUnlockedRivalSlayer = onChallengeWinMilestone?.invoke(outcome.totalChallengeWins) ?: false
            }
            val finalOutcome = outcome.copy(rivalSlayerJustUnlocked = newlyUnlockedRivalSlayer)
            _lastChallengeOutcome.value = finalOutcome
            return Result.success(finalOutcome)
        }
        val errReason = (result.exceptionOrNull() as? SocialException)?.reason
        if (errReason == SocialErrorReason.NOT_FOUND ||
            errReason == SocialErrorReason.EXPIRED ||
            errReason == SocialErrorReason.NO_ATTEMPTS_LEFT
        ) {
            _activeChallenge.value = null
            val curUid = store.current().uid
            store.update { st ->
                st.copy(
                    pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                        p.uid == curUid && p.challengeId == active.challengeId
                    }
                )
            }
        } else {
            val curUid = store.current().uid
            if (curUid.isNotBlank()) {
                val pending = com.example.twin.domain.social.PendingChallengeAttempt(
                    uid = curUid,
                    challengeId = active.challengeId,
                    attemptDocId = active.reservedAttemptDocId.orEmpty(),
                    score = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                    atMs = nowMs()
                )
                store.update { st ->
                    val others = st.pendingChallengeAttempts.filterNot { p ->
                        p.uid == pending.uid &&
                            p.challengeId == pending.challengeId &&
                            p.attemptDocId == pending.attemptDocId
                    }
                    st.copy(pendingChallengeAttempts = others + pending)
                }
            }
        }
        return result
    }

    override suspend fun flushPendingChallengeAttempts(): Result<Unit> {
        val cur = store.current()
        if (!cur.hasProfile() || cur.uid.isBlank()) return Result.success(Unit)
        val mine = cur.pendingChallengeAttempts.filter { it.uid == cur.uid }
        if (mine.isEmpty()) return Result.success(Unit)
        val winMilestones = mutableListOf<Int>()
        val result = mutex.withLock {
            if (simulateNetworkError) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
            }
            val now = nowMs()
            val uid = cur.uid
            for (pending in mine) {
                val rawRec = challenges[pending.challengeId]
                if (rawRec == null) {
                    store.update { st ->
                        st.copy(
                            pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                                p.uid == pending.uid && p.challengeId == pending.challengeId && p.attemptDocId == pending.attemptDocId
                            }
                        )
                    }
                    continue
                }
                val rec = materializeWithAttempts(rawRec, now)
                if (rec.isExpiredAt(now) || !rec.isParticipant(uid)) {
                    store.update { st ->
                        st.copy(
                            pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                                p.uid == pending.uid && p.challengeId == pending.challengeId && p.attemptDocId == pending.attemptDocId
                            }
                        )
                    }
                    continue
                }
                val prevAttempts = rec.attemptsFor(uid)
                val clamped = pending.score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
                val attemptsMap = challengeAttempts.getOrPut(rec.id) { LinkedHashMap() }
                val targetId = if (pending.attemptDocId.isNotBlank()) {
                    pending.attemptDocId
                } else {
                    attemptsMap.entries.firstOrNull { it.value.uid == uid && it.value.score == 0 }?.key.orEmpty()
                }
                val existingEntry = if (targetId.isNotBlank()) attemptsMap[targetId] else null
                if (existingEntry != null && existingEntry.uid == uid) {
                    if (existingEntry.score > 0) {
                        store.update { st ->
                            st.copy(
                                pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                                    p.uid == pending.uid && p.challengeId == pending.challengeId && p.attemptDocId == pending.attemptDocId
                                }
                            )
                        }
                        continue
                    }
                    attemptsMap[targetId] = FakeSocialWorld.ChallengeAttemptEntry(uid = uid, score = clamped, atMs = now)
                } else if (prevAttempts.size < SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                    val docId = targetId.ifBlank { "${uid}_${prevAttempts.size + 1}" }
                    attemptsMap[docId] = FakeSocialWorld.ChallengeAttemptEntry(uid = uid, score = clamped, atMs = now)
                } else {
                    store.update { st ->
                        st.copy(
                            pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                                p.uid == pending.uid && p.challengeId == pending.challengeId && p.attemptDocId == pending.attemptDocId
                            }
                        )
                    }
                    continue
                }
                val receiverUpdated = if (uid == rawRec.toUid) {
                    rawRec.copy(toName = cur.nickname, toOrb = cur.avatarOrb, status = ChallengeStatus.ACCEPTED)
                } else rawRec
                val updatedRec = materializeWithAttempts(receiverUpdated, now)
                challenges[rawRec.id] = updatedRec
                val nextAttempts = updatedRec.attemptsFor(uid)
                val bestScore = nextAttempts.maxOrNull() ?: clamped
                val won = clamped > rec.targetScore || bestScore > rec.targetScore
                val firstWin = won && (prevAttempts.maxOrNull() ?: -1) <= rec.targetScore
                val latest = store.current()
                val newWinsCount = if (firstWin) latest.challengeWinsCount + 1 else latest.challengeWinsCount
                val nextCache = listOf(updatedRec) + latest.challengesCache.filterNot { c -> c.id == updatedRec.id }
                store.update { st ->
                    st.copy(
                        challengesCache = listOf(updatedRec) + st.challengesCache.filterNot { c -> c.id == updatedRec.id },
                        challengeWinsCount = newWinsCount,
                        pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                            p.uid == pending.uid && p.challengeId == pending.challengeId && p.attemptDocId == pending.attemptDocId
                        }
                    )
                }
                refreshIncomingChallengeCount(nextCache, uid, now)
                if (_activeChallenge.value?.challengeId == pending.challengeId) {
                    _activeChallenge.value = null
                }
                if (won || newWinsCount >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                    winMilestones.add(newWinsCount)
                }
            }
            Result.success(Unit)
        }
        if (result.isSuccess) {
            for (wins in winMilestones) {
                onChallengeWinMilestone?.invoke(wins)
            }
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
        val cur = store.current()
        if (!cur.hasProfile() || cur.friendUids.isEmpty()) return null
        val entries = if (cur.friendsCache.isNotEmpty() && cur.friendsCacheMetric == LeaderboardMetric.ALL_TIME) {
            cur.friendsCache
        } else {
            val snap = loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = false).getOrNull() ?: return null
            if (snap.fromCache && store.current().friendsCacheMetric != LeaderboardMetric.ALL_TIME) return null
            snap.entries
        }
        return SocialLeaderboardSorter.pickBestFriendRival(entries, myBest)
    }

    override suspend fun checkAndRecordRankImprovement(newScore: Int, previousBest: Int?): PassedRivalInfo? {
        val cur = store.current()
        if (!cur.hasProfile() || newScore <= 0) return null
        val cachedMeBest = if (cur.friendsCacheMetric == LeaderboardMetric.ALL_TIME) {
            cur.friendsCache.firstOrNull { it.isMe }?.score
        } else null
        val prevBest = previousBest ?: cachedMeBest ?: cur.best
        val isAllTimeBeat = newScore > prevBest

        if (cur.squadIds.isNotEmpty()) {
            val prevRanks = cur.lastSquadRanks
            val refreshedSquads = loadMySquads(forceRefresh = true).getOrNull()
            if (refreshedSquads != null) {
                val newRanks = refreshedSquads.mapNotNull { sq -> sq.myRank?.let { sq.squadId to it } }.toMap()
                val passedMembers = if (prevRanks.isNotEmpty()) {
                    val improved = refreshedSquads.firstOrNull { sq ->
                        val prev = prevRanks[sq.squadId]
                        val curRank = sq.myRank
                        prev != null && curRank != null && curRank in 1 until prev
                    }
                    if (improved != null) {
                        val curRank = improved.myRank!!
                        val detail = loadSquadDetail(improved.squadId, LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrNull()
                        val member = detail?.members?.firstOrNull { !it.isMe && it.rank == curRank + 1 }
                            ?: detail?.members?.lastOrNull { !it.isMe && it.rank > curRank }
                        if (member != null) mapOf(improved.squadId to member) else emptyMap()
                    } else emptyMap()
                } else emptyMap()
                val squadPassed = if (prevRanks.isNotEmpty()) {
                    SocialLeaderboardSorter.computePassedSquadRival(prevRanks, refreshedSquads, passedMembers)
                } else null
                store.update { it.copy(lastSquadRanks = newRanks) }
                if (squadPassed != null) {
                    val knownFriends = cur.friendUids + friendEdges[cur.uid].orEmpty()
                    val enriched = if (squadPassed.passedUid != null && squadPassed.passedUid in knownFriends) {
                        squadPassed.copy(isFriend = true)
                    } else squadPassed
                    _lastPassedRival.value = enriched
                    return enriched
                }
            }
        }

        if (isAllTimeBeat && cur.friendUids.isNotEmpty()) {
            val prevFriends = if (cur.friendsCacheMetric == LeaderboardMetric.ALL_TIME) cur.friendsCache else emptyList()
            val snap = loadFriendsLeaderboard(LeaderboardMetric.ALL_TIME, forceRefresh = true).getOrNull()
            if (snap != null && (!snap.fromCache || cur.friendsCacheMetric == LeaderboardMetric.ALL_TIME)) {
                val friendPassed = SocialLeaderboardSorter.computePassedFriendRival(
                    previousEntries = prevFriends,
                    refreshedEntries = snap.entries,
                    previousBest = prevBest,
                    newScore = newScore
                )
                if (friendPassed != null) {
                    _lastPassedRival.value = friendPassed
                    return friendPassed
                }
            }
        }

        _lastPassedRival.value = null
        return null
    }

    override fun clearPassedRival() {
        _lastPassedRival.value = null
    }

    override suspend fun syncFcmToken(token: String?): Result<Unit> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (cur.uid.isBlank() || !cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val rawToken = (token ?: cur.fcmToken).trim()
        if (rawToken.length > 512) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "FCM token too long"))
        }
        val now = nowMs()
        val tzOffset = TwinNotificationHelper.currentTzOffsetMinutes(now)
        if (tzOffset !in -840..840) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Invalid timezone offset"))
        }
        world.privateFcmByUid[cur.uid] = FakeSocialWorld.FakeFcmDoc(
            token = rawToken,
            tzOffsetMinutes = tzOffset,
            notificationsEnabled = cur.notificationsEnabled,
            notifyFriendsSquads = cur.notifyFriendsSquads,
            notifyChallenges = cur.notifyChallenges,
            notifyWorldRank = cur.notifyWorldRank,
            updatedAtMs = now
        )
        store.update { it.copy(fcmToken = rawToken) }
        Result.success(Unit)
    }

    override suspend fun clearFcmToken(): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (cur.uid.isNotBlank()) {
            world.privateFcmByUid.remove(cur.uid)
        }
        store.update { it.copy(fcmToken = "") }
        Result.success(Unit)
    }

    /**
     * Mirrors `firestore.rules` `users/{uid}/private/{docId}` client write restriction (F2 / X5):
     * owner may read/delete any doc, but may create/update ONLY `fcm` (never `pushRate`).
     */
    suspend fun writePrivateDocForTest(docId: String, data: Map<String, Any?>): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (cur.uid.isBlank()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Sign in required"))
        }
        if (docId != "fcm") {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Only private/fcm is client-writable"))
        }
        world.privateDocsByUid.getOrPut(cur.uid) { LinkedHashMap() }[docId] = data
        Result.success(Unit)
    }

    /**
     * Mirrors `firestore.rules` `users/{uid}` direct score write validation (F2 / X3)
     * including explicit `bestServerAtMs` comparison against simulated server `nowMs()`.
     */
    suspend fun writeUserScoreDirectForTest(
        best: Int,
        durationMs: Long?,
        bestServerAtMs: Long?,
        runHash: String?
    ): Result<Unit> = mutex.withLock {
        val cur = store.current()
        if (cur.uid.isBlank() || !cur.hasProfile()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        if (best !in 0..SocialConfig.MAX_PLAUSIBLE_SCORE) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Invalid score"))
        }
        if (best < cur.best) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Score cannot decrease"))
        }
        if (best > 0 && (durationMs == null || !ScorePlausibility.isStrictlyPlausible(best, durationMs))) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Invalid duration for score"))
        }
        if (runHash != null && !ScorePlausibility.isValidRunHash(runHash)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Invalid runHash"))
        }
        if (best > ScorePlausibility.RUN_HASH_REQUIRED_ABOVE && !ScorePlausibility.isValidRunHash(runHash)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "runHash required above 150"))
        }
        val serverNow = nowMs()
        if (best > cur.best) {
            if (bestServerAtMs == null || bestServerAtMs != serverNow) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "bestServerAt must equal server time"))
            }
            val prevServerAt = world.bestServerAtMsByUid[cur.uid]
            if (cur.best > 0 && prevServerAt != null &&
                (best - cur.best).toLong() * ScorePlausibility.MIN_MS_PER_POINT > serverNow - prevServerAt
            ) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Score jump rejected"))
            }
            world.bestServerAtMsByUid[cur.uid] = serverNow
        }
        Result.success(Unit)
    }

    /**
     * Mirrors `firestore.rules` `challenges/{id}/attempts/{doc}` clock skew check (F2: ±5 s).
     */
    fun validateChallengeAttemptAtMsForTest(atMs: Long): Boolean {
        val serverNow = nowMs()
        return atMs >= serverNow - ScorePlausibility.ATTEMPT_CLOCK_SKEW_MS &&
            atMs <= serverNow + ScorePlausibility.ATTEMPT_CLOCK_SKEW_MS
    }

    /**
     * Simulates an Admin SDK moderation update (`users/{uid}.hidden = true/false`).
     * Not exposed on [SocialBackend] because clients cannot write `hidden`.
     */
    fun setUserHiddenForModeration(targetUid: String, hidden: Boolean) {
        usersByUid[targetUid]?.let { existing ->
            usersByUid[targetUid] = existing.copy(hidden = hidden)
        }
        squads.values.forEach { sq ->
            sq.members[targetUid]?.let { m ->
                sq.members[targetUid] = m.copy(hidden = hidden)
            }
        }
        memoryFriendsCache = null
        memoryWorldCache.clear()
    }

    override suspend fun sendGift(toUid: String): Result<GiftRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (!cur.hasProfile() || cur.uid.isBlank()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Create a profile first"))
        }
        if (toUid.isBlank()) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        }
        if (toUid == cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Cannot gift yourself"))
        }
        if (toUid in cur.blockedUids) {
            return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
        }
        val iHaveThem = toUid in friendEdges[cur.uid].orEmpty()
        val theyHaveMe = cur.uid in friendEdges[toUid].orEmpty()
        if (!iHaveThem || !theyHaveMe) {
            return@withLock Result.failure(SocialException(SocialErrorReason.FRIEND_REQUIRED, "You can only gift mutual friends"))
        }
        val now = nowMs()
        val dayKey = UtcDayClock.dayKey(now)
        val giftId = UtcDayClock.giftId(cur.uid, toUid, dayKey)
        if (world.gifts.containsKey(giftId)) {
            return@withLock Result.failure(SocialException(SocialErrorReason.ALREADY_REQUESTED, "Already sent a gift to this friend today"))
        }
        val sentCountToday = world.gifts.values.count { it.fromUid == cur.uid && it.dayKey == dayKey }
        if (sentCountToday >= SocialConfig.GIFT_MAX_SENDS_PER_DAY) {
            return@withLock Result.failure(SocialException(SocialErrorReason.RATE_LIMITED, "Daily gift limit reached"))
        }
        val record = GiftRecord(
            id = giftId,
            fromUid = cur.uid,
            toUid = toUid,
            fromName = cur.nickname,
            fromOrb = cur.avatarOrb,
            dayKey = dayKey,
            coinAmount = SocialConfig.GIFT_COIN_AMOUNT,
            status = GiftStatus.PENDING,
            createdAtMs = now
        )
        world.gifts[giftId] = record
        Result.success(record)
    }

    override suspend fun loadIncomingGifts(forceRefresh: Boolean): Result<List<GiftRecord>> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (cur.uid.isBlank()) {
            return@withLock Result.success(emptyList())
        }
        val list = world.gifts.values
            .filter { it.toUid == cur.uid && it.status == GiftStatus.PENDING && it.fromUid !in cur.blockedUids }
            .sortedByDescending { it.createdAtMs }
            .take(SocialConfig.GIFT_LIST_LIMIT)
        _incomingGiftCount.value = list.size
        Result.success(list)
    }

    override suspend fun loadSentGiftRecipientUidsToday(forceRefresh: Boolean): Result<Set<String>> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        if (cur.uid.isBlank()) {
            return@withLock Result.success(emptySet())
        }
        val dayKey = UtcDayClock.dayKey(nowMs())
        val sent = world.gifts.values
            .filter { it.fromUid == cur.uid && it.dayKey == dayKey }
            .map { it.toUid }
            .toSet()
        Result.success(sent)
    }

    override suspend fun claimGift(giftId: String): Result<GiftRecord> = mutex.withLock {
        if (simulateNetworkError) {
            return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Offline"))
        }
        val cur = store.current()
        val existing = world.gifts[giftId]
            ?: return@withLock Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Gift not found"))
        if (existing.toUid != cur.uid) {
            return@withLock Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Not your gift"))
        }
        if (existing.status != GiftStatus.PENDING) {
            return@withLock Result.failure(SocialException(SocialErrorReason.ALREADY_ADDED, "Gift already claimed"))
        }
        val claimed = existing.copy(status = GiftStatus.CLAIMED, claimedAtMs = nowMs())
        world.gifts[giftId] = claimed
        _incomingGiftCount.value = world.gifts.values.count {
            it.toUid == cur.uid && it.status == GiftStatus.PENDING && it.fromUid !in cur.blockedUids
        }
        Result.success(claimed)
    }

    override suspend fun runBackendSelfTest(): List<BackendSelfTestStep> = mutex.withLock {
        val cur = store.current()
        val steps = mutableListOf<BackendSelfTestStep>()
        val uid = cur.uid.takeIf { it.isNotBlank() }
        if (uid == null) {
            steps.add(BackendSelfTestStep("Sign-in check", BackendSelfTestStatus.SKIP, "Local test mode (no active session)"))
            return@withLock steps
        }
        steps.add(BackendSelfTestStep("Sign-in check", BackendSelfTestStatus.PASS, "FAKE local uid=${uid.take(8)}"))
        if (!cur.hasProfile()) {
            steps.add(BackendSelfTestStep("Write my profile (merge)", BackendSelfTestStatus.SKIP, "Create a profile first"))
        } else {
            steps.add(BackendSelfTestStep("Write my profile (merge)", BackendSelfTestStatus.PASS, "FAKE local merge OK (no score changed)"))
        }
        val me = usersByUid[uid]
        if (me != null) {
            steps.add(BackendSelfTestStep("Read my profile", BackendSelfTestStatus.PASS, "FAKE best=${me.best}, discoverable=${me.discoverable}"))
        } else {
            steps.add(BackendSelfTestStep("Read my profile", BackendSelfTestStatus.SKIP, "No local profile doc"))
        }
        val friendUid = (cur.friendUids + friendEdges[uid].orEmpty()).firstOrNull { it != uid }
        if (friendUid == null) {
            steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.SKIP, "No friends yet"))
        } else {
            val f = usersByUid[friendUid]
            if (f != null) {
                steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.PASS, "FAKE uid=${friendUid.take(8)}, best=${f.best}, discoverable=${f.discoverable}"))
            } else {
                steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.FAIL, "NOT_FOUND: friend doc missing"))
            }
        }
        steps
    }
}
