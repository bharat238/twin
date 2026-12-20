package com.example.twin.platform.social

import com.example.twin.domain.social.SocialConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

sealed interface FriendDocFetchResult {
    data class Found(val player: RawSocialPlayer) : FriendDocFetchResult
    data object Missing : FriendDocFetchResult
    data class Failed(val error: Throwable? = null) : FriendDocFetchResult
}

data class FriendBatchFetchResult(
    val players: List<RawSocialPlayer>,
    val missingFriendIds: Set<String>,
    val failedFriendIds: Set<String>,
    val fetchedIds: List<String>
)

/**
 * Fetches [meUid] plus up to [maxFriends] friend profiles via individual `users/{uid}` document
 * `get()` calls (never `whereIn(FieldPath.documentId(), ...)`), bounded to [concurrency] parallel
 * requests and [perCallTimeoutMs] per document.
 *
 * Only friend docs confirmed missing (`exists() == false`) are added to [FriendBatchFetchResult.missingFriendIds]
 * for edge pruning; transient timeouts/errors keep the friend edge intact.
 */
suspend fun fetchFriendProfilesIndividually(
    meUid: String,
    friendIds: List<String>,
    maxFriends: Int = SocialConfig.FRIENDS_FETCH_BATCH_LIMIT,
    concurrency: Int = SocialConfig.FRIENDS_FETCH_CONCURRENCY,
    perCallTimeoutMs: Long = SocialConfig.FRIENDS_FETCH_TIMEOUT_MS,
    fetchDoc: suspend (String) -> FriendDocFetchResult
): FriendBatchFetchResult = coroutineScope {
    val boundedFriends = friendIds
        .filter { it.isNotBlank() && it != meUid }
        .distinct()
        .take(maxFriends.coerceAtLeast(0))
    val targets = (listOf(meUid) + boundedFriends).filter { it.isNotBlank() }.distinct()
    val semaphore = Semaphore(concurrency.coerceAtLeast(1))

    val results = targets.map { targetUid ->
        async {
            semaphore.withPermit {
                val res = try {
                    withTimeoutOrNull(perCallTimeoutMs.coerceAtLeast(1L)) {
                        fetchDoc(targetUid)
                    } ?: FriendDocFetchResult.Failed(null)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    FriendDocFetchResult.Failed(err)
                }
                targetUid to res
            }
        }
    }.awaitAll()

    val players = mutableListOf<RawSocialPlayer>()
    val missingFriends = LinkedHashSet<String>()
    val failedFriends = LinkedHashSet<String>()
    for ((targetUid, res) in results) {
        when (res) {
            is FriendDocFetchResult.Found -> players.add(res.player)
            FriendDocFetchResult.Missing -> if (targetUid != meUid) missingFriends.add(targetUid)
            is FriendDocFetchResult.Failed -> if (targetUid != meUid) failedFriends.add(targetUid)
        }
    }
    FriendBatchFetchResult(
        players = players,
        missingFriendIds = missingFriends,
        failedFriendIds = failedFriends,
        fetchedIds = targets
    )
}
