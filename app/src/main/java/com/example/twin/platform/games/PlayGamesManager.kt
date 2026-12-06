package com.example.twin.platform.games

import android.app.Activity
import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.Config
import com.google.android.gms.games.PlayGames
import com.google.android.gms.games.leaderboard.LeaderboardVariant
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.floor

/**
 * Single worldwide Play Games Services v2 leaderboard ID, sourced from gradle.properties.
 */
object GamesIds {
    val LEADERBOARD_WORLD: String
        get() = BuildConfig.LEADERBOARD_ID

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
    fun isPlausible(score: Int, durationMs: Long): Boolean {
        if (score <= 0) return false
        if (durationMs == Long.MAX_VALUE) return true
        if (durationMs < score * 300L) return false
        val maxPossible = floor((durationMs / 1000.0) / Config.SPAWN_LATE_MIN_SEC).toInt() + 3
        return score <= maxPossible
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
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) : PlayGamesManager {

    private val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    private val _signedIn = MutableStateFlow(false)
    override val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _displayName = MutableStateFlow<String?>(null)
    override val displayName: StateFlow<String?> = _displayName.asStateFlow()

    private val _myRank = MutableStateFlow<MyRank?>(null)
    override val myRank: StateFlow<MyRank?> = _myRank.asStateFlow()

    private var cachedPlayerId: String? = null
    private var lastSubmitAtMs: Long = 0L

    private data class CacheKey(val span: LeaderboardSpan, val view: LeaderboardView)
    private data class CachedRows(val rows: List<RankRow>, val fetchedAtMs: Long)
    private data class CachedMyRank(val rank: MyRank?, val fetchedAtMs: Long)

    private val rowsCache = HashMap<CacheKey, CachedRows>()
    private val myRankCache = HashMap<LeaderboardSpan, CachedMyRank>()

    private suspend fun queuePending(score: Int) {
        settingsRepository.update { cur ->
            if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                cur.copy(pendingLeaderboardScore = score)
            } else {
                cur
            }
        }
    }

    override suspend fun refreshSignIn(activity: Activity?) {
        if (isRobolectric || activity == null) return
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
        if (isRobolectric || activity == null) return false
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
            queuePending(score)
            return SubmitResult.SKIPPED_UNCONFIGURED
        }

        val now = nowMs()
        if (now - lastSubmitAtMs < SUBMIT_COOLDOWN_MS) {
            queuePending(score)
            return SubmitResult.SKIPPED_RATE_LIMIT
        }

        if (isRobolectric || activity == null) {
            queuePending(score)
            return SubmitResult.SKIPPED_NOT_SIGNED_IN
        }

        if (!_signedIn.value) {
            refreshSignIn(activity)
            if (!_signedIn.value) {
                queuePending(score)
                return SubmitResult.SKIPPED_NOT_SIGNED_IN
            }
        }

        lastSubmitAtMs = now
        val submitted = runCatching {
            PlayGames.getLeaderboardsClient(activity)
                .submitScoreImmediate(GamesIds.LEADERBOARD_WORLD, score.toLong())
                .awaitOrNull(10_000L)
        }.getOrNull()

        return if (submitted != null) {
            rowsCache.clear()
            myRankCache.clear()
            settingsRepository.update { cur ->
                val clearedPending = if (cur.pendingLeaderboardScore <= score) 0 else cur.pendingLeaderboardScore
                cur.copy(
                    pendingLeaderboardScore = clearedPending,
                    lastSubmittedBestScore = maxOf(cur.lastSubmittedBestScore, score)
                )
            }
            SubmitResult.SUBMITTED
        } else {
            queuePending(score)
            SubmitResult.FAILED
        }
    }

    override suspend fun flushPendingScore(activity: Activity?): SubmitResult? {
        val pending = runCatching { settingsRepository.settings.first().pendingLeaderboardScore }.getOrDefault(0)
        if (pending <= 0) return null
        return submitScore(activity, pending, Long.MAX_VALUE)
    }

    override suspend fun loadMyRank(
        activity: Activity?,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        if (isRobolectric || activity == null || !GamesIds.isConfigured() || !_signedIn.value) {
            return _myRank.value
        }
        val now = nowMs()
        val cached = myRankCache[span]
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs < CACHE_TTL_MS) {
            if (span == LeaderboardSpan.ALL_TIME) _myRank.value = cached.rank
            return cached.rank
        }

        val annotated = runCatching {
            PlayGames.getLeaderboardsClient(activity)
                .loadCurrentPlayerLeaderboardScore(
                    GamesIds.LEADERBOARD_WORLD,
                    span.pgsSpan,
                    LeaderboardVariant.COLLECTION_PUBLIC
                )
                .awaitOrNull(10_000L)
        }.getOrNull()

        val lbScore = annotated?.get()
        val parsed = if (lbScore != null && lbScore.rank > 0L) {
            MyRank(
                rank = lbScore.rank,
                score = lbScore.rawScore,
                totalPlayers = null
            )
        } else {
            null
        }
        myRankCache[span] = CachedMyRank(parsed, now)
        if (span == LeaderboardSpan.ALL_TIME) {
            _myRank.value = parsed
        }
        return parsed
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
        if (isRobolectric || activity == null || !GamesIds.isConfigured() || !_signedIn.value) {
            return emptyList()
        }
        val key = CacheKey(span, view)
        val now = nowMs()
        val cached = rowsCache[key]
        if (!forceRefresh && cached != null && now - cached.fetchedAtMs < CACHE_TTL_MS) {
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
        }.getOrNull() ?: return cached?.rows ?: emptyList()

        val scoresWrapper = annotated.get() ?: return cached?.rows ?: emptyList()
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
        const val SUBMIT_COOLDOWN_MS = 5_000L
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

    var shouldSucceedSignIn: Boolean = false
    var simulateSubmitFailure: Boolean = false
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
        if (!_signedIn.value) {
            settingsRepository?.update { cur ->
                if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                    cur.copy(pendingLeaderboardScore = score)
                } else cur
            }
            return SubmitResult.SKIPPED_NOT_SIGNED_IN
        }
        if (simulateSubmitFailure) {
            settingsRepository?.update { cur ->
                if (score > cur.pendingLeaderboardScore && score > cur.lastSubmittedBestScore) {
                    cur.copy(pendingLeaderboardScore = score)
                } else cur
            }
            return SubmitResult.FAILED
        }
        submittedScores.add(score)
        settingsRepository?.update { cur ->
            val clearedPending = if (cur.pendingLeaderboardScore <= score) 0 else cur.pendingLeaderboardScore
            cur.copy(
                pendingLeaderboardScore = clearedPending,
                lastSubmittedBestScore = maxOf(cur.lastSubmittedBestScore, score)
            )
        }
        return SubmitResult.SUBMITTED
    }

    override suspend fun flushPendingScore(activity: Activity?): SubmitResult? {
        val pending = runCatching { settingsRepository?.settings?.first()?.pendingLeaderboardScore ?: 0 }.getOrDefault(0)
        if (pending <= 0) return null
        return submitScore(activity, pending, Long.MAX_VALUE)
    }

    override suspend fun loadMyRank(
        activity: Activity?,
        span: LeaderboardSpan,
        forceRefresh: Boolean
    ): MyRank? {
        _myRank.value = fakeMyRank
        return fakeMyRank
    }

    override suspend fun loadTop(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> = fakeTopRows.take(limit)

    override suspend fun loadAroundMe(
        activity: Activity?,
        span: LeaderboardSpan,
        limit: Int,
        forceRefresh: Boolean
    ): List<RankRow> = fakeAroundRows.take(limit)
}
