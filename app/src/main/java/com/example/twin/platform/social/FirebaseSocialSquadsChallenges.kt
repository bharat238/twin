package com.example.twin.platform.social

import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.anticheat.ScorePlausibility
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PassedRivalInfo
import com.example.twin.domain.social.PendingChallengeAttempt
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.domain.social.countActionableIncomingChallenges
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID

internal class FirebaseSocialSquadsChallenges(
    private val store: SocialStore,
    private val dbProvider: () -> FirebaseFirestore,
    private val ensureReady: () -> Boolean,
    private val ensureAuthUid: suspend () -> Result<String>,
    private val sendFriendRequestHook: suspend (String, FriendRequestSource) -> Result<Unit>,
    private val activeChallengeState: MutableStateFlow<ActiveChallengeRun?>,
    private val lastChallengeOutcomeState: MutableStateFlow<ChallengeAttemptOutcome?>,
    private val lastPassedRivalState: MutableStateFlow<PassedRivalInfo?>,
    private val incomingChallengeCountState: MutableStateFlow<Int>,
    private val onChallengeWinMilestone: (suspend (Int) -> Boolean)?,
    private val crashReporter: CrashReporter?,
    private val onError: (Throwable) -> Unit = {},
    private val onStatusRefresh: () -> Unit = {},
    private val onReadSuccess: () -> Unit = {}
) {

    // --- P3: Squads ---

    suspend fun createSquad(name: String): Result<SquadSummary> = withContext(Dispatchers.IO) {
        val cleanName = when (val vr = NicknameValidator.validateSquadName(name)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withContext Result.failure(
                SocialException(SocialErrorReason.INVALID_SQUAD_NAME, "Invalid squad name")
            )
        }
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        if (cur.squadIds.size >= SocialConfig.SQUADS_PER_USER_MAX) {
            return@withContext Result.failure(SocialException(SocialErrorReason.CAP_REACHED, "Max ${SocialConfig.SQUADS_PER_USER_MAX} squads per user"))
        }
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        val now = System.currentTimeMillis()
        val week = WeekClock.weekId(now)
        val weekBest = if (cur.weekId == week) cur.weekBest else 0
        val squadId = "sq_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val squadRef = firestore.collection("squads").document(squadId)
        val memberRef = squadRef.collection("members").document(uid)

        var allocatedCode: String? = null
        var lastError: Throwable? = null
        for (attempt in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
            val candidate = CodeUtils.generateSquadCode()
            val codeRef = firestore.collection("squadCodes").document(candidate)
            val txRes = runCatching {
                firestore.runTransaction { tx ->
                    if (tx.get(codeRef).exists()) {
                        false
                    } else {
                        // Atomic transaction satisfies firestore.rules getAfter(squads/{id}).data.ownerUid == auth.uid
                        tx.set(
                            squadRef,
                            mapOf(
                                "name" to cleanName,
                                "code" to candidate,
                                "ownerUid" to uid,
                                "memberCount" to 1L,
                                "createdAtMs" to now
                            )
                        )
                        tx.set(memberRef, memberPayload(cur, uid, week, weekBest))
                        tx.set(codeRef, mapOf("squadId" to squadId, "createdAt" to now))
                        true
                    }
                }.await()
            }
            if (txRes.getOrNull() == true) {
                allocatedCode = candidate
                break
            }
            lastError = txRes.exceptionOrNull()
        }

        val finalCode = allocatedCode ?: run {
            val err = lastError ?: SocialException(SocialErrorReason.NETWORK_ERROR, "Could not allocate squad code")
            onError(err)
            return@withContext Result.failure(err)
        }

        val summary = SquadSummary(
            squadId = squadId,
            name = cleanName,
            code = finalCode,
            ownerUid = uid,
            memberCount = 1,
            myRank = 1,
            myScore = weekBest,
            topPlayerName = cur.nickname,
            topPlayerScore = weekBest,
            weekId = week,
            cachedAtMs = now
        )
        var nextSquadIds: List<String> = emptyList()
        store.update {
            nextSquadIds = (it.squadIds + squadId).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
            it.copy(
                squadIds = nextSquadIds,
                squadsCache = it.squadsCache.filterNot { s -> s.squadId == squadId } + summary,
                hasCompletedSocialAction = true
            )
        }
        runCatching { firestore.collection("users").document(uid).update("squadIds", nextSquadIds).await() }
        onStatusRefresh()
        Result.success(summary)
    }

    suspend fun joinSquad(rawCode: String): Result<SquadSummary> = withContext(Dispatchers.IO) {
        val code = CodeUtils.normalizeSquadCode(rawCode)
            ?: return@withContext Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid squad code"))
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()

        return@withContext runCatching {
            val codeSnap = firestore.collection("squadCodes").document(code).get().await()
            val squadId = codeSnap.getString("squadId")
                ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Squad not found")
            if (squadId !in cur.squadIds && cur.squadIds.size >= SocialConfig.SQUADS_PER_USER_MAX) {
                throw SocialException(SocialErrorReason.CAP_REACHED, "Max ${SocialConfig.SQUADS_PER_USER_MAX} squads per user")
            }
            val now = System.currentTimeMillis()
            val week = WeekClock.weekId(now)
            val weekBest = if (cur.weekId == week) cur.weekBest else 0
            val squadRef = firestore.collection("squads").document(squadId)
            val memberRef = squadRef.collection("members").document(uid)

            firestore.runTransaction { tx ->
                val sqSnap = tx.get(squadRef)
                if (!sqSnap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Squad not found")
                val existingMember = tx.get(memberRef).exists()
                val curCount = (sqSnap.getLong("memberCount") ?: 0L).toInt()
                if (!existingMember && curCount >= SocialConfig.SQUAD_MAX) {
                    throw SocialException(SocialErrorReason.SQUAD_FULL, "Squad is full (${SocialConfig.SQUAD_MAX})")
                }
                tx.set(memberRef, memberPayload(cur, uid, week, weekBest), SetOptions.merge())
                if (!existingMember) {
                    tx.update(squadRef, "memberCount", curCount + 1L)
                }
                null
            }.await()

            var nextSquadIds: List<String> = emptyList()
            store.update {
                nextSquadIds = (it.squadIds + squadId).distinct().take(SocialConfig.SQUADS_PER_USER_MAX)
                it.copy(
                    squadIds = nextSquadIds,
                    hasCompletedSocialAction = true
                )
            }
            runCatching { firestore.collection("users").document(uid).update("squadIds", nextSquadIds).await() }
            val detail = loadSquadDetail(squadId, LeaderboardMetric.THIS_WEEK, forceRefresh = true).getOrThrow()
            SquadSummary(
                squadId = detail.squadId,
                name = detail.name,
                code = detail.code,
                ownerUid = detail.ownerUid,
                memberCount = detail.memberCount,
                myRank = detail.myRow?.rank,
                myScore = detail.myRow?.score ?: 0,
                topPlayerName = detail.members.firstOrNull()?.name,
                topPlayerScore = detail.members.firstOrNull()?.score,
                weekId = week,
                lastWeekWinnerName = detail.lastWeekWinnerName,
                lastWeekWinnerScore = detail.lastWeekWinnerScore,
                cachedAtMs = now
            )
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun loadMySquads(forceRefresh: Boolean): Result<List<SquadSummary>> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (cur.squadIds.isEmpty()) return@withContext Result.success(emptyList())
        if (!forceRefresh && cur.squadsCache.isNotEmpty() &&
            System.currentTimeMillis() - cur.squadsCacheUpdatedAtMs < SocialConfig.FRIENDS_CACHE_TTL_MS
        ) {
            return@withContext Result.success(cur.squadsCache)
        }
        val uid = ensureAuthUid().getOrElse {
            return@withContext if (cur.squadsCache.isNotEmpty()) Result.success(cur.squadsCache) else Result.failure(it)
        }
        val now = System.currentTimeMillis()
        val week = WeekClock.weekId(now)
        return@withContext runCatching {
            val summaries = mutableListOf<SquadSummary>()
            val validIds = mutableListOf<String>()
            cur.squadIds.take(SocialConfig.SQUADS_PER_USER_MAX).forEach { sqId ->
                val detailRes = loadSquadDetailInternal(sqId, uid, LeaderboardMetric.THIS_WEEK, now)
                val d = detailRes.getOrNull()
                if (d != null && (d.myRow != null || d.ownerUid == uid)) {
                    validIds.add(sqId)
                    summaries.add(
                        SquadSummary(
                            squadId = d.squadId,
                            name = d.name,
                            code = d.code,
                            ownerUid = d.ownerUid,
                            memberCount = d.memberCount,
                            myRank = d.myRow?.rank,
                            myScore = d.myRow?.score ?: 0,
                            topPlayerName = d.members.firstOrNull()?.name,
                            topPlayerScore = d.members.firstOrNull()?.score,
                            weekId = week,
                            lastWeekWinnerName = d.lastWeekWinnerName,
                            lastWeekWinnerScore = d.lastWeekWinnerScore,
                            cachedAtMs = now
                        )
                    )
                }
            }
            store.update { state ->
                val mergedRanks = state.lastSquadRanks.toMutableMap()
                summaries.forEach { sq ->
                    val r = sq.myRank
                    if (r != null && sq.squadId !in mergedRanks) {
                        mergedRanks[sq.squadId] = r
                    }
                }
                state.copy(
                    squadIds = validIds,
                    squadsCache = summaries,
                    squadsCacheUpdatedAtMs = now,
                    lastSquadRanks = mergedRanks
                )
            }
            onReadSuccess()
            summaries
        }.recoverCatching { err ->
            onError(err)
            crashReporter?.recordNonFatal(err)
            if (cur.squadsCache.isNotEmpty()) cur.squadsCache else throw err
        }
    }

    suspend fun loadSquadDetail(
        squadId: String,
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<SquadDetail> = withContext(Dispatchers.IO) {
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        loadSquadDetailInternal(squadId, uid, metric, System.currentTimeMillis())
    }

    private suspend fun loadSquadDetailInternal(
        squadId: String,
        uid: String,
        metric: LeaderboardMetric,
        now: Long
    ): Result<SquadDetail> {
        val firestore = dbProvider()
        return runCatching {
            val cur = store.current()
            val squadSnap = firestore.collection("squads").document(squadId).get().await()
            if (!squadSnap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Squad not found")
            val memberDocs = firestore.collection("squads").document(squadId)
                .collection("members")
                .orderBy(
                    if (metric == LeaderboardMetric.ALL_TIME) "best" else "weekBest",
                    Query.Direction.DESCENDING
                )
                .limit(SocialConfig.SQUAD_TOP_LIMIT.toLong())
                .get()
                .await()
                .documents
            val rawMembers = memberDocs.map { it.toRawSocialPlayer() }
                .filter { it.uid !in cur.blockedUids }
                .toMutableList()
            if (rawMembers.none { it.uid == uid }) {
                val myDoc = firestore.collection("squads").document(squadId)
                    .collection("members").document(uid).get().await()
                if (myDoc.exists()) {
                    rawMembers.add(myDoc.toRawSocialPlayer())
                }
            }
            onReadSuccess()
            SocialLeaderboardSorter.buildSquadDetail(
                squadId = squadId,
                name = squadSnap.getString("name") ?: "Squad",
                code = squadSnap.getString("code") ?: "",
                ownerUid = squadSnap.getString("ownerUid") ?: "",
                memberCount = (squadSnap.getLong("memberCount") ?: rawMembers.size.toLong()).toInt(),
                meUid = uid,
                rawMembers = rawMembers,
                metric = metric,
                currentWeekId = WeekClock.weekId(now),
                previousWeekId = WeekClock.previousWeekId(now),
                nowMs = now
            )
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun leaveSquad(squadId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        return@withContext runCatching {
            val squadRef = firestore.collection("squads").document(squadId)
            val memberRef = squadRef.collection("members").document(uid)
            firestore.runTransaction { tx ->
                val sqSnap = tx.get(squadRef)
                if (sqSnap.exists() && tx.get(memberRef).exists()) {
                    tx.delete(memberRef)
                    val curCount = (sqSnap.getLong("memberCount") ?: 1L).coerceAtLeast(1L)
                    tx.update(squadRef, "memberCount", curCount - 1L)
                }
                null
            }.await()
            var nextSquadIds: List<String> = emptyList()
            store.update {
                nextSquadIds = it.squadIds.filterNot { id -> id == squadId }.take(SocialConfig.SQUADS_PER_USER_MAX)
                it.copy(
                    squadIds = nextSquadIds,
                    squadsCache = it.squadsCache.filterNot { s -> s.squadId == squadId }
                )
            }
            runCatching { firestore.collection("users").document(uid).update("squadIds", nextSquadIds).await() }
            Unit
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun renameSquad(squadId: String, newName: String): Result<Unit> = withContext(Dispatchers.IO) {
        val clean = when (val vr = NicknameValidator.validateSquadName(newName)) {
            is NicknameValidationResult.Valid -> vr.cleaned
            else -> return@withContext Result.failure(
                SocialException(SocialErrorReason.INVALID_SQUAD_NAME, "Invalid squad name")
            )
        }
        ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        return@withContext runCatching {
            dbProvider().collection("squads").document(squadId).update("name", clean).await()
            store.update { st ->
                st.copy(squadsCache = st.squadsCache.map { if (it.squadId == squadId) it.copy(name = clean) else it })
            }
            Unit
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun removeSquadMember(squadId: String, memberUid: String): Result<Unit> = withContext(Dispatchers.IO) {
        ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        return@withContext runCatching {
            val squadRef = firestore.collection("squads").document(squadId)
            val memberRef = squadRef.collection("members").document(memberUid)
            firestore.runTransaction { tx ->
                val sqSnap = tx.get(squadRef)
                if (sqSnap.exists() && tx.get(memberRef).exists()) {
                    tx.delete(memberRef)
                    val curCount = (sqSnap.getLong("memberCount") ?: 1L).coerceAtLeast(1L)
                    tx.update(squadRef, "memberCount", curCount - 1L)
                }
                null
            }.await()
            Unit
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    // --- P4 / v7 Challenges ---

    suspend fun createOrReuseChallenge(score: Int): Result<ChallengeRecord> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        if (clamped < SocialConfig.CHALLENGE_MIN_SCORE) {
            return@withContext Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Score must be at least 10"))
        }
        val now = System.currentTimeMillis()
        val cachedMatch = cur.challengesCache.firstOrNull { ch ->
            ch.fromUid == cur.uid &&
                ch.toUid == null &&
                ch.status == ChallengeStatus.OPEN &&
                !ch.isExpiredAt(now)
        }
        val uidForLookup = ensureAuthUid().getOrNull()
        if (cachedMatch != null && uidForLookup != null) {
            val remote = runCatching {
                dbProvider().collection("challenges").document(cachedMatch.id).get().await()
            }.getOrNull()
            if (remote != null && remote.exists()) {
                val rec = remote.toChallengeRecordWithAttempts(emptyList(), now)
                if (rec.toUid == null && rec.status == ChallengeStatus.OPEN && !rec.isExpiredAt(now)) {
                    return@withContext Result.success(rec)
                }
            }
        } else if (uidForLookup != null) {
            val remoteOpen = runCatching {
                dbProvider().collection("challenges")
                    .whereEqualTo("fromUid", uidForLookup)
                    .orderBy("createdAtMs", Query.Direction.DESCENDING)
                    .limit(20)
                    .get()
                    .await()
                    .documents
                    .map { it.toChallengeRecordWithAttempts(emptyList(), now) }
                    .firstOrNull { ch ->
                        ch.toUid == null && ch.status == ChallengeStatus.OPEN && !ch.isExpiredAt(now)
                    }
            }.getOrNull()
            if (remoteOpen != null) {
                store.update { state ->
                    state.copy(challengesCache = listOf(remoteOpen) + state.challengesCache.filterNot { it.id == remoteOpen.id })
                }
                return@withContext Result.success(remoteOpen)
            }
        }

        // Enforce client-side 5 new challenges per hour rate limit
        val recentCreates = cur.challengeCreateTimestampsMs.filter { now - it < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS }
        if (recentCreates.size >= SocialConfig.CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR) {
            return@withContext Result.failure(
                SocialException(SocialErrorReason.RATE_LIMITED, "Too many challenges. Try again later")
            )
        }
        createChallenge(clamped, null, replaceExisting = false)
    }

    suspend fun findActiveChallengeForFriend(toUid: String): ChallengeRecord? = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile() || toUid.isBlank()) return@withContext null
        val now = System.currentTimeMillis()
        val cached = cur.challengesCache
            .filter { ch ->
                ch.fromUid == cur.uid &&
                    ch.toUid == toUid &&
                    ch.status != ChallengeStatus.DONE &&
                    !ch.isExpiredAt(now) &&
                    ch.attemptsRemainingFor(toUid) > 0 &&
                    !ch.hasBeatenTarget(toUid)
            }
            .maxByOrNull { it.createdAtMs }
        if (cached != null) {
            val uid = ensureAuthUid().getOrNull()
            if (uid != null) {
                val remote = runCatching {
                    val chRef = dbProvider().collection("challenges").document(cached.id)
                    val snap = chRef.get().await()
                    if (!snap.exists()) null else {
                        val attemptDocs = runCatching {
                            chRef.collection("attempts").limit(10).get().await().documents
                        }.getOrDefault(emptyList())
                        snap.toChallengeRecordWithAttempts(attemptDocs, now)
                    }
                }.getOrNull()
                if (remote != null) {
                    val stillActive = remote.status != ChallengeStatus.DONE &&
                        !remote.isExpiredAt(now) &&
                        remote.attemptsRemainingFor(toUid) > 0 &&
                        !remote.hasBeatenTarget(toUid)
                    return@withContext if (stillActive) remote else null
                }
            }
            return@withContext cached
        }
        null
    }

    suspend fun createChallenge(
        score: Int,
        toUid: String?,
        replaceExisting: Boolean = false
    ): Result<ChallengeRecord> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        if (clamped < SocialConfig.CHALLENGE_MIN_SCORE) {
            return@withContext Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Score must be at least 10"))
        }
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val targetUid = toUid?.takeIf { it.isNotBlank() }
        if (targetUid != null) {
            if (targetUid == uid) {
                return@withContext Result.failure(
                    SocialException(SocialErrorReason.SELF_ACTION, "Cannot challenge yourself")
                )
            }
            if (targetUid in cur.blockedUids) {
                return@withContext Result.failure(
                    SocialException(SocialErrorReason.BLOCKED_USER, "User is blocked")
                )
            }
            if (targetUid !in cur.friendUids) {
                return@withContext Result.failure(
                    SocialException(SocialErrorReason.FRIEND_REQUIRED, "Add as friend first or share a link")
                )
            }
            val existing = findActiveChallengeForFriend(targetUid)
            if (existing != null) {
                if (clamped <= existing.targetScore || !replaceExisting) {
                    return@withContext Result.success(existing)
                }
                deleteChallenge(existing.id)
            }
        }
        val now = System.currentTimeMillis()
        val recentCreates = cur.challengeCreateTimestampsMs.filter { now - it < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS }
        if (recentCreates.size >= SocialConfig.CHALLENGE_CREATE_RATE_LIMIT_PER_HOUR) {
            return@withContext Result.failure(
                SocialException(SocialErrorReason.RATE_LIMITED, "Too many challenges. Try again later")
            )
        }
        val firestore = dbProvider()
        val expiresAt = now + SocialConfig.CHALLENGE_TTL_MS
        val chId = "ch_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val chRef = firestore.collection("challenges").document(chId)

        var allocatedCode: String? = null
        var lastError: Throwable? = null
        for (attempt in 0 until SocialConfig.CODE_COLLISION_RETRIES) {
            val candidate = CodeUtils.generateChallengeCode()
            val codeRef = firestore.collection("challengeCodes").document(candidate)
            val payload = hashMapOf<String, Any?>(
                "code" to candidate,
                "fromUid" to uid,
                "fromName" to cur.nickname,
                "fromOrb" to cur.avatarOrb,
                "targetScore" to clamped,
                "toUid" to targetUid,
                "status" to ChallengeStatus.OPEN.name,
                "createdAtMs" to now,
                "expiresAtMs" to expiresAt
            )
            val txRes = runCatching {
                firestore.runTransaction { tx ->
                    if (tx.get(codeRef).exists()) {
                        false
                    } else {
                        // Atomic transaction satisfies getAfter(challenges/{id}).data.fromUid == auth.uid
                        tx.set(chRef, payload)
                        tx.set(codeRef, mapOf("challengeId" to chId, "createdAt" to now))
                        true
                    }
                }.await()
            }
            if (txRes.getOrNull() == true) {
                allocatedCode = candidate
                break
            }
            lastError = txRes.exceptionOrNull()
        }

        val finalCode = allocatedCode ?: run {
            val rawErr = lastError
            val mapped = if (
                targetUid != null &&
                rawErr is FirebaseFirestoreException &&
                rawErr.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            ) {
                SocialException(
                    SocialErrorReason.FRIEND_REQUIRED,
                    "Friend hasn't added you yet — share a challenge link instead"
                )
            } else {
                rawErr ?: SocialException(SocialErrorReason.NETWORK_ERROR, "Could not allocate challenge code")
            }
            onError(mapped)
            return@withContext Result.failure(mapped)
        }

        val rec = ChallengeRecord(
            id = chId,
            code = finalCode,
            fromUid = uid,
            fromName = cur.nickname,
            fromOrb = cur.avatarOrb,
            targetScore = clamped,
            toUid = targetUid,
            toName = null,
            toOrb = null,
            status = ChallengeStatus.OPEN,
            createdAtMs = now,
            expiresAtMs = expiresAt
        )
        store.update {
            val prunedTimestamps = it.challengeCreateTimestampsMs
                .filter { ts -> now - ts < SocialConfig.CHALLENGE_RATE_LIMIT_WINDOW_MS } + now
            it.copy(
                challengesCache = listOf(rec) + it.challengesCache.filterNot { c -> c.id == chId },
                challengeCreateTimestampsMs = prunedTimestamps,
                hasCompletedSocialAction = true
            )
        }
        onStatusRefresh()
        Result.success(rec)
    }

    suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord> = withContext(Dispatchers.IO) {
        val code = CodeUtils.normalizeChallengeCode(rawCode)
            ?: return@withContext Result.failure(SocialException(SocialErrorReason.INVALID_CODE, "Invalid challenge code"))
        ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        val now = System.currentTimeMillis()
        return@withContext runCatching {
            val codeSnap = firestore.collection("challengeCodes").document(code).get().await()
            val chId = codeSnap.getString("challengeId")
                ?: throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
            val chRef = firestore.collection("challenges").document(chId)
            val chSnap = chRef.get().await()
            if (!chSnap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
            val attemptDocs = chRef.collection("attempts").limit(10).get().await().documents
            onReadSuccess()
            chSnap.toChallengeRecordWithAttempts(attemptDocs, now)
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        return@withContext runCatching {
            val chRef = firestore.collection("challenges").document(challengeId)
            val now = System.currentTimeMillis()
            val updated = firestore.runTransaction { tx ->
                val snap = tx.get(chRef)
                if (!snap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
                val rec = snap.toChallengeRecordWithAttempts(emptyList(), now)
                if (rec.isExpiredAt(now)) throw SocialException(SocialErrorReason.EXPIRED, "Challenge expired")
                if (rec.fromUid == uid) throw SocialException(SocialErrorReason.SELF_ACTION, "Cannot accept your own challenge")
                if (rec.toUid != null && rec.toUid != uid) {
                    throw SocialException(SocialErrorReason.ALREADY_ADDED, "Challenge already claimed")
                }
                if (rec.toUid == null) {
                    tx.update(
                        chRef,
                        mapOf(
                            "toUid" to uid,
                            "toName" to cur.nickname,
                            "toOrb" to cur.avatarOrb,
                            "status" to ChallengeStatus.ACCEPTED.name
                        )
                    )
                } else if (rec.toUid == uid && (rec.status == ChallengeStatus.OPEN || rec.toName == null)) {
                    tx.update(
                        chRef,
                        mapOf(
                            "toName" to cur.nickname,
                            "toOrb" to cur.avatarOrb,
                            "status" to (if (rec.status == ChallengeStatus.DONE) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED).name
                        )
                    )
                }
                val nextStatus = if (rec.status == ChallengeStatus.DONE) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED
                rec.copy(
                    toUid = uid,
                    toName = cur.nickname,
                    toOrb = cur.avatarOrb,
                    status = nextStatus
                )
            }.await()

            val attemptDocs = runCatching { chRef.collection("attempts").limit(10).get().await().documents }
                .getOrDefault(emptyList())
            val (parsedScores, parsedTimes) = parseAttemptDocs(attemptDocs)
            val withAttempts = updated.copy(
                attemptsByUid = parsedScores,
                attemptTimestampsByUid = parsedTimes
            )

            // Consent flow: send friend request AFTER claim succeeds (never write friend edge directly)
            if (alsoAddFriend && updated.fromUid !in cur.blockedUids && updated.fromUid !in cur.friendUids) {
                runCatching { sendFriendRequestHook(updated.fromUid, FriendRequestSource.CHALLENGE) }
            }

            val updatedCache = listOf(withAttempts) + cur.challengesCache.filterNot { c -> c.id == challengeId }
            store.update {
                it.copy(
                    challengesCache = listOf(withAttempts) + it.challengesCache.filterNot { c -> c.id == challengeId },
                    hasCompletedSocialAction = true
                )
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(updatedCache, uid, now)
            withAttempts
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun startChallengeRun(challenge: ChallengeRecord) {
        val cur = store.current()
        val isCreator = cur.uid == challenge.fromUid
        val opponentUid = if (isCreator) challenge.toUid else challenge.fromUid
        val opponentName = if (isCreator) challenge.toName ?: "Rival" else challenge.fromName
        val opponentOrb = if (isCreator) challenge.toOrb ?: "orb_classic" else challenge.fromOrb
        activeChallengeState.value = ActiveChallengeRun(
            challengeId = challenge.id,
            code = challenge.code,
            targetScore = challenge.targetScore,
            opponentName = opponentName,
            opponentOrb = opponentOrb,
            attemptsUsedBefore = challenge.attemptsFor(cur.uid).size,
            opponentUid = opponentUid
        )
    }

    suspend fun consumeChallengeAttemptStart(): Result<Unit> = withContext(Dispatchers.IO) {
        val active = activeChallengeState.value ?: return@withContext Result.success(Unit)
        if (active.reservedAttemptDocId != null) return@withContext Result.success(Unit)
        val cur = store.current()
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        val now = System.currentTimeMillis()
        return@withContext runCatching {
            val chRef = firestore.collection("challenges").document(active.challengeId)
            val snap = chRef.get().await()
            if (!snap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
            val attemptDocs = chRef.collection("attempts").limit(10).get().await().documents
            val rec = snap.toChallengeRecordWithAttempts(attemptDocs, now)
            if (rec.isExpiredAt(now)) throw SocialException(SocialErrorReason.EXPIRED, "Challenge expired")
            if (rec.status == ChallengeStatus.DONE) {
                throw SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "Challenge finished")
            }
            val existingIds = attemptDocs.map { it.id }.toSet()
            val nextSlot = (1..SocialConfig.CHALLENGE_MAX_ATTEMPTS)
                .firstOrNull { "${uid}_$it" !in existingIds }
                ?: throw SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left")
            val attemptDocId = "${uid}_$nextSlot"
            chRef.collection("attempts").document(attemptDocId).set(
                mapOf("uid" to uid, "score" to 0, "atMs" to now)
            ).await()
            if (uid == rec.toUid && (rec.toName == null || rec.status != ChallengeStatus.ACCEPTED)) {
                runCatching {
                    chRef.update(
                        mapOf(
                            "toName" to cur.nickname,
                            "toOrb" to cur.avatarOrb,
                            "status" to ChallengeStatus.ACCEPTED.name
                        )
                    ).await()
                }
            }
            val prev = rec.attemptsFor(uid)
            val prevTimes = rec.attemptTimesFor(uid)
            val updatedRec = rec.copy(
                toName = if (uid == rec.toUid) cur.nickname else rec.toName,
                toOrb = if (uid == rec.toUid) cur.avatarOrb else rec.toOrb,
                status = if (uid == rec.toUid) ChallengeStatus.ACCEPTED else rec.status,
                attemptsByUid = rec.attemptsByUid + (uid to (prev + 0)),
                attemptTimestampsByUid = rec.attemptTimestampsByUid + (uid to (prevTimes + now))
            )
            val nextCache = listOf(updatedRec) + cur.challengesCache.filterNot { c -> c.id == updatedRec.id }
            store.update {
                it.copy(challengesCache = listOf(updatedRec) + it.challengesCache.filterNot { c -> c.id == updatedRec.id })
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(nextCache, uid, now)
            activeChallengeState.value = active.copy(reservedAttemptDocId = attemptDocId)
            Unit
        }.onFailure { err ->
            onError(err)
            crashReporter?.recordNonFatal(err)
        }
    }

    suspend fun giveUpChallenge(challengeId: String): Result<ChallengeRecord> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile()) {
            return@withContext Result.failure(SocialException(SocialErrorReason.PROFILE_REQUIRED, "Create profile first"))
        }
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        val now = System.currentTimeMillis()
        return@withContext runCatching {
            val chRef = firestore.collection("challenges").document(challengeId)
            val snap = chRef.get().await()
            if (!snap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
            val attemptDocs = runCatching {
                chRef.collection("attempts").limit(10).get().await().documents
            }.getOrDefault(emptyList())
            val rec = snap.toChallengeRecordWithAttempts(attemptDocs, now)
            if (rec.isExpiredAt(now)) throw SocialException(SocialErrorReason.EXPIRED, "Challenge expired")
            if (rec.fromUid == uid || rec.toUid != uid) {
                throw SocialException(SocialErrorReason.PERMISSION_DENIED, "Only recipient can give up")
            }
            chRef.update(
                mapOf(
                    "toName" to cur.nickname,
                    "toOrb" to cur.avatarOrb,
                    "status" to ChallengeStatus.DONE.name
                )
            ).await()
            val updated = rec.copy(
                toName = cur.nickname,
                toOrb = cur.avatarOrb,
                status = ChallengeStatus.DONE
            )
            val nextCache = listOf(updated) + cur.challengesCache.filterNot { c -> c.id == challengeId }
            store.update {
                it.copy(challengesCache = listOf(updated) + it.challengesCache.filterNot { c -> c.id == challengeId })
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(nextCache, uid, now)
            if (activeChallengeState.value?.challengeId == challengeId) {
                activeChallengeState.value = null
            }
            updated
        }.onFailure { err ->
            onError(err)
            crashReporter?.recordNonFatal(err)
        }
    }

    suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> = withContext(Dispatchers.IO) {
        val active = activeChallengeState.value ?: return@withContext Result.success(null)
        val cur = store.current()
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        val clamped = score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val now = System.currentTimeMillis()

        val result = runCatching {
            val chRef = firestore.collection("challenges").document(active.challengeId)
            val snap = chRef.get().await()
            if (!snap.exists()) throw SocialException(SocialErrorReason.NOT_FOUND, "Challenge not found")
            val attemptDocs = chRef.collection("attempts").limit(10).get().await().documents
            val rec = snap.toChallengeRecordWithAttempts(attemptDocs, now)
            if (rec.isExpiredAt(now)) throw SocialException(SocialErrorReason.EXPIRED, "Challenge expired")
            val prev = rec.attemptsFor(uid)
            val reservedId = active.reservedAttemptDocId
            val reservedDoc = reservedId?.let { id -> attemptDocs.firstOrNull { it.id == id } }
            val usedReservedSlot = reservedId != null &&
                reservedDoc != null &&
                reservedDoc.getString("uid") == uid &&
                (reservedDoc.getLong("score") ?: -1L) == 0L

            val nextAttempts: List<Int>
            val nextTimes: List<Long>
            if (usedReservedSlot && reservedId != null) {
                chRef.collection("attempts").document(reservedId).update(
                    mapOf(
                        "uid" to uid,
                        "score" to clamped,
                        "atMs" to now
                    )
                ).await()
                val refreshedDocs = runCatching {
                    chRef.collection("attempts").limit(10).get().await().documents
                }.getOrNull()
                if (refreshedDocs != null) {
                    val (parsedScores, parsedTimes) = parseAttemptDocs(refreshedDocs)
                    nextAttempts = parsedScores[uid].orEmpty()
                    nextTimes = parsedTimes[uid].orEmpty()
                } else {
                    val replaceIdx = prev.indexOfFirst { it == 0 }
                    nextAttempts = if (replaceIdx >= 0) prev.toMutableList().apply { set(replaceIdx, clamped) } else prev + clamped
                    val pt = rec.attemptTimesFor(uid)
                    nextTimes = if (replaceIdx in pt.indices) pt.toMutableList().apply { set(replaceIdx, now) } else pt + now
                }
            } else {
                if (prev.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                    throw SocialException(SocialErrorReason.NO_ATTEMPTS_LEFT, "No attempts left")
                }
                val nextIndex = prev.size + 1
                val attemptDocId = "${uid}_$nextIndex"
                chRef.collection("attempts").document(attemptDocId).set(
                    mapOf(
                        "uid" to uid,
                        "score" to clamped,
                        "atMs" to now
                    )
                ).await()
                nextAttempts = prev + clamped
                nextTimes = rec.attemptTimesFor(uid) + now
            }

            val bestAttempt = nextAttempts.maxOrNull() ?: clamped
            val won = clamped > rec.targetScore || bestAttempt > rec.targetScore
            val left = (SocialConfig.CHALLENGE_MAX_ATTEMPTS - nextAttempts.size).coerceAtLeast(0)
            val nextStatus = if (won || left == 0) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED
            if (uid == rec.toUid && (rec.toName == null || rec.status != nextStatus)) {
                runCatching {
                    chRef.update(
                        mapOf(
                            "toName" to cur.nickname,
                            "toOrb" to cur.avatarOrb,
                            "status" to nextStatus.name
                        )
                    ).await()
                }
            }
            val updatedRec = rec.copy(
                toName = if (uid == rec.toUid) cur.nickname else rec.toName,
                toOrb = if (uid == rec.toUid) cur.avatarOrb else rec.toOrb,
                status = nextStatus,
                attemptsByUid = rec.attemptsByUid + (uid to nextAttempts),
                attemptTimestampsByUid = rec.attemptTimestampsByUid + (uid to nextTimes)
            )
            val firstWin = won && (prev.maxOrNull() ?: -1) <= rec.targetScore
            val nextWins = if (firstWin) cur.challengeWinsCount + 1 else cur.challengeWinsCount
            val nextCache = listOf(updatedRec) + cur.challengesCache.filterNot { c -> c.id == updatedRec.id }
            store.update {
                it.copy(
                    challengesCache = listOf(updatedRec) + it.challengesCache.filterNot { c -> c.id == updatedRec.id },
                    challengeWinsCount = nextWins,
                    pendingChallengeAttempts = it.pendingChallengeAttempts.filterNot { p ->
                        p.uid == uid && p.challengeId == active.challengeId
                    }
                )
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(nextCache, uid, now)
            var newlyUnlocked = false
            if (won || nextWins >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                newlyUnlocked = onChallengeWinMilestone?.invoke(nextWins) ?: false
            }
            val finalOutcome = ChallengeAttemptOutcome(
                challengeId = updatedRec.id,
                code = updatedRec.code,
                targetScore = updatedRec.targetScore,
                opponentName = active.opponentName,
                scoreAchieved = clamped,
                bestAttemptScore = updatedRec.bestAttemptFor(uid) ?: clamped,
                won = won,
                attemptsLeft = left,
                expired = false,
                rivalSlayerJustUnlocked = newlyUnlocked,
                totalChallengeWins = nextWins,
                opponentUid = active.opponentUid ?: if (uid == rec.fromUid) rec.toUid else rec.fromUid
            )
            lastChallengeOutcomeState.value = finalOutcome
            activeChallengeState.value = null
            finalOutcome
        }.onFailure { err ->
            val reason = (err as? SocialException)?.reason
            if (reason == SocialErrorReason.NOT_FOUND ||
                reason == SocialErrorReason.EXPIRED ||
                reason == SocialErrorReason.NO_ATTEMPTS_LEFT
            ) {
                activeChallengeState.value = null
                store.update { st ->
                    st.copy(
                        pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                            p.uid == uid && p.challengeId == active.challengeId
                        }
                    )
                }
            } else {
                val pending = PendingChallengeAttempt(
                    uid = uid,
                    challengeId = active.challengeId,
                    attemptDocId = active.reservedAttemptDocId.orEmpty(),
                    score = clamped,
                    atMs = now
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
            onError(err)
            crashReporter?.recordNonFatal(err)
        }

        return@withContext result
    }

    suspend fun flushPendingChallengeAttempts(): Result<Unit> = withContext(Dispatchers.IO) {
        val cur = store.current()
        if (!cur.hasProfile() || cur.uid.isBlank()) return@withContext Result.success(Unit)
        val mine = cur.pendingChallengeAttempts.filter { it.uid == cur.uid }
        if (mine.isEmpty()) return@withContext Result.success(Unit)
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        if (uid != cur.uid) return@withContext Result.success(Unit)
        val firestore = dbProvider()
        var firstError: Throwable? = null
        for (pending in mine) {
            val now = System.currentTimeMillis()
            val clamped = pending.score.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
            val attemptRes = runCatching {
                val chRef = firestore.collection("challenges").document(pending.challengeId)
                val snap = chRef.get().await()
                if (!snap.exists()) {
                    dropPendingAttempt(pending)
                    return@runCatching
                }
                val attemptDocs = chRef.collection("attempts").limit(10).get().await().documents
                val rec = snap.toChallengeRecordWithAttempts(attemptDocs, now)
                if (rec.isExpiredAt(now) || !rec.isParticipant(uid)) {
                    dropPendingAttempt(pending)
                    return@runCatching
                }
                val targetDoc = if (pending.attemptDocId.isNotBlank()) {
                    attemptDocs.firstOrNull { it.id == pending.attemptDocId }
                } else {
                    attemptDocs.firstOrNull {
                        it.getString("uid") == uid && (it.getLong("score") ?: -1L) == 0L
                    }
                }
                val prev = rec.attemptsFor(uid)
                val finalizedDocId: String
                if (targetDoc != null && targetDoc.getString("uid") == uid) {
                    val existingScore = targetDoc.getLong("score") ?: -1L
                    if (existingScore > 0L) {
                        // Already finalized in cloud.
                        dropPendingAttempt(pending)
                        return@runCatching
                    }
                    finalizedDocId = targetDoc.id
                    chRef.collection("attempts").document(finalizedDocId).update(
                        mapOf("uid" to uid, "score" to clamped, "atMs" to now)
                    ).await()
                } else if (pending.attemptDocId.isNotBlank()) {
                    if (prev.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                        dropPendingAttempt(pending)
                        return@runCatching
                    }
                    finalizedDocId = pending.attemptDocId
                    chRef.collection("attempts").document(finalizedDocId).set(
                        mapOf("uid" to uid, "score" to clamped, "atMs" to now)
                    ).await()
                } else {
                    if (prev.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS) {
                        dropPendingAttempt(pending)
                        return@runCatching
                    }
                    finalizedDocId = "${uid}_${prev.size + 1}"
                    chRef.collection("attempts").document(finalizedDocId).set(
                        mapOf("uid" to uid, "score" to clamped, "atMs" to now)
                    ).await()
                }
                val refreshedDocs = runCatching {
                    chRef.collection("attempts").limit(10).get().await().documents
                }.getOrNull()
                val updatedRec = if (refreshedDocs != null) {
                    snap.toChallengeRecordWithAttempts(refreshedDocs, now)
                } else {
                    val replaceIdx = prev.indexOfFirst { it == 0 }
                    val nextAttempts = if (replaceIdx >= 0) prev.toMutableList().apply { set(replaceIdx, clamped) } else prev + clamped
                    val pt = rec.attemptTimesFor(uid)
                    val nextTimes = if (replaceIdx in pt.indices) pt.toMutableList().apply { set(replaceIdx, now) } else pt + now
                    rec.copy(
                        attemptsByUid = rec.attemptsByUid + (uid to nextAttempts),
                        attemptTimestampsByUid = rec.attemptTimestampsByUid + (uid to nextTimes)
                    )
                }
                val nextAttempts = updatedRec.attemptsFor(uid)
                val bestAttempt = nextAttempts.maxOrNull() ?: clamped
                val won = clamped > rec.targetScore || bestAttempt > rec.targetScore
                val left = (SocialConfig.CHALLENGE_MAX_ATTEMPTS - nextAttempts.size).coerceAtLeast(0)
                val nextStatus = if (won || left == 0) ChallengeStatus.DONE else ChallengeStatus.ACCEPTED
                if (uid == rec.toUid && (rec.toName == null || rec.status != nextStatus)) {
                    runCatching {
                        chRef.update(
                            mapOf(
                                "toName" to cur.nickname,
                                "toOrb" to cur.avatarOrb,
                                "status" to nextStatus.name
                            )
                        ).await()
                    }
                }
                val latestCur = store.current()
                val firstWin = won && (prev.maxOrNull() ?: -1) <= rec.targetScore
                val nextWins = if (firstWin) latestCur.challengeWinsCount + 1 else latestCur.challengeWinsCount
                val finalRec = updatedRec.copy(
                    toName = if (uid == rec.toUid) latestCur.nickname else updatedRec.toName,
                    toOrb = if (uid == rec.toUid) latestCur.avatarOrb else updatedRec.toOrb,
                    status = nextStatus
                )
                val nextCache = listOf(finalRec) + latestCur.challengesCache.filterNot { c -> c.id == finalRec.id }
                store.update { st ->
                    st.copy(
                        challengesCache = listOf(finalRec) + st.challengesCache.filterNot { c -> c.id == finalRec.id },
                        challengeWinsCount = nextWins,
                        pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                            p.uid == pending.uid &&
                                p.challengeId == pending.challengeId &&
                                p.attemptDocId == pending.attemptDocId
                        }
                    )
                }
                incomingChallengeCountState.value = countActionableIncomingChallenges(nextCache, uid, now)
                if (activeChallengeState.value?.challengeId == pending.challengeId) {
                    activeChallengeState.value = null
                }
                if (won || nextWins >= SocialConfig.CHALLENGE_WIN_MILESTONE) {
                    runCatching { onChallengeWinMilestone?.invoke(nextWins) }
                }
            }
            attemptRes.onFailure { err ->
                if (firstError == null) firstError = err
                val reason = (err as? SocialException)?.reason
                if (reason == SocialErrorReason.NOT_FOUND ||
                    reason == SocialErrorReason.EXPIRED ||
                    reason == SocialErrorReason.NO_ATTEMPTS_LEFT
                ) {
                    dropPendingAttempt(pending)
                }
                onError(err)
                crashReporter?.recordNonFatal(err)
            }
        }
        return@withContext if (firstError != null) Result.failure(firstError) else Result.success(Unit)
    }

    private suspend fun dropPendingAttempt(pending: PendingChallengeAttempt) {
        store.update { st ->
            st.copy(
                pendingChallengeAttempts = st.pendingChallengeAttempts.filterNot { p ->
                    p.uid == pending.uid &&
                        p.challengeId == pending.challengeId &&
                        p.attemptDocId == pending.attemptDocId
                }
            )
        }
    }

    suspend fun loadIncomingChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = withContext(Dispatchers.IO) {
        val cur = store.current()
        val uid = ensureAuthUid().getOrElse {
            val cachedIncoming = cur.challengesCache.filter { it.toUid == cur.uid && it.fromUid != cur.uid }
            incomingChallengeCountState.value = countActionableIncomingChallenges(cur.challengesCache, cur.uid, System.currentTimeMillis())
            return@withContext Result.success(cachedIncoming)
        }
        val firestore = dbProvider()
        return@withContext runCatching {
            val toDocs = firestore.collection("challenges")
                .whereEqualTo("toUid", uid)
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(20)
                .get()
                .await()
                .documents
            val now = System.currentTimeMillis()
            val incoming = toDocs
                .filter { (it.getString("fromUid") ?: "") != uid }
                .map { doc ->
                    val attemptDocs = runCatching {
                        doc.reference.collection("attempts").limit(10).get().await().documents
                    }.getOrDefault(emptyList())
                    doc.toChallengeRecordWithAttempts(attemptDocs, now)
                }
                .sortedByDescending { it.createdAtMs }
            val incomingIds = incoming.map { it.id }.toSet()
            var mergedCache: List<ChallengeRecord> = incoming
            store.update { state ->
                val keptSent = state.challengesCache.filter { c ->
                    c.id !in incomingIds && !(c.toUid == uid && c.fromUid != uid)
                }
                mergedCache = (incoming + keptSent).sortedByDescending { it.createdAtMs }
                state.copy(challengesCache = mergedCache)
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(mergedCache, uid, now)
            onReadSuccess()
            incoming
        }.recoverCatching { err ->
            onError(err)
            val cachedIncoming = cur.challengesCache.filter { it.toUid == uid && it.fromUid != uid }
            incomingChallengeCountState.value = countActionableIncomingChallenges(cur.challengesCache, uid, System.currentTimeMillis())
            cachedIncoming
        }
    }

    suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = withContext(Dispatchers.IO) {
        val cur = store.current()
        val uid = ensureAuthUid().getOrElse {
            incomingChallengeCountState.value = countActionableIncomingChallenges(cur.challengesCache, cur.uid, System.currentTimeMillis())
            return@withContext Result.success(cur.challengesCache)
        }
        val firestore = dbProvider()
        return@withContext runCatching {
            val fromDocs = firestore.collection("challenges")
                .whereEqualTo("fromUid", uid)
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(20)
                .get()
                .await()
                .documents
            val toDocs = firestore.collection("challenges")
                .whereEqualTo("toUid", uid)
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(20)
                .get()
                .await()
                .documents
            val now = System.currentTimeMillis()
            val merged = (fromDocs + toDocs)
                .distinctBy { it.id }
                .map { doc ->
                    val attemptDocs = runCatching {
                        doc.reference.collection("attempts").limit(10).get().await().documents
                    }.getOrDefault(emptyList())
                    doc.toChallengeRecordWithAttempts(attemptDocs, now)
                }
                .sortedByDescending { it.createdAtMs }
            store.update { it.copy(challengesCache = merged) }
            incomingChallengeCountState.value = countActionableIncomingChallenges(merged, uid, now)
            onReadSuccess()
            merged
        }.recoverCatching { err ->
            onError(err)
            incomingChallengeCountState.value = countActionableIncomingChallenges(cur.challengesCache, uid, System.currentTimeMillis())
            cur.challengesCache
        }
    }

    suspend fun deleteChallenge(challengeId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val uid = ensureAuthUid().getOrElse { return@withContext Result.failure(it) }
        val firestore = dbProvider()
        return@withContext runCatching {
            val chRef = firestore.collection("challenges").document(challengeId)
            val snap = chRef.get().await()
            if (snap.exists()) {
                val ownerUid = snap.getString("fromUid") ?: ""
                if (ownerUid != uid) {
                    throw SocialException(SocialErrorReason.PERMISSION_DENIED, "Only challenge creator can delete")
                }
                val code = snap.getString("code").orEmpty()
                if (code.isNotBlank()) {
                    runCatching { firestore.collection("challengeCodes").document(code).delete().await() }
                }
                chRef.delete().await()
            }
            val now = System.currentTimeMillis()
            var nextCache: List<ChallengeRecord> = emptyList()
            store.update { state ->
                nextCache = state.challengesCache.filterNot { it.id == challengeId }
                state.copy(challengesCache = nextCache)
            }
            incomingChallengeCountState.value = countActionableIncomingChallenges(nextCache, uid, now)
            onStatusRefresh()
            Unit
        }.onFailure {
            onError(it)
            crashReporter?.recordNonFatal(it)
        }
    }

    suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> {
        val cur = store.current()
        val myBest = previous.bestAttemptFor(cur.uid) ?: cur.best
        val higherScore = maxOf(previous.targetScore, myBest).coerceAtLeast(SocialConfig.CHALLENGE_MIN_SCORE)
        val rawOpponentUid = if (cur.uid == previous.fromUid) previous.toUid else previous.fromUid
        val targetUid = rawOpponentUid?.takeIf { it in cur.friendUids && it !in cur.blockedUids }
        return createChallenge(higherScore, targetUid)
    }

    suspend fun checkAndRecordRankImprovement(newScore: Int): PassedRivalInfo? {
        val cur = store.current()
        if (!cur.hasProfile() || cur.squadIds.isEmpty()) return null
        val prevRanks = cur.lastSquadRanks
        val refreshed = loadMySquads(forceRefresh = true).getOrNull() ?: return null
        val newRanks = refreshed.mapNotNull { sq -> sq.myRank?.let { sq.squadId to it } }.toMap()
        val passedMembers = if (prevRanks.isNotEmpty()) {
            val improved = refreshed.firstOrNull { sq ->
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
        val passed = if (prevRanks.isNotEmpty()) {
            SocialLeaderboardSorter.computePassedSquadRival(prevRanks, refreshed, passedMembers)
        } else null
        store.update { it.copy(lastSquadRanks = newRanks) }
        lastPassedRivalState.value = passed
        return passed
    }

    private fun memberPayload(
        cur: SocialLocalState,
        uid: String,
        weekId: String,
        weekBest: Int
    ): Map<String, Any> {
        val safeBest = cur.best.coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val safeWeekBest = weekBest.coerceIn(0, safeBest)
        return HashMap<String, Any>(12).apply {
            put("uid", uid)
            put("name", cur.nickname)
            put("avatarOrb", cur.avatarOrb)
            put("friendCode", cur.friendCode)
            put("best", safeBest)
            put("weekId", weekId)
            put("weekBest", safeWeekBest)
            put("bestAtMs", cur.bestAtMs)
            put("bestDurationMs", cur.bestDurationMs.coerceAtLeast(0L))
            if (safeBest > 0 || safeWeekBest > 0) {
                put("bestServerAt", FieldValue.serverTimestamp())
            }
            if (ScorePlausibility.isValidRunHash(cur.bestRunHash)) {
                put("runHash", cur.bestRunHash)
                put("bestRunHash", cur.bestRunHash)
            }
        }
    }
}

private fun parseAttemptDocs(
    attemptDocs: List<DocumentSnapshot>
): Pair<Map<String, List<Int>>, Map<String, List<Long>>> {
    val byUid = LinkedHashMap<String, MutableList<Pair<Long, Int>>>()
    attemptDocs.forEach { doc ->
        val uid = doc.getString("uid") ?: return@forEach
        val score = (doc.getLong("score") ?: return@forEach).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
        val atMs = doc.getLong("atMs") ?: 0L
        byUid.getOrPut(uid) { mutableListOf() }.add(atMs to score)
    }
    val scores = byUid.mapValues { (_, list) -> list.sortedBy { it.first }.map { it.second } }
    val times = byUid.mapValues { (_, list) -> list.sortedBy { it.first }.map { it.first } }
    return scores to times
}

private fun DocumentSnapshot.toChallengeRecordWithAttempts(
    attemptDocs: List<DocumentSnapshot>,
    nowMs: Long
): ChallengeRecord {
    val (parsedAttempts, parsedTimes) = parseAttemptDocs(attemptDocs)
    val toUid = getString("toUid")
    val targetScore = (getLong("targetScore") ?: 10L).toInt().coerceIn(0, SocialConfig.MAX_PLAUSIBLE_SCORE)
    val expiresAtMs = getLong("expiresAtMs") ?: 0L
    val storedStatus = runCatching {
        ChallengeStatus.valueOf(getString("status") ?: "OPEN")
    }.getOrDefault(ChallengeStatus.OPEN)

    val receiverAttempts = if (toUid != null) parsedAttempts[toUid].orEmpty() else emptyList()
    val receiverDone = receiverAttempts.any { it > targetScore } ||
        receiverAttempts.size >= SocialConfig.CHALLENGE_MAX_ATTEMPTS
    val effectiveStatus = when {
        storedStatus == ChallengeStatus.DONE || receiverDone -> ChallengeStatus.DONE
        nowMs >= expiresAtMs || storedStatus == ChallengeStatus.EXPIRED -> ChallengeStatus.EXPIRED
        toUid != null && (storedStatus == ChallengeStatus.ACCEPTED || receiverAttempts.isNotEmpty()) -> ChallengeStatus.ACCEPTED
        else -> storedStatus
    }

    return ChallengeRecord(
        id = id,
        code = getString("code") ?: "",
        fromUid = getString("fromUid") ?: "",
        fromName = getString("fromName") ?: "Player",
        fromOrb = getString("fromOrb") ?: "orb_classic",
        targetScore = targetScore,
        toUid = toUid,
        toName = getString("toName"),
        toOrb = getString("toOrb"),
        status = effectiveStatus,
        createdAtMs = getLong("createdAtMs") ?: 0L,
        expiresAtMs = expiresAtMs,
        attemptsByUid = parsedAttempts,
        attemptTimestampsByUid = parsedTimes
    )
}
