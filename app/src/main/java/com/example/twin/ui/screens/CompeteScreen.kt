package com.example.twin.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.FriendEntry
import com.example.twin.domain.social.FriendLookupResult
import com.example.twin.domain.social.FriendRequest
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.FriendRequestsSnapshot
import com.example.twin.domain.social.FriendsLeaderboardSnapshot
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.SquadSummary
import com.example.twin.domain.social.WeekClock
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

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
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var showCreateProfileSheet by remember { mutableStateOf(false) }

    LaunchedEffect(initialTab) {
        selectedTab = initialTab.coerceIn(0, 2)
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            refreshNonce++
            isRefreshing = false
        },
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = TwinTokens.MaxContentWidth)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                    modifier = Modifier.testTag("compete_tab_selector")
                )

                when (selectedTab) {
                    0 -> WorldLeaderboardBody(
                        container = container,
                        refreshNonce = refreshNonce,
                        onRefreshRequested = { refreshNonce++ }
                    )

                    1 -> FriendsTabBody(
                        container = container,
                        hasProfile = socialProfile != null,
                        myUid = socialProfile?.uid.orEmpty(),
                        myFriendCode = socialProfile?.friendCode,
                        initialFriendCode = initialFriendCode,
                        refreshNonce = refreshNonce,
                        onRequestCreateProfile = { showCreateProfileSheet = true },
                        onOpenChallenge = onOpenChallenge,
                        onRefresh = { refreshNonce++ }
                    )

                    else -> SquadsTabBody(
                        container = container,
                        hasProfile = socialProfile != null,
                        initialSquadCode = initialSquadCode,
                        refreshNonce = refreshNonce,
                        onRequestCreateProfile = { showCreateProfileSheet = true },
                        onOpenSquadDetail = onOpenSquadDetail
                    )
                }

                Spacer(Modifier.height(8.dp))
            }
        }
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
    hasProfile: Boolean,
    myUid: String,
    myFriendCode: String?,
    initialFriendCode: String?,
    refreshNonce: Int,
    onRequestCreateProfile: () -> Unit,
    onOpenChallenge: (String) -> Unit,
    onRefresh: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (!container.socialBackend.isAvailable) {
        TwinCard(
            containerColor = colors.laneB,
            modifier = Modifier.testTag("friends_unavailable_card")
        ) {
            Text(
                text = stringResource(R.string.social_unavailable),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink
            )
        }
        return
    }

    if (!hasProfile) {
        TwinCard(
            containerColor = colors.laneB,
            modifier = Modifier.testTag("friends_create_cta_card")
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
        return
    }

    val outgoingPendingUids by container.socialBackend.outgoingPendingUids.collectAsStateWithLifecycle()

    var metric by rememberSaveable { mutableStateOf(LeaderboardMetric.THIS_WEEK) }
    var codeInput by remember(initialFriendCode) { mutableStateOf(initialFriendCode.orEmpty()) }
    var lookupResult by remember { mutableStateOf<FriendLookupResult?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var loadingFriends by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf<FriendsLeaderboardSnapshot?>(null) }
    var requestsSnapshot by remember { mutableStateOf<FriendRequestsSnapshot?>(null) }
    var requestsExpanded by rememberSaveable { mutableStateOf(true) }
    var busyRequestId by remember { mutableStateOf<String?>(null) }
    var challenges by remember { mutableStateOf<List<ChallengeRecord>>(emptyList()) }
    var confirmRemoveEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var confirmBlockEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var reportTargetEntry by remember { mutableStateOf<FriendEntry?>(null) }
    var reportTargetRequest by remember { mutableStateOf<FriendRequest?>(null) }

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

    LaunchedEffect(hasProfile, metric, refreshNonce) {
        loadingFriends = true
        val force = refreshNonce > 0
        val reqRes = container.socialBackend.loadFriendRequests(forceRefresh = force)
        reqRes.onSuccess { reqs ->
            requestsSnapshot = reqs
            if (reqs.capBlockedCount > 0 && actionError == null) {
                actionError = context.getString(R.string.friend_list_full)
            }
        }
        val res = container.socialBackend.loadFriendsLeaderboard(metric, forceRefresh = force)
        res.onSuccess { snapshot = it }
            .onFailure { if (snapshot == null) actionError = mapSocialError(it) }
        challenges = container.socialBackend.loadMyChallenges(forceRefresh = force).getOrDefault(emptyList())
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

    val incomingRequests = requestsSnapshot?.incoming.orEmpty()
    if (incomingRequests.isNotEmpty()) {
        TwinCard(
            containerColor = colors.laneB,
            modifier = Modifier.testTag("friends_requests_section")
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

    TwinCard {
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
                    val msg = context.getString(R.string.friend_share_message, code, link)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(intent, context.getString(R.string.profile_share_invite))
                        )
                    }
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
        modifier = Modifier.testTag("friends_metric_toggle")
    )

    val snap = snapshot
    if (snap != null) {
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
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .testTag("friends_status_caption")
        )
    }

    if (loadingFriends && snap == null) {
        TwinCard {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.orbA)
            }
        }
    } else {
        val entries = snap?.entries.orEmpty()
        TwinCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEachIndexed { index, entry ->
                    FriendStandingRow(
                        rank = index + 1,
                        entry = entry,
                        onRemove = { confirmRemoveEntry = entry },
                        onBlock = { confirmBlockEntry = entry },
                        onReport = { reportTargetEntry = entry }
                    )
                }
                if (entries.count { !it.isMe } == 0) {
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

    TwinCard(modifier = Modifier.testTag("compete_challenges_section")) {
        Text(
            text = stringResource(R.string.challenge_section_title).uppercase(),
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink
        )
        Spacer(Modifier.height(8.dp))
        if (challenges.isEmpty()) {
            Text(
                text = stringResource(R.string.challenge_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.testTag("challenges_empty_text")
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                challenges.forEach { ch ->
                    ChallengeSummaryRow(
                        challenge = ch,
                        myUid = myUid,
                        onOpen = { onOpenChallenge(ch.code) },
                        onShare = { shareChallengeRecord(context, ch) }
                    )
                }
            }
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
}

@Composable
private fun FriendRequestRow(
    request: FriendRequest,
    busy: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onBlock: () -> Unit,
    onReport: () -> Unit
) {
    val colors = LocalTwinColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val sourceLabel = when (request.source) {
        FriendRequestSource.CODE -> stringResource(R.string.friend_request_source_code)
        FriendRequestSource.CHALLENGE -> stringResource(R.string.friend_request_source_challenge)
        FriendRequestSource.SQUAD -> stringResource(R.string.friend_request_source_squad)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.card)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("friend_row_${entry.uid}"),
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
}

@Composable
private fun ChallengeSummaryRow(
    challenge: ChallengeRecord,
    myUid: String,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    val colors = LocalTwinColors.current
    val now = System.currentTimeMillis()
    val expired = challenge.isExpiredAt(now)
    val canReopenShare = myUid.isNotEmpty() && challenge.fromUid == myUid && challenge.toUid == null && !expired
    val subtitle = if (expired) {
        stringResource(R.string.challenge_expired)
    } else {
        "${challenge.code} · ${WeekClock.formatResetCountdown(challenge.expiresAtMs - now)}"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bg)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("challenge_row_${challenge.code}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OrbAvatarCircle(
            orbId = challenge.fromOrb,
            label = challenge.fromName,
            size = 36.dp,
            desc = challenge.fromName
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${challenge.fromName} · ${stringResource(R.string.challenge_beat_target, challenge.targetScore)}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        if (canReopenShare) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onShare)
                    .padding(horizontal = 4.dp)
                    .testTag("challenge_share_${challenge.code}"),
                contentAlignment = Alignment.Center
            ) {
                TwinChip(
                    text = stringResource(R.string.btn_share),
                    containerColor = colors.laneB
                )
            }
        } else {
            TwinChip(
                text = stringResource(R.string.btn_play),
                containerColor = colors.laneA
            )
        }
    }
}

@Composable
private fun ReportReasonDialog(
    targetName: String,
    onSelectReason: (ReportReason) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalTwinColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = {
            Text(
                text = stringResource(R.string.friends_report_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = targetName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                TwinButton(
                    text = stringResource(R.string.friends_report_name),
                    onClick = { onSelectReason(ReportReason.OFFENSIVE_NAME) },
                    style = TwinButtonStyle.GHOST
                )
                TwinButton(
                    text = stringResource(R.string.friends_report_score),
                    onClick = { onSelectReason(ReportReason.CHEATING_SCORE) },
                    style = TwinButtonStyle.GHOST
                )
                TwinButton(
                    text = stringResource(R.string.friends_report_spam),
                    onClick = { onSelectReason(ReportReason.SPAM) },
                    style = TwinButtonStyle.GHOST
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel).uppercase(), color = colors.ink)
            }
        }
    )
}

@Composable
private fun SquadsTabBody(
    container: AppContainer,
    hasProfile: Boolean,
    initialSquadCode: String?,
    refreshNonce: Int,
    onRequestCreateProfile: () -> Unit,
    onOpenSquadDetail: (String) -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    if (!container.socialBackend.isAvailable) {
        TwinCard(
            containerColor = colors.laneB,
            modifier = Modifier.testTag("squads_unavailable_card")
        ) {
            Text(
                text = stringResource(R.string.social_unavailable),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink
            )
        }
        return
    }

    if (!hasProfile) {
        TwinCard(
            containerColor = colors.laneB,
            modifier = Modifier.testTag("squads_create_cta_card")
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
        return
    }

    var squads by remember { mutableStateOf<List<SquadSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var squadNameInput by remember { mutableStateOf("") }
    var squadCodeInput by remember(initialSquadCode) { mutableStateOf(initialSquadCode.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val nameValidation = remember(squadNameInput, blockedWords) {
        NicknameValidator.validateSquadName(squadNameInput, blockedWords)
    }

    LaunchedEffect(hasProfile, refreshNonce) {
        loading = true
        val force = refreshNonce > 0
        squads = container.socialBackend.loadMySquads(forceRefresh = force).getOrDefault(emptyList())
        loading = false
    }

    val capReached = squads.size >= SocialConfig.SQUADS_PER_USER_MAX
    if (capReached) {
        TwinCard(containerColor = colors.laneB) {
            Text(
                text = stringResource(R.string.squad_cap_reached),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                modifier = Modifier.testTag("squad_cap_banner")
            )
        }
    }

    TwinCard {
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

    TwinCard {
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

    errorMsg?.let { err ->
        Text(
            text = err,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.orbA,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .testTag("squads_error_text")
        )
    }

    if (loading && squads.isEmpty()) {
        TwinCard {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = colors.orbA)
            }
        }
    } else if (squads.isEmpty()) {
        TwinCard {
            Text(
                text = stringResource(R.string.squad_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.testTag("squads_empty_text")
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("squads_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            squads.forEach { squad ->
                TwinCard(
                    modifier = Modifier
                        .fillMaxWidth()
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
    }
}
