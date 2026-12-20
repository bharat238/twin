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
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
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
    val fcmToken: String = ""
) {
    fun hasProfile(): Boolean = uid.isNotBlank() && friendCode.isNotBlank() && nickname.isNotBlank()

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
            SocialLocalState(
                installReferrerChecked = prev.installReferrerChecked,
                notificationsEnabled = prev.notificationsEnabled,
                notifyFriendsSquads = prev.notifyFriendsSquads,
                notifyChallenges = prev.notifyChallenges,
                notifyWorldRank = prev.notifyWorldRank,
                lastAppOpenedDayIst = prev.lastAppOpenedDayIst,
                lastAppOpenedMs = prev.lastAppOpenedMs,
                notificationDeniedCount = prev.notificationDeniedCount
            )
        }
    }
}

class SocialIdentityStore(private val context: Context) : SocialStore {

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
    }

    override val state: Flow<SocialLocalState> = context.twinSocialDataStore.data.map { readState(it) }

    override suspend fun current(): SocialLocalState = state.first()

    override suspend fun update(transform: (SocialLocalState) -> SocialLocalState) {
        withContext(Dispatchers.IO) {
            context.twinSocialDataStore.edit { prefs ->
                val cur = readState(prefs)
                writeState(prefs, transform(cur))
            }
        }
    }

    override suspend fun clearIdentityAndCaches() {
        withContext(Dispatchers.IO) {
            context.twinSocialDataStore.edit { prefs ->
                val cur = readState(prefs)
                prefs.clear()
                writeState(
                    prefs,
                    SocialLocalState(
                        installReferrerChecked = cur.installReferrerChecked,
                        notificationsEnabled = cur.notificationsEnabled,
                        notifyFriendsSquads = cur.notifyFriendsSquads,
                        notifyChallenges = cur.notifyChallenges,
                        notifyWorldRank = cur.notifyWorldRank,
                        lastAppOpenedDayIst = cur.lastAppOpenedDayIst,
                        lastAppOpenedMs = cur.lastAppOpenedMs,
                        notificationDeniedCount = cur.notificationDeniedCount
                    )
                )
            }
        }
    }

    private fun readState(prefs: Preferences): SocialLocalState {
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
            fcmToken = prefs[Keys.FCM_TOKEN].orEmpty()
        )
    }

    private fun writeState(prefs: androidx.datastore.preferences.core.MutablePreferences, next: SocialLocalState) {
        prefs[Keys.UID] = next.uid
        prefs[Keys.FRIEND_CODE] = next.friendCode
        prefs[Keys.NICKNAME] = next.nickname
        prefs[Keys.AVATAR_ORB] = next.avatarOrb
        prefs[Keys.BEST] = next.best.coerceIn(0, Config.SCORE_CAP)
        prefs[Keys.WEEK_ID] = next.weekId
        prefs[Keys.WEEK_BEST] = next.weekBest.coerceIn(0, Config.SCORE_CAP)
        prefs[Keys.LIFETIME_RUNS] = next.lifetimeRuns.coerceAtLeast(0)
        prefs[Keys.CREATED_AT_MS] = next.createdAtMs
        prefs[Keys.BEST_AT_MS] = next.bestAtMs
        prefs[Keys.BEST_DURATION_MS] = next.bestDurationMs.coerceAtLeast(0L)
        prefs[Keys.BEST_RUN_HASH] = next.bestRunHash
        prefs[Keys.PENDING_BEST] = next.pendingBestScore.coerceIn(0, Config.SCORE_CAP)
        prefs[Keys.PENDING_BEST_DURATION_MS] = next.pendingBestDurationMs.coerceAtLeast(0L)
        prefs[Keys.PENDING_BEST_RUN_HASH] = next.pendingBestRunHash
        prefs[Keys.SEEN_LOCAL_NOTICE] = next.seenLocalProfileNotice
        prefs[Keys.PENDING_INVITE] = next.pendingInviteRaw
        prefs[Keys.REFERRER_CHECKED] = next.installReferrerChecked
        prefs[Keys.BLOCKED_UIDS] = next.blockedUids.joinToString(",")
        prefs[Keys.FRIEND_UIDS] = next.friendUids.joinToString(",")
        prefs[Keys.SQUAD_IDS] = next.squadIds.joinToString(",")
        prefs[Keys.FRIENDS_CACHE_JSON] = encodeFriends(next.friendsCache)
        prefs[Keys.FRIENDS_CACHE_METRIC] = next.friendsCacheMetric.name
        prefs[Keys.FRIENDS_CACHE_UPDATED_MS] = next.friendsCacheUpdatedAtMs
        prefs[Keys.SQUADS_CACHE_JSON] = encodeSquads(next.squadsCache)
        prefs[Keys.SQUADS_CACHE_UPDATED_MS] = next.squadsCacheUpdatedAtMs
        prefs[Keys.CHALLENGES_CACHE_JSON] = encodeChallenges(next.challengesCache)
        prefs[Keys.CHALLENGE_WINS] = next.challengeWinsCount
        prefs[Keys.SOCIAL_ACTION_DONE] = next.hasCompletedSocialAction
        prefs[Keys.NOTIF_EXPLAINER_SHOWN] = next.notificationExplainerShown
        prefs[Keys.NOTIF_ENABLED] = next.notificationsEnabled
        prefs[Keys.NOTIF_FRIENDS] = next.notifyFriendsSquads
        prefs[Keys.NOTIF_CHALLENGES] = next.notifyChallenges
        prefs[Keys.NOTIF_WORLD] = next.notifyWorldRank
        prefs[Keys.LAST_NOTIF_DAY] = next.lastNotificationSentDayIst
        prefs[Keys.IGNORED_NOTIF_STREAK] = next.ignoredNotificationsStreak
        prefs[Keys.LAST_NOTIF_OPENED] = next.lastNotificationOpenedConfirmed
        prefs[Keys.LAST_OPENED_DAY] = next.lastAppOpenedDayIst
        prefs[Keys.LAST_OPENED_MS] = next.lastAppOpenedMs
        prefs[Keys.LAST_SQUAD_RANKS_JSON] = encodeIntMap(next.lastSquadRanks)
        prefs[Keys.PENDING_REQUEST_COUNT] = next.pendingRequestCount
        prefs[Keys.CHALLENGE_CREATE_TIMESTAMPS] = next.challengeCreateTimestampsMs.joinToString(",")
        prefs[Keys.DISCOVERABLE] = next.discoverable
        prefs[Keys.SHOW_ON_WORLD_BOARD] = next.showOnWorldBoard
        prefs[Keys.COUNTRY] = CountryUtils.normalizeCountryCode(next.country)
        prefs[Keys.IS_GOOGLE_LINKED] = next.isGoogleLinked
        prefs[Keys.NOTIF_DENIED_COUNT] = next.notificationDeniedCount.coerceAtLeast(0)
        prefs[Keys.FCM_TOKEN] = next.fcmToken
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
}
