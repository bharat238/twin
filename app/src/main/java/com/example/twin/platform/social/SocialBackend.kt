package com.example.twin.platform.social

import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.domain.social.ActiveChallengeRun
import com.example.twin.domain.social.BackendSelfTestStep
import com.example.twin.domain.social.BackendStatusInfo
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.CountryUtils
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
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Abstraction for Twin's social layer (Profile, Friends, Squads, Challenges).
 * Backed by [FirebaseSocialBackend] when Firebase is configured, [UnavailableSocialBackend] in
 * unconfigured release builds, or [FakeSocialBackend] offline / in debug & tests.
 */
interface SocialBackend {
    val isRealBackend: Boolean
    val isAvailable: Boolean get() = true
    val backendStatus: StateFlow<BackendStatusInfo>
    val profile: StateFlow<SocialProfile?>
    val localState: Flow<SocialLocalState>
    val pendingInvite: StateFlow<PendingInvite?>
    val pendingRequestCount: StateFlow<Int>
    val pendingRequestPreviewName: StateFlow<String?>
    val outgoingPendingUids: StateFlow<Set<String>>
    val incomingChallengeCount: StateFlow<Int>
    val incomingGiftCount: StateFlow<Int>
    val activeChallenge: StateFlow<ActiveChallengeRun?>
    val lastChallengeOutcome: StateFlow<ChallengeAttemptOutcome?>
    val lastPassedRival: StateFlow<PassedRivalInfo?>

    suspend fun restoreLocalSession()
    suspend fun retryCloudBestRestoreIfNeeded(): Result<Unit> = Result.success(Unit)
    suspend fun syncWallet(): Result<Unit> = Result.success(Unit)
    suspend fun ensureSignedIn(): Result<String>

    suspend fun createProfile(
        nickname: String,
        avatarOrb: String,
        localBestScore: Int,
        lifetimeRuns: Int,
        country: String = CountryUtils.defaultCountryCode(),
        discoverable: Boolean = true,
        showOnWorldBoard: Boolean = true
    ): Result<SocialProfile>

    suspend fun updateProfile(
        nickname: String,
        avatarOrb: String,
        discoverable: Boolean? = null,
        country: String? = null,
        showOnWorldBoard: Boolean? = null
    ): Result<SocialProfile>
    suspend fun setDiscoverable(discoverable: Boolean): Result<SocialProfile>
    suspend fun setShowOnWorldBoard(showOnWorldBoard: Boolean): Result<SocialProfile>
    suspend fun submitBest(
        score: Int,
        lifetimeRuns: Int? = null,
        durationMs: Long = 0L,
        runHash: String? = null
    ): Result<Unit>
    suspend fun claimLocalBest(score: Int, durationMs: Long, runHash: String? = null): Result<Unit>
    suspend fun flushPendingBest(): Result<Unit>
    suspend fun deleteProfile(): Result<Unit>
    suspend fun reauthenticateWithGoogleAndDelete(idToken: String): Result<Unit>
    suspend fun signInOrLinkWithGoogle(idToken: String, confirmSwitch: Boolean = false): Result<GoogleSignInResult>
    suspend fun signOutSocial(clearDeviceCredentialState: (suspend () -> Unit)? = null): Result<Unit>
    suspend fun getPlayerPublicProfile(targetUid: String): Result<PlayerPublicProfile>

    suspend fun markLocalProfileNoticeSeen()
    suspend fun queuePendingInvite(raw: String)
    suspend fun clearPendingInvite()

    // P2 / M1: Friends (code + name search + consent-based request flow)
    suspend fun findPlayerByCode(rawCode: String): Result<FriendLookupResult>
    suspend fun searchPlayersByName(query: String): Result<List<PlayerSearchResult>>
    suspend fun sendFriendRequest(
        targetUid: String,
        source: FriendRequestSource = FriendRequestSource.CODE
    ): Result<Unit>
    suspend fun loadFriendRequests(forceRefresh: Boolean = false): Result<FriendRequestsSnapshot>
    suspend fun respondToFriendRequest(
        requestId: String,
        accept: Boolean,
        block: Boolean = false
    ): Result<Unit>
    suspend fun loadFriendsLeaderboard(
        metric: LeaderboardMetric,
        forceRefresh: Boolean = false
    ): Result<FriendsLeaderboardSnapshot>
    suspend fun loadWorldLeaderboard(
        metric: LeaderboardMetric,
        countryCode: String? = null,
        forceRefresh: Boolean = false
    ): Result<WorldLeaderboardSnapshot>
    suspend fun removeFriend(targetUid: String): Result<Unit>
    suspend fun blockUser(targetUid: String): Result<Unit>
    suspend fun reportUser(targetUid: String, reason: ReportReason): Result<Unit>

    // P3: Squads
    suspend fun createSquad(name: String): Result<SquadSummary>
    suspend fun joinSquad(rawCode: String): Result<SquadSummary>
    suspend fun loadMySquads(forceRefresh: Boolean = false): Result<List<SquadSummary>>
    suspend fun loadSquadDetail(
        squadId: String,
        metric: LeaderboardMetric,
        forceRefresh: Boolean = false
    ): Result<SquadDetail>
    suspend fun leaveSquad(squadId: String): Result<Unit>
    suspend fun renameSquad(squadId: String, newName: String): Result<Unit>
    suspend fun removeSquadMember(squadId: String, memberUid: String): Result<Unit>

    // P4: Challenges
    suspend fun findActiveChallengeForFriend(toUid: String): ChallengeRecord? = null
    suspend fun createChallenge(
        score: Int,
        toUid: String? = null,
        replaceExisting: Boolean = false
    ): Result<ChallengeRecord>
    suspend fun createOrReuseChallenge(score: Int): Result<ChallengeRecord>
    suspend fun getChallengeByCode(rawCode: String): Result<ChallengeRecord>
    suspend fun acceptChallenge(challengeId: String, alsoAddFriend: Boolean = false): Result<ChallengeRecord>
    suspend fun startChallengeRun(challenge: ChallengeRecord)
    suspend fun consumeChallengeAttemptStart(): Result<Unit> = Result.success(Unit)
    suspend fun giveUpChallenge(challengeId: String): Result<ChallengeRecord>
    fun clearActiveChallenge()
    suspend fun recordChallengeAttempt(score: Int): Result<ChallengeAttemptOutcome?>
    suspend fun flushPendingChallengeAttempts(): Result<Unit> = Result.success(Unit)
    suspend fun loadMyChallenges(forceRefresh: Boolean = false): Result<List<ChallengeRecord>>
    suspend fun loadIncomingChallenges(forceRefresh: Boolean = false): Result<List<ChallengeRecord>>
    suspend fun deleteChallenge(challengeId: String): Result<Unit>
    suspend fun createRematch(previous: ChallengeRecord): Result<ChallengeRecord>
    fun clearLastChallengeOutcome()

    // P5/P6 Helpers
    suspend fun bestFriendRival(myBest: Int): RivalPromptInfo?
    suspend fun checkAndRecordRankImprovement(newScore: Int, previousBest: Int? = null): PassedRivalInfo?
    fun clearPassedRival()

    // M5: Optional FCM push token (owner-only users/{uid}/private/fcm)
    suspend fun syncFcmToken(token: String? = null): Result<Unit>
    suspend fun clearFcmToken(): Result<Unit>

    // P6: Friend Gifts
    suspend fun sendGift(toUid: String): Result<GiftRecord>
    suspend fun loadIncomingGifts(forceRefresh: Boolean = false): Result<List<GiftRecord>>
    suspend fun loadSentGiftRecipientUidsToday(forceRefresh: Boolean = false): Result<Set<String>>
    suspend fun claimGift(giftId: String): Result<GiftRecord>

    // F1: Debug connection diagnostic (does not mutate scores)
    suspend fun runBackendSelfTest(): List<BackendSelfTestStep> = emptyList()
}
