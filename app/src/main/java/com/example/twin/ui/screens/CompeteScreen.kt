package com.example.twin.ui.screens

import android.content.Intent
import com.example.twin.platform.share.ShareCardLauncher
import com.example.twin.platform.share.ShareCardSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeRole
import com.example.twin.domain.social.ChallengeView
import com.example.twin.domain.social.ChallengeWaitingFor
import com.example.twin.domain.social.ChallengeWinner
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequest
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestsSnapshot
import com.example.twin.domain.social.FriendsLeaderboardSnapshot
import com.example.twin.domain.social.GiftRecord
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.PlayerSearchResult
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import com.example.twin.domain.social.challengeView
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class FriendsLoadBatch(
    val reqRes: Result<FriendRequestsSnapshot>,
    val lbRes: Result<FriendsLeaderboardSnapshot>,
    val chRes: Result<List<ChallengeRecord>>,
    val giftRes: Result<List<GiftRecord>>,
    val sentRes: Result<Set<String>>
)

private class CompeteTabCache {
    val worldSnapshots: MutableMap<String, WorldLeaderboardSnapshot> = HashMap()
    val worldLoadedKeys: MutableMap<String, String> = HashMap()

    var friendsSnapshot: FriendsLeaderboardSnapshot? = null
    var requestsSnapshot: FriendRequestsSnapshot? = null
    var challenges: List<ChallengeRecord> = emptyList()
    var incomingGifts: List<GiftRecord> = emptyList()
    var sentGiftUids: Set<String> = emptySet()
    var lastFriendsFetchKey: Triple<Boolean, LeaderboardMetric, Int>? = null

    var squads: List<SquadSummary> = emptyList()
    var lastSquadsFetchKey: Pair<Boolean, Int>? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompeteScreen(
    container: AppContainer,
    initialTab: Int = 0,
    initialFriendCode: String? = null,
    initialSquadCode: String? = null,
    onOpenProfile: () -> Unit,
    onOpenSquadDetail: (String) -> Unit,
    onOpenChallenge: (String) -> Unit,
    onStartChallengeRun: () -> Unit = {},
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val localProfile by container.twinRepository.observeProfile().collectAsStateWithLifecycle(
        initialValue = PlayerProfile()
    )

    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var didInitialResume by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!didInitialResume) {
            didInitialResume = true
            return@LifecycleEventEffect
        }
        refreshNonce++
    }
    var isRefreshing by remember { mutableStateOf(false) }
    var showCreateProfileSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    var sentChallengeUndoPair by remember { mutableStateOf<Pair<ChallengeRecord, String>?>(null) }
    val tabCache = remember { CompeteTabCache() }
    val worldListState = rememberLazyListState()
    val friendsListState = rememberLazyListState()
    val squadsListState = rememberLazyListState()

    val pendingRequestCount by container.socialBackend.pendingRequestCount.collectAsStateWithLifecycle()
    val incomingChallengeCount by container.socialBackend.incomingChallengeCount.collectAsStateWithLifecycle()

    LaunchedEffect(pendingRequestCount) {
        if (pendingRequestCount == 0) {
            com.example.twin.platform.notifications.TwinNotificationHelper.cancelFriendNotification(context)
        }
    }
    LaunchedEffect(incomingChallengeCount) {
        if (incomingChallengeCount == 0) {
            com.example.twin.platform.notifications.TwinNotificationHelper.cancelChallengeNotification(context)
        }
    }

    LaunchedEffect(initialTab) {
        selectedTab = initialTab.coerceIn(0, 2)
    }

    LaunchedEffect(sentChallengeUndoPair?.first?.id) {
        val pair = sentChallengeUndoPair ?: return@LaunchedEffect
        delay(5_000L)
        if (sentChallengeUndoPair?.first?.id == pair.first.id) {
            sentChallengeUndoPair = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                refreshNonce++
                isRefreshing = false
            },
            modifier = Modifier.fillMaxSize()
        ) {
        val itemWidthMod = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()
        val competeHeaderItems: LazyListScope.() -> Unit = {
            item(key = "compete_topbar", contentType = "topbar") {
                Box(modifier = itemWidthMod) {
                    TwinTopBar(
                        title = stringResource(R.string.compete_title),
                        onBack = onBack,
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        container.audioEngine.playUiTap()
                                        refreshNonce++
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("compete_refresh_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.lb_refresh),
                                        tint = colors.ink
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clickable {
                                            container.audioEngine.playUiTap()
                                            onOpenProfile()
                                        }
                                        .testTag("compete_profile_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OrbAvatarCircle(
                                        orbId = socialProfile?.avatarOrb ?: "orb_classic",
                                        label = socialProfile?.name ?: "+",
                                        size = 36.dp,
                                        desc = socialProfile?.let {
                                            stringResource(R.string.profile_avatar_desc, it.name)
                                        } ?: stringResource(R.string.profile_avatar_desc_none)
                                    )
                                }
                            }
                        }
                    )
                }
            }

            item(key = "compete_dev_banner", contentType = "banner") {
                Box(modifier = itemWidthMod.padding(top = 12.dp)) {
                    container.developerTools.CompeteBanner(container = container)
                }
            }

            item(key = "compete_tab_selector", contentType = "tabs") {
                TwinSegmentedControl(
                    options = listOf(
                        0 to stringResource(R.string.compete_tab_world),
                        1 to stringResource(R.string.compete_tab_friends),
                        2 to stringResource(R.string.compete_tab_squads)
                    ),
                    selected = selectedTab,
                    onSelect = { tab ->
                        container.audioEngine.playUiTap()
                        selectedTab = tab
                    },
                    modifier = itemWidthMod.padding(top = 12.dp, bottom = 12.dp).testTag("compete_tab_selector")
                )
            }
        }

        when (selectedTab) {
            0 -> {
                val worldState = rememberWorldLeaderboardUiState(
                    container = container,
                    refreshNonce = refreshNonce,
                    onRefreshRequested = { refreshNonce++ },
                    showCommunityWorldBoard = true,
                    onChallengeSent = { rec, targetName ->
                        sentChallengeUndoPair = rec to targetName
                    },
                    cachedWorldSnapshots = tabCache.worldSnapshots,
                    worldLoadedKeys = tabCache.worldLoadedKeys
                )
                LazyColumn(
                    state = worldListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .testTag("compete_world_list"),
                    contentPadding = PaddingValues(TwinTokens.ScreenPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top
                ) {
                    competeHeaderItems()
                    worldLeaderboardLazyItems(
                        state = worldState,
                        container = container,
                        onRefreshRequested = { refreshNonce++ },
                        showCommunityWorldBoard = true,
                        onOpenProfile = onOpenProfile,
                        itemModifier = itemWidthMod
                    )
                    item(key = "compete_bottom_spacer", contentType = "spacer") {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            1 -> FriendsTabBody(
                container = container,
                listState = friendsListState,
                headerItems = competeHeaderItems,
                itemWidthMod = itemWidthMod,
                hasProfile = socialProfile != null,
                myUid = socialProfile?.uid.orEmpty(),
                myName = socialProfile?.name.orEmpty(),
                myFriendCode = socialProfile?.friendCode,
                myBestScore = maxOf(localProfile.bestScore, socialProfile?.best ?: 0),
                initialFriendCode = initialFriendCode,
                refreshNonce = refreshNonce,
                tabCache = tabCache,
                snackbarHostState = snackbarHostState,
                onChallengeSent = { rec, targetName ->
                    sentChallengeUndoPair = rec to targetName
                },
                onRequestCreateProfile = { showCreateProfileSheet = true },
                onOpenChallenge = onOpenChallenge,
                onStartChallengeRun = onStartChallengeRun,
                onRefresh = { refreshNonce++ }
            )

            else -> SquadsTabBody(
                container = container,
                listState = squadsListState,
                headerItems = competeHeaderItems,
                itemWidthMod = itemWidthMod,
                hasProfile = socialProfile != null,
                initialSquadCode = initialSquadCode,
                refreshNonce = refreshNonce,
                tabCache = tabCache,
                onRequestCreateProfile = { showCreateProfileSheet = true },
                onOpenSquadDetail = onOpenSquadDetail
            )
        }
    }

        sentChallengeUndoPair?.let { (rec, targetName) ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.ink,
                contentColor = colors.card,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .widthIn(max = TwinTokens.MaxContentWidth)
                    .fillMaxWidth()
                    .testTag("challenge_sent_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.challenge_sent_to, targetName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.card,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            sentChallengeUndoPair = null
                            scope.launch {
                                container.socialBackend.deleteChallenge(rec.id)
                                refreshNonce++
                            }
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("challenge_sent_undo")
                    ) {
                        Text(
                            text = stringResource(R.string.challenge_sent_undo),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.laneA
                        )
                    }
                    TextButton(
                        onClick = {
                            sentChallengeUndoPair = null
                            shareChallengeRecord(context, rec)
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("challenge_sent_share_link")
                    ) {
                        Text(
                            text = stringResource(R.string.challenge_also_share_link),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.laneB
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }

    if (showCreateProfileSheet) {
        CreateProfileBottomSheet(
            container = container,
            onDismiss = { showCreateProfileSheet = false },
            onCreated = {
                showCreateProfileSheet = false
                refreshNonce++
                scope.launch {
                    val code = initialFriendCode
                    if (!code.isNullOrBlank()) {
                        container.socialBackend.findPlayerByCode(code)
                    }
                }
            }
        )
    }
}

@Composable
private fun FriendsTabBody(
    container: AppContainer,
    listState: LazyListState,
    headerItems: LazyListScope.() -> Unit,
    itemWidthMod: Modifier,
    hasProfile: Boolean,
    myUid: String,
    myName: String,
    myFriendCode: String?,
    myBestScore: Int,
    initialFriendCode: String?,
    refreshNonce: Int,
    tabCache: CompeteTabCache,
    snackbarHostState: SnackbarHostState,
    onChallengeSent: (ChallengeRecord, String) -> Unit,
    onRequestCreateProfile: () -> Unit,
    onOpenChallenge: (String) -> Unit,
    onStartChallengeRun: () -> Unit,
    onRefresh: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (!container.socialBackend.isAvailable) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            headerItems()
            item(key = "friends_unavailable", contentType = "banner") {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemWidthMod.testTag("friends_unavailable_card")
                ) {
                    Text(
                        text = stringResource(R.string.social_unavailable),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                }
            }
        }
        return
    }

    if (!hasProfile) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            headerItems()
            item(key = "friends_create_cta", contentType = "banner") {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemWidthMod.testTag("friends_create_cta_card")
                ) {
                    Text(
                        text = stringResource(R.string.friends_create_cta_title).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.friends_create_cta_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(12.dp))
                    TwinButton(
                        text = stringResource(R.string.profile_create_btn),
                        onClick = onRequestCreateProfile,
                        testTag = "friends_create_profile_button"
                    )
                }
            }
        }
        return
    }

    val outgoingPendingUids by container.socialBackend.outgoingPendingUids.collectAsStateWithLifecycle()

    var metric by rememberSaveable { mutableStateOf(LeaderboardMetric.THIS_WEEK) }
    var codeInput by remember(initialFriendCode) { mutableStateOf(initialFriendCode.orEmpty()) }
    var lookupResult by remember { mutableStateOf<FriendLookupResult?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var loadingFriends by remember { mutableStateOf(tabCache.friendsSnapshot == null) }
    var snapshot by remember { mutableStateOf(tabCache.friendsSnapshot) }
    var requestsSnapshot by remember { mutableStateOf(tabCache.requestsSnapshot) }
    var requestsExpanded by rememberSaveable { mutableStateOf(true) }
    var busyRequestId by remember { mutableStateOf<String?>(null) }
    var challenges by remember { mutableStateOf(tabCache.challenges) }
    var challengesLoadFailed by remember { mutableStateOf(false) }
    var challengeBusyUid by remember { mutableStateOf<String?>(null) }
    var incomingGifts by remember { mutableStateOf(tabCache.incomingGifts) }
    var sentGiftUids by remember { mutableStateOf(tabCache.sentGiftUids) }
    var giftsLoading by remember { mutableStateOf(tabCache.lastFriendsFetchKey == null) }
    var giftsLoadFailed by remember { mutableStateOf(false) }
    var busyGiftId by remember { mutableStateOf<String?>(null) }
    var sendingGiftUid by remember { mutableStateOf<String?>(null) }
    var nameQuery by remember { mutableStateOf("") }
    var searchNonce by remember { mutableIntStateOf(0) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchTooShort by remember { mutableStateOf(false) }
    var searchOffline by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchResults by remember { mutableStateOf<List<PlayerSearchResult>>(emptyList()) }
    var searchAddBusyUid by remember { mutableStateOf<String?>(null) }
    var confirmRemoveEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var confirmBlockEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var reportTargetEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var reportTargetRequest by remember { mutableStateOf<FriendRequest?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<String, FriendRequestSource>?>(null) }
    var confirmGiveUpChallenge by remember { mutableStateOf<ChallengeRecord?>(null) }
    var pendingReplaceChallenge by remember { mutableStateOf<Triple<FriendEntry, ChallengeRecord, Int>?>(null) }
    val liveLocalState by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = SocialLocalState())

    LaunchedEffect(liveLocalState.challengesCache) {
        if (liveLocalState.challengesCache.isNotEmpty() || challenges.isNotEmpty()) {
            challenges = liveLocalState.challengesCache
            tabCache.challenges = liveLocalState.challengesCache
        }
    }

    fun mapSocialError(err: Throwable): String {
        return when ((err as? SocialException)?.reason) {
            SocialErrorReason.ALREADY_ADDED -> context.getString(R.string.friends_already_friends)
            SocialErrorReason.ALREADY_REQUESTED -> context.getString(R.string.friends_already_requested)
            SocialErrorReason.RATE_LIMITED -> context.getString(R.string.friends_request_declined_wait)
            SocialErrorReason.NOT_FOUND -> context.getString(R.string.friends_player_gone)
            SocialErrorReason.CAP_REACHED -> context.getString(R.string.friend_list_full)
            else -> err.message ?: context.getString(R.string.menu_challenge_sub_offline)
        }
    }

    fun executeFriendChallenge(entry: FriendEntry, replaceExisting: Boolean) {
        if (challengeBusyUid != null) return
        challengeBusyUid = entry.uid
        actionError = null
        scope.launch {
            container.socialBackend.createChallenge(myBestScore, entry.uid, replaceExisting = replaceExisting)
                .onSuccess { rec ->
                    onChallengeSent(rec, entry.name)
                    onRefresh()
                }
                .onFailure { err ->
                    val reason = (err as? SocialException)?.reason
                    val msg = when (reason) {
                        SocialErrorReason.FRIEND_REQUIRED ->
                            context.getString(R.string.challenge_friend_add_first, entry.name)
                        SocialErrorReason.RATE_LIMITED ->
                            context.getString(R.string.challenge_toast_rate_limit)
                        else -> err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                    }
                    snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                }
            challengeBusyUid = null
        }
    }

    fun triggerFriendChallenge(entry: FriendEntry) {
        container.audioEngine.playUiTap()
        if (myBestScore < SocialConfig.CHALLENGE_MIN_SCORE) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.challenge_toast_need_score),
                    duration = SnackbarDuration.Short
                )
            }
            return
        }
        if (challengeBusyUid != null) return
        scope.launch {
            val existing = container.socialBackend.findActiveChallengeForFriend(entry.uid)
            if (existing != null && myBestScore > existing.targetScore) {
                pendingReplaceChallenge = Triple(entry, existing, myBestScore)
            } else {
                executeFriendChallenge(entry, replaceExisting = false)
            }
        }
    }

    fun triggerSendGift(entry: FriendEntry) {
        container.audioEngine.playUiTap()
        if (sendingGiftUid != null || entry.uid in sentGiftUids) return
        sendingGiftUid = entry.uid
        scope.launch {
            container.socialBackend.sendGift(entry.uid)
                .onSuccess { gift ->
                    val updatedSent = sentGiftUids + entry.uid
                    sentGiftUids = updatedSent
                    tabCache.sentGiftUids = updatedSent
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.gifts_sent_toast, gift.coinAmount, entry.name),
                        duration = SnackbarDuration.Short
                    )
                }
                .onFailure { err ->
                    val reason = (err as? SocialException)?.reason
                    val msg = when (reason) {
                        SocialErrorReason.FRIEND_REQUIRED -> context.getString(R.string.gifts_mutual_required)
                        SocialErrorReason.ALREADY_REQUESTED -> {
                            val updatedSent = sentGiftUids + entry.uid
                            sentGiftUids = updatedSent
                            tabCache.sentGiftUids = updatedSent
                            context.getString(R.string.gifts_already_sent_today)
                        }
                        SocialErrorReason.RATE_LIMITED -> context.getString(R.string.gifts_daily_limit)
                        SocialErrorReason.NETWORK_ERROR -> context.getString(R.string.gifts_offline)
                        else -> err.message ?: context.getString(R.string.gifts_offline)
                    }
                    snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                }
            sendingGiftUid = null
        }
    }

    LaunchedEffect(hasProfile, metric, refreshNonce) {
        val fetchKey = Triple(hasProfile, metric, refreshNonce)
        if (tabCache.lastFriendsFetchKey == fetchKey && tabCache.friendsSnapshot != null) {
            loadingFriends = false
            giftsLoading = false
            return@LaunchedEffect
        }
        loadingFriends = snapshot == null
        giftsLoading = tabCache.lastFriendsFetchKey == null
        val force = refreshNonce > 0
        val batch = coroutineScope {
            val reqDef = async { container.socialBackend.loadFriendRequests(forceRefresh = force) }
            val lbDef = async { container.socialBackend.loadFriendsLeaderboard(metric, forceRefresh = force) }
            val chDef = async { container.socialBackend.loadMyChallenges(forceRefresh = force) }
            val giftDef = async { container.socialBackend.loadIncomingGifts(forceRefresh = force) }
            val sentDef = async { container.socialBackend.loadSentGiftRecipientUidsToday(forceRefresh = force) }
            FriendsLoadBatch(
                reqRes = reqDef.await(),
                lbRes = lbDef.await(),
                chRes = chDef.await(),
                giftRes = giftDef.await(),
                sentRes = sentDef.await()
            )
        }
        batch.reqRes.onSuccess { reqs ->
            requestsSnapshot = reqs
            tabCache.requestsSnapshot = reqs
            if (reqs.capBlockedCount > 0 && actionError == null) {
                actionError = context.getString(R.string.friend_list_full)
            }
        }
        batch.lbRes.onSuccess {
            snapshot = it
            tabCache.friendsSnapshot = it
        }.onFailure { if (snapshot == null) actionError = mapSocialError(it) }
        challengesLoadFailed = batch.chRes.isFailure || batch.lbRes.isFailure
        val loadedChallenges = batch.chRes.getOrDefault(emptyList())
        challenges = loadedChallenges
        tabCache.challenges = loadedChallenges
        batch.giftRes.onSuccess {
            incomingGifts = it
            tabCache.incomingGifts = it
            giftsLoadFailed = false
        }.onFailure {
            giftsLoadFailed = true
        }
        batch.sentRes.onSuccess {
            sentGiftUids = it
            tabCache.sentGiftUids = it
        }
        tabCache.lastFriendsFetchKey = fetchKey
        giftsLoading = false
        loadingFriends = false
    }

    LaunchedEffect(initialFriendCode, hasProfile) {
        val prefill = initialFriendCode?.trim()
        if (hasProfile && !prefill.isNullOrBlank()) {
            actionError = null
            container.socialBackend.findPlayerByCode(prefill)
                .onSuccess { lookupResult = it }
                .onFailure { actionError = mapSocialError(it) }
        }
    }

    var lastCompletedQuery by remember { mutableStateOf("") }

    LaunchedEffect(nameQuery, refreshNonce, searchNonce, hasProfile) {
        if (!hasProfile) return@LaunchedEffect
        val trimmed = nameQuery.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty()) {
            if (lastCompletedQuery.isNotEmpty() || searchResults.isNotEmpty() || searchTooShort || searchOffline || searchError != null || searchLoading) {
                lastCompletedQuery = ""
                searchTooShort = false
                searchLoading = false
                searchOffline = false
                searchError = null
                searchResults = emptyList()
            }
            return@LaunchedEffect
        }
        if (trimmed.length < SocialConfig.NAME_SEARCH_MIN_CHARS) {
            lastCompletedQuery = ""
            searchTooShort = true
            searchLoading = false
            searchOffline = false
            searchError = null
            searchResults = emptyList()
            return@LaunchedEffect
        }
        val queryChanged = trimmed != lastCompletedQuery
        searchTooShort = false
        searchOffline = false
        searchError = null
        if (queryChanged) {
            searchLoading = true
            delay(SocialConfig.NAME_SEARCH_DEBOUNCE_MS)
        }
        container.socialBackend.searchPlayersByName(trimmed)
            .onSuccess { list ->
                lastCompletedQuery = trimmed
                searchResults = list
                searchOffline = false
                searchError = null
            }
            .onFailure { err ->
                searchResults = emptyList()
                val reason = (err as? SocialException)?.reason
                if (reason == SocialErrorReason.NETWORK_ERROR) {
                    searchOffline = true
                    searchError = null
                } else {
                    searchOffline = false
                    searchError = err.message ?: context.getString(R.string.friends_search_error)
                }
            }
        searchLoading = false
    }

    val incomingRequests = requestsSnapshot?.incoming.orEmpty()
    val snap = snapshot
    val friendNamesByUid = remember(snapshot) {
        snapshot?.entries.orEmpty().associate { it.uid to it.name }
    }
    val nowMs = System.currentTimeMillis()
    val challengeViews = remember(challenges, myUid, refreshNonce) {
        challenges.map { challengeView(it, myUid, nowMs) }
    }
    val incomingViews = remember(challengeViews) {
        challengeViews.filter {
            ((it.role == ChallengeRole.RECEIVER && it.myBest == null) ||
                it.role == ChallengeRole.UNCLAIMED_VIEWER) &&
                it.waitingFor == ChallengeWaitingFor.ME
        }
    }
    val inProgressViews = remember(challengeViews) {
        challengeViews.filter {
            it.role == ChallengeRole.RECEIVER &&
                it.waitingFor == ChallengeWaitingFor.ME &&
                it.myBest != null
        }
    }
    val sentViews = remember(challengeViews) {
        challengeViews.filter {
            it.role == ChallengeRole.SENDER &&
                it.waitingFor == ChallengeWaitingFor.THEM &&
                !it.expired
        }
    }
    val finishedViews = remember(challengeViews) {
        challengeViews.filter {
            (it.waitingFor == ChallengeWaitingFor.DONE || it.expired) &&
                !(it.record.toUid == null && it.expired)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("compete_friends_list"),
        contentPadding = PaddingValues(TwinTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        headerItems()

    if (incomingRequests.isNotEmpty()) {
        item(key = "friends_requests_card", contentType = "friends_requests") {
        TwinCard(
            containerColor = colors.laneB,
            modifier = itemWidthMod.padding(bottom = 12.dp).testTag("friends_requests_section")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { requestsExpanded = !requestsExpanded }
                    .testTag("friends_requests_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.friend_requests_title, incomingRequests.size).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
                Icon(
                    imageVector = if (requestsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.friend_requests_title, incomingRequests.size),
                    tint = colors.ink
                )
            }
            if (requestsExpanded) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    incomingRequests.forEach { req ->
                        FriendRequestRow(
                            request = req,
                            busy = busyRequestId == req.id,
                            onInspect = { detailTarget = req.fromUid to FriendRequestSource.CODE },
                            onAccept = {
                                busyRequestId = req.id
                                actionError = null
                                actionFeedback = null
                                scope.launch {
                                    container.socialBackend.respondToFriendRequest(req.id, accept = true, block = false)
                                        .onSuccess {
                                            actionFeedback = "${req.fromName} added!"
                                            onRefresh()
                                        }
                                        .onFailure { actionError = mapSocialError(it) }
                                    busyRequestId = null
                                }
                            },
                            onDecline = {
                                busyRequestId = req.id
                                actionError = null
                                actionFeedback = null
                                scope.launch {
                                    container.socialBackend.respondToFriendRequest(req.id, accept = false, block = false)
                                        .onSuccess { onRefresh() }
                                        .onFailure { actionError = mapSocialError(it) }
                                    busyRequestId = null
                                }
                            },
                            onBlock = {
                                busyRequestId = req.id
                                actionError = null
                                actionFeedback = null
                                scope.launch {
                                    container.socialBackend.respondToFriendRequest(req.id, accept = false, block = true)
                                        .onSuccess { onRefresh() }
                                        .onFailure { actionError = mapSocialError(it) }
                                    busyRequestId = null
                                }
                            },
                            onReport = { reportTargetRequest = req }
                        )
                    }
                }
            }
        }
        }
    }

    item(key = "friends_search_card", contentType = "friends_search") {
    TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp).testTag("friends_search_card")) {
        Text(
            text = stringResource(R.string.friends_search_title).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = nameQuery,
            onValueChange = { if (it.length <= 24) nameQuery = it },
            label = { Text(stringResource(R.string.friends_search_hint)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("friends_search")
        )
        when {
            searchTooShort -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.friends_search_min_chars),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    modifier = Modifier.testTag("friends_search_min_chars")
                )
            }
            searchLoading -> {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("friends_search_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(28.dp))
                }
            }
            searchOffline -> {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.friends_search_offline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("friends_search_offline")
                    )
                    TextButton(
                        onClick = { searchNonce++ },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("friends_search_retry")
                    ) {
                        Text(stringResource(R.string.friends_search_retry).uppercase(), color = colors.orbA)
                    }
                }
            }
            searchError != null -> {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = searchError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.orbA,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("friends_search_error")
                    )
                    TextButton(
                        onClick = { searchNonce++ },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("friends_search_retry")
                    ) {
                        Text(stringResource(R.string.friends_search_retry).uppercase(), color = colors.orbA)
                    }
                }
            }
            nameQuery.trim().length >= SocialConfig.NAME_SEARCH_MIN_CHARS && searchResults.isEmpty() -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.friends_search_empty, nameQuery.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.testTag("friends_search_empty")
                )
            }
            searchResults.isNotEmpty() -> {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    searchResults.forEach { item ->
                        val isPending = item.isPendingOutgoing || item.uid in outgoingPendingUids
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.bg)
                                .border(1.dp, colors.ink.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("friends_search_row_${item.uid}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        container.audioEngine.playUiTap()
                                        detailTarget = item.uid to FriendRequestSource.NAME_SEARCH
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OrbAvatarCircle(
                                    orbId = item.avatarOrb,
                                    label = item.name,
                                    size = 36.dp,
                                    desc = item.name
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.name} #${item.codeSuffix}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${CountryUtils.flagEmoji(item.country)} ${item.country} · ${stringResource(R.string.best_label, item.best)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.muted,
                                        maxLines = 1
                                    )
                                }
                            }
                            when {
                                item.isFriend -> {
                                    TwinChip(
                                        text = stringResource(R.string.friends_search_badge_friends),
                                        containerColor = colors.laneB,
                                        modifier = Modifier.testTag("friends_search_friends_${item.uid}")
                                    )
                                }
                                isPending -> {
                                    TwinChip(
                                        text = stringResource(R.string.friends_search_badge_requested),
                                        containerColor = colors.laneA,
                                        modifier = Modifier.testTag("friends_search_requested_${item.uid}")
                                    )
                                }
                                else -> {
                                    TwinButton(
                                        text = stringResource(R.string.friends_search_add_btn),
                                        onClick = {
                                            if (searchAddBusyUid != null) return@TwinButton
                                            searchAddBusyUid = item.uid
                                            actionError = null
                                            actionFeedback = null
                                            scope.launch {
                                                container.socialBackend.sendFriendRequest(
                                                    targetUid = item.uid,
                                                    source = FriendRequestSource.NAME_SEARCH
                                                ).onSuccess {
                                                    actionFeedback = context.getString(R.string.friend_request_sent, item.name)
                                                    onRefresh()
                                                }.onFailure { err ->
                                                    actionError = mapSocialError(err)
                                                }
                                                searchAddBusyUid = null
                                            }
                                        },
                                        enabled = searchAddBusyUid != item.uid,
                                        style = TwinButtonStyle.SECONDARY,
                                        minHeight = 48.dp,
                                        modifier = Modifier.width(96.dp),
                                        testTag = "friends_search_add_${item.uid}"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    item(key = "friends_add_code_card", contentType = "friends_add_code") {
    TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
        OutlinedTextField(
            value = codeInput,
            onValueChange = {
                codeInput = it.uppercase()
                actionError = null
            },
            label = { Text(stringResource(R.string.friends_add_code_hint)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("friends_code_input")
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TwinButton(
                text = stringResource(R.string.friends_find_btn),
                onClick = {
                    container.audioEngine.playUiTap()
                    actionError = null
                    actionFeedback = null
                    scope.launch {
                        container.socialBackend.findPlayerByCode(codeInput)
                            .onSuccess { lookupResult = it }
                            .onFailure { err ->
                                lookupResult = null
                                actionError = mapSocialError(err)
                            }
                    }
                },
                enabled = codeInput.trim().length >= 6,
                modifier = Modifier.weight(1f),
                testTag = "friends_find_button"
            )
            TwinButton(
                text = stringResource(R.string.profile_share_invite),
                onClick = {
                    val code = myFriendCode.orEmpty()
                    val link = CodeUtils.buildFriendShareLink(BuildConfig.APPLICATION_ID, code)
                    val msg = if (myName.isNotBlank()) {
                        context.getString(R.string.friend_share_message_with_score, myBestScore, code, link, myName)
                    } else {
                        context.getString(R.string.friend_share_message, code, link)
                    }
                    ShareCardLauncher.share(
                        context = context,
                        spec = ShareCardSpec.FriendInviteCard(
                            playerName = myName,
                            friendCode = code,
                            bestScore = myBestScore
                        ),
                        message = msg,
                        chooserTitle = context.getString(R.string.profile_share_invite)
                    )
                },
                style = TwinButtonStyle.SECONDARY,
                modifier = Modifier.weight(1f),
                testTag = "friends_share_invite_button"
            )
        }

        lookupResult?.let { target ->
            Spacer(Modifier.height(10.dp))
            TwinCard(
                containerColor = colors.laneA,
                modifier = Modifier.testTag("friends_lookup_confirm_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrbAvatarCircle(
                        orbId = target.avatarOrb,
                        label = target.name,
                        size = 40.dp,
                        desc = target.name
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.friends_confirm_add, target.name, target.best),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink
                        )
                        Text(
                            text = target.friendCode,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                val alreadyPending = target.uid in outgoingPendingUids
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TwinButton(
                        text = if (alreadyPending) {
                            stringResource(R.string.friends_already_requested)
                        } else {
                            stringResource(R.string.friends_send_request_btn)
                        },
                        onClick = {
                            actionError = null
                            actionFeedback = null
                            scope.launch {
                                container.socialBackend.sendFriendRequest(target.uid, FriendRequestSource.CODE)
                                    .onSuccess {
                                        lookupResult = null
                                        codeInput = ""
                                        actionFeedback = context.getString(R.string.friend_request_sent, target.name)
                                        onRefresh()
                                    }
                                    .onFailure { actionError = mapSocialError(it) }
                            }
                        },
                        enabled = !alreadyPending,
                        modifier = Modifier.weight(1f),
                        testTag = "friends_confirm_add_button"
                    )
                    TwinButton(
                        text = stringResource(R.string.btn_cancel),
                        onClick = { lookupResult = null },
                        style = TwinButtonStyle.GHOST,
                        modifier = Modifier.weight(0.7f),
                        testTag = "friends_lookup_cancel_button"
                    )
                }
            }
        }

        actionError?.let { err ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = err,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.orbA,
                modifier = Modifier.testTag("friends_action_error")
            )
        }
        actionFeedback?.let { msg ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = colors.orbB,
                modifier = Modifier.testTag("friends_action_feedback")
            )
        }
    }
    }

    item(key = "friends_metric_toggle", contentType = "friends_controls") {
    TwinSegmentedControl(
        options = listOf(
            LeaderboardMetric.THIS_WEEK to stringResource(R.string.lb_tab_weekly),
            LeaderboardMetric.ALL_TIME to stringResource(R.string.lb_tab_all_time)
        ),
        selected = metric,
        onSelect = { next ->
            container.audioEngine.playUiTap()
            metric = next
        },
        modifier = itemWidthMod.padding(bottom = 12.dp).testTag("friends_metric_toggle")
    )
    }

    if (snap != null) {
        item(key = "friends_status_caption", contentType = "friends_caption") {
        val ageMin = ((System.currentTimeMillis() - snap.updatedAtMs) / 60_000L).coerceAtLeast(0L)
        val statusText = when {
            snap.fromCache -> stringResource(R.string.friends_offline_cache)
            ageMin <= 0L -> stringResource(R.string.friends_updated_now)
            else -> stringResource(R.string.friends_updated_ago, ageMin)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = itemWidthMod
                .padding(horizontal = 4.dp)
                .padding(bottom = 12.dp)
                .testTag("friends_status_caption")
        )
        }
    }

    if (loadingFriends && snap == null) {
        item(key = "friends_loading", contentType = "friends_state") {
        TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.orbA)
            }
        }
        }
    } else {
        val entries = snap?.entries.orEmpty()
        val hasEmptyNotice = entries.count { !it.isMe } == 0
        if (entries.isEmpty()) {
            item(key = "friends_empty_card", contentType = "friends_empty") {
                TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
                    Text(
                        text = stringResource(R.string.friends_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag("friends_empty_text")
                    )
                }
            }
        } else {
            itemsIndexed(
                items = entries,
                key = { _, entry -> "friend_row_${entry.uid}" },
                contentType = { _, _ -> "friend_row" }
            ) { index, entry ->
                val isFirst = index == 0
                val isLast = index == entries.lastIndex && !hasEmptyNotice
                val edge = when {
                    isFirst && isLast -> LazyCardEdge.SINGLE
                    isFirst -> LazyCardEdge.TOP
                    isLast -> LazyCardEdge.BOTTOM
                    else -> LazyCardEdge.MIDDLE
                }
                LazyCardSlice(
                    edge = edge,
                    modifier = if (isLast) itemWidthMod.padding(bottom = 12.dp) else itemWidthMod,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (isFirst) 16.dp else 0.dp,
                        bottom = if (isLast) 16.dp else 8.dp
                    )
                ) {
                    FriendStandingRow(
                        rank = index + 1,
                        entry = entry,
                        challengeBusy = challengeBusyUid == entry.uid,
                        giftBusy = sendingGiftUid == entry.uid,
                        sentGiftToday = entry.uid in sentGiftUids,
                        onInspect = {
                            container.audioEngine.playUiTap()
                            detailTarget = entry.uid to FriendRequestSource.CODE
                        },
                        onChallenge = { triggerFriendChallenge(entry) },
                        onSendGift = { triggerSendGift(entry) },
                        onRemove = { confirmRemoveEntry = entry },
                        onBlock = { confirmBlockEntry = entry },
                        onReport = { reportTargetEntry = entry }
                    )
                }
            }
            if (hasEmptyNotice) {
                item(key = "friends_empty_footer", contentType = "friends_empty") {
                    LazyCardSlice(
                        edge = LazyCardEdge.BOTTOM,
                        modifier = itemWidthMod.padding(bottom = 12.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.friends_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .testTag("friends_empty_text")
                        )
                    }
                }
            }
        }
    }

    val giftsLazyRows = incomingGifts.isNotEmpty()
    item(key = "compete_gifts_header", contentType = "gifts_header") {
        LazyCardSlice(
            edge = if (giftsLazyRows) LazyCardEdge.TOP else LazyCardEdge.SINGLE,
            modifier = (if (giftsLazyRows) itemWidthMod else itemWidthMod.padding(bottom = 12.dp))
                .testTag("compete_gifts_section"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = if (giftsLazyRows) 8.dp else 16.dp
            )
        ) {
        Text(
            text = stringResource(R.string.gifts_section_title).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.gifts_local_coins_note),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        Spacer(Modifier.height(8.dp))
        when {
            giftsLoading && incomingGifts.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("gifts_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(28.dp))
                }
            }
            giftsLoadFailed && incomingGifts.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.gifts_offline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gifts_offline_error")
                    )
                    TextButton(
                        onClick = { onRefresh() },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("gifts_retry_button")
                    ) {
                        Text(stringResource(R.string.friends_search_retry).uppercase(), color = colors.orbA)
                    }
                }
            }
            incomingGifts.isEmpty() -> {
                Text(
                    text = stringResource(R.string.gifts_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.testTag("gifts_empty_text")
                )
            }
            else -> Unit
        }
        }
    }
    if (giftsLazyRows) {
        itemsIndexed(
            items = incomingGifts,
            key = { _, gift -> "gift_row_${gift.id}" },
            contentType = { _, _ -> "gift_row" }
        ) { gIdx, gift ->
            val isLastGift = gIdx == incomingGifts.lastIndex
            LazyCardSlice(
                edge = if (isLastGift) LazyCardEdge.BOTTOM else LazyCardEdge.MIDDLE,
                modifier = if (isLastGift) itemWidthMod.padding(bottom = 12.dp) else itemWidthMod,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 0.dp,
                    bottom = if (isLastGift) 16.dp else 8.dp
                )
            ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.bg)
                                .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("gift_row_${gift.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OrbAvatarCircle(
                                orbId = gift.fromOrb,
                                label = gift.fromName,
                                size = 38.dp,
                                desc = gift.fromName
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.gifts_from_label, gift.fromName),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.gifts_reward_amount, gift.coinAmount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.orbB
                                )
                            }
                            TwinButton(
                                text = stringResource(R.string.gifts_claim_btn),
                                onClick = {
                                    if (busyGiftId != null) return@TwinButton
                                    container.audioEngine.playUiTap()
                                    busyGiftId = gift.id
                                    scope.launch {
                                        container.socialBackend.claimGift(gift.id)
                                            .onSuccess { claimed ->
                                                val credited = container.twinRepository.addGiftCoins(claimed.coinAmount)
                                                container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                                                container.audioEngine.playUnlock()
                                                val remaining = incomingGifts.filterNot { it.id == claimed.id }
                                                incomingGifts = remaining
                                                tabCache.incomingGifts = remaining
                                                snackbarHostState.showSnackbar(
                                                    message = context.getString(
                                                        R.string.gifts_claimed_toast,
                                                        credited,
                                                        claimed.fromName
                                                    ),
                                                    duration = SnackbarDuration.Short
                                                )
                                            }
                                            .onFailure { err ->
                                                val reason = (err as? SocialException)?.reason
                                                if (reason == SocialErrorReason.ALREADY_ADDED) {
                                                    val remaining = incomingGifts.filterNot { it.id == gift.id }
                                                    incomingGifts = remaining
                                                    tabCache.incomingGifts = remaining
                                                }
                                                snackbarHostState.showSnackbar(
                                                    message = err.message ?: context.getString(R.string.gifts_offline),
                                                    duration = SnackbarDuration.Short
                                                )
                                            }
                                        busyGiftId = null
                                    }
                                },
                                enabled = busyGiftId == null,
                                minHeight = 48.dp,
                                modifier = Modifier.width(104.dp),
                                testTag = "gift_claim_${gift.id}"
                            )
                        }
                    }
            }
    }

    val challengesLazy = challenges.isNotEmpty()
    item(key = "compete_challenges_header", contentType = "challenges_header") {
    LazyCardSlice(
        edge = if (challengesLazy) LazyCardEdge.TOP else LazyCardEdge.SINGLE,
        modifier = (if (challengesLazy) itemWidthMod else itemWidthMod.padding(bottom = 12.dp))
            .testTag("compete_challenges_section"),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = if (challengesLazy) 10.dp else 16.dp
        )
    ) {
        Text(
            text = stringResource(R.string.challenge_section_title).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink
        )
        Spacer(Modifier.height(8.dp))
        if (challenges.isEmpty() && challengesLoadFailed) {
            Text(
                text = stringResource(R.string.challenge_offline_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.testTag("challenges_offline_text")
            )
        } else if (challenges.isEmpty()) {
            Text(
                text = stringResource(R.string.challenge_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.testTag("challenges_empty_text")
            )
        }
    }
    }
    if (challengesLazy) {
        item(key = "challenges_incoming_header", contentType = "challenge_subheader") {
            LazyCardSlice(
                edge = LazyCardEdge.MIDDLE,
                modifier = itemWidthMod,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.challenge_section_incoming).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink,
                    modifier = Modifier.testTag("challenges_incoming_header")
                )
            }
        }
        if (incomingViews.isEmpty()) {
            item(key = "challenges_incoming_empty", contentType = "challenge_empty") {
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.challenge_incoming_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier.testTag("challenges_incoming_empty")
                    )
                }
            }
        } else {
            itemsIndexed(
                items = incomingViews,
                key = { _, v -> "ch_in_${v.record.id}" },
                contentType = { _, _ -> "challenge_row" }
            ) { _, view ->
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    ChallengeSummaryRow(
                        view = view,
                        friendNamesByUid = friendNamesByUid,
                        onOpen = { onOpenChallenge(view.record.code) },
                        onPlayIncoming = {
                            scope.launch {
                                container.socialBackend.startChallengeRun(view.record)
                                onStartChallengeRun()
                            }
                        },
                        onGiveUp = { confirmGiveUpChallenge = view.record },
                        onShare = { shareChallengeRecord(context, view.record) }
                    )
                }
            }
        }

        if (inProgressViews.isNotEmpty()) {
            item(key = "challenges_in_progress_header", contentType = "challenge_subheader") {
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.challenge_section_in_progress).uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.ink,
                        modifier = Modifier.testTag("challenges_in_progress_header")
                    )
                }
            }
            itemsIndexed(
                items = inProgressViews,
                key = { _, v -> "ch_prog_${v.record.id}" },
                contentType = { _, _ -> "challenge_row" }
            ) { _, view ->
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    ChallengeSummaryRow(
                        view = view,
                        friendNamesByUid = friendNamesByUid,
                        onOpen = { onOpenChallenge(view.record.code) },
                        onPlayIncoming = {
                            scope.launch {
                                container.socialBackend.startChallengeRun(view.record)
                                onStartChallengeRun()
                            }
                        },
                        onGiveUp = { confirmGiveUpChallenge = view.record },
                        onShare = { shareChallengeRecord(context, view.record) }
                    )
                }
            }
        }

        item(key = "challenges_sent_header", contentType = "challenge_subheader") {
            LazyCardSlice(
                edge = LazyCardEdge.MIDDLE,
                modifier = itemWidthMod,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.challenge_section_sent).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink,
                    modifier = Modifier.testTag("challenges_sent_header")
                )
            }
        }
        if (sentViews.isEmpty()) {
            item(key = "challenges_sent_empty", contentType = "challenge_empty") {
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.challenge_sent_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier.testTag("challenges_sent_empty")
                    )
                }
            }
        } else {
            itemsIndexed(
                items = sentViews,
                key = { _, v -> "ch_sent_${v.record.id}" },
                contentType = { _, _ -> "challenge_row" }
            ) { _, view ->
                LazyCardSlice(
                    edge = LazyCardEdge.MIDDLE,
                    modifier = itemWidthMod,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
                ) {
                    ChallengeSummaryRow(
                        view = view,
                        friendNamesByUid = friendNamesByUid,
                        onOpen = { onOpenChallenge(view.record.code) },
                        onPlayIncoming = {},
                        onGiveUp = {},
                        onShare = { shareChallengeRecord(context, view.record) }
                    )
                }
            }
        }

        item(key = "challenges_finished_header", contentType = "challenge_subheader") {
            LazyCardSlice(
                edge = LazyCardEdge.MIDDLE,
                modifier = itemWidthMod,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.challenge_section_finished).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink,
                    modifier = Modifier.testTag("challenges_finished_header")
                )
            }
        }
        if (finishedViews.isEmpty()) {
            item(key = "challenges_finished_empty", contentType = "challenge_empty") {
                LazyCardSlice(
                    edge = LazyCardEdge.BOTTOM,
                    modifier = itemWidthMod.padding(bottom = 12.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.challenge_finished_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier.testTag("challenges_finished_empty")
                    )
                }
            }
        } else {
            itemsIndexed(
                items = finishedViews,
                key = { _, v -> "ch_fin_${v.record.id}" },
                contentType = { _, _ -> "challenge_row" }
            ) { fIdx, view ->
                val isLastFin = fIdx == finishedViews.lastIndex
                LazyCardSlice(
                    edge = if (isLastFin) LazyCardEdge.BOTTOM else LazyCardEdge.MIDDLE,
                    modifier = if (isLastFin) itemWidthMod.padding(bottom = 12.dp) else itemWidthMod,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 0.dp,
                        bottom = if (isLastFin) 16.dp else 10.dp
                    )
                ) {
                    ChallengeSummaryRow(
                        view = view,
                        friendNamesByUid = friendNamesByUid,
                        onOpen = { onOpenChallenge(view.record.code) },
                        onPlayIncoming = {},
                        onGiveUp = {},
                        onShare = { shareChallengeRecord(context, view.record) }
                    )
                }
            }
        }
    }

    item(key = "friends_bottom_spacer", contentType = "spacer") {
        Spacer(Modifier.height(8.dp))
    }
    }

    confirmRemoveEntry?.let { entry ->
        TwinConfirmDialog(
            title = stringResource(R.string.friends_remove),
            body = "Remove ${entry.name} from your friends list?",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                confirmRemoveEntry = null
                scope.launch {
                    container.socialBackend.removeFriend(entry.uid)
                    onRefresh()
                }
            },
            onDismiss = { confirmRemoveEntry = null }
        )
    }

    confirmBlockEntry?.let { entry ->
        TwinConfirmDialog(
            title = stringResource(R.string.friends_block),
            body = "Block ${entry.name}? They will be removed from your friends and filtered from squads.",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                confirmBlockEntry = null
                scope.launch {
                    container.socialBackend.blockUser(entry.uid)
                    onRefresh()
                }
            },
            onDismiss = { confirmBlockEntry = null }
        )
    }

    reportTargetEntry?.let { entry ->
        ReportReasonDialog(
            targetName = entry.name,
            onSelectReason = { reason ->
                reportTargetEntry = null
                scope.launch {
                    container.socialBackend.reportUser(entry.uid, reason)
                    actionFeedback = context.getString(R.string.friends_report_sent)
                }
            },
            onDismiss = { reportTargetEntry = null }
        )
    }

    reportTargetRequest?.let { req ->
        ReportReasonDialog(
            targetName = req.fromName,
            onSelectReason = { reason ->
                reportTargetRequest = null
                scope.launch {
                    container.socialBackend.reportUser(req.fromUid, reason)
                    actionFeedback = context.getString(R.string.friends_report_sent)
                }
            },
            onDismiss = { reportTargetRequest = null }
        )
    }

    confirmGiveUpChallenge?.let { ch ->
        TwinConfirmDialog(
            title = stringResource(R.string.challenge_give_up_title),
            body = stringResource(R.string.challenge_give_up_body, ch.fromName),
            confirmText = stringResource(R.string.challenge_give_up),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                confirmGiveUpChallenge = null
                scope.launch {
                    container.socialBackend.giveUpChallenge(ch.id)
                        .onSuccess {
                            onRefresh()
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(
                                message = err.message ?: context.getString(R.string.menu_challenge_sub_offline),
                                duration = SnackbarDuration.Short
                            )
                        }
                }
            },
            onDismiss = { confirmGiveUpChallenge = null }
        )
    }

    pendingReplaceChallenge?.let { (entry, existing, newTarget) ->
        TwinConfirmDialog(
            title = stringResource(R.string.challenge_replace_title),
            body = stringResource(R.string.challenge_replace_body, entry.name, existing.targetScore, newTarget),
            confirmText = stringResource(R.string.challenge_replace_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                pendingReplaceChallenge = null
                executeFriendChallenge(entry, replaceExisting = true)
            },
            onDismiss = { pendingReplaceChallenge = null }
        )
    }

    detailTarget?.let { (targetUid, source) ->
        PlayerDetailBottomSheet(
            container = container,
            targetUid = targetUid,
            myBestScore = myBestScore,
            requestSource = source,
            onDismiss = { detailTarget = null },
            onChallengeSent = onChallengeSent,
            onBlockedOrUpdated = onRefresh
        )
    }
}

@Composable
private fun FriendRequestRow(
    request: FriendRequest,
    busy: Boolean,
    onInspect: () -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit
) {
    val colors = LocalTwinColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val sourceLabel = when (request.source) {
        FriendRequestSource.CODE -> stringResource(R.string.friend_request_source_code)
        FriendRequestSource.NAME_SEARCH -> stringResource(R.string.friend_request_source_name_search)
        FriendRequestSource.CHALLENGE -> stringResource(R.string.friend_request_source_challenge)
        FriendRequestSource.SQUAD -> stringResource(R.string.friend_request_source_squad)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.card)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onInspect)
            .padding(10.dp)
            .testTag("friend_request_row_${request.fromUid}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrbAvatarCircle(
                orbId = request.fromOrb,
                label = request.fromName,
                size = 38.dp,
                desc = request.fromName
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.fromName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${stringResource(R.string.best_label, request.fromBest)} · $sourceLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = !busy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("friend_request_menu_${request.fromUid}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = request.fromName,
                        tint = colors.ink
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.friends_block)) },
                        onClick = {
                            menuExpanded = false
                            onBlock()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.friends_report)) },
                        onClick = {
                            menuExpanded = false
                            onReport()
                        }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TwinButton(
                text = stringResource(R.string.friend_request_accept),
                onClick = onAccept,
                enabled = !busy,
                minHeight = 48.dp,
                modifier = Modifier.weight(1f),
                testTag = "friend_request_accept_${request.fromUid}"
            )
            TwinButton(
                text = stringResource(R.string.friend_request_decline),
                onClick = onDecline,
                enabled = !busy,
                style = TwinButtonStyle.GHOST,
                minHeight = 48.dp,
                modifier = Modifier.weight(1f),
                testTag = "friend_request_decline_${request.fromUid}"
            )
        }
    }
}

@Composable
private fun FriendStandingRow(
    rank: Int,
    entry: FriendEntry,
    challengeBusy: Boolean,
    giftBusy: Boolean,
    sentGiftToday: Boolean,
    onInspect: () -> Unit,
    onChallenge: () -> Unit,
    onSendGift: () -> Unit,
    onRemove: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit
) {
    val colors = LocalTwinColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val rowBg = when {
        entry.isMe -> colors.laneB
        rank == 1 -> colors.laneA
        else -> colors.bg
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onInspect)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("friend_row_${entry.uid}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = if (rank <= 3) colors.orbA else colors.ink,
                modifier = Modifier.width(34.dp)
            )
            OrbAvatarCircle(
                orbId = entry.avatarOrb,
                label = entry.name,
                size = 38.dp,
                desc = "${entry.name}, rank $rank"
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (entry.isMe) "${entry.name} (${stringResource(R.string.lb_you)})" else entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!entry.isMe) {
                    val deltaText = when {
                        entry.deltaToMe > 0 -> stringResource(R.string.friends_ahead_delta, entry.deltaToMe)
                        entry.deltaToMe < 0 -> stringResource(R.string.friends_behind_delta, -entry.deltaToMe)
                        else -> stringResource(R.string.friends_tied_delta)
                    }
                    Text(
                        text = deltaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.deltaToMe > 0) colors.orbA else colors.muted
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = entry.score.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink
                )
                if (entry.score >= com.example.twin.engine.Config.SCORE_CAP && entry.bestDurationMs > 0L) {
                    Text(
                        text = WeekClock.formatDurationMs(entry.bestDurationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.orbB
                    )
                }
            }
            if (!entry.isMe) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("friend_menu_${entry.uid}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = entry.name,
                            tint = colors.ink
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.friend_challenge_btn)) },
                            onClick = {
                                menuExpanded = false
                                onChallenge()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.friends_remove)) },
                            onClick = {
                                menuExpanded = false
                                onRemove()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.friends_block)) },
                            onClick = {
                                menuExpanded = false
                                onBlock()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.friends_report)) },
                            onClick = {
                                menuExpanded = false
                                onReport()
                            }
                        )
                    }
                }
            }
        }
        if (!entry.isMe) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TwinButton(
                    text = if (sentGiftToday) {
                        stringResource(R.string.gifts_sent_today)
                    } else {
                        stringResource(R.string.gifts_send_btn)
                    },
                    onClick = onSendGift,
                    enabled = !giftBusy && !sentGiftToday,
                    style = TwinButtonStyle.SECONDARY,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(0.85f),
                    testTag = "friend_gift_${entry.uid}"
                )
                TwinButton(
                    text = stringResource(R.string.friend_challenge_btn),
                    onClick = onChallenge,
                    enabled = !challengeBusy,
                    style = TwinButtonStyle.SECONDARY,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1.15f),
                    testTag = "friend_challenge_${entry.uid}"
                )
            }
        }
    }
}

@Composable
private fun ChallengeSummaryRow(
    view: ChallengeView,
    friendNamesByUid: Map<String, String>,
    onOpen: () -> Unit,
    onPlayIncoming: () -> Unit,
    onGiveUp: () -> Unit,
    onShare: () -> Unit
) {
    val colors = LocalTwinColors.current
    val challenge = view.record
    val now = System.currentTimeMillis()
    val recipientName = challenge.toName
        ?: challenge.toUid?.let { friendNamesByUid[it] }
    val opponentLabel = when (view.role) {
        ChallengeRole.SENDER -> recipientName ?: stringResource(R.string.challenge_waiting_on_open)
        else -> challenge.fromName
    }
    val countdown = WeekClock.formatResetCountdown((challenge.expiresAtMs - now).coerceAtLeast(0L))
    val targetText = stringResource(R.string.challenge_target_label, challenge.targetScore)
    val myBestText = if (view.myBest != null) {
        stringResource(R.string.challenge_my_best, view.myBest)
    } else {
        stringResource(R.string.challenge_my_best_none)
    }
    val triesText = pluralStringResource(R.plurals.challenge_tries_left, view.triesLeft, view.triesLeft)

    val rowBg = when {
        view.waitingFor == ChallengeWaitingFor.ME -> colors.laneA.copy(alpha = 0.45f)
        view.winner == ChallengeWinner.ME -> colors.laneB.copy(alpha = 0.45f)
        else -> colors.bg
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("challenge_row_${challenge.code}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrbAvatarCircle(
                orbId = if (view.role == ChallengeRole.SENDER) challenge.toOrb ?: challenge.fromOrb else challenge.fromOrb,
                label = opponentLabel,
                size = 36.dp,
                desc = opponentLabel
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (view.role == ChallengeRole.SENDER) recipientName ?: challenge.code else challenge.fromName,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 2
                )
                Text(
                    text = "$targetText · $myBestText",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 2
                )
            }
        }

        when {
            view.waitingFor == ChallengeWaitingFor.ME -> {
                Text(
                    text = "$triesText · $countdown",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TwinButton(
                        text = stringResource(R.string.btn_play),
                        onClick = onPlayIncoming,
                        style = TwinButtonStyle.SECONDARY,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "challenge_incoming_play_${challenge.id}"
                    )
                    if (view.role == ChallengeRole.RECEIVER) {
                        TwinButton(
                            text = stringResource(R.string.challenge_give_up),
                            onClick = onGiveUp,
                            style = TwinButtonStyle.GHOST,
                            minHeight = 48.dp,
                            modifier = Modifier.weight(1f),
                            testTag = "challenge_incoming_give_up_${challenge.id}"
                        )
                    }
                }
            }
            view.waitingFor == ChallengeWaitingFor.THEM -> {
                val waiting = if (recipientName != null) {
                    stringResource(R.string.challenge_waiting_on_friend, recipientName)
                } else {
                    stringResource(R.string.challenge_waiting_on_open)
                }
                Text(
                    text = "$waiting · $triesText · $countdown",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2
                )
                if (view.role == ChallengeRole.SENDER && challenge.toUid == null && !view.expired) {
                    TwinButton(
                        text = stringResource(R.string.btn_share),
                        onClick = onShare,
                        style = TwinButtonStyle.GHOST,
                        minHeight = 48.dp,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "challenge_share_${challenge.code}"
                    )
                }
            }
            view.waitingFor == ChallengeWaitingFor.DONE -> {
                val outcomeLabel = when (view.winner) {
                    ChallengeWinner.ME -> stringResource(R.string.challenge_you_won)
                    ChallengeWinner.THEM -> stringResource(R.string.challenge_opponent_won, opponentLabel)
                    ChallengeWinner.TIE -> stringResource(R.string.challenge_tied)
                    ChallengeWinner.NONE -> stringResource(R.string.challenge_expired)
                }
                val scoreSummary = if (view.myBest != null && view.theirBest != null) {
                    "${view.myBest} vs ${view.theirBest}"
                } else {
                    targetText
                }
                Text(
                    text = "$outcomeLabel · $scoreSummary",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink,
                    maxLines = 2
                )
            }
            else -> {
                Text(
                    text = stringResource(R.string.challenge_expired),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun SquadsTabBody(
    container: AppContainer,
    listState: LazyListState,
    headerItems: LazyListScope.() -> Unit,
    itemWidthMod: Modifier,
    hasProfile: Boolean,
    initialSquadCode: String?,
    refreshNonce: Int,
    tabCache: CompeteTabCache,
    onRequestCreateProfile: () -> Unit,
    onOpenSquadDetail: (String) -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    if (!container.socialBackend.isAvailable) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            headerItems()
            item(key = "squads_unavailable", contentType = "banner") {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemWidthMod.testTag("squads_unavailable_card")
                ) {
                    Text(
                        text = stringResource(R.string.social_unavailable),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                }
            }
        }
        return
    }

    if (!hasProfile) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            headerItems()
            item(key = "squads_create_cta", contentType = "banner") {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemWidthMod.testTag("squads_create_cta_card")
                ) {
                    Text(
                        text = stringResource(R.string.friends_create_cta_title).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink
                    )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.squad_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink
            )
            Spacer(Modifier.height(12.dp))
            TwinButton(
                text = stringResource(R.string.profile_create_btn),
                onClick = onRequestCreateProfile,
                testTag = "squads_create_profile_button"
            )
                }
            }
        }
        return
    }

    var squads by remember { mutableStateOf(tabCache.squads) }
    var loading by remember { mutableStateOf(tabCache.lastSquadsFetchKey == null) }
    var squadNameInput by remember { mutableStateOf("") }
    var squadCodeInput by remember(initialSquadCode) { mutableStateOf(initialSquadCode.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val nameValidation = remember(squadNameInput, blockedWords) {
        NicknameValidator.validateSquadName(squadNameInput, blockedWords)
    }

    LaunchedEffect(hasProfile, refreshNonce) {
        val fetchKey = hasProfile to refreshNonce
        if (tabCache.lastSquadsFetchKey == fetchKey) {
            loading = false
            return@LaunchedEffect
        }
        loading = squads.isEmpty()
        val force = refreshNonce > 0
        val loaded = container.socialBackend.loadMySquads(forceRefresh = force).getOrDefault(emptyList())
        squads = loaded
        tabCache.squads = loaded
        tabCache.lastSquadsFetchKey = fetchKey
        loading = false
    }

    val capReached = squads.size >= SocialConfig.SQUADS_PER_USER_MAX
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .let { if (squads.isNotEmpty()) it.testTag("squads_list") else it },
        contentPadding = PaddingValues(TwinTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top
    ) {
        headerItems()

    if (capReached) {
        item(key = "squad_cap_banner", contentType = "banner") {
        TwinCard(
            containerColor = colors.laneB,
            modifier = itemWidthMod.padding(bottom = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.squad_cap_reached),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                modifier = Modifier.testTag("squad_cap_banner")
            )
        }
        }
    }

    item(key = "squad_create_card", contentType = "squad_form") {
    TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
        Text(
            text = stringResource(R.string.squad_create_btn).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = squadNameInput,
            onValueChange = {
                if (it.length <= 28) squadNameInput = it
                errorMsg = null
            },
            label = { Text(stringResource(R.string.squad_name_hint)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("squad_create_name_input")
        )
        Spacer(Modifier.height(8.dp))
        TwinButton(
            text = stringResource(R.string.squad_create_btn),
            onClick = {
                container.audioEngine.playUiTap()
                errorMsg = null
                scope.launch {
                    container.socialBackend.createSquad(squadNameInput)
                        .onSuccess { created ->
                            squadNameInput = ""
                            onOpenSquadDetail(created.squadId)
                        }
                        .onFailure { errorMsg = it.message }
                }
            },
            enabled = !capReached && nameValidation is NicknameValidationResult.Valid,
            testTag = "squad_create_button"
        )
    }
    }

    item(key = "squad_join_card", contentType = "squad_form") {
    TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
        Text(
            text = stringResource(R.string.squad_join_btn).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = squadCodeInput,
            onValueChange = {
                squadCodeInput = it.uppercase()
                errorMsg = null
            },
            label = { Text(stringResource(R.string.squad_code_hint)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("squad_join_code_input")
        )
        Spacer(Modifier.height(8.dp))
        TwinButton(
            text = stringResource(R.string.squad_join_btn),
            onClick = {
                container.audioEngine.playUiTap()
                errorMsg = null
                scope.launch {
                    container.socialBackend.joinSquad(squadCodeInput)
                        .onSuccess { joined ->
                            squadCodeInput = ""
                            onOpenSquadDetail(joined.squadId)
                        }
                        .onFailure { errorMsg = it.message }
                }
            },
            enabled = !capReached && squadCodeInput.trim().length >= 4,
            style = TwinButtonStyle.SECONDARY,
            testTag = "squad_join_button"
        )
    }
    }

    errorMsg?.let { err ->
        item(key = "squads_error", contentType = "error") {
        Text(
            text = err,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.orbA,
            modifier = itemWidthMod
                .padding(horizontal = 4.dp)
                .padding(bottom = 12.dp)
                .testTag("squads_error_text")
        )
        }
    }

    if (loading && squads.isEmpty()) {
        item(key = "squads_loading", contentType = "state") {
        TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.orbA)
            }
        }
        }
    } else if (squads.isEmpty()) {
        item(key = "squads_empty", contentType = "state") {
        TwinCard(modifier = itemWidthMod.padding(bottom = 12.dp)) {
            Text(
                text = stringResource(R.string.squad_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.testTag("squads_empty_text")
            )
        }
        }
    } else {
        itemsIndexed(
            items = squads,
            key = { _, squad -> "squad_card_${squad.squadId}" },
            contentType = { _, _ -> "squad_card" }
        ) { sIdx, squad ->
            TwinCard(
                modifier = itemWidthMod
                    .padding(bottom = if (sIdx == squads.lastIndex) 12.dp else 10.dp)
                    .clickable {
                        container.audioEngine.playUiTap()
                        onOpenSquadDetail(squad.squadId)
                    }
                    .testTag("squad_card_${squad.squadId}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = squad.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val topText = if (squad.topPlayerName != null && squad.topPlayerScore != null) {
                            stringResource(R.string.squad_top_player, squad.topPlayerName, squad.topPlayerScore)
                        } else {
                            squad.code
                        }
                        Text(
                            text = topText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        TwinChip(
                            text = squad.myRank?.let {
                                stringResource(R.string.squad_rank_count, it, squad.memberCount)
                            } ?: "${squad.memberCount}",
                            containerColor = colors.laneA
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = squad.code,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                }
            }
        }
    }

    item(key = "squads_bottom_spacer", contentType = "spacer") {
        Spacer(Modifier.height(8.dp))
    }
    }
}
