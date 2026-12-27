package com.example.twin.platform.social

import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.data.prefs.SocialStore
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.BackendSelfTestStatus
import com.example.twin.domain.social.BackendSelfTestStep
import com.example.twin.domain.social.BackendStatusInfo
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestsSnapshot
import com.example.twin.domain.social.FriendsLeaderboardSnapshot
import com.example.twin.domain.social.GiftRecord
import com.example.twin.domain.social.GoogleSignInResult
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.PassedRivalInfo
import com.example.twin.domain.social.PendingInvite
import com.example.twin.domain.social.PlayerPublicProfile
import com.example.twin.domain.social.PlayerSearchResult
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Release-safe fallback used when a release build lacks Firebase configuration (`google-services.json`
 * or `ENABLE_REAL_SOCIAL = false`). Never fabricates fake online players, friends, or challenges.
 */
class UnavailableSocialBackend(
    private val store: SocialStore,
    private val unavailableMessage: String = "Online features unavailable"
) : SocialBackend {

    override val isRealBackend: Boolean = false
    override val isAvailable: Boolean = false

    private val _backendStatus = MutableStateFlow(
        BackendStatusInfo(
            backendLabel = "UNAVAILABLE",
            isRealBackend = false,
            firebaseProjectId = null,
            uidPrefix = null,
            appCheckStatus = "Disabled",
            lastError = unavailableMessage
        )
    )
    override val backendStatus: StateFlow<BackendStatusInfo> = _backendStatus.asStateFlow()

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

    private fun <T> unavailable(): Result<T> =
        Result.failure(SocialException(SocialErrorReason.NETWORK_ERROR, unavailableMessage))

    override suspend fun restoreLocalSession() {
        _profile.value = null
        _pendingRequestCount.value = 0
        _pendingRequestPreviewName.value = null
        _outgoingPendingUids.value = emptySet()
        _incomingChallengeCount.value = 0
    }

    override suspend fun ensureSignedIn(): Result<String> = unavailable()

    override suspend fun createProfile(
        nickname: String,
        avatarOrb: String,
        localBestScore: Int,
        lifetimeRuns: Int,
        country: String,
        discoverable: Boolean,
        showOnWorldBoard: Boolean
    ): Result<SocialProfile> = unavailable()

    override suspend fun updateProfile(
        nickname: String,
        avatarOrb: String,
        discoverable: Boolean?,
        country: String?,
        showOnWorldBoard: Boolean?
    ): Result<SocialProfile> = unavailable()

    override suspend fun setDiscoverable(discoverable: Boolean): Result<SocialProfile> = unavailable()

    override suspend fun setShowOnWorldBoard(showOnWorldBoard: Boolean): Result<SocialProfile> = unavailable()

    override suspend fun submitBest(
        score: Int,
        lifetimeRuns: Int?,
        durationMs: Long,
        runHash: String?
    ): Result<Unit> = unavailable()

    override suspend fun claimLocalBest(score: Int, durationMs: Long, runHash: String?): Result<Unit> = unavailable()

    override suspend fun flushPendingBest(): Result<Unit> = unavailable()

    override suspend fun deleteProfile(): Result<Unit> = unavailable()

    override suspend fun reauthenticateWithGoogleAndDelete(idToken: String): Result<Unit> = unavailable()

    override suspend fun signInOrLinkWithGoogle(idToken: String, confirmSwitch: Boolean): Result<GoogleSignInResult> =
        unavailable()

    override suspend fun signOutSocial(clearDeviceCredentialState: (suspend () -> Unit)?): Result<Unit> =
        unavailable()

    override suspend fun getPlayerPublicProfile(targetUid: String): Result<PlayerPublicProfile> =
        unavailable()

    override suspend fun markLocalProfileNoticeSeen() {
        store.update { it.copy(seenLocalProfileNotice = true) }
    }

    override suspend fun queuePendingInvite(raw: String) = Unit

    override suspend fun clearPendingInvite() {
        store.update { it.copy(pendingInviteRaw = "") }
        _pendingInvite.value = null
    }

    override suspend fun findPlayerByCode(rawCode: String): Result<FriendLookupResult> = unavailable()

    override suspend fun searchPlayersByName(query: String): Result<List<PlayerSearchResult>> = unavailable()

    override suspend fun sendFriendRequest(targetUid: String, source: FriendRequestSource): Result<Unit> = unavailable()

    override suspend fun loadFriendRequests(forceRefresh: Boolean): Result<FriendRequestsSnapshot> = unavailable()

    override suspend fun respondToFriendRequest(requestId: String, accept: Boolean, block: Boolean): Result<Unit> =
        unavailable()

    override suspend fun loadFriendsLeaderboard(
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<FriendsLeaderboardSnapshot> = unavailable()

    override suspend fun loadWorldLeaderboard(
        metric: LeaderboardMetric,
        countryCode: String?,
        forceRefresh: Boolean
    ): Result<WorldLeaderboardSnapshot> = unavailable()

    override suspend fun removeFriend(targetUid: String): Result<Unit> = unavailable()

    override suspend fun blockUser(targetUid: String): Result<Unit> = unavailable()

    override suspend fun reportUser(targetUid: String, reason: ReportReason): Result<Unit> = unavailable()

    override suspend fun createSquad(name: String): Result<SquadSummary> = unavailable()

    override suspend fun joinSquad(rawCode: String): Result<SquadSummary> = unavailable()

    override suspend fun loadMySquads(forceRefresh: Boolean): Result<List<SquadSummary>> = unavailable()

    override suspend fun loadSquadDetail(
        squadId: String,
        metric: LeaderboardMetric,
        forceRefresh: Boolean
    ): Result<SquadDetail> = unavailable()

    override suspend fun leaveSquad(squadId: String): Result<Unit> = unavailable()

    override suspend fun renameSquad(squadId: String, newName: String): Result<Unit> = unavailable()

    override suspend fun removeSquadMember(squadId: String, memberUid: String): Result<Unit> = unavailable()

    override suspend fun findActiveChallengeForFriend(toUid: String): ChallengeRecord? = null

    override suspend fun createChallenge(
        score: Int,
        toUid: String?,
        replaceExisting: Boolean
    ): Result<ChallengeRecord> = unavailable()

    override suspend fun createOrReuseChallenge(score: Int): Result<ChallengeRecord> = unavailable()

    override suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord> = unavailable()

    override suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean): Result<ChallengeRecord> =
        unavailable()

    override suspend fun startChallengeRun(challenge: ChallengeRecord) = Unit

    override suspend fun consumeChallengeAttemptStart(): Result<Unit> = unavailable()

    override suspend fun giveUpChallenge(challengeId: String): Result<ChallengeRecord> = unavailable()

    override fun clearActiveChallenge() {
        _activeChallenge.value = null
    }

    override suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?> = unavailable()

    override suspend fun flushPendingChallengeAttempts(): Result<Unit> = unavailable()

    override suspend fun loadMyChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = unavailable()

    override suspend fun loadIncomingChallenges(forceRefresh: Boolean): Result<List<ChallengeRecord>> = unavailable()

    override suspend fun deleteChallenge(challengeId: String): Result<Unit> = unavailable()

    override suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord> = unavailable()

    override fun clearLastChallengeOutcome() {
        _lastChallengeOutcome.value = null
    }

    override suspend fun bestFriendRival(myBest: Int): RivalPromptInfo? = null

    override suspend fun checkAndRecordRankImprovement(newScore: Int, previousBest: Int?): PassedRivalInfo? = null

    override fun clearPassedRival() {
        _lastPassedRival.value = null
    }

    override suspend fun syncFcmToken(token: String?): Result<Unit> = unavailable()

    override suspend fun clearFcmToken(): Result<Unit> = unavailable()

    override suspend fun sendGift(toUid: String): Result<GiftRecord> = unavailable()

    override suspend fun loadIncomingGifts(forceRefresh: Boolean): Result<List<GiftRecord>> = unavailable()

    override suspend fun loadSentGiftRecipientUidsToday(forceRefresh: Boolean): Result<Set<String>> = unavailable()

    override suspend fun claimGift(giftId: String): Result<GiftRecord> = unavailable()

    override suspend fun runBackendSelfTest(): List<BackendSelfTestStep> = listOf(
        BackendSelfTestStep("Backend check", BackendSelfTestStatus.FAIL, unavailableMessage)
    )
}
