package com.example.twin.platform.social

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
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
import com.example.twin.platform.analytics.CrashReporter
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Production Firebase Auth (anonymous) + Firestore + App Check implementation of [SocialBackend].
 * Note: Only performs anonymous sign-in when the player explicitly creates a profile or joins a social feature.
 */
class FirebaseSocialBackend(
    private val context: Context,
    private val store: SocialStore,
    private val crashReporter: CrashReporter? = null,
    private val onChallengeWinMilestone: (suspend (Int) -> Boolean)? = null
) : SocialBackend {

    override val isRealBackend: Boolean = true

    private val mutex = Mutex()
    private var appCheckInstalled = false
    private var lastWriteAtMs = 0L
    private var memoryFriendsCache: FriendsLeaderboardSnapshot? = null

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

    private fun ensureFirebaseReady(): Boolean {
        val apps = FirebaseApp.getApps(context)
        if (apps.isEmpty()) {
            runCatching { FirebaseApp.initializeApp(context) }
        }
        val ready = FirebaseApp.getApps(context).isNotEmpty()
        if (ready && !appCheckInstalled) {
            appCheckInstalled = true
            runCatching {
                val factory = if (BuildConfig.DEBUG) {
                    DebugAppCheckProviderFactory.getInstance()
                } else {
                    PlayIntegrityAppCheckProviderFactory.getInstance()
                }
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
            }.onFailure { crashReporter?.recordNonFatal(it) }
        }
        return ready
    }

    private fun auth(): FirebaseAuth = FirebaseAuth.getInstance()
    private fun db(): FirebaseFirestore = FirebaseFirestore.getInstance()

    private val squadsAndChallenges by lazy {
        FirebaseSocialSquadsChallenges(
            store = store,
            dbProvider = { db() },
            ensureReady = { ensureFirebaseReady() },
            ensureAuthUid = { ensureSignedInInternal() },
            activeChallengeState = _activeChallenge,
            lastChallengeOutcomeState = _lastChallengeOutcome,
            lastPassedRivalState = _lastPassedRival,
            onChallengeWinMilestone = onChallengeWinMilestone,
            crashReporter = crashReporter
        )
    }

    override suspend fun restoreLocalSession() {
        withContext(Dispatchers.IO) {
            val cur = store.current()
            if (ensureFirebaseReady()) {
                val authUser = runCatching { auth().currentUser }.getOrNull()
                if (cur.uid.isNotBlank() && authUser != null && authUser.uid != cur.uid) {
                    // Backup or stale uid mismatch (B3 safety): clear local social identity cleanly.
                    store.clearIdentityAndCaches()
                    _profile.value = null
                    return@withContext
                }
            }
            _profile.value = cur.toSocialProfile(isLocalOnly = false)
            if (cur.pendingInviteRaw.isNotBlank()) {
                _pendingInvite.value = CodeUtils.parseInviteFromInput(cur.pendingInviteRaw)
            }
        }
    }

    override suspend fun ensureSignedIn(): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            ensureSignedInInternal()
        }
    }

    private suspend fun ensureSignedInInternal(): Result<String> {
        if (!ensureFirebaseReady()) {
            return Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Firebase not configured"))
        }
        return runCatching {
            val current = auth().currentUser
            if (current != null) {
                current.uid
            } else {
                val authRes = auth().signInAnonymously().await()
                val uid = authRes.user?.uid ?: error("Anonymous sign-in returned null user")
                store.update { it.copy(uid = uid) }
                uid
            }
        }.onFailure { crashReporter?.recordNonFatal(it) }
    }

    override suspend fun createProfile(
        nickname: String,
        avatarOrb: String,
        localBestScore: Int,
        lifetimeRuns: Int
    ): Result<SocialProfile> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanName = when (val vr = NicknameValidator.validate(nickname)) {
                is NicknameValidationResult.Valid -> vr.cleaned
                else -> return@withLock Result.failure(
                    SocialException(SocialErrorReason.INVALID_NICKNAME, "Invalid nickname")
                )
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()

            var allocatedCode: String? = null
            for (attempt in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
                val candidate = CodeUtils.generateFriendCode()
                val codeRef = firestore.collection("friendCodes").document(candidate)
                val claimed = runCatching {
                    firestore.runTransaction { tx ->
                        val snap = tx.get(codeRef)
                        if (snap.exists()) {
                            false
                        } else {
                            tx.set(codeRef, mapOf("uid" to uid, "createdAt" to System.currentTimeMillis()))
                            true
                        }
                    }.await()
                }.getOrDefault(false)
                if (claimed) {
                    allocatedCode = candidate
                    break
                }
            }
            val code = allocatedCode ?: return@withLock Result.failure(
                SocialException(SocialErrorReason.NETWORK_ERROR, "Could not allocate friend code")
            )

            val now = System.currentTimeMillis()
            val week = WeekClock.weekId(now)
            val clampedBest = localBestScore.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val userPayload = mapOf(
                "uid" to uid,
                "name" to cleanName,
                "avatarOrb" to avatarOrb,
                "friendCode" to code,
                "best" to clampedBest,
                "weekId" to week,
                "weekBest" to clampedBest,
                "lifetimeRuns" to lifetimeRuns,
                "createdAtMs" to now,
                "bestAtMs" to now
            )

            return@withLock runCatching {
                firestore.collection("users").document(uid).set(userPayload, SetOptions.merge()).await()
                val prof = SocialProfile(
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
                    isLocalOnly = false
                )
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
                _profile.value = prof
                prof
            }.onFailure { crashReporter?.recordNonFatal(it) }
        }
    }

    override suspend fun updateProfile(nickname: String, avatarOrb: String): Result<SocialProfile> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanName = when (val vr = NicknameValidator.validate(nickname)) {
                is NicknameValidationResult.Valid -> vr.cleaned
                else -> return@withLock Result.failure(
                    SocialException(SocialErrorReason.INVALID_NICKNAME, "Invalid nickname")
                )
            }
            val cur = store.current()
            if (!cur.hasProfile()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()

            return@withLock runCatching {
                val batch = firestore.batch()
                batch.set(
                    firestore.collection("users").document(uid),
                    mapOf("name" to cleanName, "avatarOrb" to avatarOrb),
                    SetOptions.merge()
                )
                cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { squadId ->
                    val memberRef = firestore.collection("squads").document(squadId)
                        .collection("members").document(uid)
                    batch.set(memberRef, mapOf("name" to cleanName, "avatarOrb" to avatarOrb), SetOptions.merge())
                }
                batch.commit().await()

                val updated = cur.toSocialProfile(isLocalOnly = false)!!.copy(name = cleanName, avatarOrb = avatarOrb)
                store.update { it.copy(nickname = cleanName, avatarOrb = avatarOrb) }
                _profile.value = updated
                memoryFriendsCache = null
                updated
            }.onFailure { crashReporter?.recordNonFatal(it) }
        }
    }

    override suspend fun submitBest(score: Int, lifetimeRuns: Int?): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!cur.hasProfile()) return@withLock Result.success(Unit)
            val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val now = System.currentTimeMillis()
            if (now - lastWriteAtMs < SocialConfig.WRITE_COOLDOWN_MS) {
                store.update { it.copy(pendingBestScore = maxOf(it.pendingBestScore, clamped)) }
                return@withLock Result.failure(SocialException(SocialErrorReason.RATE_LIMITED, "Rate limited"))
            }
            val uid = ensureSignedInInternal().getOrElse {
                store.update { st -> st.copy(pendingBestScore = maxOf(st.pendingBestScore, clamped)) }
                return@withLock Result.failure(it)
            }
            val firestore = db()
            val week = WeekClock.weekId(now)
            val nextBest = maxOf(cur.best, clamped)
            val nextWeekBest = if (cur.weekId == week) maxOf(cur.weekBest, clamped) else clamped
            val nextBestAt = if (clamped > cur.best || cur.bestAtMs == 0L) now else cur.bestAtMs
            val nextRuns = lifetimeRuns ?: (cur.lifetimeRuns + 1)

            return@withLock runCatching {
                val batch = firestore.batch()
                val scoreFields = mapOf(
                    "uid" to uid,
                    "name" to cur.nickname,
                    "avatarOrb" to cur.avatarOrb,
                    "friendCode" to cur.friendCode,
                    "best" to nextBest,
                    "weekId" to week,
                    "weekBest" to nextWeekBest,
                    "lifetimeRuns" to nextRuns,
                    "bestAtMs" to nextBestAt
                )
                batch.set(firestore.collection("users").document(uid), scoreFields, SetOptions.merge())
                cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { squadId ->
                    val memberRef = firestore.collection("squads").document(squadId)
                        .collection("members").document(uid)
                    batch.set(memberRef, scoreFields, SetOptions.merge())
                }
                batch.commit().await()
                lastWriteAtMs = now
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
                _profile.value = store.current().toSocialProfile(isLocalOnly = false)
                memoryFriendsCache = null
            }.onFailure {
                store.update { st -> st.copy(pendingBestScore = maxOf(st.pendingBestScore, clamped)) }
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    override suspend fun flushPendingBest(): Result<Unit> {
        val pending = store.current().pendingBestScore
        if (pending <= 0) return Result.success(Unit)
        return submitBest(pending)
    }

    override suspend fun deleteProfile(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!ensureFirebaseReady()) {
                store.clearIdentityAndCaches()
                _profile.value = null
                return@withLock Result.success(Unit)
            }
            val uid = auth().currentUser?.uid ?: cur.uid
            return@withLock runCatching {
                val firestore = db()
                if (uid.isNotBlank()) {
                    val friendDocs = firestore.collection("users").document(uid)
                        .collection("friends").get().await().documents
                    val batch = firestore.batch()
                    friendDocs.forEach { d ->
                        batch.delete(d.reference)
                        batch.delete(firestore.collection("users").document(d.id).collection("friends").document(uid))
                    }
                    cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { squadId ->
                        batch.delete(firestore.collection("squads").document(squadId).collection("members").document(uid))
                    }
                    if (cur.friendCode.isNotBlank()) {
                        batch.delete(firestore.collection("friendCodes").document(cur.friendCode))
                    }
                    batch.delete(firestore.collection("users").document(uid))
                    batch.commit().await()
                    runCatching { auth().currentUser?.delete()?.await() }
                }
                memoryFriendsCache = null
                _profile.value = null
                _pendingInvite.value = null
                _activeChallenge.value = null
                store.clearIdentityAndCaches()
            }.onFailure { crashReporter?.recordNonFatal(it) }
        }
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

    override suspend fun findPlayerByCode(rawCode: String): Result<FriendLookupResult> = withContext(Dispatchers.IO) {
        val code = CodeUtils.normalizeFriendCode(rawCode)
            ?: return@withContext Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid friend code"))
        ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val firestore = db()
        return@withContext runCatching {
            val codeSnap = firestore.collection("friendCodes").document(code).get().await()
            val targetUid = codeSnap.getString("uid")
                ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Player not found")
            val cur = store.current()
            if (targetUid == cur.uid) {
                throw SocialException(SocialErrorReason.SELF_ACTION, "That is your own code")
            }
            if (targetUid in cur.blockedUids) {
                throw SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked")
            }
            val userSnap = firestore.collection("users").document(targetUid).get().await()
            if (!userSnap.exists()) {
                throw SocialException(SocialErrorReason.NOT_FOUND, "Player not found")
            }
            FriendLookupResult(
                uid = targetUid,
                name = userSnap.getString("name") ?: "Player",
                avatarOrb = userSnap.getString("avatarOrb") ?: "orb_classic",
                friendCode = userSnap.getString("friendCode") ?: code,
                best = (userSnap.getLong("best") ?: 0L).toInt(),
                weekBest = (userSnap.getLong("weekBest") ?: 0L).toInt(),
                weekId = userSnap.getString("weekId") ?: WeekClock.weekId()
            )
        }.onFailure { crashReporter?.recordNonFatal(it) }
    }

    override suspend fun addFriend(targetUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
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
            if (targetUid !in cur.friendUids && cur.friendUids.size >= SocialConfig.FRIENDS_MAX) {
                return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Friend limit reached"))
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()
            return@withLock runCatching {
                val myFriendRef = firestore.collection("users").document(uid).collection("friends").document(targetUid)
                val theirFriendRef = firestore.collection("users").document(targetUid).collection("friends").document(uid)
                val now = System.currentTimeMillis()
                try {
                    val batch = firestore.batch()
                    batch.set(myFriendRef, mapOf("addedAtMs" to now, "uid" to targetUid))
                    batch.set(theirFriendRef, mapOf("addedAtMs" to now, "uid" to uid))
                    batch.commit().await()
                } catch (t: Throwable) {
                    Log.w("TwinSocial", "Mutual write fell back to local edge + invite doc", t)
                    myFriendRef.set(mapOf("addedAtMs" to now, "uid" to targetUid)).await()
                    runCatching {
                        firestore.collection("invites").add(
                            mapOf("fromUid" to uid, "toUid" to targetUid, "createdAtMs" to now, "type" to "friend")
                        ).await()
                    }
                }
                store.update {
                    it.copy(friendUids = it.friendUids + targetUid, hasCompletedSocialAction = true)
                }
                memoryFriendsCache = null
            }.onFailure { crashReporter?.recordNonFatal(it) }
        }
    }

    override suspend fun loadFriendsLeaderboard(
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<FriendsLeaderboardSnapshot> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val mem = memoryFriendsCache
        if (!forceRefresh && mem != null && mem.metric == metric && now - mem.updatedAtMs < SocialConfig.FRIENDS_CACHE_TTL_MS) {
            return@withContext Result.success(mem)
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.success(FriendsLeaderboardSnapshot(emptyList(), now, false, metric))
        }
        val uid = ensureSignedInInternal().getOrElse {
            return@withContext if (cur.friendsCache.isNotEmpty()) {
                Result.success(FriendsLeaderboardSnapshot(cur.friendsCache, cur.friendsCacheUpdatedAtMs, true, metric))
            } else {
                Result.failure(it)
            }
        }
        val firestore = db()
        return@withContext runCatching {
            val edgeIds = firestore.collection("users").document(uid).collection("friends").get().await()
                .documents.map { it.id }
            val allFriendIds = (cur.friendUids + edgeIds).filter { it !in cur.blockedUids && it != uid }.distinct()
            val uids = (listOf(uid) + allFriendIds).distinct()
            val rawPlayers = mutableListOf<RawSocialPlayer>()
            SocialLeaderboardSorter.chunkUids(uids).forEach { chunk ->
                val docs = firestore.collection("users")
                    .whereIn(FieldPath.documentId(), chunk)
                    .get()
                    .await()
                    .documents
                docs.forEach { d -> rawPlayers.add(d.toRawSocialPlayer()) }
            }
            val entries = SocialLeaderboardSorter.buildFriendsEntries(
                meUid = uid,
                players = rawPlayers,
                metric = metric,
                currentWeekId = WeekClock.weekId(now),
                nowMs = now
            )
            val snap = FriendsLeaderboardSnapshot(entries, now, fromCache = false, metric = metric)
            memoryFriendsCache = snap
            store.update {
                it.copy(
                    friendUids = allFriendIds.toSet(),
                    friendsCache = entries,
                    friendsCacheMetric = metric,
                    friendsCacheUpdatedAtMs = now
                )
            }
            snap
        }.recoverCatching { err ->
            crashReporter?.recordNonFatal(err)
            if (cur.friendsCache.isNotEmpty()) {
                FriendsLeaderboardSnapshot(cur.friendsCache, cur.friendsCacheUpdatedAtMs, fromCache = true, metric = metric)
            } else {
                throw err
            }
        }
    }

    override suspend fun removeFriend(targetUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cur = store.current()
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val firestore = db()
        return@withContext runCatching {
            val batch = firestore.batch()
            batch.delete(firestore.collection("users").document(uid).collection("friends").document(targetUid))
            batch.delete(firestore.collection("users").document(targetUid).collection("friends").document(uid))
            batch.commit().await()
            store.update {
                it.copy(
                    friendUids = it.friendUids - targetUid,
                    friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
                )
            }
            memoryFriendsCache = null
        }.onFailure { crashReporter?.recordNonFatal(it) }
    }

    override suspend fun blockUser(targetUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        store.update {
            it.copy(
                blockedUids = it.blockedUids + targetUid,
                friendUids = it.friendUids - targetUid,
                friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
            )
        }
        memoryFriendsCache = null
        runCatching { removeFriend(targetUid) }
        Result.success(Unit)
    }

    override suspend fun reportUser(targetUid: String, reason: ReportReason): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        return@withContext runCatching {
            db().collection("reports").add(
                mapOf(
                    "reporterUid" to uid,
                    "targetUid" to targetUid,
                    "reason" to reason.name,
                    "createdAtMs" to System.currentTimeMillis()
                )
            ).await()
            Unit
        }.onFailure { crashReporter?.recordNonFatal(it) }
    }

    // --- P3 Squads & P4 Challenges delegates ---

    override suspend fun createSquad(name: String): Result<SquadSummary> = squadsAndChallenges.createSquad(name)
    override suspend fun joinSquad(rawCode: String): Result<SquadSummary> = squadsAndChallenges.joinSquad(rawCode)
    override suspend fun loadMySquads(forceRefresh: Boolean): Result<List<SquadSummary>> =
        squadsAndChallenges.loadMySquads(forceRefresh)

    override suspend fun loadSquadDetail(
        squadId: String,
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<SquadDetail> = squadsAndChallenges.loadSquadDetail(squadId, metric, forceRefresh)

    override suspend fun leaveSquad(squadId: String): Result<Unit> = squadsAndChallenges.leaveSquad(squadId)
    override suspend fun renameSquad(squadId: String, newName: String): Result<Unit> =
        squadsAndChallenges.renameSquad(squadId, newName)

    override suspend fun removeSquadMember(squadId: String, memberUid: String): Result<Unit> =
        squadsAndChallenges.removeSquadMember(squadId, memberUid)

    override suspend fun createChallenge(score: Int, toUid: String?): Result<ChallengeRecord> =
        squadsAndChallenges.createChallenge(score, toUid)

    override suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord> =
        squadsAndChallenges.getChallengeByCode(rawCode)

    override suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> =
        squadsAndChallenges.acceptChallenge(challengeId, alsoAddFriend)

    override suspend fun startChallengeRun(challenge: ChallengeRecord) =
        squadsAndChallenges.startChallengeRun(challenge)

    override fun clearActiveChallenge() {
        _activeChallenge.value = null
    }

    override suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> =
        squadsAndChallenges.recordChallengeAttempt(score)

    override suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> =
        squadsAndChallenges.loadMyChallenges(forceRefresh)

    override suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> =
        squadsAndChallenges.createRematch(previous)

    override fun clearLastChallengeOutcome() {
        _lastChallengeOutcome.value = null
    }

    override suspend fun bestFriendRival(myBest: Int): RivalPromptInfo? =
        SocialLeaderboardSorter.pickBestFriendRival(store.current().friendsCache, myBest)

    override suspend fun checkAndRecordRankImprovement(newScore: Int): PassedRivalInfo? =
        squadsAndChallenges.checkAndRecordRankImprovement(newScore)

    override fun clearPassedRival() {
        _lastPassedRival.value = null
    }
}

internal fun DocumentSnapshot.toRawSocialPlayer(): RawSocialPlayer {
    return RawSocialPlayer(
        uid = getString("uid") ?: id,
        name = getString("name") ?: "Player",
        avatarOrb = getString("avatarOrb") ?: "orb_classic",
        friendCode = getString("friendCode") ?: "",
        best = (getLong("best") ?: 0L).toInt(),
        weekId = getString("weekId") ?: WeekClock.weekId(),
        weekBest = (getLong("weekBest") ?: 0L).toInt(),
        bestAtMs = getLong("bestAtMs") ?: 0L
    )
}
