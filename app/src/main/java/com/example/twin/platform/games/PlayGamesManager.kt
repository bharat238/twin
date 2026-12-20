package com.example.twin.platform.games

import android.app.Activity
import android.content.Context
import com.example.BuildConfig
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.Config
import com.example.twin.platform.analytics.CrashReporter
import com.example.twin.platform.analytics.NoOpCrashReporter
import com.google.android.gms.games.PlayGames
import com.google.android.gms.games.leaderboard.LeaderboardVariant
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Single worldwide Play Games Services v2 leaderboard ID, sourced from gradle.properties.
 */
object GamesIds {
    internal var testLeaderboardIdOverride: String? = null

    val LEADERBOARD_WORLD: String
        get() = testLeaderboardIdOverride ?: BuildConfig.LEADERBOARD_ID

    fun isConfigured(id: String = LEADERBOARD_WORLD): Boolean =
        id.isNotBlank() && !id.startsWith("REPLACE_WITH_")
}

enum class LeaderboardSpan(val pgsSpan: Int) {
    ALL_TIME(LeaderboardVariant.TIME_SPAN_ALL_TIME),
    WEEKLY(LeaderboardVariant.TIME_SPAN_WEEKLY),
    DAILY(LeaderboardVariant.TIME_SPAN_DAILY)
}

enum class LeaderboardView {
    TOP_25,
    AROUND_ME
}

object ScorePlausibility {
    const val MAX_DURATION_MS: Long = com.example.twin.domain.anticheat.ScorePlausibility.MAX_RUN_DURATION_MS

    fun isPlausible(score: Int, durationMs: Long): Boolean {
        if (score <= 0 || score > Config.SCORE_CAP) return false
        if (durationMs == Long.MAX_VALUE) return true
        if (durationMs < score * Config.MIN_MS_PER_POINT || durationMs > MAX_DURATION_MS) return false
        val maxPossible = floor((durationMs / 1000.0) / Config.OVERDRIVE_SPAWN_MIN_SEC).toInt() + 3
        return score <= maxPossible
    }
}

object RankMath {
    fun topPercent(rank: Long, totalPlayers: Long?): Int? {
        if (totalPlayers == null || rank < 1L || totalPlayers < 1L || rank > totalPlayers) return null
        if (rank == 1L) return 1
        return ceil((rank.toDouble() / totalPlayers.toDouble()) * 100.0)
            .toInt()
            .coerceIn(1, 100)
    }
}

data class MyRank(
    val rank: Long,
    val score: Long,
    val totalPlayers: Long?
)

data class RankRow(
    val rank: Long,
    val name: String,
    val score: Long,
    val isMe: Boolean
)

enum class SubmitResult {
    SUBMITTED,
    SKIPPED_NOT_SIGNED_IN,
    SKIPPED_UNCONFIGURED,
    SKIPPED_RATE_LIMIT,
    REJECTED_IMPLAUSIBLE,
    FAILED
}

interface PlayGamesManager {
    val signedIn: StateFlow<Boolean>
    val displayName: StateFlow<String?>
    val myRank: StateFlow<MyRank?>
    val rankUpdating: StateFlow<Boolean>
    val rankOffline: StateFlow<Boolean>
    val boardLoadFailed: StateFlow<Boolean>

    suspend fun refreshSignIn(activity: Activity?)
    suspend fun signInInteractive(activity: Activity?): Boolean
    suspend fun submitScore(
        activity: Activity?,
        score: Int,
        durationMs: Long = Long.MAX_VALUE
    ): SubmitResult
    suspend fun flushPendingScore(activity: Activity?): SubmitResult?
    suspend fun loadMyRank(
        activity: Activity?,
        span: LeaderboardSpan = LeaderboardSpan.ALL_TIME,
        forceRefresh: Boolean = false
    ): MyRank?
    suspend fun syncLocalBestAndLoadRank(
        activity: Activity?,
        localBestScore: Int,
        span: LeaderboardSpan = LeaderboardSpan.ALL_TIME,
        forceRefresh: Boolean = false
    ): MyRank?
    suspend fun loadTop(
        activity: Activity?,
        span: LeaderboardSpan = LeaderboardSpan.ALL_TIME,
        limit: Int = 25,
        forceRefresh: Boolean = false
    ): List<RankRow>
    suspend fun loadAroundMe(
        activity: Activity?,
        span: LeaderboardSpan = LeaderboardSpan.ALL_TIME,
        limit: Int = 11,
        forceRefresh: Boolean = false
    ): List<RankRow>
}

class RealPlayGamesManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val useRealPlayGames: Boolean = BuildConfig.ENABLE_REAL_PLAY_GAMES,
    private val crashReporter: CrashReporter = NoOpCrashReporter()
) : PlayGamesManager {

    private val _signedIn = MutableStateFlow(false)
    override val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _displayName = MutableStateFlow<String?>(null)
    override val displayName: StateFlow<String?> = _displayName.asStateFlow()

    private val _myRank = MutableStateFlow<MyRank?>(null)
    override val myRank: StateFlow<MyRank?> = _myRank.asStateFlow()

    private val _rankUpdating = MutableStateFlow(false)
    override val rankUpdating: StateFlow<Boolean> = _rankUpdating.asStateFlow()

    private val _rankOffline = MutableStateFlow(false)
    override val rankOffline: StateFlow<Boolean> = _rankOffline.asStateFlow()

    private val _boardLoadFailed = MutableStateFlow(false)
    override val boardLoadFailed: StateFlow<Boolean> = _boardLoadFailed.asStateFlow()

    private var cachedPlayerId: String? = null
    private var lastSubmitAtMs: Long = 0L

    private data class CacheKey(val span: LeaderboardSpan, val view: LeaderboardView)
    private data class CachedRows(val rows: List<RankRow>, val fetchedAtMs: Long)
    private data class CachedMyRank(val rank: MyRank?, val fetchedAtMs: Long)
    private data class CachedTotalPlayers(val totalPlayers: Long?, val fetchedAtMs: Long)

    private val rowsCache = HashMap<CacheKey, CachedRows>()
    private val myRankCache = HashMap<LeaderboardSpan, CachedMyRank>()
    private val totalPlayersCache = HashMap<LeaderboardSpan, CachedTotalPlayers>()

    private suspend fun queuePending(score: Int, durationMs: Long) {
        settingsRepository.update { cur ->
            if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                cur.copy(
                    pendingLeaderboardScore = score,
                    pendingLeaderboardDurationMs = durationMs
                )
            } else {
                cur
            }
        }
    }

    override suspend fun refreshSignIn(activity: Activity?) {
        if (!useRealPlayGames || activity == null) return
        val result = runCatching {
            PlayGames.getGamesSignInClient(activity).isAuthenticated.awaitOrNull(10_000L)
        }.getOrNull()
        val authed = result?.isAuthenticated == true
        _signedIn.value = authed
        if (authed) {
            fetchCurrentPlayer(activity)
        } else {
            _displayName.value = null
            cachedPlayerId = null
        }
    }

    override suspend fun signInInteractive(activity: Activity?): Boolean {
        if (!useRealPlayGames || activity == null) return false
        val authResult = runCatching {
            PlayGames.getGamesSignInClient(activity).signIn().awaitOrNull(10_000L)
        }.getOrNull()
        val authed = authResult?.isAuthenticated == true
        _signedIn.value = authed
        if (authed) {
            fetchCurrentPlayer(activity)
            flushPendingScore(activity)
        }
        return authed
    }

    private suspend fun fetchCurrentPlayer(activity: Activity) {
        val player = runCatching {
            PlayGames.getPlayersClient(activity).currentPlayer.awaitOrNull(10_000L)
        }.getOrNull()
        if (player != null) {
            _displayName.value = player.displayName
            cachedPlayerId = player.playerId
        }
    }

    override suspend fun submitScore(
        activity: Activity?,
        score: Int,
        durationMs: Long
    ): SubmitResult {
        if (!ScorePlausibility.isPlausible(score, durationMs)) {
            return SubmitResult.REJECTED_IMPLAUSIBLE
        }

        if (!GamesIds.isConfigured()) {
            queuePending(score, durationMs)
            return SubmitResult.SKIPPED_UNCONFIGURED
        }

        val now = nowMs()
        if (now - lastSubmitAtMs < SUBMIT_COOLDOWN_MS) {
            queuePending(score, durationMs)
            return SubmitResult.SKIPPED_RATE_LIMIT
        }

        if (!useRealPlayGames || activity == null) {
            queuePending(score, durationMs)
            return SubmitResult.SKIPPED_NOT_SIGNED_IN
        }

        if (!_signedIn.value) {
            refreshSignIn(activity)
            if (!_signedIn.value) {
                queuePending(score, durationMs)
                return SubmitResult.SKIPPED_NOT_SIGNED_IN
            }
        }

        lastSubmitAtMs = now
        _rankUpdating.value = true
        return try {
            val submitted = runCatching {
                PlayGames.getLeaderboardsClient(activity)
                    .submitScoreImmediate(GamesIds.LEADERBOARD_WORLD, score.toLong())
                    .awaitOrNull(10_000L)
            }.getOrNull()

            if (submitted != null) {
                rowsCache.clear()
                myRankCache.clear()
                _rankOffline.value = false
                settingsRepository.update { cur ->
                    val shouldClear = cur.pendingLeaderboardScore <= score
                    cur.copy(
                        pendingLeaderboardScore = if (shouldClear) 0 else cur.pendingLeaderboardScore,
                        pendingLeaderboardDurationMs = if (shouldClear) 0L else cur.pendingLeaderboardDurationMs,
                        lastSubmittedBestScore = maxOf(cur.lastSubmittedBestScore, score)
                    )
                }
                SubmitResult.SUBMITTED
            } else {
                queuePending(score, durationMs)
                _rankOffline.value = true
                runCatching {
                    crashReporter.recordNonFatal(IllegalStateException("pgs_score_submit_failed"))
                }
                SubmitResult.FAILED
            }
        } finally {
            _rankUpdating.value = false
        }
    }

    override suspend fun flushPendingScore(activity: Activity?): SubmitResult? {
        val current = runCatching { settingsRepository.settings.first() }.getOrNull() ?: return null
        val pending = current.pendingLeaderboardScore
        if (pending <= 0) return null
        val storedDuration = current.pendingLeaderboardDurationMs
        val effectiveDuration = if (storedDuration <= 0L) {
            // Migrate legacy v4 pending score without stored duration: drop > 25, keep <= 25.
            if (pending > LEGACY_PENDING_GRACE_MAX_SCORE) {
                settingsRepository.update { cur ->
                    if (cur.pendingLeaderboardScore == pending && cur.pendingLeaderboardDurationMs <= 0L) {
                        cur.copy(pendingLeaderboardScore = 0, pendingLeaderboardDurationMs = 0L)
                    } else cur
                }
                return SubmitResult.REJECTED_IMPLAUSIBLE
            }
            Long.MAX_VALUE
        } else {
            if (!ScorePlausibility.isPlausible(pending, storedDuration)) {
                settingsRepository.update { cur ->
                    if (cur.pendingLeaderboardScore == pending) {
                        cur.copy(pendingLeaderboardScore = 0, pendingLeaderboardDurationMs = 0L)
                    } else cur
                }
                return SubmitResult.REJECTED_IMPLAUSIBLE
            }
            storedDuration
        }
        return submitScore(activity, pending, effectiveDuration)
    }

    private suspend fun loadTotalPlayers(
        activity: Activity,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): Long? {
        val now = nowMs()
        val cached = totalPlayersCache[span]
        if (!forceRefresh && cached != null && cached.totalPlayers != null && now - cached.fetchedAtMs < METADATA_CACHE_TTL_MS) {
            return cached.totalPlayers
        }
        val annotated = runCatching {
            PlayGames.getLeaderboardsClient(activity)
                .loadLeaderboardMetadata(GamesIds.LEADERBOARD_WORLD, forceRefresh)
                .awaitOrNull(10_000L)
        }.getOrNull() ?: return cached?.totalPlayers

        val leaderboard = annotated.get() ?: return cached?.totalPlayers
        for (s in LeaderboardSpan.entries) {
            val raw = leaderboard.variants
                .firstOrNull { it.timeSpan == s.pgsSpan && it.collection == LeaderboardVariant.COLLECTION_PUBLIC }
                ?.numScores
            val clean = if (raw != null && raw != LeaderboardVariant.NUM_SCORES_UNKNOWN.toLong() && raw > 0L) raw else null
            totalPlayersCache[s] = CachedTotalPlayers(clean, now)
        }
        return totalPlayersCache[span]?.totalPlayers
    }

    override suspend fun loadMyRank(
        activity: Activity?,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        if (!useRealPlayGames || activity == null || !GamesIds.isConfigured() || !_signedIn.value) {
            return _myRank.value
        }
        val now = nowMs()
        val cached = myRankCache[span]
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs < CACHE_TTL_MS) {
            if (span == LeaderboardSpan.ALL_TIME) _myRank.value = cached.rank
            return cached.rank
        }

        val (annotatedScore, totalPlayers) = coroutineScope {
            val scoreDeferred = async {
                runCatching {
                    PlayGames.getLeaderboardsClient(activity)
                        .loadCurrentPlayerLeaderboardScore(
                            GamesIds.LEADERBOARD_WORLD,
                            span.pgsSpan,
                            LeaderboardVariant.COLLECTION_PUBLIC
                        )
                        .awaitOrNull(10_000L)
                }.getOrNull()
            }
            val metaDeferred = async {
                loadTotalPlayers(activity, span, forceRefresh)
            }
            scoreDeferred.await() to metaDeferred.await()
        }

        if (annotatedScore == null) {
            _rankOffline.value = true
            return cached?.rank ?: if (span == LeaderboardSpan.ALL_TIME) _myRank.value else null
        }

        _rankOffline.value = false
        val lbScore = annotatedScore.get()
        val parsed = if (lbScore != null && lbScore.rank > 0L) {
            MyRank(
                rank = lbScore.rank,
                score = lbScore.rawScore,
                totalPlayers = totalPlayers
            )
        } else {
            null
        }
        myRankCache[span] = CachedMyRank(parsed, now)
        if (span == LeaderboardSpan.ALL_TIME) {
            _myRank.value = parsed
            if (parsed != null) {
                runCatching {
                    settingsRepository.update { cur ->
                        cur.copy(
                            cachedWorldRank = parsed.rank,
                            cachedWorldRankScore = parsed.score,
                            cachedWorldRankTotal = parsed.totalPlayers ?: 0L,
                            cachedWorldRankUpdatedAtMs = now
                        )
                    }
                }
            }
        }
        return parsed
    }

    override suspend fun syncLocalBestAndLoadRank(
        activity: Activity?,
        localBestScore: Int,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        if (!useRealPlayGames || activity == null || !GamesIds.isConfigured() || !_signedIn.value) {
            return _myRank.value
        }
        _rankUpdating.value = true
        return try {
            val pendingRes = flushPendingScore(activity)
            val allTimeRank = if (span == LeaderboardSpan.ALL_TIME) {
                loadMyRank(activity, LeaderboardSpan.ALL_TIME, forceRefresh || pendingRes == SubmitResult.SUBMITTED)
            } else {
                loadMyRank(activity, LeaderboardSpan.ALL_TIME, forceRefresh = false)
            }
            val needsMismatchSubmit = localBestScore > 0 && localBestScore.toLong() > (allTimeRank?.score ?: 0L)
            if (needsMismatchSubmit) {
                val res = submitScore(activity, localBestScore, Long.MAX_VALUE)
                if (res == SubmitResult.SUBMITTED) {
                    return loadMyRank(activity, span, forceRefresh = true)
                }
            }
            if (span == LeaderboardSpan.ALL_TIME) {
                allTimeRank
            } else {
                loadMyRank(activity, span, forceRefresh || pendingRes == SubmitResult.SUBMITTED)
            }
        } finally {
            _rankUpdating.value = false
        }
    }

    override suspend fun loadTop(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> = loadBoard(activity, span, LeaderboardView.TOP_25, limit, forceRefresh)

    override suspend fun loadAroundMe(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> = loadBoard(activity, span, LeaderboardView.AROUND_ME, limit, forceRefresh)

    private suspend fun loadBoard(
        activity: Activity?,
        span: LeaderboardSpan,
        view: LeaderboardView,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> {
        if (!useRealPlayGames || activity == null || !GamesIds.isConfigured() || !_signedIn.value) {
            _boardLoadFailed.value = false
            return emptyList()
        }
        val key = CacheKey(span, view)
        val now = nowMs()
        val cached = rowsCache[key]
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs < CACHE_TTL_MS) {
            _boardLoadFailed.value = false
            return cached.rows
        }

        val client = PlayGames.getLeaderboardsClient(activity)
        val annotated = runCatching {
            val task = when (view) {
                LeaderboardView.TOP_25 -> client.loadTopScores(
                    GamesIds.LEADERBOARD_WORLD,
                    span.pgsSpan,
                    LeaderboardVariant.COLLECTION_PUBLIC,
                    limit.coerceIn(1, 25),
                    forceRefresh
                )
                LeaderboardView.AROUND_ME -> client.loadPlayerCenteredScores(
                    GamesIds.LEADERBOARD_WORLD,
                    span.pgsSpan,
                    LeaderboardVariant.COLLECTION_PUBLIC,
                    limit.coerceIn(1, 25),
                    forceRefresh
                )
            }
            task.awaitOrNull(10_000L)
        }.getOrNull()

        val scoresWrapper = annotated?.get()
        if (scoresWrapper == null) {
            _boardLoadFailed.value = true
            _rankOffline.value = true
            return cached?.rows ?: emptyList()
        }
        _boardLoadFailed.value = false
        _rankOffline.value = false
        val myId = cachedPlayerId
        val result = ArrayList<RankRow>()
        try {
            val buffer = scoresWrapper.scores
            for (i in 0 until buffer.count) {
                val entry = buffer[i]
                val entryPlayerId = entry.scoreHolder?.playerId
                val isMe = myId != null && entryPlayerId == myId
                result.add(
                    RankRow(
                        rank = entry.rank,
                        name = entry.scoreHolderDisplayName.ifBlank { "Player" },
                        score = entry.rawScore,
                        isMe = isMe
                    )
                )
            }
        } finally {
            runCatching { scoresWrapper.release() }
        }
        rowsCache[key] = CachedRows(result, now)
        return result
    }

    private companion object {
        const val CACHE_TTL_MS = 60_000L
        const val METADATA_CACHE_TTL_MS = 5L * 60_000L
        const val SUBMIT_COOLDOWN_MS = 5_000L
        const val LEGACY_PENDING_GRACE_MAX_SCORE = 25
    }
}

private suspend fun <T> Task<T>.awaitOrNull(timeoutMs: Long): T? =
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            addOnCompleteListener { task ->
                if (!cont.isCompleted) {
                    if (task.isSuccessful) {
                        cont.resume(task.result)
                    } else {
                        cont.resume(null)
                    }
                }
            }
        }
    }

class FakePlayGamesManager(
    initialSignedIn: Boolean = false,
    initialDisplayName: String? = null,
    private val settingsRepository: SettingsRepository? = null
) : PlayGamesManager {
    private val _signedIn = MutableStateFlow(initialSignedIn)
    override val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _displayName = MutableStateFlow(initialDisplayName)
    override val displayName: StateFlow<String?> = _displayName.asStateFlow()

    private val _myRank = MutableStateFlow<MyRank?>(null)
    override val myRank: StateFlow<MyRank?> = _myRank.asStateFlow()

    private val _rankUpdating = MutableStateFlow(false)
    override val rankUpdating: StateFlow<Boolean> = _rankUpdating.asStateFlow()

    private val _rankOffline = MutableStateFlow(false)
    override val rankOffline: StateFlow<Boolean> = _rankOffline.asStateFlow()

    private val _boardLoadFailed = MutableStateFlow(false)
    override val boardLoadFailed: StateFlow<Boolean> = _boardLoadFailed.asStateFlow()

    var shouldSucceedSignIn: Boolean = false
    var simulateSubmitFailure: Boolean = false
    var simulateRankOffline: Boolean = false
    var simulateBoardFailure: Boolean = false
    var submittedScores = mutableListOf<Int>()
    var fakeTopRows: List<RankRow> = emptyList()
    var fakeAroundRows: List<RankRow> = emptyList()
    var fakeMyRank: MyRank? = null

    fun setTestSignedIn(signedIn: Boolean, name: String? = if (signedIn) "TestPlayer" else null) {
        _signedIn.value = signedIn
        _displayName.value = name
    }

    override suspend fun refreshSignIn(activity: Activity?) {
        // Offline safe no-op
    }

    override suspend fun signInInteractive(activity: Activity?): Boolean {
        _signedIn.value = shouldSucceedSignIn
        if (shouldSucceedSignIn) {
            _displayName.value = _displayName.value ?: "TestPlayer"
            flushPendingScore(activity)
        }
        return shouldSucceedSignIn
    }

    override suspend fun submitScore(
        activity: Activity?,
        score: Int,
        durationMs: Long
    ): SubmitResult {
        if (!ScorePlausibility.isPlausible(score, durationMs)) {
            return SubmitResult.REJECTED_IMPLAUSIBLE
        }
        _rankUpdating.value = true
        try {
            if (!_signedIn.value) {
                settingsRepository?.update { cur ->
                    if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                        cur.copy(
                            pendingLeaderboardScore = score,
                            pendingLeaderboardDurationMs = durationMs
                        )
                    } else cur
                }
                return SubmitResult.SKIPPED_NOT_SIGNED_IN
            }
            if (simulateSubmitFailure) {
                _rankOffline.value = true
                settingsRepository?.update { cur ->
                    if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                        cur.copy(
                            pendingLeaderboardScore = score,
                            pendingLeaderboardDurationMs = durationMs
                        )
                    } else cur
                }
                return SubmitResult.FAILED
            }
            _rankOffline.value = false
            submittedScores.add(score)
            settingsRepository?.update { cur ->
                val shouldClear = cur.pendingLeaderboardScore <= score
                cur.copy(
                    pendingLeaderboardScore = if (shouldClear) 0 else cur.pendingLeaderboardScore,
                    pendingLeaderboardDurationMs = if (shouldClear) 0L else cur.pendingLeaderboardDurationMs,
                    lastSubmittedBestScore = maxOf(cur.lastSubmittedBestScore, score)
                )
            }
            return SubmitResult.SUBMITTED
        } finally {
            _rankUpdating.value = false
        }
    }

    override suspend fun flushPendingScore(activity: Activity?): SubmitResult? {
        val current = runCatching { settingsRepository?.settings?.first() }.getOrNull() ?: return null
        val pending = current.pendingLeaderboardScore
        if (pending <= 0) return null
        val storedDuration = current.pendingLeaderboardDurationMs
        val effectiveDuration = if (storedDuration <= 0L) {
            if (pending > 25) {
                settingsRepository?.update { cur ->
                    if (cur.pendingLeaderboardScore == pending && cur.pendingLeaderboardDurationMs <= 0L) {
                        cur.copy(pendingLeaderboardScore = 0, pendingLeaderboardDurationMs = 0L)
                    } else cur
                }
                return SubmitResult.REJECTED_IMPLAUSIBLE
            }
            Long.MAX_VALUE
        } else {
            if (!ScorePlausibility.isPlausible(pending, storedDuration)) {
                settingsRepository?.update { cur ->
                    if (cur.pendingLeaderboardScore == pending) {
                        cur.copy(pendingLeaderboardScore = 0, pendingLeaderboardDurationMs = 0L)
                    } else cur
                }
                return SubmitResult.REJECTED_IMPLAUSIBLE
            }
            storedDuration
        }
        return submitScore(activity, pending, effectiveDuration)
    }

    override suspend fun loadMyRank(
        activity: Activity?,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        if (!_signedIn.value) return null
        if (simulateRankOffline) {
            _rankOffline.value = true
            return _myRank.value
        }
        _rankOffline.value = false
        _myRank.value = fakeMyRank
        val rank = fakeMyRank
        if (span == LeaderboardSpan.ALL_TIME && rank != null) {
            settingsRepository?.update { cur ->
                cur.copy(
                    cachedWorldRank = rank.rank,
                    cachedWorldRankScore = rank.score,
                    cachedWorldRankTotal = rank.totalPlayers ?: 0L,
                    cachedWorldRankUpdatedAtMs = System.currentTimeMillis()
                )
            }
        }
        return fakeMyRank
    }

    override suspend fun syncLocalBestAndLoadRank(
        activity: Activity?,
        localBestScore: Int,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        if (!_signedIn.value) return _myRank.value
        _rankUpdating.value = true
        return try {
            val pendingRes = flushPendingScore(activity)
            val allTimeRank = if (span == LeaderboardSpan.ALL_TIME) {
                loadMyRank(activity, LeaderboardSpan.ALL_TIME, forceRefresh || pendingRes == SubmitResult.SUBMITTED)
            } else {
                loadMyRank(activity, LeaderboardSpan.ALL_TIME, forceRefresh = false)
            }
            if (localBestScore > 0 && localBestScore.toLong() > (allTimeRank?.score ?: 0L)) {
                val res = submitScore(activity, localBestScore, Long.MAX_VALUE)
                if (res == SubmitResult.SUBMITTED) {
                    return loadMyRank(activity, span, forceRefresh = true)
                }
            }
            if (span == LeaderboardSpan.ALL_TIME) {
                allTimeRank
            } else {
                loadMyRank(activity, span, forceRefresh || pendingRes == SubmitResult.SUBMITTED)
            }
        } finally {
            _rankUpdating.value = false
        }
    }

    override suspend fun loadTop(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> {
        if (!_signedIn.value) {
            _boardLoadFailed.value = false
            return emptyList()
        }
        if (simulateBoardFailure) {
            _boardLoadFailed.value = true
            _rankOffline.value = true
            return emptyList()
        }
        _boardLoadFailed.value = false
        return fakeTopRows.take(limit)
    }

    override suspend fun loadAroundMe(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> {
        if (!_signedIn.value) {
            _boardLoadFailed.value = false
            return emptyList()
        }
        if (simulateBoardFailure) {
            _boardLoadFailed.value = true
            _rankOffline.value = true
            return emptyList()
        }
        _boardLoadFailed.value = false
        return fakeAroundRows.take(limit)
    }
}
