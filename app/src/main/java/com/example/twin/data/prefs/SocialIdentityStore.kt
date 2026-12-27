package com.example.twin.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.PendingChallengeAttempt
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

private val Context.twinSocialDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SocialConfig.SOCIAL_DATASTORE_NAME
)

data class SocialLocalState(
    val uid: String = "",
    val friendCode: String = "",
    val nickname: String = "",
    val avatarOrb: String = "orb_classic",
    val best: Int = 0,
    val weekId: String = "",
    val weekBest: Int = 0,
    val lifetimeRuns: Int = 0,
    val createdAtMs: Long = 0L,
    val bestAtMs: Long = 0L,
    val bestDurationMs: Long = 0L,
    val bestRunHash: String = "",
    val pendingBestScore: Int = 0,
    val pendingBestDurationMs: Long = 0L,
    val pendingBestRunHash: String = "",
    val pendingBestUid: String = "",
    val seenLocalProfileNotice: Boolean = false,
    val pendingInviteRaw: String = "",
    val installReferrerChecked: Boolean = false,
    val blockedUids: Set<String> = emptySet(),
    val friendUids: Set<String> = emptySet(),
    val squadIds: List<String> = emptyList(),
    val friendsCache: List<FriendEntry> = emptyList(),
    val friendsCacheMetric: LeaderboardMetric = LeaderboardMetric.THIS_WEEK,
    val friendsCacheUpdatedAtMs: Long = 0L,
    val squadsCache: List<SquadSummary> = emptyList(),
    val squadsCacheUpdatedAtMs: Long = 0L,
    val challengesCache: List<ChallengeRecord> = emptyList(),
    val challengeWinsCount: Int = 0,
    val hasCompletedSocialAction: Boolean = false,
    val notificationExplainerShown: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val notifyFriendsSquads: Boolean = true,
    val notifyChallenges: Boolean = true,
    val notifyWorldRank: Boolean = true,
    val lastNotificationSentDayIst: String = "",
    val ignoredNotificationsStreak: Int = 0,
    val lastNotificationOpenedConfirmed: Boolean = true,
    val lastAppOpenedDayIst: String = "",
    val lastAppOpenedMs: Long = 0L,
    val lastSquadRanks: Map<String, Int> = emptyMap(),
    val pendingRequestCount: Int = 0,
    val challengeCreateTimestampsMs: List<Long> = emptyList(),
    val discoverable: Boolean = true,
    val showOnWorldBoard: Boolean = true,
    val country: String = CountryUtils.defaultCountryCode(),
    val isGoogleLinked: Boolean = false,
    val notificationDeniedCount: Int = 0,
    val fcmToken: String = "",
    val legacyClaimUid: String = "",
    val legacyClaimDone: Boolean = false,
    val preProfileBestScore: Int = 0,
    val preProfileBestDurationMs: Long = 0L,
    val preProfileBestRunHash: String = "",
    val pendingChallengeAttempts: List<PendingChallengeAttempt> = emptyList()
) {
    fun hasProfile(): Boolean = uid.isNotBlank() && friendCode.isNotBlank() && nickname.isNotBlank()

    fun canSyncWallet(): Boolean = hasProfile() && isGoogleLinked && uid.isNotBlank()

    fun toSocialProfile(isLocalOnly: Boolean): SocialProfile? =
        if (!hasProfile()) null
        else SocialProfile(
            uid = uid,
            name = nickname,
            avatarOrb = avatarOrb,
            friendCode = friendCode,
            best = best,
            weekId = weekId.ifBlank { WeekClock.weekId() },
            weekBest = weekBest,
            lifetimeRuns = lifetimeRuns,
            createdAtMs = createdAtMs,
            bestAtMs = bestAtMs,
            bestDurationMs = bestDurationMs,
            isLocalOnly = isLocalOnly,
            nameLower = nickname.trim().lowercase(),
            discoverable = discoverable,
            showOnWorldBoard = showOnWorldBoard,
            country = CountryUtils.normalizeCountryCode(country),
            isGoogleLinked = isGoogleLinked
        )
}

interface SocialStore {
    val state: Flow<SocialLocalState>
    suspend fun current(): SocialLocalState
    suspend fun update(transform: (SocialLocalState) -> SocialLocalState)
    suspend fun clearIdentityAndCaches()
}

class InMemorySocialStore(initial: SocialLocalState = SocialLocalState()) : SocialStore {
    private val _state = MutableStateFlow(initial)
    override val state: Flow<SocialLocalState> = _state.asStateFlow()
    override suspend fun current(): SocialLocalState = _state.value
    override suspend fun update(transform: (SocialLocalState) -> SocialLocalState) {
        _state.update(transform)
    }

    override suspend fun clearIdentityAndCaches() {
        _state.update { prev ->
            val keepPending = prev.pendingBestScore > 0 && prev.pendingBestUid.isNotBlank()
            SocialLocalState(
                pendingBestScore = if (keepPending) prev.pendingBestScore else 0,
                pendingBestDurationMs = if (keepPending) prev.pendingBestDurationMs else 0L,
                pendingBestRunHash = if (keepPending) prev.pendingBestRunHash else "",
                pendingBestUid = if (keepPending) prev.pendingBestUid else "",
                installReferrerChecked = prev.installReferrerChecked,
                notificationsEnabled = prev.notificationsEnabled,
                notifyFriendsSquads = prev.notifyFriendsSquads,
                notifyChallenges = prev.notifyChallenges,
                notifyWorldRank = prev.notifyWorldRank,
                lastAppOpenedDayIst = prev.lastAppOpenedDayIst,
                lastAppOpenedMs = prev.lastAppOpenedMs,
                notificationDeniedCount = prev.notificationDeniedCount,
                legacyClaimUid = prev.legacyClaimUid,
                legacyClaimDone = prev.legacyClaimDone,
                preProfileBestScore = prev.preProfileBestScore,
                preProfileBestDurationMs = prev.preProfileBestDurationMs,
                preProfileBestRunHash = prev.preProfileBestRunHash,
                pendingChallengeAttempts = prev.pendingChallengeAttempts.filter { it.uid.isNotBlank() }
            )
        }
    }
}

class SocialIdentityStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val decodeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onDecode: (() -> Unit)? = null
) : SocialStore {

    constructor(context: Context) : this(
        dataStore = context.twinSocialDataStore,
        decodeDispatcher = Dispatchers.Default,
        ioDispatcher = Dispatchers.IO,
        onDecode = null
    )

    private object Keys {
        val UID = stringPreferencesKey("uid")
        val FRIEND_CODE = stringPreferencesKey("friend_code")
        val NICKNAME = stringPreferencesKey("nickname")
        val AVATAR_ORB = stringPreferencesKey("avatar_orb")
        val BEST = intPreferencesKey("best")
        val WEEK_ID = stringPreferencesKey("week_id")
        val WEEK_BEST = intPreferencesKey("week_best")
        val LIFETIME_RUNS = intPreferencesKey("lifetime_runs")
        val CREATED_AT_MS = longPreferencesKey("created_at_ms")
        val BEST_AT_MS = longPreferencesKey("best_at_ms")
        val BEST_DURATION_MS = longPreferencesKey("best_duration_ms")
        val BEST_RUN_HASH = stringPreferencesKey("best_run_hash")
        val PENDING_BEST = intPreferencesKey("pending_best")
        val PENDING_BEST_DURATION_MS = longPreferencesKey("pending_best_duration_ms")
        val PENDING_BEST_RUN_HASH = stringPreferencesKey("pending_best_run_hash")
        val PENDING_BEST_UID = stringPreferencesKey("pending_best_uid")
        val SEEN_LOCAL_NOTICE = booleanPreferencesKey("seen_local_notice")
        val PENDING_INVITE = stringPreferencesKey("pending_invite")
        val REFERRER_CHECKED = booleanPreferencesKey("referrer_checked")
        val BLOCKED_UIDS = stringPreferencesKey("blocked_uids")
        val FRIEND_UIDS = stringPreferencesKey("friend_uids")
        val SQUAD_IDS = stringPreferencesKey("squad_ids")
        val FRIENDS_CACHE_JSON = stringPreferencesKey("friends_cache_json")
        val FRIENDS_CACHE_METRIC = stringPreferencesKey("friends_cache_metric")
        val FRIENDS_CACHE_UPDATED_MS = longPreferencesKey("friends_cache_updated_ms")
        val SQUADS_CACHE_JSON = stringPreferencesKey("squads_cache_json")
        val SQUADS_CACHE_UPDATED_MS = longPreferencesKey("squads_cache_updated_ms")
        val CHALLENGES_CACHE_JSON = stringPreferencesKey("challenges_cache_json")
        val CHALLENGE_WINS = intPreferencesKey("challenge_wins")
        val SOCIAL_ACTION_DONE = booleanPreferencesKey("social_action_done")
        val NOTIF_EXPLAINER_SHOWN = booleanPreferencesKey("notif_explainer_shown")
        val NOTIF_ENABLED = booleanPreferencesKey("notif_enabled")
        val NOTIF_FRIENDS = booleanPreferencesKey("notif_friends")
        val NOTIF_CHALLENGES = booleanPreferencesKey("notif_challenges")
        val NOTIF_WORLD = booleanPreferencesKey("notif_world")
        val LAST_NOTIF_DAY = stringPreferencesKey("last_notif_day")
        val IGNORED_NOTIF_STREAK = intPreferencesKey("ignored_notif_streak")
        val LAST_NOTIF_OPENED = booleanPreferencesKey("last_notif_opened")
        val LAST_OPENED_DAY = stringPreferencesKey("last_opened_day")
        val LAST_OPENED_MS = longPreferencesKey("last_opened_ms")
        val LAST_SQUAD_RANKS_JSON = stringPreferencesKey("last_squad_ranks_json")
        val PENDING_REQUEST_COUNT = intPreferencesKey("pending_request_count")
        val CHALLENGE_CREATE_TIMESTAMPS = stringPreferencesKey("challenge_create_timestamps")
        val DISCOVERABLE = booleanPreferencesKey("discoverable")
        val SHOW_ON_WORLD_BOARD = booleanPreferencesKey("show_on_world_board")
        val COUNTRY = stringPreferencesKey("country")
        val IS_GOOGLE_LINKED = booleanPreferencesKey("is_google_linked")
        val NOTIF_DENIED_COUNT = intPreferencesKey("notif_denied_count")
        val FCM_TOKEN = stringPreferencesKey("fcm_token")
        val LEGACY_CLAIM_UID = stringPreferencesKey("legacy_claim_uid")
        val LEGACY_CLAIM_DONE = booleanPreferencesKey("legacy_claim_done")
        val PRE_PROFILE_BEST_SCORE = intPreferencesKey("pre_profile_best_score")
        val PRE_PROFILE_BEST_DURATION_MS = longPreferencesKey("pre_profile_best_duration_ms")
        val PRE_PROFILE_BEST_RUN_HASH = stringPreferencesKey("pre_profile_best_run_hash")
        val PENDING_CHALLENGE_ATTEMPTS_JSON = stringPreferencesKey("pending_challenge_attempts_json")
    }

    private val scope = CoroutineScope(SupervisorJob() + decodeDispatcher)
    private val decodeMutex = Mutex()
    private val lastWriteEpoch = AtomicLong(0L)
    private val stateFlow = MutableStateFlow<SocialLocalState?>(null)

    @Volatile
    private var cachedPrefs: Preferences? = null

    @Volatile
    private var cachedState: SocialLocalState? = null

    init {
        scope.launch {
            dataStore.data
                .distinctUntilChanged()
                .map { prefs -> prefs to lastWriteEpoch.get() }
                .collectLatest { (prefs, seenEpoch) ->
                    decodeAndPublish(prefs, seenEpoch)
                }
        }
    }

    override val state: Flow<SocialLocalState> = stateFlow.filterNotNull()

    override suspend fun current(): SocialLocalState {
        stateFlow.value?.let { return it }
        return withContext(decodeDispatcher) { stateFlow.filterNotNull().first() }
    }

    override suspend fun update(transform: (SocialLocalState) -> SocialLocalState) {
        withContext(ioDispatcher) {
            var curState: SocialLocalState? = null
            var nextState: SocialLocalState? = null
            var didWrite = false
            val committedPrefs = dataStore.edit { prefs ->
                val cur = resolveCurrent(prefs)
                val next = normalizeForWrite(cur, transform(cur))
                curState = cur
                nextState = next
                if (next != cur) {
                    didWrite = true
                    writeChangedState(prefs, cur, next)
                }
            }
            if (didWrite && nextState != null) {
                decodeMutex.withLock {
                    lastWriteEpoch.incrementAndGet()
                    cachedPrefs = committedPrefs
                    cachedState = nextState
                    stateFlow.value = nextState
                }
            } else if (curState != null && stateFlow.value == null) {
                decodeMutex.withLock {
                    if (stateFlow.value == null) {
                        cachedPrefs = committedPrefs
                        cachedState = curState
                        stateFlow.value = curState
                    }
                }
            }
        }
    }

    override suspend fun clearIdentityAndCaches() {
        withContext(ioDispatcher) {
            var cleared: SocialLocalState? = null
            val committedPrefs = dataStore.edit { prefs ->
                val cur = resolveCurrent(prefs)
                val keepPending = cur.pendingBestScore > 0 && cur.pendingBestUid.isNotBlank()
                val next = SocialLocalState(
                    pendingBestScore = if (keepPending) cur.pendingBestScore else 0,
                    pendingBestDurationMs = if (keepPending) cur.pendingBestDurationMs else 0L,
                    pendingBestRunHash = if (keepPending) cur.pendingBestRunHash else "",
                    pendingBestUid = if (keepPending) cur.pendingBestUid else "",
                    installReferrerChecked = cur.installReferrerChecked,
                    notificationsEnabled = cur.notificationsEnabled,
                    notifyFriendsSquads = cur.notifyFriendsSquads,
                    notifyChallenges = cur.notifyChallenges,
                    notifyWorldRank = cur.notifyWorldRank,
                    lastAppOpenedDayIst = cur.lastAppOpenedDayIst,
                    lastAppOpenedMs = cur.lastAppOpenedMs,
                    notificationDeniedCount = cur.notificationDeniedCount,
                    legacyClaimUid = cur.legacyClaimUid,
                    legacyClaimDone = cur.legacyClaimDone,
                    preProfileBestScore = cur.preProfileBestScore,
                    preProfileBestDurationMs = cur.preProfileBestDurationMs,
                    preProfileBestRunHash = cur.preProfileBestRunHash,
                    pendingChallengeAttempts = cur.pendingChallengeAttempts.filter { it.uid.isNotBlank() }
                )
                prefs.clear()
                writeChangedState(prefs, prev = null, next = next)
                cleared = next
            }
            if (cleared != null) {
                decodeMutex.withLock {
                    lastWriteEpoch.incrementAndGet()
                    cachedPrefs = committedPrefs
                    cachedState = cleared
                    stateFlow.value = cleared
                }
            }
        }
    }

    private suspend fun decodeAndPublish(prefs: Preferences, seenEpoch: Long) {
        decodeMutex.withLock {
            if (seenEpoch < lastWriteEpoch.get()) return
            if (cachedState != null && cachedPrefs?.asMap() == prefs.asMap()) return
            val decoded = withContext(decodeDispatcher) { readState(prefs) }
            cachedPrefs = prefs
            cachedState = decoded
            stateFlow.value = decoded
        }
    }

    private fun resolveCurrent(prefs: Preferences): SocialLocalState {
        val snapState = cachedState
        val snapPrefs = cachedPrefs
        if (snapState != null && snapPrefs != null && snapPrefs.asMap() == prefs.asMap()) {
            return snapState
        }
        return readState(prefs)
    }

    private fun normalizeForWrite(prev: SocialLocalState, raw: SocialLocalState): SocialLocalState {
        val clampedFriends = if (raw.friendsCache !== prev.friendsCache &&
            raw.friendsCache.any { it.score !in 0..Config.SCORE_CAP || it.bestDurationMs < 0L || it.country != CountryUtils.normalizeCountryCode(it.country) }
        ) {
            raw.friendsCache.map { e ->
                e.copy(
                    score = e.score.coerceIn(0, Config.SCORE_CAP),
                    bestDurationMs = e.bestDurationMs.coerceAtLeast(0L),
                    country = CountryUtils.normalizeCountryCode(e.country)
                )
            }
        } else {
            raw.friendsCache
        }
        val clampedSquads = if (raw.squadsCache !== prev.squadsCache &&
            raw.squadsCache.any {
                it.myScore !in 0..Config.SCORE_CAP ||
                    (it.topPlayerScore != null && it.topPlayerScore !in 0..Config.SCORE_CAP) ||
                    (it.lastWeekWinnerScore != null && it.lastWeekWinnerScore !in 0..Config.SCORE_CAP)
            }
        ) {
            raw.squadsCache.map { s ->
                s.copy(
                    myScore = s.myScore.coerceIn(0, Config.SCORE_CAP),
                    topPlayerScore = s.topPlayerScore?.coerceIn(0, Config.SCORE_CAP),
                    lastWeekWinnerScore = s.lastWeekWinnerScore?.coerceIn(0, Config.SCORE_CAP)
                )
            }
        } else {
            raw.squadsCache
        }
        val clampedChallenges = if (raw.challengesCache !== prev.challengesCache &&
            raw.challengesCache.any { c ->
                c.targetScore !in 0..Config.SCORE_CAP ||
                    c.attemptsByUid.values.any { list -> list.any { it !in 0..Config.SCORE_CAP } }
            }
        ) {
            raw.challengesCache.map { c ->
                c.copy(
                    targetScore = c.targetScore.coerceIn(0, Config.SCORE_CAP),
                    attemptsByUid = c.attemptsByUid.mapValues { (_, list) ->
                        list.map { it.coerceIn(0, Config.SCORE_CAP) }
                    }
                )
            }
        } else {
            raw.challengesCache
        }
        return raw.copy(
            best = raw.best.coerceIn(0, Config.SCORE_CAP),
            weekBest = raw.weekBest.coerceIn(0, Config.SCORE_CAP),
            lifetimeRuns = raw.lifetimeRuns.coerceAtLeast(0),
            bestDurationMs = raw.bestDurationMs.coerceAtLeast(0L),
            pendingBestScore = raw.pendingBestScore.coerceIn(0, Config.SCORE_CAP),
            pendingBestDurationMs = raw.pendingBestDurationMs.coerceAtLeast(0L),
            preProfileBestScore = raw.preProfileBestScore.coerceIn(0, Config.SCORE_CAP),
            preProfileBestDurationMs = raw.preProfileBestDurationMs.coerceAtLeast(0L),
            country = CountryUtils.normalizeCountryCode(raw.country),
            notificationDeniedCount = raw.notificationDeniedCount.coerceAtLeast(0),
            friendsCache = clampedFriends,
            squadsCache = clampedSquads,
            challengesCache = clampedChallenges,
            pendingChallengeAttempts = raw.pendingChallengeAttempts.map {
                it.copy(score = it.score.coerceIn(0, Config.SCORE_CAP))
            }
        )
    }

    private fun readState(prefs: Preferences): SocialLocalState {
        onDecode?.invoke()
        val metric = prefs[Keys.FRIENDS_CACHE_METRIC]?.let { raw ->
            runCatching { LeaderboardMetric.valueOf(raw) }.getOrNull()
        } ?: LeaderboardMetric.THIS_WEEK

        return SocialLocalState(
            uid = prefs[Keys.UID].orEmpty(),
            friendCode = prefs[Keys.FRIEND_CODE].orEmpty(),
            nickname = prefs[Keys.NICKNAME].orEmpty(),
            avatarOrb = prefs[Keys.AVATAR_ORB] ?: "orb_classic",
            best = clampSocialScore(prefs[Keys.BEST] ?: 0, "best"),
            weekId = prefs[Keys.WEEK_ID].orEmpty(),
            weekBest = clampSocialScore(prefs[Keys.WEEK_BEST] ?: 0, "weekBest"),
            lifetimeRuns = (prefs[Keys.LIFETIME_RUNS] ?: 0).coerceAtLeast(0),
            createdAtMs = prefs[Keys.CREATED_AT_MS] ?: 0L,
            bestAtMs = prefs[Keys.BEST_AT_MS] ?: 0L,
            bestDurationMs = (prefs[Keys.BEST_DURATION_MS] ?: 0L).coerceAtLeast(0L),
            bestRunHash = prefs[Keys.BEST_RUN_HASH].orEmpty(),
            pendingBestScore = clampSocialScore(prefs[Keys.PENDING_BEST] ?: 0, "pendingBestScore"),
            pendingBestDurationMs = (prefs[Keys.PENDING_BEST_DURATION_MS] ?: 0L).coerceAtLeast(0L),
            pendingBestRunHash = prefs[Keys.PENDING_BEST_RUN_HASH].orEmpty(),
            pendingBestUid = prefs[Keys.PENDING_BEST_UID].orEmpty(),
            seenLocalProfileNotice = prefs[Keys.SEEN_LOCAL_NOTICE] ?: false,
            pendingInviteRaw = prefs[Keys.PENDING_INVITE].orEmpty(),
            installReferrerChecked = prefs[Keys.REFERRER_CHECKED] ?: false,
            blockedUids = decodeStringSet(prefs[Keys.BLOCKED_UIDS]),
            friendUids = decodeStringSet(prefs[Keys.FRIEND_UIDS]),
            squadIds = decodeStringList(prefs[Keys.SQUAD_IDS]),
            friendsCache = decodeFriends(prefs[Keys.FRIENDS_CACHE_JSON]),
            friendsCacheMetric = metric,
            friendsCacheUpdatedAtMs = prefs[Keys.FRIENDS_CACHE_UPDATED_MS] ?: 0L,
            squadsCache = decodeSquads(prefs[Keys.SQUADS_CACHE_JSON]),
            squadsCacheUpdatedAtMs = prefs[Keys.SQUADS_CACHE_UPDATED_MS] ?: 0L,
            challengesCache = decodeChallenges(prefs[Keys.CHALLENGES_CACHE_JSON]),
            challengeWinsCount = prefs[Keys.CHALLENGE_WINS] ?: 0,
            hasCompletedSocialAction = prefs[Keys.SOCIAL_ACTION_DONE] ?: false,
            notificationExplainerShown = prefs[Keys.NOTIF_EXPLAINER_SHOWN] ?: false,
            notificationsEnabled = prefs[Keys.NOTIF_ENABLED] ?: true,
            notifyFriendsSquads = prefs[Keys.NOTIF_FRIENDS] ?: true,
            notifyChallenges = prefs[Keys.NOTIF_CHALLENGES] ?: true,
            notifyWorldRank = prefs[Keys.NOTIF_WORLD] ?: true,
            lastNotificationSentDayIst = prefs[Keys.LAST_NOTIF_DAY].orEmpty(),
            ignoredNotificationsStreak = prefs[Keys.IGNORED_NOTIF_STREAK] ?: 0,
            lastNotificationOpenedConfirmed = prefs[Keys.LAST_NOTIF_OPENED] ?: true,
            lastAppOpenedDayIst = prefs[Keys.LAST_OPENED_DAY].orEmpty(),
            lastAppOpenedMs = prefs[Keys.LAST_OPENED_MS] ?: 0L,
            lastSquadRanks = decodeIntMap(prefs[Keys.LAST_SQUAD_RANKS_JSON]),
            pendingRequestCount = prefs[Keys.PENDING_REQUEST_COUNT] ?: 0,
            challengeCreateTimestampsMs = decodeLongList(prefs[Keys.CHALLENGE_CREATE_TIMESTAMPS]),
            discoverable = prefs[Keys.DISCOVERABLE] ?: true,
            showOnWorldBoard = prefs[Keys.SHOW_ON_WORLD_BOARD] ?: true,
            country = CountryUtils.normalizeCountryCode(prefs[Keys.COUNTRY]),
            isGoogleLinked = prefs[Keys.IS_GOOGLE_LINKED] ?: false,
            notificationDeniedCount = (prefs[Keys.NOTIF_DENIED_COUNT] ?: 0).coerceAtLeast(0),
            fcmToken = prefs[Keys.FCM_TOKEN].orEmpty(),
            legacyClaimUid = prefs[Keys.LEGACY_CLAIM_UID].orEmpty(),
            legacyClaimDone = prefs[Keys.LEGACY_CLAIM_DONE] ?: false,
            preProfileBestScore = clampSocialScore(prefs[Keys.PRE_PROFILE_BEST_SCORE] ?: 0, "preProfileBestScore"),
            preProfileBestDurationMs = (prefs[Keys.PRE_PROFILE_BEST_DURATION_MS] ?: 0L).coerceAtLeast(0L),
            preProfileBestRunHash = prefs[Keys.PRE_PROFILE_BEST_RUN_HASH].orEmpty(),
            pendingChallengeAttempts = decodePendingChallengeAttempts(prefs[Keys.PENDING_CHALLENGE_ATTEMPTS_JSON])
        )
    }

    private fun writeChangedState(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        prev: SocialLocalState?,
        next: SocialLocalState
    ) {
        if (prev == null || prev.uid != next.uid) prefs[Keys.UID] = next.uid
        if (prev == null || prev.friendCode != next.friendCode) prefs[Keys.FRIEND_CODE] = next.friendCode
        if (prev == null || prev.nickname != next.nickname) prefs[Keys.NICKNAME] = next.nickname
        if (prev == null || prev.avatarOrb != next.avatarOrb) prefs[Keys.AVATAR_ORB] = next.avatarOrb
        if (prev == null || prev.best != next.best) prefs[Keys.BEST] = next.best.coerceIn(0, Config.SCORE_CAP)
        if (prev == null || prev.weekId != next.weekId) prefs[Keys.WEEK_ID] = next.weekId
        if (prev == null || prev.weekBest != next.weekBest) prefs[Keys.WEEK_BEST] = next.weekBest.coerceIn(0, Config.SCORE_CAP)
        if (prev == null || prev.lifetimeRuns != next.lifetimeRuns) prefs[Keys.LIFETIME_RUNS] = next.lifetimeRuns.coerceAtLeast(0)
        if (prev == null || prev.createdAtMs != next.createdAtMs) prefs[Keys.CREATED_AT_MS] = next.createdAtMs
        if (prev == null || prev.bestAtMs != next.bestAtMs) prefs[Keys.BEST_AT_MS] = next.bestAtMs
        if (prev == null || prev.bestDurationMs != next.bestDurationMs) prefs[Keys.BEST_DURATION_MS] = next.bestDurationMs.coerceAtLeast(0L)
        if (prev == null || prev.bestRunHash != next.bestRunHash) prefs[Keys.BEST_RUN_HASH] = next.bestRunHash
        if (prev == null || prev.pendingBestScore != next.pendingBestScore) prefs[Keys.PENDING_BEST] = next.pendingBestScore.coerceIn(0, Config.SCORE_CAP)
        if (prev == null || prev.pendingBestDurationMs != next.pendingBestDurationMs) prefs[Keys.PENDING_BEST_DURATION_MS] = next.pendingBestDurationMs.coerceAtLeast(0L)
        if (prev == null || prev.pendingBestRunHash != next.pendingBestRunHash) prefs[Keys.PENDING_BEST_RUN_HASH] = next.pendingBestRunHash
        if (prev == null || prev.pendingBestUid != next.pendingBestUid) prefs[Keys.PENDING_BEST_UID] = next.pendingBestUid
        if (prev == null || prev.seenLocalProfileNotice != next.seenLocalProfileNotice) prefs[Keys.SEEN_LOCAL_NOTICE] = next.seenLocalProfileNotice
        if (prev == null || prev.pendingInviteRaw != next.pendingInviteRaw) prefs[Keys.PENDING_INVITE] = next.pendingInviteRaw
        if (prev == null || prev.installReferrerChecked != next.installReferrerChecked) prefs[Keys.REFERRER_CHECKED] = next.installReferrerChecked
        if (prev == null || (prev.blockedUids !== next.blockedUids && prev.blockedUids != next.blockedUids)) {
            prefs[Keys.BLOCKED_UIDS] = next.blockedUids.joinToString(",")
        }
        if (prev == null || (prev.friendUids !== next.friendUids && prev.friendUids != next.friendUids)) {
            prefs[Keys.FRIEND_UIDS] = next.friendUids.joinToString(",")
        }
        if (prev == null || (prev.squadIds !== next.squadIds && prev.squadIds != next.squadIds)) {
            prefs[Keys.SQUAD_IDS] = next.squadIds.joinToString(",")
        }
        if (prev == null || (prev.friendsCache !== next.friendsCache && prev.friendsCache != next.friendsCache)) {
            prefs[Keys.FRIENDS_CACHE_JSON] = encodeFriends(next.friendsCache)
        }
        if (prev == null || prev.friendsCacheMetric != next.friendsCacheMetric) {
            prefs[Keys.FRIENDS_CACHE_METRIC] = next.friendsCacheMetric.name
        }
        if (prev == null || prev.friendsCacheUpdatedAtMs != next.friendsCacheUpdatedAtMs) {
            prefs[Keys.FRIENDS_CACHE_UPDATED_MS] = next.friendsCacheUpdatedAtMs
        }
        if (prev == null || (prev.squadsCache !== next.squadsCache && prev.squadsCache != next.squadsCache)) {
            prefs[Keys.SQUADS_CACHE_JSON] = encodeSquads(next.squadsCache)
        }
        if (prev == null || prev.squadsCacheUpdatedAtMs != next.squadsCacheUpdatedAtMs) {
            prefs[Keys.SQUADS_CACHE_UPDATED_MS] = next.squadsCacheUpdatedAtMs
        }
        if (prev == null || (prev.challengesCache !== next.challengesCache && prev.challengesCache != next.challengesCache)) {
            prefs[Keys.CHALLENGES_CACHE_JSON] = encodeChallenges(next.challengesCache)
        }
        if (prev == null || prev.challengeWinsCount != next.challengeWinsCount) prefs[Keys.CHALLENGE_WINS] = next.challengeWinsCount
        if (prev == null || prev.hasCompletedSocialAction != next.hasCompletedSocialAction) prefs[Keys.SOCIAL_ACTION_DONE] = next.hasCompletedSocialAction
        if (prev == null || prev.notificationExplainerShown != next.notificationExplainerShown) prefs[Keys.NOTIF_EXPLAINER_SHOWN] = next.notificationExplainerShown
        if (prev == null || prev.notificationsEnabled != next.notificationsEnabled) prefs[Keys.NOTIF_ENABLED] = next.notificationsEnabled
        if (prev == null || prev.notifyFriendsSquads != next.notifyFriendsSquads) prefs[Keys.NOTIF_FRIENDS] = next.notifyFriendsSquads
        if (prev == null || prev.notifyChallenges != next.notifyChallenges) prefs[Keys.NOTIF_CHALLENGES] = next.notifyChallenges
        if (prev == null || prev.notifyWorldRank != next.notifyWorldRank) prefs[Keys.NOTIF_WORLD] = next.notifyWorldRank
        if (prev == null || prev.lastNotificationSentDayIst != next.lastNotificationSentDayIst) prefs[Keys.LAST_NOTIF_DAY] = next.lastNotificationSentDayIst
        if (prev == null || prev.ignoredNotificationsStreak != next.ignoredNotificationsStreak) prefs[Keys.IGNORED_NOTIF_STREAK] = next.ignoredNotificationsStreak
        if (prev == null || prev.lastNotificationOpenedConfirmed != next.lastNotificationOpenedConfirmed) prefs[Keys.LAST_NOTIF_OPENED] = next.lastNotificationOpenedConfirmed
        if (prev == null || prev.lastAppOpenedDayIst != next.lastAppOpenedDayIst) prefs[Keys.LAST_OPENED_DAY] = next.lastAppOpenedDayIst
        if (prev == null || prev.lastAppOpenedMs != next.lastAppOpenedMs) prefs[Keys.LAST_OPENED_MS] = next.lastAppOpenedMs
        if (prev == null || (prev.lastSquadRanks !== next.lastSquadRanks && prev.lastSquadRanks != next.lastSquadRanks)) {
            prefs[Keys.LAST_SQUAD_RANKS_JSON] = encodeIntMap(next.lastSquadRanks)
        }
        if (prev == null || prev.pendingRequestCount != next.pendingRequestCount) prefs[Keys.PENDING_REQUEST_COUNT] = next.pendingRequestCount
        if (prev == null || (prev.challengeCreateTimestampsMs !== next.challengeCreateTimestampsMs && prev.challengeCreateTimestampsMs != next.challengeCreateTimestampsMs)) {
            prefs[Keys.CHALLENGE_CREATE_TIMESTAMPS] = next.challengeCreateTimestampsMs.joinToString(",")
        }
        if (prev == null || prev.discoverable != next.discoverable) prefs[Keys.DISCOVERABLE] = next.discoverable
        if (prev == null || prev.showOnWorldBoard != next.showOnWorldBoard) prefs[Keys.SHOW_ON_WORLD_BOARD] = next.showOnWorldBoard
        val normCountry = CountryUtils.normalizeCountryCode(next.country)
        if (prev == null || CountryUtils.normalizeCountryCode(prev.country) != normCountry) prefs[Keys.COUNTRY] = normCountry
        if (prev == null || prev.isGoogleLinked != next.isGoogleLinked) prefs[Keys.IS_GOOGLE_LINKED] = next.isGoogleLinked
        if (prev == null || prev.notificationDeniedCount != next.notificationDeniedCount) prefs[Keys.NOTIF_DENIED_COUNT] = next.notificationDeniedCount.coerceAtLeast(0)
        if (prev == null || prev.fcmToken != next.fcmToken) prefs[Keys.FCM_TOKEN] = next.fcmToken
        if (prev == null || prev.legacyClaimUid != next.legacyClaimUid) prefs[Keys.LEGACY_CLAIM_UID] = next.legacyClaimUid
        if (prev == null || prev.legacyClaimDone != next.legacyClaimDone) prefs[Keys.LEGACY_CLAIM_DONE] = next.legacyClaimDone
        if (prev == null || prev.preProfileBestScore != next.preProfileBestScore) prefs[Keys.PRE_PROFILE_BEST_SCORE] = next.preProfileBestScore.coerceIn(0, Config.SCORE_CAP)
        if (prev == null || prev.preProfileBestDurationMs != next.preProfileBestDurationMs) prefs[Keys.PRE_PROFILE_BEST_DURATION_MS] = next.preProfileBestDurationMs.coerceAtLeast(0L)
        if (prev == null || prev.preProfileBestRunHash != next.preProfileBestRunHash) prefs[Keys.PRE_PROFILE_BEST_RUN_HASH] = next.preProfileBestRunHash
        if (prev == null || (prev.pendingChallengeAttempts !== next.pendingChallengeAttempts && prev.pendingChallengeAttempts != next.pendingChallengeAttempts)) {
            prefs[Keys.PENDING_CHALLENGE_ATTEMPTS_JSON] = encodePendingChallengeAttempts(next.pendingChallengeAttempts)
        }
    }

    private fun decodeLongList(raw: String?): List<Long> =
        raw?.split(",")?.mapNotNull { it.trim().toLongOrNull() } ?: emptyList()

    private fun decodeStringSet(raw: String?): Set<String> =
        raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    private fun decodeStringList(raw: String?): List<String> =
        raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun encodeFriends(items: List<FriendEntry>): String {
        val arr = JSONArray()
        items.forEach { e ->
            arr.put(JSONObject().apply {
                put("uid", e.uid)
                put("name", e.name)
                put("orb", e.avatarOrb)
                put("code", e.friendCode)
                put("score", e.score)
                put("isMe", e.isMe)
                put("delta", e.deltaToMe)
                put("bestAt", e.bestAtMs)
                put("updAt", e.updatedAtMs)
                if (e.bestDurationMs > 0L) put("bestDur", e.bestDurationMs)
                put("country", e.country)
            })
        }
        return arr.toString()
    }

    private fun decodeFriends(raw: String?): List<FriendEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FriendEntry(
                            uid = o.getString("uid"),
                            name = o.getString("name"),
                            avatarOrb = o.optString("orb", "orb_classic"),
                            friendCode = o.optString("code", ""),
                            score = clampSocialScore(o.optInt("score", 0), "friendsCache.score"),
                            isMe = o.optBoolean("isMe", false),
                            deltaToMe = o.optInt("delta", 0),
                            bestAtMs = o.optLong("bestAt", 0L),
                            updatedAtMs = o.optLong("updAt", 0L),
                            bestDurationMs = o.optLong("bestDur", 0L).coerceAtLeast(0L),
                            country = CountryUtils.normalizeCountryCode(o.optString("country"))
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSquads(items: List<SquadSummary>): String {
        val arr = JSONArray()
        items.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.squadId)
                put("name", s.name)
                put("code", s.code)
                put("owner", s.ownerUid)
                put("cnt", s.memberCount)
                if (s.myRank != null) put("rank", s.myRank)
                put("myScore", s.myScore)
                if (s.topPlayerName != null) put("topName", s.topPlayerName)
                if (s.topPlayerScore != null) put("topScore", s.topPlayerScore)
                put("weekId", s.weekId)
                if (s.lastWeekWinnerName != null) put("lwName", s.lastWeekWinnerName)
                if (s.lastWeekWinnerScore != null) put("lwScore", s.lastWeekWinnerScore)
                put("cachedAt", s.cachedAtMs)
            })
        }
        return arr.toString()
    }

    private fun decodeSquads(raw: String?): List<SquadSummary> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        SquadSummary(
                            squadId = o.getString("id"),
                            name = o.getString("name"),
                            code = o.getString("code"),
                            ownerUid = o.optString("owner", ""),
                            memberCount = o.optInt("cnt", 0),
                            myRank = if (o.has("rank")) o.getInt("rank") else null,
                            myScore = clampSocialScore(o.optInt("myScore", 0), "squadsCache.myScore"),
                            topPlayerName = o.optString("topName").takeIf { it.isNotEmpty() },
                            topPlayerScore = if (o.has("topScore")) clampSocialScore(o.getInt("topScore"), "squadsCache.topScore") else null,
                            weekId = o.optString("weekId", WeekClock.weekId()),
                            lastWeekWinnerName = o.optString("lwName").takeIf { it.isNotEmpty() },
                            lastWeekWinnerScore = if (o.has("lwScore")) clampSocialScore(o.getInt("lwScore"), "squadsCache.lwScore") else null,
                            cachedAtMs = o.optLong("cachedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeChallenges(items: List<ChallengeRecord>): String {
        val arr = JSONArray()
        items.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("code", c.code)
                put("fromUid", c.fromUid)
                put("fromName", c.fromName)
                put("fromOrb", c.fromOrb)
                put("target", c.targetScore)
                if (c.toUid != null) put("toUid", c.toUid)
                if (c.toName != null) put("toName", c.toName)
                if (c.toOrb != null) put("toOrb", c.toOrb)
                put("status", c.status.name)
                put("createdAt", c.createdAtMs)
                put("expiresAt", c.expiresAtMs)
                val attemptsObj = JSONObject()
                c.attemptsByUid.forEach { (uid, list) ->
                    attemptsObj.put(uid, JSONArray(list))
                }
                put("attempts", attemptsObj)
                val attemptTimesObj = JSONObject()
                c.attemptTimestampsByUid.forEach { (uid, list) ->
                    attemptTimesObj.put(uid, JSONArray(list))
                }
                put("attemptTimes", attemptTimesObj)
            })
        }
        return arr.toString()
    }

    private fun decodeChallenges(raw: String?): List<ChallengeRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val attemptsObj = o.optJSONObject("attempts")
                    val attemptsMap = mutableMapOf<String, List<Int>>()
                    if (attemptsObj != null) {
                        val keys = attemptsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val listArr = attemptsObj.optJSONArray(k) ?: continue
                            attemptsMap[k] = buildList {
                                for (j in 0 until listArr.length()) {
                                    add(clampSocialScore(listArr.getInt(j), "challenge.attempt"))
                                }
                            }
                        }
                    }
                    val attemptTimesObj = o.optJSONObject("attemptTimes")
                    val attemptTimesMap = mutableMapOf<String, List<Long>>()
                    if (attemptTimesObj != null) {
                        val keys = attemptTimesObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val listArr = attemptTimesObj.optJSONArray(k) ?: continue
                            attemptTimesMap[k] = buildList {
                                for (j in 0 until listArr.length()) {
                                    add(listArr.optLong(j, 0L))
                                }
                            }
                        }
                    }
                    add(
                        ChallengeRecord(
                            id = o.getString("id"),
                            code = o.getString("code"),
                            fromUid = o.getString("fromUid"),
                            fromName = o.optString("fromName", "Player"),
                            fromOrb = o.optString("fromOrb", "orb_classic"),
                            targetScore = clampSocialScore(o.optInt("target", 10), "challenge.target"),
                            toUid = o.optString("toUid").takeIf { it.isNotEmpty() },
                            toName = o.optString("toName").takeIf { it.isNotEmpty() },
                            toOrb = o.optString("toOrb").takeIf { it.isNotEmpty() },
                            status = runCatching {
                                ChallengeStatus.valueOf(o.optString("status", "OPEN"))
                            }.getOrDefault(ChallengeStatus.OPEN),
                            createdAtMs = o.optLong("createdAt", 0L),
                            expiresAtMs = o.optLong("expiresAt", 0L),
                            attemptsByUid = attemptsMap,
                            attemptTimestampsByUid = attemptTimesMap
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun clampSocialScore(raw: Int, source: String): Int {
        if (raw > Config.SCORE_CAP) {
            runCatching { android.util.Log.w("TwinSocialStore", "Clamping stored $source=$raw to ${Config.SCORE_CAP}") }
        }
        return raw.coerceIn(0, Config.SCORE_CAP)
    }

    private fun encodeIntMap(map: Map<String, Int>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun decodeIntMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = obj.getInt(k)
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodePendingChallengeAttempts(items: List<PendingChallengeAttempt>): String {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(JSONObject().apply {
                put("uid", p.uid)
                put("challengeId", p.challengeId)
                put("attemptDocId", p.attemptDocId)
                put("score", p.score.coerceIn(0, Config.SCORE_CAP))
                put("atMs", p.atMs)
            })
        }
        return arr.toString()
    }

    private fun decodePendingChallengeAttempts(raw: String?): List<PendingChallengeAttempt> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val uid = o.optString("uid", "")
                    val chId = o.optString("challengeId", "")
                    if (uid.isNotBlank() && chId.isNotBlank()) {
                        add(
                            PendingChallengeAttempt(
                                uid = uid,
                                challengeId = chId,
                                attemptDocId = o.optString("attemptDocId", ""),
                                score = clampSocialScore(o.optInt("score", 0), "pendingChallengeAttempt.score"),
                                atMs = o.optLong("atMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
