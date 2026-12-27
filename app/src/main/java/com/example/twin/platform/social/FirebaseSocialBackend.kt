package com.example.twin.platform.social

import android.content.Context
import com.example.BuildConfig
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
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.notifications.TwinNotificationHelper
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val REAUTH_MAX_AGE_MS = 5 * 60 * 1000L

/**
 * Production Firebase Auth (anonymous) + Firestore + App Check implementation of [SocialBackend].
 * Note: Only performs anonymous sign-in when the player explicitly creates a profile or joins a social feature.
 * Never writes into another user's `users/{otherUid}/friends` subcollection.
 */
class FirebaseSocialBackend(
    private val context: Context,
    private val store: SocialStore,
    private val crashReporter: CrashReporter? = null,
    private val onChallengeWinMilestone: (suspend (Int) -> Boolean)? = null,
    private val onCloudBestRestored: (suspend (Int) -> Unit)? = null,
    private val onLocalIdentityCleared: (suspend () -> Unit)? = null,
    private val walletSyncBridge: WalletSyncBridge? = null
) : SocialBackend {

    override val isRealBackend: Boolean = true
    override val isAvailable: Boolean = true

    private val mutex = Mutex()
    private var appCheckInstalled = false
    private var appCheckStatusLabel: String = "Not initialized"
    @Volatile
    private var lastBackendError: String? = null
    @Volatile
    private var lastSuccessfulReadAtMs: Long? = null
    @Volatile
    private var cloudBestRestorePending: Boolean = false
    private var lastWriteAtMs = 0L
    private val searchTimestampsMs = ArrayDeque<Long>()
    private var memoryFriendsCache: FriendsLeaderboardSnapshot? = null
    private val memoryWorldCache = LinkedHashMap<String, WorldLeaderboardSnapshot>()
    private var memoryRequestsCache: FriendRequestsSnapshot? = null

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

    private val _backendStatus = MutableStateFlow(buildBackendStatus())
    override val backendStatus: StateFlow<BackendStatusInfo> = _backendStatus.asStateFlow()

    private fun buildBackendStatus(
        uidOverride: String? = null,
        errorOverride: String? = lastBackendError
    ): BackendStatusInfo {
        val app = runCatching { FirebaseApp.getApps(context).firstOrNull() }.getOrNull()
        val projectId = app?.options?.projectId?.takeIf { it.isNotBlank() }
        val authUid = uidOverride
            ?: (if (app != null) runCatching { auth().currentUser?.uid }.getOrNull() else null)
            ?: _profile.value?.uid?.takeIf { it.isNotBlank() }
        return BackendStatusInfo(
            backendLabel = "REAL",
            isRealBackend = true,
            firebaseProjectId = projectId,
            uidPrefix = authUid?.take(8),
            appCheckStatus = appCheckStatusLabel,
            lastError = errorOverride,
            lastSuccessfulReadAtMs = lastSuccessfulReadAtMs
        )
    }

    private fun refreshBackendStatus(uidOverride: String? = null, clearError: Boolean = false) {
        if (clearError) lastBackendError = null
        _backendStatus.value = buildBackendStatus(uidOverride = uidOverride, errorOverride = lastBackendError)
    }

    private fun recordBackendReadSuccess(uidOverride: String? = null, atMs: Long = System.currentTimeMillis()) {
        lastSuccessfulReadAtMs = atMs
        lastBackendError = null
        _backendStatus.value = buildBackendStatus(uidOverride = uidOverride, errorOverride = null)
    }

    private fun recordBackendError(err: Throwable) {
        lastBackendError = err.message?.take(120)?.ifBlank { err.javaClass.simpleName }
            ?: err.javaClass.simpleName
        _backendStatus.value = buildBackendStatus(errorOverride = lastBackendError)
    }

    private fun ensureFirebaseReady(): Boolean {
        val apps = runCatching { FirebaseApp.getApps(context) }.getOrDefault(emptyList())
        if (apps.isEmpty()) {
            runCatching { FirebaseApp.initializeApp(context) }
        }
        val ready = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
        if (ready && !appCheckInstalled) {
            appCheckInstalled = true
            runCatching {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    AppCheckProviderFactoryHelper.getFactory()
                )
            }.onSuccess {
                appCheckStatusLabel = AppCheckProviderFactoryHelper.statusLabel
            }.onFailure {
                appCheckStatusLabel = "Error: ${it.message ?: it.javaClass.simpleName}".take(80)
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
        refreshBackendStatus()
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
            sendFriendRequestHook = { targetUid, source -> sendFriendRequest(targetUid, source) },
            activeChallengeState = _activeChallenge,
            lastChallengeOutcomeState = _lastChallengeOutcome,
            lastPassedRivalState = _lastPassedRival,
            incomingChallengeCountState = _incomingChallengeCount,
            onChallengeWinMilestone = onChallengeWinMilestone,
            crashReporter = crashReporter,
            onError = { recordBackendError(it) },
            onStatusRefresh = { refreshBackendStatus(clearError = true) },
            onReadSuccess = { recordBackendReadSuccess() }
        )
    }

    override suspend fun restoreLocalSession() {
        var shouldRefreshSocial = false
        withContext(Dispatchers.IO) {
            var cur = store.current()
            if (ensureFirebaseReady()) {
                val authUser = runCatching { auth().currentUser }.getOrNull()
                if (cur.uid.isNotBlank() && authUser != null && authUser.uid != cur.uid) {
                    store.clearIdentityAndCaches()
                    clearInMemoryStateLocked()
                    return@withContext
                }
                if (authUser != null) {
                    val linked = authUser.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
                    if (cur.isGoogleLinked != linked) {
                        store.update { it.copy(isGoogleLinked = linked) }
                        cur = store.current()
                    }
                    if (!cur.hasProfile() && linked) {
                        val remoteSnap = runCatching {
                            db().collection("users").document(authUser.uid).get().await()
                        }.onFailure { err ->
                            cloudBestRestorePending = true
                            recordBackendError(err)
                            crashReporter?.recordNonFatal(err)
                        }.getOrNull()
                        if (remoteSnap != null) {
                            if (remoteSnap.exists()) {
                                hydrateFromCloudDocLocked(authUser.uid, remoteSnap, isGoogleLinked = true)
                                cur = store.current()
                                shouldRefreshSocial = true
                            } else {
                                cloudBestRestorePending = false
                            }
                        }
                        if (store.current().canSyncWallet()) {
                            mutex.withLock { runCatching { syncWalletLocked() } }
                        }
                    } else if (cur.hasProfile() && linked) {
                        // Repair already-affected phones immediately from local store even when offline.
                        if (cur.best > 0) {
                            onCloudBestRestored?.invoke(cur.best)
                        }
                        if (cur.legacyClaimUid.isBlank()) {
                            store.update { it.copy(legacyClaimUid = it.legacyClaimUid.ifBlank { authUser.uid }) }
                            cur = store.current()
                        }
                        val remoteSnap = runCatching {
                            db().collection("users").document(authUser.uid).get().await()
                        }.onFailure { err ->
                            cloudBestRestorePending = true
                            recordBackendError(err)
                            crashReporter?.recordNonFatal(err)
                        }.getOrNull()
                        if (remoteSnap != null) {
                            if (remoteSnap.exists()) {
                                syncRemoteBestFromSnapLocked(authUser.uid, remoteSnap)
                                cur = store.current()
                                recordBackendReadSuccess(uidOverride = authUser.uid)
                            } else {
                                cloudBestRestorePending = false
                            }
                        }
                        if (store.current().canSyncWallet()) {
                            mutex.withLock { runCatching { syncWalletLocked() } }
                        }
                        runCatching { syncRemoteBlockedUids(authUser.uid) }
                    } else if (cur.hasProfile()) {
                        runCatching { syncRemoteBlockedUids(authUser.uid) }
                    }
                } else if (cur.hasProfile() && cur.isGoogleLinked && cur.best > 0) {
                    onCloudBestRestored?.invoke(cur.best)
                }
            } else if (cur.isGoogleLinked) {
                if (cur.hasProfile() && cur.best > 0) {
                    onCloudBestRestored?.invoke(cur.best)
                }
                cloudBestRestorePending = true
            }
            _profile.value = cur.toSocialProfile(isLocalOnly = false)
            _pendingRequestCount.value = cur.pendingRequestCount
            _incomingChallengeCount.value = countActionableIncomingChallenges(
                challenges = cur.challengesCache,
                myUid = cur.uid,
                nowMs = System.currentTimeMillis()
            )
            if (cur.pendingInviteRaw.isNotBlank()) {
                _pendingInvite.value = CodeUtils.parseInviteFromInput(cur.pendingInviteRaw)
            }
            refreshBackendStatus(uidOverride = cur.uid.takeIf { it.isNotBlank() })
        }
        if (shouldRefreshSocial) {
            refreshAllSocialDataBestEffort()
        }
    }

    override suspend fun retryCloudBestRestoreIfNeeded(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!cloudBestRestorePending) return@withContext Result.success(Unit)
        var shouldRefreshSocial = false
        val outcome = mutex.withLock {
            if (!cloudBestRestorePending) return@withLock Result.success(Unit)
            if (!ensureFirebaseReady()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Online features unavailable"))
            }
            val authUser = runCatching { auth().currentUser }.getOrNull()
                ?: return@withLock Result.success(Unit).also { cloudBestRestorePending = false }
            val linked = authUser.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
            if (!linked) {
                cloudBestRestorePending = false
                return@withLock Result.success(Unit)
            }
            val cur = store.current()
            if (cur.uid.isNotBlank() && authUser.uid != cur.uid) {
                cloudBestRestorePending = false
                return@withLock Result.success(Unit)
            }
            return@withLock runCatching {
                val snap = db().collection("users").document(authUser.uid).get().await()
                if (snap.exists()) {
                    if (!cur.hasProfile()) {
                        hydrateFromCloudDocLocked(authUser.uid, snap, isGoogleLinked = true)
                        shouldRefreshSocial = true
                    } else {
                        syncRemoteBestFromSnapLocked(authUser.uid, snap)
                    }
                } else {
                    cloudBestRestorePending = false
                }
                if (store.current().canSyncWallet()) {
                    runCatching { syncWalletLocked() }
                }
                recordBackendReadSuccess(uidOverride = authUser.uid)
            }.onFailure { err ->
                cloudBestRestorePending = true
                recordBackendError(err)
                crashReporter?.recordNonFatal(err)
            }
        }
        if (shouldRefreshSocial) {
            refreshAllSocialDataBestEffort()
        }
        outcome
    }

    private suspend fun syncRemoteBlockedUids(uid: String) {
        val docs = db().collection("users").document(uid)
            .collection("blocked")
            .get()
            .await()
            .documents
        if (docs.isNotEmpty()) {
            val remoteBlocked = docs.map { it.id }.toSet()
            store.update { cur ->
                val mergedBlocked = cur.blockedUids + remoteBlocked
                cur.copy(
                    blockedUids = mergedBlocked,
                    friendUids = cur.friendUids - remoteBlocked,
                    friendsCache = cur.friendsCache.filterNot { it.uid in remoteBlocked }
                )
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
            return Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Online features unavailable"))
        }
        return runCatching {
            val current = auth().currentUser
            if (current != null) {
                refreshBackendStatus(uidOverride = current.uid)
                current.uid
            } else {
                val authRes = auth().signInAnonymously().await()
                val uid = authRes.user?.uid ?: error("Anonymous sign-in returned null user")
                store.update { it.copy(uid = uid) }
                refreshBackendStatus(uidOverride = uid, clearError = true)
                uid
            }
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun createProfile(
        nickname: String,
        avatarOrb: String,
        localBestScore: Int,
        lifetimeRuns: Int,
        country: String,
        discoverable: Boolean,
        showOnWorldBoard: Boolean
    ): Result<SocialProfile> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cleanName = when (val vr = NicknameValidator.validate(nickname)) {
                is NicknameValidationResult.Valid -> vr.cleaned
                else -> return@withLock Result.failure(
                    SocialException(SocialErrorReason.INVALID_NICKNAME, "Invalid nickname")
                )
            }
            val cleanNameLower = cleanName.lowercase()
            val cleanCountry = CountryUtils.normalizeCountryCode(country)
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()
            val now = System.currentTimeMillis()
            val week = WeekClock.weekId(now)
            // Cloud leaderboard starts at 0 until verified runs submit duration + server timestamp (+ runHash > 150).
            val cloudInitialBest = 0
            val userRef = firestore.collection("users").document(uid)

            val existingState = store.current()
            val preservedSquads = existingState.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX)
            val isLinked = existingState.isGoogleLinked ||
                (runCatching { auth().currentUser?.providerData?.any { it.providerId == GoogleAuthProvider.PROVIDER_ID } == true }.getOrDefault(false))

            var allocatedCode: String? = null
            var lastError: Throwable? = null
            for (attempt in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
                val candidate = CodeUtils.generateFriendCode()
                val codeRef = firestore.collection("friendCodes").document(candidate)
                val userPayload = mapOf(
                    "uid" to uid,
                    "name" to cleanName,
                    "nameLower" to cleanNameLower,
                    "discoverable" to discoverable,
                    "showOnWorldBoard" to showOnWorldBoard,
                    "country" to cleanCountry,
                    "avatarOrb" to avatarOrb,
                    "friendCode" to candidate,
                    "best" to cloudInitialBest,
                    "weekId" to week,
                    "weekBest" to cloudInitialBest,
                    "lifetimeRuns" to lifetimeRuns,
                    "createdAtMs" to now,
                    "bestAtMs" to now,
                    "bestDurationMs" to 0L,
                    "bestServerAt" to FieldValue.serverTimestamp(),
                    "squadIds" to preservedSquads
                )
                val worldScorePayload = mapOf(
                    "best" to cloudInitialBest,
                    "weekBest" to cloudInitialBest,
                    "weekId" to week,
                    "country" to cleanCountry,
                    "showOnWorldBoard" to showOnWorldBoard
                )
                val worldScoreRef = firestore.collection("worldScores").document(uid)
                val txResult = runCatching {
                    firestore.runTransaction { tx ->
                        val existingCode = tx.get(codeRef)
                        if (existingCode.exists()) {
                            false
                        } else {
                            // Atomic transaction satisfies firestore.rules getAfter(users/{uid}) checks
                            tx.set(userRef, userPayload)
                            tx.set(worldScoreRef, worldScorePayload)
                            tx.set(codeRef, mapOf("uid" to uid, "createdAt" to now))
                            true
                        }
                    }.await()
                }
                if (txResult.getOrNull() == true) {
                    allocatedCode = candidate
                    break
                }
                lastError = txResult.exceptionOrNull()
            }

            val code = allocatedCode ?: run {
                val err = lastError ?: SocialException(SocialErrorReason.NETWORK_ERROR, "Could not allocate friend code")
                recordBackendError(err)
                return@withLock Result.failure(err)
            }

            val prof = SocialProfile(
                uid = uid,
                name = cleanName,
                avatarOrb = avatarOrb,
                friendCode = code,
                best = cloudInitialBest,
                weekId = week,
                weekBest = cloudInitialBest,
                lifetimeRuns = lifetimeRuns,
                createdAtMs = now,
                bestAtMs = now,
                isLocalOnly = false,
                nameLower = cleanNameLower,
                discoverable = discoverable,
                showOnWorldBoard = showOnWorldBoard,
                country = cleanCountry,
                isGoogleLinked = isLinked
            )
            store.update {
                val keepOtherPending = it.pendingBestScore > 0 &&
                    it.pendingBestUid.isNotBlank() && it.pendingBestUid != uid
                it.copy(
                    uid = uid,
                    friendCode = code,
                    nickname = cleanName,
                    avatarOrb = avatarOrb,
                    best = cloudInitialBest,
                    weekId = week,
                    weekBest = cloudInitialBest,
                    lifetimeRuns = lifetimeRuns,
                    createdAtMs = now,
                    bestAtMs = now,
                    bestDurationMs = 0L,
                    bestRunHash = "",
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
            _profile.value = prof
            memoryFriendsCache = null
            if (isLinked) {
                runCatching { syncWalletLocked() }
            }
            refreshBackendStatus(uidOverride = uid, clearError = true)
            Result.success(prof)
        }
    }

    override suspend fun syncWallet(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            syncWalletLocked()
        }
    }

    private suspend fun syncWalletLocked(): Result<Unit> {
        val bridge = walletSyncBridge ?: return Result.success(Unit)
        val cur = store.current()
        if (!cur.canSyncWallet()) return Result.success(Unit)
        if (!ensureFirebaseReady()) {
            return Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Online features unavailable"))
        }
        val authUser = runCatching { auth().currentUser }.getOrNull()
            ?: return Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Not signed in"))
        val uid = cur.uid
        if (authUser.uid != uid) {
            return Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Account mismatch"))
        }
        val firestore = db()
        val walletRef = firestore.collection("users").document(uid)
            .collection("wallet").document("main")
        return try {
            repeat(WALLET_MAX_APPLIED_DEVICES) {
                val localSnap = bridge.prepareSyncBatch(uid)
                val batch = localSnap.pendingBatch
                val cloudResult = firestore.runTransaction { tx ->
                    val snap = tx.get(walletRef)
                    val exists = snap.exists()
                    val cloudCoins = if (exists) {
                        ((snap.get("coins") as? Number)?.toLong() ?: 0L)
                            .coerceIn(0L, WALLET_COINS_MAX.toLong())
                            .toInt()
                    } else {
                        0
                    }
                    val cloudSkins = if (exists) {
                        (snap.get("ownedSkinIds") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?.toSet()
                            .orEmpty()
                    } else {
                        emptySet()
                    }
                    val cloudEquipped = if (exists) snap.getString("equippedOrbId").orEmpty() else ""
                    val applied = LinkedHashMap<String, Long>()
                    if (exists) {
                        (snap.get("applied") as? Map<*, *>)?.forEach { (k, v) ->
                            val key = k as? String
                            val seq = (v as? Number)?.toLong()
                            if (!key.isNullOrBlank() && seq != null) {
                                applied[key] = seq
                            }
                        }
                    }
                    val nextCoins = if (batch != null) {
                        val lastApplied = applied[batch.deviceId] ?: 0L
                        if (lastApplied < batch.seq) {
                            applied[batch.deviceId] = batch.seq
                            (cloudCoins.toLong() + batch.delta)
                                .coerceIn(0L, WALLET_COINS_MAX.toLong())
                                .toInt()
                        } else {
                            cloudCoins
                        }
                    } else {
                        cloudCoins
                    }
                    val cappedApplied = capWalletAppliedMap(applied, batch?.deviceId ?: localSnap.deviceId)
                    val mergedSkins = (cloudSkins + localSnap.ownedSkinIds + CosmeticCatalog.starterIds)
                        .filter { it.isNotBlank() && it.length <= WALLET_SKIN_ID_MAX_LEN }
                        .take(WALLET_MAX_SKINS)
                        .toSet()
                    val nextEquipped = when {
                        !exists -> localSnap.equippedOrbId.takeIf { it in mergedSkins } ?: "orb_classic"
                        localSnap.equippedDirty && localSnap.equippedOrbId in mergedSkins -> localSnap.equippedOrbId
                        cloudEquipped in mergedSkins -> cloudEquipped
                        localSnap.equippedOrbId in mergedSkins -> localSnap.equippedOrbId
                        else -> "orb_classic"
                    }
                    tx.set(
                        walletRef,
                        mapOf(
                            "coins" to nextCoins.toLong(),
                            "ownedSkinIds" to mergedSkins.toList(),
                            "equippedOrbId" to nextEquipped,
                            "applied" to cappedApplied
                        )
                    )
                    CloudWalletSnapshot(
                        coins = nextCoins,
                        ownedSkinIds = mergedSkins,
                        equippedOrbId = nextEquipped
                    )
                }.await()
                bridge.applySyncResult(
                    uid = uid,
                    appliedBatchSeq = batch?.seq,
                    cloud = cloudResult,
                    syncedEquippedOrbId = localSnap.equippedOrbId
                )
                if (batch == null) return Result.success(Unit)
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            recordBackendError(err)
            crashReporter?.recordNonFatal(err)
            Result.failure(err)
        }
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

    override suspend fun updateProfile(
        nickname: String,
        avatarOrb: String,
        discoverable: Boolean?,
        country: String?,
        showOnWorldBoard: Boolean?
    ): Result<SocialProfile> = withContext(Dispatchers.IO) {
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
            val cleanNameLower = cleanName.lowercase()
            val nextDiscoverable = discoverable ?: cur.discoverable
            val nextShowOnWorldBoard = showOnWorldBoard ?: cur.showOnWorldBoard
            val nextCountry = CountryUtils.normalizeCountryCode(country ?: cur.country)
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()
            val weekNow = cur.weekId.ifBlank { WeekClock.weekId() }

            return@withLock runCatching {
                val batch = firestore.batch()
                batch.update(
                    firestore.collection("users").document(uid),
                    mapOf(
                        "name" to cleanName,
                        "nameLower" to cleanNameLower,
                        "discoverable" to nextDiscoverable,
                        "showOnWorldBoard" to nextShowOnWorldBoard,
                        "country" to nextCountry,
                        "avatarOrb" to avatarOrb
                    )
                )
                batch.set(
                    firestore.collection("worldScores").document(uid),
                    mapOf(
                        "best" to cur.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                        "weekBest" to cur.weekBest.coerceIn(0, cur.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)),
                        "weekId" to weekNow,
                        "country" to nextCountry,
                        "showOnWorldBoard" to nextShowOnWorldBoard
                    )
                )
                cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { squadId ->
                    val memberRef = firestore.collection("squads").document(squadId)
                        .collection("members").document(uid)
                    batch.set(memberRef, mapOf("name" to cleanName, "avatarOrb" to avatarOrb), SetOptions.merge())
                }
                batch.commit().await()

                val updated = cur.toSocialProfile(isLocalOnly = false)!!.copy(
                    name = cleanName,
                    nameLower = cleanNameLower,
                    avatarOrb = avatarOrb,
                    discoverable = nextDiscoverable,
                    showOnWorldBoard = nextShowOnWorldBoard,
                    country = nextCountry
                )
                store.update {
                    it.copy(
                        nickname = cleanName,
                        avatarOrb = avatarOrb,
                        discoverable = nextDiscoverable,
                        showOnWorldBoard = nextShowOnWorldBoard,
                        country = nextCountry
                    )
                }
                _profile.value = updated
                memoryFriendsCache = null
                synchronized(memoryWorldCache) { memoryWorldCache.clear() }
                refreshBackendStatus(uidOverride = uid, clearError = true)
                updated
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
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
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val cleanDur = durationMs.coerceAtLeast(0L)
            if (!ScorePlausibility.isStrictlyPlausible(clamped, cleanDur)) {
                return@withLock Result.failure(
                    SocialException(SocialErrorReason.RATE_LIMITED, "Score pending check")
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
            val now = System.currentTimeMillis()
            if (now - lastWriteAtMs < SocialConfig.WRITE_COOLDOWN_MS) {
                store.update { queuePendingBest(it, cur.uid, clamped, cleanDur, validIncomingHash.orEmpty()) }
                return@withLock Result.failure(SocialException(SocialErrorReason.RATE_LIMITED, "Rate limited"))
            }
            val uid = ensureSignedInInternal().getOrElse {
                store.update { st -> queuePendingBest(st, cur.uid, clamped, cleanDur, validIncomingHash.orEmpty()) }
                return@withLock Result.failure(it)
            }
            val firestore = db()
            val week = WeekClock.weekId(now)
            val nextBest = maxOf(cur.best, clamped)
            val nextWeekBest = if (cur.weekId == week) maxOf(cur.weekBest, clamped) else clamped
            val improvedBest = clamped > cur.best
            val tiedBestFaster = clamped == cur.best && clamped > 0 && cleanDur > 0L &&
                (cur.bestDurationMs == 0L || cleanDur < cur.bestDurationMs)
            val raisesScore = nextBest > cur.best || nextWeekBest > cur.weekBest || (cur.weekId != week && nextWeekBest > 0)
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
            val nextRuns = lifetimeRuns ?: (cur.lifetimeRuns + 1)

            return@withLock runCatching {
                val batch = firestore.batch()
                val userScoreFields = HashMap<String, Any>(16).apply {
                    put("uid", uid)
                    put("name", cur.nickname)
                    put("nameLower", cur.nickname.trim().lowercase())
                    put("discoverable", cur.discoverable)
                    put("showOnWorldBoard", cur.showOnWorldBoard)
                    put("country", CountryUtils.normalizeCountryCode(cur.country))
                    put("avatarOrb", cur.avatarOrb)
                    put("friendCode", cur.friendCode)
                    put("best", nextBest)
                    put("weekId", week)
                    put("weekBest", nextWeekBest)
                    put("lifetimeRuns", nextRuns)
                    put("bestAtMs", nextBestAt)
                    put("bestDurationMs", nextBestDurationMs)
                    if (raisesScore || cur.best == 0) {
                        put("bestServerAt", FieldValue.serverTimestamp())
                    }
                    if (ScorePlausibility.isValidRunHash(nextBestRunHash)) {
                        put("runHash", nextBestRunHash)
                        put("bestRunHash", nextBestRunHash)
                    }
                }
                val squadScoreFields = HashMap<String, Any>(14).apply {
                    put("uid", uid)
                    put("name", cur.nickname)
                    put("avatarOrb", cur.avatarOrb)
                    put("friendCode", cur.friendCode)
                    put("best", nextBest)
                    put("weekId", week)
                    put("weekBest", nextWeekBest)
                    put("lifetimeRuns", nextRuns)
                    put("bestAtMs", nextBestAt)
                    put("bestDurationMs", nextBestDurationMs)
                    if (raisesScore || cur.best == 0) {
                        put("bestServerAt", FieldValue.serverTimestamp())
                    }
                    if (ScorePlausibility.isValidRunHash(nextBestRunHash)) {
                        put("runHash", nextBestRunHash)
                        put("bestRunHash", nextBestRunHash)
                    }
                }
                val worldScoreFields = mapOf(
                    "best" to nextBest,
                    "weekBest" to nextWeekBest.coerceIn(0, nextBest),
                    "weekId" to week,
                    "country" to CountryUtils.normalizeCountryCode(cur.country),
                    "showOnWorldBoard" to cur.showOnWorldBoard
                )
                batch.set(firestore.collection("users").document(uid), userScoreFields, SetOptions.merge())
                batch.set(firestore.collection("worldScores").document(uid), worldScoreFields)
                cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { squadId ->
                    val memberRef = firestore.collection("squads").document(squadId)
                        .collection("members").document(uid)
                    batch.set(memberRef, squadScoreFields, SetOptions.merge())
                }
                batch.commit().await()
                lastWriteAtMs = now
                store.update {
                    val keepPending = it.pendingBestScore > nextBest ||
                        (it.pendingBestUid.isNotBlank() && it.pendingBestUid != uid)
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
                _profile.value = store.current().toSocialProfile(isLocalOnly = false)
                memoryFriendsCache = null
                synchronized(memoryWorldCache) { memoryWorldCache.clear() }
                refreshBackendStatus(uidOverride = uid, clearError = true)
            }.onFailure {
                store.update { st -> queuePendingBest(st, uid, clamped, cleanDur, validIncomingHash.orEmpty()) }
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    override suspend fun claimLocalBest(score: Int, durationMs: Long, runHash: String?): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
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
            val authUid = ensureSignedInInternal().getOrElse {
                recordBackendError(it)
                return@withLock Result.failure(it)
            }
            if (authUid != uid) {
                return@withLock Result.failure(
                    SocialException(SocialErrorReason.NOT_SIGNED_IN, "Account mismatch")
                )
            }
            val firestore = db()
            val now = System.currentTimeMillis()
            return@withLock runCatching {
                val userRef = firestore.collection("users").document(authUid)
                val userSnap = userRef.get().await()
                if (!userSnap.exists()) {
                    throw SocialException(SocialErrorReason.NOT_FOUND, "Profile not found")
                }
                val cloudBest = (userSnap.getLong("best") ?: 0L).toInt().coerceAtLeast(0)
                if (cloudBest >= score) {
                    store.update {
                        it.copy(
                            legacyClaimUid = authUid,
                            legacyClaimDone = true,
                            preProfileBestScore = 0,
                            preProfileBestDurationMs = 0L,
                            preProfileBestRunHash = ""
                        )
                    }
                    return@runCatching
                }
                val cloudWeekId = userSnap.getString("weekId").orEmpty()
                val cloudWeekBest = (userSnap.getLong("weekBest") ?: 0L).toInt().coerceAtLeast(0)
                val cloudCountry = CountryUtils.normalizeCountryCode(userSnap.getString("country") ?: cur.country)
                val cloudShowOnWorldBoard = userSnap.getBoolean("showOnWorldBoard") ?: cur.showOnWorldBoard
                @Suppress("UNCHECKED_CAST")
                val cloudSquadIds = (userSnap.get("squadIds") as? List<*>)
                    ?.mapNotNull { it as? String }
                    ?.filter { it.isNotBlank() }
                    ?: cur.squadIds

                val squadMemberRefsToUpdate = mutableListOf<com.google.firebase.firestore.DocumentReference>()
                for (squadId in cloudSquadIds.distinct().take(SocialConfig.SQUADS_PER_USER_MAX)) {
                    val memberRef = firestore.collection("squads").document(squadId)
                        .collection("members").document(authUid)
                    val memberSnap = memberRef.get().await()
                    if (memberSnap.exists()) {
                        val memberBest = (memberSnap.getLong("best") ?: 0L).toInt().coerceAtLeast(0)
                        if (memberBest < score) {
                            squadMemberRefsToUpdate.add(memberRef)
                        }
                    }
                }

                val scoreUpdate = HashMap<String, Any>(6).apply {
                    put("best", score)
                    put("bestDurationMs", cleanDur)
                    put("bestAtMs", now)
                    put("bestServerAt", FieldValue.serverTimestamp())
                    if (effectiveHash != null) {
                        put("runHash", effectiveHash)
                        put("bestRunHash", effectiveHash)
                    }
                }
                val worldScoreFields = mapOf<String, Any>(
                    "best" to score,
                    "weekBest" to cloudWeekBest,
                    "weekId" to cloudWeekId,
                    "country" to cloudCountry,
                    "showOnWorldBoard" to cloudShowOnWorldBoard
                )

                val batch = firestore.batch()
                batch.update(userRef, scoreUpdate)
                batch.set(firestore.collection("worldScores").document(authUid), worldScoreFields)
                squadMemberRefsToUpdate.forEach { memberRef ->
                    batch.update(memberRef, scoreUpdate)
                }
                batch.commit().await()

                lastWriteAtMs = now
                store.update { st ->
                    st.copy(
                        best = maxOf(st.best, score),
                        bestDurationMs = if (score > st.best) cleanDur else st.bestDurationMs,
                        bestAtMs = if (score > st.best || st.bestAtMs == 0L) now else st.bestAtMs,
                        bestRunHash = if (score > st.best && effectiveHash != null) effectiveHash else st.bestRunHash,
                        legacyClaimUid = authUid,
                        legacyClaimDone = true,
                        preProfileBestScore = 0,
                        preProfileBestDurationMs = 0L,
                        preProfileBestRunHash = "",
                        friendsCache = emptyList(),
                        friendsCacheUpdatedAtMs = 0L
                    )
                }
                _profile.value = store.current().toSocialProfile(isLocalOnly = false)
                memoryFriendsCache = null
                synchronized(memoryWorldCache) { memoryWorldCache.clear() }
                refreshBackendStatus(uidOverride = authUid, clearError = true)
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    private fun queuePendingBest(
        cur: SocialLocalState,
        ownerUid: String,
        score: Int,
        durationMs: Long,
        runHash: String
    ): SocialLocalState {
        if (cur.pendingBestUid.isNotBlank() && cur.pendingBestUid != ownerUid) {
            return cur
        }
        val nextScore = maxOf(cur.pendingBestScore, score)
        val replace = score > cur.pendingBestScore || (
            score == cur.pendingBestScore && durationMs > 0L &&
                (cur.pendingBestDurationMs == 0L || durationMs < cur.pendingBestDurationMs)
            )
        val nextDur = if (replace) durationMs else cur.pendingBestDurationMs
        val nextHash = if (replace && runHash.isNotBlank()) runHash else cur.pendingBestRunHash
        return cur.copy(
            pendingBestScore = nextScore,
            pendingBestDurationMs = nextDur,
            pendingBestRunHash = nextHash,
            pendingBestUid = if (nextScore > 0) ownerUid else ""
        )
    }

    override suspend fun flushPendingBest(): Result<Unit> {
        runCatching { squadsAndChallenges.flushPendingChallengeAttempts() }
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

    override suspend fun deleteProfile(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!ensureFirebaseReady()) {
                clearDeletedAccountPendingAndPreProfileLocked(cur.uid)
                store.clearIdentityAndCaches()
                clearInMemoryStateLocked()
                onLocalIdentityCleared?.invoke()
                return@withLock Result.success(Unit)
            }
            val authUser = auth().currentUser
            val uid = authUser?.uid ?: cur.uid
            return@withLock runCatching {
                if (uid.isNotBlank()) {
                    val isGoogleLinked = authUser?.providerData?.any {
                        it.providerId == GoogleAuthProvider.PROVIDER_ID
                    } == true
                    if (isGoogleLinked) {
                        val lastSignInMs = authUser?.metadata?.lastSignInTimestamp ?: 0L
                        val ageMs = System.currentTimeMillis() - lastSignInMs
                        if (lastSignInMs <= 0L || ageMs > REAUTH_MAX_AGE_MS) {
                            throw SocialException(
                                SocialErrorReason.REAUTH_REQUIRED,
                                "Please confirm with Google to finish deleting your account"
                            )
                        }
                    }
                    deleteFirestoreProfileDocs(uid, cur)
                    if (authUser != null) {
                        try {
                            authUser.delete().await()
                        } catch (reauth: FirebaseAuthRecentLoginRequiredException) {
                            throw SocialException(
                                SocialErrorReason.REAUTH_REQUIRED,
                                "Please confirm with Google to finish deleting your account"
                            )
                        }
                    }
                }
                clearDeletedAccountPendingAndPreProfileLocked(uid)
                clearInMemoryStateLocked()
                store.clearIdentityAndCaches()
                onLocalIdentityCleared?.invoke()
                refreshBackendStatus(uidOverride = null, clearError = true)
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    override suspend fun reauthenticateWithGoogleAndDelete(idToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!ensureFirebaseReady()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Online features unavailable"))
            }
            return@withLock runCatching {
                val cred = GoogleAuthProvider.getCredential(idToken, null)
                val existingUser = auth().currentUser
                val authedUser = if (existingUser != null) {
                    try {
                        existingUser.reauthenticate(cred).await()
                    } catch (e: Exception) {
                        if (e is FirebaseAuthUserCollisionException ||
                            e is FirebaseAuthInvalidCredentialsException
                        ) {
                            throw SocialException(
                                SocialErrorReason.REAUTH_REQUIRED,
                                "Please choose the same Google account linked to this profile."
                            )
                        }
                        throw e
                    }
                    existingUser
                } else {
                    auth().signInWithCredential(cred).await().user
                } ?: throw SocialException(SocialErrorReason.NOT_SIGNED_IN, "Could not re-authenticate account")

                val uid = authedUser.uid
                deleteFirestoreProfileDocs(uid, cur)
                authedUser.delete().await()
                clearDeletedAccountPendingAndPreProfileLocked(uid)
                clearInMemoryStateLocked()
                store.clearIdentityAndCaches()
                onLocalIdentityCleared?.invoke()
                refreshBackendStatus(uidOverride = null, clearError = true)
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    private suspend fun clearDeletedAccountPendingAndPreProfileLocked(uid: String) {
        if (uid.isNotBlank()) {
            walletSyncBridge?.deletePendingBatch(uid)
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
    }

    private suspend fun deleteFirestoreProfileDocs(uid: String, cur: SocialLocalState) {
        val firestore = db()
        val remoteSquadIds = runCatching {
            (firestore.collection("users").document(uid).get().await().get("squadIds") as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
        }.getOrDefault(emptyList())
        val allSquads = (cur.squadIds + remoteSquadIds).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
        allSquads.forEach { squadId ->
            runCatching { squadsAndChallenges.leaveSquad(squadId) }
        }

        // Delete outgoing and incoming friend requests owned by/targeting this user (paged, limit <= 50).
        for (field in listOf("fromUid", "toUid")) {
            repeat(10) {
                val docs = runCatching {
                    firestore.collection("friendRequests")
                        .whereEqualTo(field, uid).limit(50).get().await().documents
                }.getOrDefault(emptyList())
                if (docs.isEmpty()) return@repeat
                val reqBatch = firestore.batch()
                docs.forEach { d -> reqBatch.delete(d.reference) }
                runCatching { reqBatch.commit().await() }
                if (docs.size < 50) return@repeat
            }
        }

        // Delete sent and received gifts (including CLAIMED) for this user (paged, limit <= 50).
        for (field in listOf("fromUid", "toUid")) {
            repeat(10) {
                val docs = runCatching {
                    firestore.collection("gifts")
                        .whereEqualTo(field, uid).limit(50).get().await().documents
                }.getOrDefault(emptyList())
                if (docs.isEmpty()) return@repeat
                val giftBatch = firestore.batch()
                docs.forEach { d -> giftBatch.delete(d.reference) }
                runCatching { giftBatch.commit().await() }
                if (docs.size < 50) return@repeat
            }
        }

        // Delete outgoing challenges, their lookup codes, and user's own attempt docs (limit <= 20).
        repeat(10) {
            val outChallenges = runCatching {
                firestore.collection("challenges")
                    .whereEqualTo("fromUid", uid).limit(20).get().await().documents
            }.getOrDefault(emptyList())
            if (outChallenges.isEmpty()) return@repeat
            val chBatch = firestore.batch()
            for (chDoc in outChallenges) {
                val code = chDoc.getString("code").orEmpty()
                if (code.isNotBlank()) {
                    chBatch.delete(firestore.collection("challengeCodes").document(code))
                }
                val ownAttempts = runCatching {
                    chDoc.reference.collection("attempts")
                        .whereEqualTo("uid", uid).limit(10).get().await().documents
                }.getOrDefault(emptyList())
                ownAttempts.forEach { att -> chBatch.delete(att.reference) }
                chBatch.delete(chDoc.reference)
            }
            runCatching { chBatch.commit().await() }
            if (outChallenges.size < 20) return@repeat
        }

        // Anonymise incoming challenges and delete this user's own attempt docs on them.
        val incomingChallenges = runCatching {
            firestore.collection("challenges")
                .whereEqualTo("toUid", uid).limit(20).get().await().documents
        }.getOrDefault(emptyList())
        if (incomingChallenges.isNotEmpty()) {
            val inBatch = firestore.batch()
            for (chDoc in incomingChallenges) {
                if (chDoc.getString("fromUid") == uid) continue
                val ownAttempts = runCatching {
                    chDoc.reference.collection("attempts")
                        .whereEqualTo("uid", uid).limit(10).get().await().documents
                }.getOrDefault(emptyList())
                ownAttempts.forEach { att -> inBatch.delete(att.reference) }
                inBatch.update(
                    chDoc.reference,
                    mapOf(
                        "toName" to "Deleted player",
                        "toOrb" to "orb_classic",
                        "status" to "DONE"
                    )
                )
            }
            runCatching { inBatch.commit().await() }
        }

        val friendDocs = runCatching {
            firestore.collection("users").document(uid)
                .collection("friends").get().await().documents
        }.getOrDefault(emptyList())
        val blockedDocs = runCatching {
            firestore.collection("users").document(uid)
                .collection("blocked").get().await().documents
        }.getOrDefault(emptyList())

        val remoteFriendCode = runCatching {
            firestore.collection("users").document(uid).get().await().getString("friendCode")
        }.getOrNull()
        val codeToDelete = cur.friendCode.ifBlank { remoteFriendCode.orEmpty() }

        val batch = firestore.batch()
        // Owner-only deletes (never touch users/{other}/friends/*)
        friendDocs.forEach { d -> batch.delete(d.reference) }
        blockedDocs.forEach { d -> batch.delete(d.reference) }
        if (codeToDelete.isNotBlank()) {
            batch.delete(firestore.collection("friendCodes").document(codeToDelete))
        }
        batch.delete(firestore.collection("users").document(uid).collection("private").document("fcm"))
        batch.delete(firestore.collection("users").document(uid).collection("wallet").document("main"))
        batch.delete(firestore.collection("worldScores").document(uid))
        batch.delete(firestore.collection("users").document(uid))
        batch.commit().await()
        runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
    }

    override suspend fun signInOrLinkWithGoogle(
        idToken: String,
        confirmSwitch: Boolean
    ): Result<GoogleSignInResult> = withContext(Dispatchers.IO) {
        var shouldRefreshAfterLock = false
        val outcome = mutex.withLock {
            if (!ensureFirebaseReady()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, "Online features unavailable"))
            }
            val cred = GoogleAuthProvider.getCredential(idToken, null)
            val currentUser = auth().currentUser
            val curStore = store.current()
            val firestore = db()

            if (currentUser != null && currentUser.isAnonymous && !confirmSwitch) {
                try {
                    val linkRes = currentUser.linkWithCredential(cred).await()
                    val uid = linkRes.user?.uid ?: currentUser.uid
                    val userSnap = firestore.collection("users").document(uid).get().await()
                    return@withLock if (!userSnap.exists()) {
                        store.update { it.copy(uid = uid, isGoogleLinked = true) }
                        _profile.value = null
                        refreshBackendStatus(uidOverride = uid, clearError = true)
                        Result.success(GoogleSignInResult.NeedsNewProfile(uid))
                    } else {
                        hydrateFromCloudDocLocked(uid, userSnap, isGoogleLinked = true)
                        runCatching { syncWalletLocked() }
                        shouldRefreshAfterLock = true
                        val prof = store.current().toSocialProfile(isLocalOnly = false)
                            ?: return@withLock Result.success(GoogleSignInResult.NeedsNewProfile(uid))
                        Result.success(GoogleSignInResult.LinkedExistingProfile(prof))
                    }
                } catch (_: FirebaseAuthUserCollisionException) {
                    return@withLock Result.success(
                        GoogleSignInResult.CollisionNeedsSwitch(
                            pendingIdToken = idToken,
                            currentName = curStore.nickname,
                            currentBest = curStore.best,
                            currentFriendsCount = curStore.friendUids.size
                        )
                    )
                } catch (err: Exception) {
                    recordBackendError(err)
                    crashReporter?.recordNonFatal(err)
                    return@withLock Result.failure(err)
                }
            }

            return@withLock runCatching {
                val previousUid = currentUser?.uid
                val prevCanSyncWallet = curStore.canSyncWallet()
                if (confirmSwitch && prevCanSyncWallet) {
                    walletSyncBridge?.parkPendingBatchForSignOut(curStore.uid)
                    runCatching { syncWalletLocked() }
                    walletSyncBridge?.clearWalletForSignOut()
                } else if (prevCanSyncWallet) {
                    walletSyncBridge?.parkPendingBatchForSignOut(curStore.uid)
                }
                val signInRes = auth().signInWithCredential(cred).await()
                val uid = signInRes.user?.uid ?: error("Google sign-in returned null user")
                if (confirmSwitch || (previousUid != null && previousUid != uid)) {
                    if (!confirmSwitch && prevCanSyncWallet && previousUid != null && previousUid != uid) {
                        walletSyncBridge?.clearWalletForSignOut()
                    }
                    clearInMemoryStateLocked()
                    store.clearIdentityAndCaches()
                }
                val userSnap = firestore.collection("users").document(uid).get().await()
                if (!userSnap.exists()) {
                    store.update { it.copy(uid = uid, isGoogleLinked = true) }
                    _profile.value = null
                    refreshBackendStatus(uidOverride = uid, clearError = true)
                    GoogleSignInResult.NeedsNewProfile(uid)
                } else {
                    hydrateFromCloudDocLocked(uid, userSnap, isGoogleLinked = true)
                    runCatching { syncWalletLocked() }
                    shouldRefreshAfterLock = true
                    val restored = store.current()
                    val prof = restored.toSocialProfile(isLocalOnly = false)
                    if (prof == null) {
                        GoogleSignInResult.NeedsNewProfile(uid)
                    } else {
                        GoogleSignInResult.RestoredProfile(
                            profile = prof,
                            friendsCount = restored.friendUids.size,
                            squadsCount = restored.squadIds.size
                        )
                    }
                }
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
        if (shouldRefreshAfterLock) {
            refreshAllSocialDataBestEffort()
            val cur = store.current()
            val currentRes = outcome.getOrNull()
            if (currentRes is GoogleSignInResult.RestoredProfile && cur.hasProfile()) {
                val prof = cur.toSocialProfile(isLocalOnly = false) ?: currentRes.profile
                return@withContext Result.success(
                    GoogleSignInResult.RestoredProfile(
                        profile = prof,
                        friendsCount = cur.friendUids.size,
                        squadsCount = cur.squadIds.size
                    )
                )
            }
        }
        return@withContext outcome
    }

    override suspend fun signOutSocial(
        clearDeviceCredentialState: (suspend () -> Unit)?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        withContext(NonCancellable) {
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
                val uid = latest.uid.ifBlank {
                    if (ensureFirebaseReady()) auth().currentUser?.uid.orEmpty() else ""
                }
                if (wasGoogleLinked && uid.isNotBlank()) {
                    walletSyncBridge?.parkPendingBatchForSignOut(uid)
                    runCatching { syncWalletLocked() }
                    walletSyncBridge?.clearWalletForSignOut()
                }
                if (hadProfile && latest.pendingBestScore > 0 && latest.uid.isNotBlank() &&
                    (latest.pendingBestUid.isBlank() || latest.pendingBestUid == latest.uid)
                ) {
                    store.update { it.copy(pendingBestUid = latest.uid) }
                }
                if (ensureFirebaseReady()) {
                    val authUid = auth().currentUser?.uid
                    if (!authUid.isNullOrBlank()) {
                        runCatching {
                            db().collection("users").document(authUid)
                                .collection("private").document("fcm")
                                .delete()
                                .await()
                        }
                    }
                    runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
                    runCatching { auth().signOut() }
                }
                clearInMemoryStateLocked()
                store.clearIdentityAndCaches()
                if (hadProfile) {
                    onLocalIdentityCleared?.invoke()
                }
                refreshBackendStatus(uidOverride = null, clearError = true)
                Result.success(Unit)
            }
        }
    }

    override suspend fun getPlayerPublicProfile(targetUid: String): Result<PlayerPublicProfile> = withContext(Dispatchers.IO) {
        if (targetUid.isBlank()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        }
        val cur = store.current()
        if (targetUid in cur.blockedUids) {
            return@withContext Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
        }
        val myUid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val firestore = db()
        return@withContext runCatching {
            val snap = firestore.collection("users").document(targetUid).get().await()
            if (!snap.exists()) {
                throw SocialException(SocialErrorReason.NOT_FOUND, "Player not found")
            }
            val raw = snap.toRawSocialPlayer()
            val now = System.currentTimeMillis()
            val curWeek = WeekClock.weekId(now)
            recordBackendReadSuccess()
            PlayerPublicProfile(
                uid = raw.uid,
                name = raw.name,
                avatarOrb = raw.avatarOrb,
                friendCode = raw.friendCode,
                best = raw.best,
                weekBest = if (raw.weekId == curWeek) raw.weekBest else 0,
                weekId = curWeek,
                bestDurationMs = raw.bestDurationMs,
                country = raw.country,
                isFriend = raw.uid in cur.friendUids,
                isPendingOutgoing = raw.uid in _outgoingPendingUids.value,
                isBlocked = raw.uid in cur.blockedUids,
                isMe = raw.uid == myUid
            )
        }.onFailure {
            if (it !is SocialException) {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    private suspend fun hydrateFromCloudDocLocked(
        uid: String,
        userSnap: DocumentSnapshot,
        isGoogleLinked: Boolean
    ) {
        val firestore = db()
        val raw = userSnap.toRawSocialPlayer()
        val friendEdgeIds = runCatching {
            firestore.collection("users").document(uid).collection("friends").get().await()
                .documents.map { it.id }.toSet()
        }.getOrDefault(emptySet())
        val blockedEdgeIds = runCatching {
            firestore.collection("users").document(uid).collection("blocked").get().await()
                .documents.map { it.id }.toSet()
        }.getOrDefault(emptySet())
        val cloudSquads = (userSnap.get("squadIds") as? List<*>)
            ?.mapNotNull { it as? String }
            ?.distinct()
            ?.take(SocialConfig.SQUADS_PER_USER_MAX)
            .orEmpty()
        val createdAtMs = userSnap.getLong("createdAtMs") ?: 0L
        val lifetimeRuns = (userSnap.getLong("lifetimeRuns") ?: 0L).toInt().coerceAtLeast(0)

        store.update { cur ->
            val mergedFriends = (cur.friendUids + friendEdgeIds) - blockedEdgeIds
            val mergedSquads = (cloudSquads + cur.squadIds).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
            cur.copy(
                uid = uid,
                friendCode = raw.friendCode,
                nickname = raw.name,
                avatarOrb = raw.avatarOrb,
                best = maxOf(cur.best, raw.best),
                weekId = raw.weekId,
                weekBest = raw.weekBest,
                lifetimeRuns = maxOf(cur.lifetimeRuns, lifetimeRuns),
                createdAtMs = createdAtMs,
                bestAtMs = raw.bestAtMs,
                bestDurationMs = raw.bestDurationMs,
                discoverable = raw.discoverable,
                showOnWorldBoard = raw.showOnWorldBoard,
                country = raw.country,
                blockedUids = blockedEdgeIds,
                friendUids = mergedFriends,
                squadIds = mergedSquads,
                seenLocalProfileNotice = true,
                legacyClaimUid = cur.legacyClaimUid.ifBlank { if (isGoogleLinked) uid else "" },
                isGoogleLinked = isGoogleLinked
            )
        }
        val latest = store.current()
        _profile.value = latest.toSocialProfile(isLocalOnly = false)
        memoryFriendsCache = null
        memoryRequestsCache = null
        cloudBestRestorePending = false
        if (isGoogleLinked && raw.best > 0) {
            onCloudBestRestored?.invoke(raw.best)
        }
        refreshBackendStatus(uidOverride = uid, clearError = true)
    }

    private suspend fun syncRemoteBestFromSnapLocked(uid: String, userSnap: DocumentSnapshot) {
        val remoteBest = (userSnap.getLong("best") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val remoteDur = (userSnap.getLong("bestDurationMs") ?: 0L).coerceAtLeast(0L)
        val remoteBestAt = (userSnap.getLong("bestAtMs") ?: 0L).coerceAtLeast(0L)
        store.update { cur ->
            cur.copy(
                best = maxOf(cur.best, remoteBest),
                bestDurationMs = if (remoteBest > cur.best && remoteDur > 0L) remoteDur else cur.bestDurationMs,
                bestAtMs = if (remoteBest > cur.best && remoteBestAt > 0L) remoteBestAt else cur.bestAtMs,
                legacyClaimUid = cur.legacyClaimUid.ifBlank { uid }
            )
        }
        _profile.value = store.current().toSocialProfile(isLocalOnly = false)
        cloudBestRestorePending = false
        if (remoteBest > 0) {
            onCloudBestRestored?.invoke(remoteBest)
        }
    }

    private suspend fun refreshAllSocialDataBestEffort() {
        runCatching { loadFriendRequests(forceRefresh = true) }
        runCatching { loadFriendsLeaderboard(LeaderboardMetric.THIS_WEEK, forceRefresh = true) }
        runCatching { squadsAndChallenges.loadMySquads(forceRefresh = true) }
        runCatching { squadsAndChallenges.loadMyChallenges(forceRefresh = true) }
    }

    private fun clearInMemoryStateLocked() {
        memoryFriendsCache = null
        memoryWorldCache.clear()
        memoryRequestsCache = null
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

    // --- P2: Friends (Consent-Based) ---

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
            recordBackendReadSuccess()
            FriendLookupResult(
                uid = targetUid,
                name = userSnap.getString("name") ?: "Player",
                avatarOrb = userSnap.getString("avatarOrb") ?: "orb_classic",
                friendCode = userSnap.getString("friendCode") ?: code,
                best = (userSnap.getLong("best") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                weekBest = (userSnap.getLong("weekBest") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                weekId = userSnap.getString("weekId") ?: WeekClock.weekId(),
                bestDurationMs = (userSnap.getLong("bestDurationMs") ?: 0L).coerceAtLeast(0L),
                country = CountryUtils.normalizeCountryCode(userSnap.getString("country"))
            )
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun searchPlayersByName(query: String): Result<List<PlayerSearchResult>> = withContext(Dispatchers.IO) {
        val q = NicknameValidator.normalizeSearchQuery(query)
            ?: return@withContext Result.failure(
                SocialException(SocialErrorReason.INVALID_NICKNAME, "Enter at least 3 characters")
            )
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val now = System.currentTimeMillis()
        synchronized(searchTimestampsMs) {
            while (searchTimestampsMs.isNotEmpty() && now - searchTimestampsMs.first() > SocialConfig.NAME_SEARCH_RATE_WINDOW_MS) {
                searchTimestampsMs.removeFirst()
            }
            if (searchTimestampsMs.size >= SocialConfig.NAME_SEARCH_RATE_LIMIT_PER_MIN) {
                return@withContext Result.failure(
                    SocialException(SocialErrorReason.RATE_LIMITED, "Too many searches. Please wait a minute.")
                )
            }
            searchTimestampsMs.addLast(now)
        }
        val firestore = db()
        return@withContext runCatching {
            val docs = firestore.collection("users")
                .whereEqualTo("discoverable", true)
                .whereGreaterThanOrEqualTo("nameLower", q)
                .whereLessThan("nameLower", q + "\uf8ff")
                .orderBy("nameLower")
                .limit(SocialConfig.NAME_SEARCH_LIMIT.toLong())
                .get()
                .await()
                .documents
            recordBackendReadSuccess()
            val outgoing = _outgoingPendingUids.value
            docs.mapNotNull { doc ->
                val targetUid = doc.getString("uid") ?: doc.id
                if (targetUid == uid || targetUid in cur.blockedUids) return@mapNotNull null
                val name = doc.getString("name") ?: return@mapNotNull null
                val code = doc.getString("friendCode").orEmpty()
                PlayerSearchResult(
                    uid = targetUid,
                    name = name,
                    avatarOrb = doc.getString("avatarOrb") ?: "orb_classic",
                    codeSuffix = code.takeLast(4),
                    country = CountryUtils.normalizeCountryCode(doc.getString("country")),
                    best = (doc.getLong("best") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                    isFriend = targetUid in cur.friendUids,
                    isPendingOutgoing = targetUid in outgoing
                )
            }
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun sendFriendRequest(
        targetUid: String,
        source: FriendRequestSource
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!cur.hasProfile()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
            }
            if (targetUid == cur.uid) {
                return@withLock Result.failure(SocialException(SocialErrorReason.SELF_ACTION, "Cannot add yourself"))
            }
            if (targetUid in cur.blockedUids) {
                return@withLock Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
            }
            if (targetUid in cur.friendUids) {
                return@withLock Result.failure(SocialException(SocialErrorReason.ALREADY_ADDED, "You are already friends"))
            }
            if (cur.friendUids.size >= SocialConfig.FRIENDS_MAX) {
                return@withLock Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Friend list full"))
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()
            val now = System.currentTimeMillis()

            return@withLock runCatching {
                val targetUserSnap = firestore.collection("users").document(targetUid).get().await()
                if (!targetUserSnap.exists()) {
                    throw SocialException(SocialErrorReason.NOT_FOUND, "That player is gone")
                }

                // Check crossing incoming request from targetUid -> uid
                val reverseReqId = "${targetUid}_$uid"
                val reverseRef = firestore.collection("friendRequests").document(reverseReqId)
                val reverseSnap = runCatching { reverseRef.get().await() }.getOrNull()
                if (reverseSnap != null && reverseSnap.exists() && reverseSnap.getString("status") == "PENDING") {
                    val myEdgeRef = firestore.collection("users").document(uid)
                        .collection("friends").document(targetUid)
                    val batch = firestore.batch()
                    batch.set(myEdgeRef, mapOf("addedAtMs" to now, "uid" to targetUid))
                    batch.update(reverseRef, "status", FriendRequestStatus.ACCEPTED.name)
                    batch.commit().await()
                    store.update {
                        it.copy(
                            friendUids = it.friendUids + targetUid,
                            hasCompletedSocialAction = true
                        )
                    }
                    memoryFriendsCache = null
                    memoryRequestsCache = null
                    refreshPendingRequestIndicatorsLocked(uid)
                    return@runCatching
                }

                // Check deterministic outgoing request uid -> targetUid
                val reqId = "${uid}_$targetUid"
                val reqRef = firestore.collection("friendRequests").document(reqId)
                val existingSnap = runCatching { reqRef.get().await() }.getOrNull()
                if (existingSnap != null && existingSnap.exists()) {
                    val statusStr = existingSnap.getString("status") ?: "PENDING"
                    when (statusStr) {
                        FriendRequestStatus.PENDING.name -> {
                            _outgoingPendingUids.value = _outgoingPendingUids.value + targetUid
                            throw SocialException(SocialErrorReason.ALREADY_REQUESTED, "Request pending")
                        }
                        FriendRequestStatus.ACCEPTED.name -> {
                            // Finalize own edge & delete request
                            val myEdgeRef = firestore.collection("users").document(uid)
                                .collection("friends").document(targetUid)
                            val batch = firestore.batch()
                            batch.set(myEdgeRef, mapOf("addedAtMs" to now, "uid" to targetUid))
                            batch.delete(reqRef)
                            batch.commit().await()
                            store.update {
                                it.copy(
                                    friendUids = it.friendUids + targetUid,
                                    hasCompletedSocialAction = true
                                )
                            }
                            memoryFriendsCache = null
                            memoryRequestsCache = null
                            return@runCatching
                        }
                        FriendRequestStatus.DECLINED.name -> {
                            val declinedAt = existingSnap.getLong("createdAtMs") ?: 0L
                            if (now - declinedAt < SocialConfig.FRIEND_REQUEST_DECLINE_COOLDOWN_MS) {
                                throw SocialException(
                                    SocialErrorReason.RATE_LIMITED,
                                    "Please wait 24 hours before requesting again"
                                )
                            }
                            reqRef.delete().await()
                        }
                    }
                }

                reqRef.set(
                    mapOf(
                        "fromUid" to uid,
                        "toUid" to targetUid,
                        "fromName" to cur.nickname,
                        "fromOrb" to cur.avatarOrb,
                        "fromBest" to cur.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
                        "source" to source.name,
                        "createdAtMs" to now,
                        "status" to FriendRequestStatus.PENDING.name
                    )
                ).await()

                _outgoingPendingUids.value = _outgoingPendingUids.value + targetUid
                store.update { it.copy(hasCompletedSocialAction = true) }
                memoryRequestsCache = null
            }.onFailure {
                if (it !is SocialException) {
                    recordBackendError(it)
                    crashReporter?.recordNonFatal(it)
                }
            }
        }
    }

    override suspend fun loadFriendRequests(forceRefresh: Boolean): Result<FriendRequestsSnapshot> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!cur.hasProfile()) {
                val empty = FriendRequestsSnapshot(emptyList(), emptySet())
                _pendingRequestCount.value = 0
                _pendingRequestPreviewName.value = null
                _outgoingPendingUids.value = emptySet()
                return@withLock Result.success(empty)
            }
            if (!forceRefresh && memoryRequestsCache != null) {
                return@withLock Result.success(memoryRequestsCache!!)
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()

            return@withLock runCatching {
                runCatching { syncRemoteBlockedUids(uid) }
                val latestCur = store.current()
                val blocked = latestCur.blockedUids
                var currentFriends = latestCur.friendUids
                val now = System.currentTimeMillis()

                // 1. Outgoing: collect PENDING and finalize any ACCEPTED
                val outgoingDocs = firestore.collection("friendRequests")
                    .whereEqualTo("fromUid", uid)
                    .limit(50)
                    .get()
                    .await()
                    .documents

                val outgoingPending = LinkedHashSet<String>()
                var finalizedCount = 0
                var capBlockedCount = 0
                outgoingDocs.forEach { doc ->
                    val req = doc.toFriendRequest() ?: return@forEach
                    when (req.status) {
                        FriendRequestStatus.PENDING -> outgoingPending.add(req.toUid)
                        FriendRequestStatus.ACCEPTED -> {
                            if (req.toUid in blocked) {
                                runCatching { doc.reference.delete().await() }
                            } else if (req.toUid in currentFriends) {
                                runCatching { doc.reference.delete().await() }
                            } else if (currentFriends.size < SocialConfig.FRIENDS_MAX) {
                                val myEdgeRef = firestore.collection("users").document(uid)
                                    .collection("friends").document(req.toUid)
                                val batch = firestore.batch()
                                batch.set(myEdgeRef, mapOf("addedAtMs" to now, "uid" to req.toUid))
                                batch.delete(doc.reference)
                                batch.commit().await()
                                currentFriends = currentFriends + req.toUid
                                finalizedCount++
                            } else {
                                capBlockedCount++
                            }
                        }
                        FriendRequestStatus.DECLINED -> Unit
                    }
                }

                // 2. Incoming PENDING (filtered against blocked & existing friends)
                val incomingDocs = firestore.collection("friendRequests")
                    .whereEqualTo("toUid", uid)
                    .limit(50)
                    .get()
                    .await()
                    .documents

                val incomingPending = incomingDocs.mapNotNull { it.toFriendRequest() }
                    .filter { req ->
                        req.status == FriendRequestStatus.PENDING &&
                            req.fromUid !in blocked &&
                            req.fromUid !in currentFriends
                    }
                    .sortedByDescending { it.createdAtMs }

                val snap = FriendRequestsSnapshot(
                    incoming = incomingPending,
                    outgoingPendingUids = outgoingPending,
                    finalizedCount = finalizedCount,
                    capBlockedCount = capBlockedCount
                )
                memoryRequestsCache = snap
                if (finalizedCount > 0) memoryFriendsCache = null
                _pendingRequestCount.value = incomingPending.size
                _pendingRequestPreviewName.value = incomingPending.firstOrNull()?.fromName
                _outgoingPendingUids.value = outgoingPending
                store.update {
                    it.copy(
                        friendUids = currentFriends,
                        pendingRequestCount = incomingPending.size
                    )
                }
                recordBackendReadSuccess(uidOverride = uid, atMs = now)
                snap
            }.onFailure {
                recordBackendError(it)
                crashReporter?.recordNonFatal(it)
            }
        }
    }

    override suspend fun respondToFriendRequest(
        requestId: String,
        accept: Boolean,
        block: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cur = store.current()
            if (!cur.hasProfile()) {
                return@withLock Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
            }
            val uid = ensureSignedInInternal().getOrElse { return@withLock Result.failure(it) }
            val firestore = db()
            val reqRef = firestore.collection("friendRequests").document(requestId)
            val now = System.currentTimeMillis()

            return@withLock runCatching {
                val reqSnap = reqRef.get().await()
                val req = reqSnap.toFriendRequest()
                    ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Request no longer exists")
                if (req.toUid != uid) {
                    throw SocialException(SocialErrorReason.PERMISSION_DENIED, "Not authorized")
                }

                when {
                    block -> {
                        val blockRef = firestore.collection("users").document(uid)
                            .collection("blocked").document(req.fromUid)
                        val myEdgeRef = firestore.collection("users").document(uid)
                            .collection("friends").document(req.fromUid)
                        val batch = firestore.batch()
                        batch.set(blockRef, mapOf("blockedAtMs" to now))
                        batch.delete(myEdgeRef)
                        batch.delete(reqRef)
                        batch.commit().await()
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
                        if (req.fromUid !in cur.friendUids && cur.friendUids.size >= SocialConfig.FRIENDS_MAX) {
                            throw SocialException(SocialErrorReason.CAP_REACHED, "Friend list full")
                        }
                        val senderSnap = firestore.collection("users").document(req.fromUid).get().await()
                        if (!senderSnap.exists()) {
                            runCatching { reqRef.delete().await() }
                            throw SocialException(SocialErrorReason.NOT_FOUND, "That player is gone")
                        }
                        val myEdgeRef = firestore.collection("users").document(uid)
                            .collection("friends").document(req.fromUid)
                        val batch = firestore.batch()
                        batch.set(myEdgeRef, mapOf("addedAtMs" to now, "uid" to req.fromUid))
                        batch.update(reqRef, "status", FriendRequestStatus.ACCEPTED.name)
                        batch.commit().await()
                        store.update {
                            it.copy(
                                friendUids = it.friendUids + req.fromUid,
                                hasCompletedSocialAction = true
                            )
                        }
                        memoryFriendsCache = null
                    }
                    else -> {
                        reqRef.update("status", FriendRequestStatus.DECLINED.name).await()
                    }
                }
                memoryRequestsCache = null
                refreshPendingRequestIndicatorsLocked(uid)
            }.onFailure {
                if (it !is SocialException) {
                    recordBackendError(it)
                    crashReporter?.recordNonFatal(it)
                }
            }
        }
    }

    private suspend fun refreshPendingRequestIndicatorsLocked(uid: String) {
        val firestore = db()
        val cur = store.current()
        val incomingDocs = runCatching {
            firestore.collection("friendRequests")
                .whereEqualTo("toUid", uid)
                .limit(50)
                .get()
                .await()
                .documents
        }.getOrDefault(emptyList())
        val pending = incomingDocs.mapNotNull { it.toFriendRequest() }
            .filter { it.status == FriendRequestStatus.PENDING && it.fromUid !in cur.blockedUids && it.fromUid !in cur.friendUids }
            .sortedByDescending { it.createdAtMs }
        _pendingRequestCount.value = pending.size
        _pendingRequestPreviewName.value = pending.firstOrNull()?.fromName
        store.update { it.copy(pendingRequestCount = pending.size) }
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
            runCatching { syncRemoteBlockedUids(uid) }
            val latestCur = store.current()
            val edgeIds = firestore.collection("users").document(uid).collection("friends").get().await()
                .documents.map { it.id }
            val allFriendIds = (latestCur.friendUids + edgeIds)
                .filter { it !in latestCur.blockedUids && it != uid }
                .distinct()
            val batchResult = fetchFriendProfilesIndividually(
                meUid = uid,
                friendIds = allFriendIds,
                maxFriends = SocialConfig.FRIENDS_FETCH_BATCH_LIMIT,
                concurrency = SocialConfig.FRIENDS_FETCH_CONCURRENCY,
                perCallTimeoutMs = SocialConfig.FRIENDS_FETCH_TIMEOUT_MS
            ) { targetUid ->
                val doc = firestore.collection("users").document(targetUid).get().await()
                if (doc.exists()) {
                    FriendDocFetchResult.Found(doc.toRawSocialPlayer())
                } else {
                    FriendDocFetchResult.Missing
                }
            }

            // Prune ONLY friend docs confirmed missing (exists() == false); never prune on timeout/network failure.
            val missingIds = batchResult.missingFriendIds
            if (missingIds.isNotEmpty()) {
                val cleanupBatch = firestore.batch()
                missingIds.forEach { missing ->
                    cleanupBatch.delete(firestore.collection("users").document(uid).collection("friends").document(missing))
                }
                runCatching { cleanupBatch.commit().await() }
            }
            val liveFriendIds = allFriendIds.filterNot { it in missingIds }

            val entries = SocialLeaderboardSorter.buildFriendsEntries(
                meUid = uid,
                players = batchResult.players,
                metric = metric,
                currentWeekId = WeekClock.weekId(now),
                nowMs = now
            )
            val snap = FriendsLeaderboardSnapshot(entries, now, fromCache = false, metric = metric)
            memoryFriendsCache = snap
            store.update {
                it.copy(
                    friendUids = liveFriendIds.toSet(),
                    friendsCache = entries,
                    friendsCacheMetric = metric,
                    friendsCacheUpdatedAtMs = now
                )
            }
            recordBackendReadSuccess(uidOverride = uid, atMs = now)
            snap
        }.recoverCatching { err ->
            recordBackendError(err)
            crashReporter?.recordNonFatal(err)
            if (cur.friendsCache.isNotEmpty()) {
                FriendsLeaderboardSnapshot(cur.friendsCache, cur.friendsCacheUpdatedAtMs, fromCache = true, metric = metric)
            } else {
                throw err
            }
        }
    }

    override suspend fun loadWorldLeaderboard(
        metric: LeaderboardMetric,
        countryCode: String?,
        forceRefresh: Boolean
    ): Result<WorldLeaderboardSnapshot> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val currentWeekId = WeekClock.weekId(now)
        val normalizedCountry = countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 }
        val scope = if (normalizedCountry != null) WorldScope.COUNTRY else WorldScope.GLOBAL
        val cacheKey = "${metric.name}:${normalizedCountry ?: "GLOBAL"}"
        val cached = synchronized(memoryWorldCache) { memoryWorldCache[cacheKey] }
        if (!forceRefresh && cached != null && now - cached.updatedAtMs < SocialConfig.WORLD_CACHE_TTL_MS) {
            return@withContext Result.success(cached)
        }
        val cur = store.current()
        ensureSignedInInternal().getOrElse { err ->
            return@withContext if (cached != null) {
                Result.success(cached.copy(fromCache = true))
            } else {
                Result.failure(err)
            }
        }
        val firestore = db()
        return@withContext runCatching {
            var query: Query = firestore.collection("users")
                .whereEqualTo("showOnWorldBoard", true)
            if (normalizedCountry != null) {
                query = query.whereEqualTo("country", normalizedCountry)
            }
            query = when (metric) {
                LeaderboardMetric.ALL_TIME -> query.orderBy("best", Query.Direction.DESCENDING)
                LeaderboardMetric.THIS_WEEK -> query
                    .whereEqualTo("weekId", currentWeekId)
                    .orderBy("weekBest", Query.Direction.DESCENDING)
            }.limit(SocialConfig.WORLD_BOARD_LIMIT.toLong())

            val docs = query.get().await().documents
            val rawPlayers = docs.map { it.toRawSocialPlayer() }
            val myScore = when (metric) {
                LeaderboardMetric.ALL_TIME -> cur.best
                LeaderboardMetric.THIS_WEEK -> if (cur.weekId == currentWeekId) cur.weekBest else 0
            }
            val inTop50 = cur.uid.isNotBlank() && rawPlayers.any { it.uid == cur.uid && !it.hidden && it.showOnWorldBoard }
            // Run count() aggregation on non-PII worldScores collection for truthful rank outside Top 50.
            val totalRankedPlayers: Long? = runCatching {
                var totalQ: Query = firestore.collection("worldScores")
                    .whereEqualTo("showOnWorldBoard", true)
                if (normalizedCountry != null) {
                    totalQ = totalQ.whereEqualTo("country", normalizedCountry)
                }
                if (metric == LeaderboardMetric.THIS_WEEK) {
                    totalQ = totalQ.whereEqualTo("weekId", currentWeekId)
                }
                totalQ.count().get(AggregateSource.SERVER).await().count
            }.getOrNull()
            val exactOutsideRank: Int? = if (!inTop50 && cur.showOnWorldBoard && myScore > 0) {
                runCatching {
                    var higherQ: Query = firestore.collection("worldScores")
                        .whereEqualTo("showOnWorldBoard", true)
                    if (normalizedCountry != null) {
                        higherQ = higherQ.whereEqualTo("country", normalizedCountry)
                    }
                    higherQ = when (metric) {
                        LeaderboardMetric.ALL_TIME -> higherQ.whereGreaterThan("best", myScore)
                        LeaderboardMetric.THIS_WEEK -> higherQ
                            .whereEqualTo("weekId", currentWeekId)
                            .whereGreaterThan("weekBest", myScore)
                    }
                    val higherCount = higherQ.count().get(AggregateSource.SERVER).await().count
                    (higherCount + 1L).toInt()
                }.getOrNull()
            } else {
                null
            }
            val snap = SocialLeaderboardSorter.buildWorldEntries(
                meUid = cur.uid.takeIf { it.isNotBlank() },
                myProfileScore = myScore,
                myDiscoverable = cur.discoverable,
                myShowOnWorldBoard = cur.showOnWorldBoard,
                players = rawPlayers,
                metric = metric,
                scope = scope,
                countryCode = normalizedCountry,
                blockedUids = cur.blockedUids,
                currentWeekId = currentWeekId,
                limit = SocialConfig.WORLD_BOARD_LIMIT,
                nowMs = now,
                fromCache = false,
                myExactRank = exactOutsideRank,
                totalRankedPlayers = totalRankedPlayers
            )
            synchronized(memoryWorldCache) {
                memoryWorldCache[cacheKey] = snap
            }
            recordBackendReadSuccess(uidOverride = cur.uid.takeIf { it.isNotBlank() }, atMs = now)
            snap
        }.recoverCatching { err ->
            recordBackendError(err)
            crashReporter?.recordNonFatal(err)
            if (cached != null) {
                cached.copy(fromCache = true)
            } else {
                throw err
            }
        }
    }

    override suspend fun removeFriend(targetUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val firestore = db()
        return@withContext runCatching {
            // Owner-only delete: never touch targetUid's friends subcollection
            firestore.collection("users").document(uid)
                .collection("friends").document(targetUid)
                .delete()
                .await()
            store.update {
                it.copy(
                    friendUids = it.friendUids - targetUid,
                    friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
                )
            }
            memoryFriendsCache = null
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun blockUser(targetUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        store.update {
            it.copy(
                blockedUids = it.blockedUids + targetUid,
                friendUids = it.friendUids - targetUid,
                friendsCache = it.friendsCache.filterNot { f -> f.uid == targetUid }
            )
        }
        memoryFriendsCache = null
        synchronized(memoryWorldCache) { memoryWorldCache.clear() }
        memoryRequestsCache = null
        val uid = ensureSignedInInternal().getOrNull() ?: return@withContext Result.success(Unit)
        val firestore = db()
        runCatching {
            val batch = firestore.batch()
            batch.set(
                firestore.collection("users").document(uid).collection("blocked").document(targetUid),
                mapOf("blockedAtMs" to now)
            )
            batch.delete(
                firestore.collection("users").document(uid).collection("friends").document(targetUid)
            )
            batch.commit().await()
            runCatching { firestore.collection("friendRequests").document("${targetUid}_$uid").delete().await() }
            runCatching { firestore.collection("friendRequests").document("${uid}_$targetUid").delete().await() }
            mutex.withLock { refreshPendingRequestIndicatorsLocked(uid) }
        }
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
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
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

    override suspend fun findActiveChallengeForFriend(toUid: String): ChallengeRecord? =
        squadsAndChallenges.findActiveChallengeForFriend(toUid)

    override suspend fun createChallenge(
        score: Int,
        toUid: String?,
        replaceExisting: Boolean
    ): Result<ChallengeRecord> =
        squadsAndChallenges.createChallenge(score, toUid, replaceExisting)

    override suspend fun createOrReuseChallenge(score: Int): Result<ChallengeRecord> =
        squadsAndChallenges.createOrReuseChallenge(score)

    override suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord> =
        squadsAndChallenges.getChallengeByCode(rawCode)

    override suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> =
        squadsAndChallenges.acceptChallenge(challengeId, alsoAddFriend)

    override suspend fun startChallengeRun(challenge: ChallengeRecord) =
        squadsAndChallenges.startChallengeRun(challenge)

    override suspend fun consumeChallengeAttemptStart(): Result<Unit> =
        squadsAndChallenges.consumeChallengeAttemptStart()

    override suspend fun giveUpChallenge(challengeId: String): Result<ChallengeRecord> =
        squadsAndChallenges.giveUpChallenge(challengeId)

    override fun clearActiveChallenge() {
        _activeChallenge.value = null
    }

    override suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> =
        squadsAndChallenges.recordChallengeAttempt(score)

    override suspend fun flushPendingChallengeAttempts(): Result<Unit> =
        squadsAndChallenges.flushPendingChallengeAttempts()

    override suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> =
        squadsAndChallenges.loadMyChallenges(forceRefresh)

    override suspend fun loadIncomingChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> =
        squadsAndChallenges.loadIncomingChallenges(forceRefresh)

    override suspend fun deleteChallenge(challengeId: String): Result<Unit> =
        squadsAndChallenges.deleteChallenge(challengeId)

    override suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> =
        squadsAndChallenges.createRematch(previous)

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

        val squadPassed = if (cur.squadIds.isNotEmpty()) {
            squadsAndChallenges.checkAndRecordRankImprovement(newScore)
        } else null
        if (squadPassed != null) {
            val enriched = if (squadPassed.passedUid != null && squadPassed.passedUid in cur.friendUids) {
                squadPassed.copy(isFriend = true)
            } else squadPassed
            _lastPassedRival.value = enriched
            return enriched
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

    override suspend fun syncFcmToken(token: String?): Result<Unit> = withContext(Dispatchers.IO) {
        if (!ensureFirebaseReady()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.MISSING_CONFIG, "Firebase not configured"))
        }
        val uid = auth().currentUser?.uid
            ?: return@withContext Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Not signed in"))
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        return@withContext runCatching {
            val resolvedToken = token?.trim()?.takeIf { it.isNotEmpty() }
                ?: cur.fcmToken.trim().takeIf { it.isNotEmpty() }
                ?: FirebaseMessaging.getInstance().token.await().trim()
            val boundedToken = resolvedToken.take(512)
            val now = System.currentTimeMillis()
            val payload = mapOf(
                "token" to boundedToken,
                "tzOffsetMinutes" to TwinNotificationHelper.currentTzOffsetMinutes(now),
                "notificationsEnabled" to cur.notificationsEnabled,
                "notifyFriendsSquads" to cur.notifyFriendsSquads,
                "notifyChallenges" to cur.notifyChallenges,
                "notifyWorldRank" to cur.notifyWorldRank,
                "updatedAtMs" to now
            )
            db().collection("users").document(uid)
                .collection("private").document("fcm")
                .set(payload, SetOptions.merge())
                .await()
            store.update { it.copy(fcmToken = boundedToken) }
            Unit
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun clearFcmToken(): Result<Unit> = withContext(Dispatchers.IO) {
        store.update { it.copy(fcmToken = "") }
        if (!ensureFirebaseReady()) return@withContext Result.success(Unit)
        val uid = auth().currentUser?.uid ?: return@withContext Result.success(Unit)
        return@withContext runCatching {
            db().collection("users").document(uid)
                .collection("private").document("fcm")
                .delete()
                .await()
            runCatching { FirebaseMessaging.getInstance().deleteToken().await() }
            Unit
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    private fun describeFirestoreError(err: Throwable): String {
        return when (err) {
            is FirebaseFirestoreException -> "${err.code.name}: ${err.message ?: "error"}"
            else -> "${err.javaClass.simpleName}: ${err.message ?: "error"}"
        }
    }

    override suspend fun sendGift(toUid: String): Result<GiftRecord> = withContext(Dispatchers.IO) {
        if (toUid.isBlank()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Player not found"))
        }
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        if (toUid == uid) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PERMISSION_DENIED, "Cannot gift yourself"))
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.NOT_SIGNED_IN, "Create a profile first"))
        }
        if (toUid in cur.blockedUids) {
            return@withContext Result.failure(SocialException(SocialErrorReason.BLOCKED_USER, "Player is blocked"))
        }
        return@withContext runCatching {
            val firestore = db()
            val now = System.currentTimeMillis()
            val dayKey = UtcDayClock.dayKey(now)
            val sentToday = firestore.collection("gifts")
                .whereEqualTo("fromUid", uid)
                .whereEqualTo("dayKey", dayKey)
                .limit(SocialConfig.GIFT_MAX_SENDS_PER_DAY.toLong() + 1L)
                .get()
                .await()
                .documents
            val giftId = UtcDayClock.giftId(uid, toUid, dayKey)
            if (sentToday.any { it.id == giftId }) {
                throw SocialException(SocialErrorReason.ALREADY_REQUESTED, "Already sent a gift to this friend today")
            }
            if (sentToday.size >= SocialConfig.GIFT_MAX_SENDS_PER_DAY) {
                throw SocialException(SocialErrorReason.RATE_LIMITED, "Daily gift limit reached")
            }
            val payload = mapOf(
                "fromUid" to uid,
                "toUid" to toUid,
                "fromName" to cur.nickname.take(SocialConfig.NICKNAME_MAX_LENGTH),
                "fromOrb" to cur.avatarOrb,
                "dayKey" to dayKey,
                "coinAmount" to SocialConfig.GIFT_COIN_AMOUNT,
                "status" to GiftStatus.PENDING.name,
                "createdAtMs" to now
            )
            try {
                firestore.collection("gifts").document(giftId).set(payload).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    throw SocialException(SocialErrorReason.FRIEND_REQUIRED, "You can only gift mutual friends")
                }
                if (e.code == FirebaseFirestoreException.Code.ALREADY_EXISTS) {
                    throw SocialException(SocialErrorReason.ALREADY_REQUESTED, "Already sent a gift to this friend today")
                }
                throw e
            }
            GiftRecord(
                id = giftId,
                fromUid = uid,
                toUid = toUid,
                fromName = cur.nickname,
                fromOrb = cur.avatarOrb,
                dayKey = dayKey,
                coinAmount = SocialConfig.GIFT_COIN_AMOUNT,
                status = GiftStatus.PENDING,
                createdAtMs = now
            )
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun loadIncomingGifts(forceRefresh: Boolean): Result<List<GiftRecord>> = withContext(Dispatchers.IO) {
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val blocked = store.current().blockedUids
        return@withContext runCatching {
            val docs = db().collection("gifts")
                .whereEqualTo("toUid", uid)
                .whereEqualTo("status", GiftStatus.PENDING.name)
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(SocialConfig.GIFT_LIST_LIMIT.toLong())
                .get()
                .await()
                .documents
            recordBackendReadSuccess()
            val list = docs.mapNotNull { doc ->
                val fromUid = doc.getString("fromUid") ?: return@mapNotNull null
                if (fromUid in blocked) return@mapNotNull null
                val coinAmount = (doc.getLong("coinAmount") ?: SocialConfig.GIFT_COIN_AMOUNT.toLong())
                    .toInt()
                    .coerceIn(0, SocialConfig.GIFT_COIN_AMOUNT)
                GiftRecord(
                    id = doc.id,
                    fromUid = fromUid,
                    toUid = doc.getString("toUid") ?: uid,
                    fromName = doc.getString("fromName") ?: "Player",
                    fromOrb = doc.getString("fromOrb") ?: "orb_classic",
                    dayKey = doc.getString("dayKey") ?: UtcDayClock.dayKey(),
                    coinAmount = coinAmount,
                    status = GiftStatus.PENDING,
                    createdAtMs = doc.getLong("createdAtMs") ?: 0L,
                    claimedAtMs = doc.getLong("claimedAtMs")
                )
            }
            _incomingGiftCount.value = list.size
            list
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun loadSentGiftRecipientUidsToday(forceRefresh: Boolean): Result<Set<String>> = withContext(Dispatchers.IO) {
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        val dayKey = UtcDayClock.dayKey()
        return@withContext runCatching {
            val docs = db().collection("gifts")
                .whereEqualTo("fromUid", uid)
                .whereEqualTo("dayKey", dayKey)
                .limit(50L)
                .get()
                .await()
                .documents
            recordBackendReadSuccess()
            docs.mapNotNull { it.getString("toUid") }.toSet()
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun claimGift(giftId: String): Result<GiftRecord> = withContext(Dispatchers.IO) {
        val uid = ensureSignedInInternal().getOrElse { return@withContext Result.failure(it) }
        if (giftId.isBlank()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.NOT_FOUND, "Gift not found"))
        }
        return@withContext runCatching {
            val ref = db().collection("gifts").document(giftId)
            val now = System.currentTimeMillis()
            val claimed = db().runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    throw SocialException(SocialErrorReason.NOT_FOUND, "Gift not found")
                }
                val toUid = snap.getString("toUid") ?: ""
                if (toUid != uid) {
                    throw SocialException(SocialErrorReason.PERMISSION_DENIED, "Not your gift")
                }
                val status = snap.getString("status") ?: ""
                if (status != GiftStatus.PENDING.name) {
                    throw SocialException(SocialErrorReason.ALREADY_ADDED, "Gift already claimed")
                }
                tx.update(ref, mapOf("status" to GiftStatus.CLAIMED.name, "claimedAtMs" to now))
                val coinAmount = (snap.getLong("coinAmount") ?: SocialConfig.GIFT_COIN_AMOUNT.toLong())
                    .toInt()
                    .coerceIn(0, SocialConfig.GIFT_COIN_AMOUNT)
                GiftRecord(
                    id = snap.id,
                    fromUid = snap.getString("fromUid") ?: "",
                    toUid = toUid,
                    fromName = snap.getString("fromName") ?: "Player",
                    fromOrb = snap.getString("fromOrb") ?: "orb_classic",
                    dayKey = snap.getString("dayKey") ?: UtcDayClock.dayKey(now),
                    coinAmount = coinAmount,
                    status = GiftStatus.CLAIMED,
                    createdAtMs = snap.getLong("createdAtMs") ?: 0L,
                    claimedAtMs = now
                )
            }.await()
            _incomingGiftCount.value = (_incomingGiftCount.value - 1).coerceAtLeast(0)
            claimed
        }.onFailure {
            recordBackendError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    override suspend fun runBackendSelfTest(): List<BackendSelfTestStep> = withContext(Dispatchers.IO) {
        val steps = mutableListOf<BackendSelfTestStep>()

        // 1. Sign-in check
        val uid = ensureSignedInInternal().fold(
            onSuccess = { signedUid ->
                steps.add(BackendSelfTestStep("Sign-in check", BackendSelfTestStatus.PASS, "uid=${signedUid.take(8)}"))
                signedUid
            },
            onFailure = { err ->
                steps.add(BackendSelfTestStep("Sign-in check", BackendSelfTestStatus.FAIL, describeFirestoreError(err)))
                return@withContext steps
            }
        )

        val firestore = db()
        val cur = store.current()

        // 2. Write my users doc (merge, no score change)
        if (!cur.hasProfile()) {
            steps.add(BackendSelfTestStep("Write my profile (merge)", BackendSelfTestStatus.SKIP, "Create a profile first"))
        } else {
            runCatching {
                firestore.collection("users").document(uid)
                    .set(mapOf("lastSelfTestAtMs" to System.currentTimeMillis()), SetOptions.merge())
                    .await()
            }.fold(
                onSuccess = {
                    steps.add(BackendSelfTestStep("Write my profile (merge)", BackendSelfTestStatus.PASS, "No score changed"))
                },
                onFailure = { err ->
                    steps.add(BackendSelfTestStep("Write my profile (merge)", BackendSelfTestStatus.FAIL, describeFirestoreError(err)))
                }
            )
        }

        // 3. Read my doc
        runCatching {
            val doc = firestore.collection("users").document(uid).get().await()
            if (!doc.exists()) error("users/${uid.take(8)} does not exist")
            val best = (doc.getLong("best") ?: 0L).toInt()
            "best=$best, discoverable=${doc.getBoolean("discoverable") ?: true}"
        }.fold(
            onSuccess = { detail ->
                recordBackendReadSuccess(uidOverride = uid)
                steps.add(BackendSelfTestStep("Read my profile", BackendSelfTestStatus.PASS, detail))
            },
            onFailure = { err ->
                recordBackendError(err)
                steps.add(BackendSelfTestStep("Read my profile", BackendSelfTestStatus.FAIL, describeFirestoreError(err)))
            }
        )

        // 4. Read one friend doc (if any) using individual get()
        val friendUid = cur.friendUids.firstOrNull { it != uid } ?: runCatching {
            firestore.collection("users").document(uid).collection("friends")
                .limit(1).get().await().documents.firstOrNull()?.id
        }.getOrNull()
        if (friendUid.isNullOrBlank()) {
            steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.SKIP, "No friends yet"))
        } else {
            runCatching {
                val doc = firestore.collection("users").document(friendUid).get().await()
                if (!doc.exists()) error("users/${friendUid.take(8)} missing")
                "uid=${friendUid.take(8)}, best=${(doc.getLong("best") ?: 0L).toInt()}, discoverable=${doc.getBoolean("discoverable") ?: true}"
            }.fold(
                onSuccess = { detail ->
                    steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.PASS, detail))
                },
                onFailure = { err ->
                    steps.add(BackendSelfTestStep("Read one friend profile", BackendSelfTestStatus.FAIL, describeFirestoreError(err)))
                }
            )
        }

        steps
    }
}

private fun DocumentSnapshot.toFriendRequest(): FriendRequest? {
    val fromUid = getString("fromUid") ?: return null
    val toUid = getString("toUid") ?: return null
    return FriendRequest(
        id = id,
        fromUid = fromUid,
        toUid = toUid,
        fromName = getString("fromName") ?: "Player",
        fromOrb = getString("fromOrb") ?: "orb_classic",
        fromBest = (getLong("fromBest") ?: 0L).toInt(),
        source = runCatching {
            FriendRequestSource.valueOf(getString("source") ?: "CODE")
        }.getOrDefault(FriendRequestSource.CODE),
        createdAtMs = getLong("createdAtMs") ?: 0L,
        status = runCatching {
            FriendRequestStatus.valueOf(getString("status") ?: "PENDING")
        }.getOrDefault(FriendRequestStatus.PENDING)
    )
}

internal fun DocumentSnapshot.toRawSocialPlayer(): RawSocialPlayer {
    return RawSocialPlayer(
        uid = getString("uid") ?: id,
        name = getString("name") ?: "Player",
        avatarOrb = getString("avatarOrb") ?: "orb_classic",
        friendCode = getString("friendCode") ?: "",
        best = (getLong("best") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
        weekId = getString("weekId") ?: WeekClock.weekId(),
        weekBest = (getLong("weekBest") ?: 0L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE),
        bestAtMs = getLong("bestAtMs") ?: 0L,
        bestDurationMs = (getLong("bestDurationMs") ?: 0L).coerceAtLeast(0L),
        nameLower = getString("nameLower") ?: (getString("name") ?: "Player").trim().lowercase(),
        discoverable = getBoolean("discoverable") ?: true,
        showOnWorldBoard = getBoolean("showOnWorldBoard") ?: true,
        country = CountryUtils.normalizeCountryCode(getString("country")),
        hidden = getBoolean("hidden") ?: false
    )
}
