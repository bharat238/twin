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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.ChallengeStatus
import com.example.twin.domain.social.CodeUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.NicknameValidationResult
import com.example.twin.domain.social.NicknameValidator
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SquadDetail
import com.example.twin.domain.social.SquadMemberRow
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

@Composable
fun SquadDetailScreen(
    container: AppContainer,
    squadId: String,
    onPlay: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val blockedWords = remember(context) { NicknameValidator.loadBlockedWords(context) }

    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val playerProfile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = com.example.twin.domain.model.PlayerProfile())
    val myUid = socialProfile?.uid.orEmpty()

    var metric by rememberSaveable { mutableStateOf(LeaderboardMetric.THIS_WEEK) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var detailTargetUid by remember { mutableStateOf<String?>(null) }
    var detailFeedback by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<SquadDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var showLeaveConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<SquadMemberRow?>(null) }

    LaunchedEffect(squadId, metric, refreshNonce) {
        loading = true
        errorMsg = null
        container.socialBackend.loadSquadDetail(squadId, metric, forceRefresh = refreshNonce > 0)
            .onSuccess {
                detail = it
                renameText = it.name
            }
            .onFailure { errorMsg = it.message }
        loading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = TwinTokens.MaxContentWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val cur = detail
                val isOwner = cur != null && cur.ownerUid == myUid
                TwinTopBar(
                    title = cur?.name ?: stringResource(R.string.compete_tab_squads),
                    onBack = onBack,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isOwner) {
                                IconButton(
                                    onClick = { showRenameDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("squad_rename_icon")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.squad_rename),
                                        tint = colors.ink
                                    )
                                }
                            }
                            IconButton(
                                onClick = { refreshNonce++ },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("squad_refresh_icon")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.lb_refresh),
                                    tint = colors.ink
                                )
                            }
                        }
                    }
                )
            }

            if (!container.socialBackend.isAvailable) {
                item {
                    TwinCard(
                        containerColor = colors.laneB,
                        modifier = Modifier.testTag("squad_detail_unavailable_card")
                    ) {
                        Text(
                            text = stringResource(R.string.social_unavailable),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink
                        )
                    }
                }
            } else if (loading && detail == null) {
                item {
                    TwinCard {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = colors.orbA)
                        }
                    }
                }
            } else if (errorMsg != null && detail == null) {
                item {
                    TwinCard {
                        Text(text = errorMsg.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = colors.orbA)
                        Spacer(Modifier.height(8.dp))
                        TwinButton(
                            text = stringResource(R.string.lb_retry),
                            onClick = { refreshNonce++ },
                            style = TwinButtonStyle.SECONDARY
                        )
                    }
                }
            }

            val curDetail = detail
            if (curDetail != null) {
                item {
                    TwinCard(containerColor = colors.laneA) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = curDetail.code,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.ink,
                                    modifier = Modifier.testTag("squad_detail_code")
                                )
                                Text(
                                    text = stringResource(
                                        R.string.squad_resets_in,
                                        WeekClock.formatResetCountdown(WeekClock.msUntilNextMondayIst())
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted,
                                    modifier = Modifier.testTag("squad_reset_countdown")
                                )
                            }
                            TwinChip(
                                text = "${curDetail.memberCount} / ${SocialConfig.SQUAD_MAX}",
                                containerColor = colors.card
                            )
                        }

                        if (curDetail.lastWeekWinnerName != null && curDetail.lastWeekWinnerScore != null) {
                            Spacer(Modifier.height(8.dp))
                            TwinChip(
                                text = stringResource(
                                    R.string.squad_last_week_winner,
                                    curDetail.lastWeekWinnerName,
                                    curDetail.lastWeekWinnerScore
                                ),
                                containerColor = colors.laneB,
                                modifier = Modifier.testTag("squad_last_week_winner_chip")
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TwinButton(
                                text = stringResource(R.string.menu_play),
                                onClick = onPlay,
                                modifier = Modifier.weight(1f),
                                testTag = "squad_detail_play_button"
                            )
                            TwinButton(
                                text = stringResource(R.string.profile_share_invite),
                                onClick = {
                                    val link = CodeUtils.buildSquadShareLink(BuildConfig.APPLICATION_ID, curDetail.code)
                                    val msg = context.getString(
                                        R.string.squad_share_message,
                                        curDetail.name,
                                        curDetail.code,
                                        link
                                    )
                                    ShareCardLauncher.share(
                                        context = context,
                                        spec = ShareCardSpec.SquadInviteCard(
                                            squadName = curDetail.name,
                                            squadCode = curDetail.code,
                                            memberCount = curDetail.memberCount
                                        ),
                                        message = msg,
                                        chooserTitle = context.getString(R.string.profile_share_invite)
                                    )
                                },
                                style = TwinButtonStyle.SECONDARY,
                                modifier = Modifier.weight(1f),
                                testTag = "squad_share_invite_button"
                            )
                        }
                    }
                }

                item {
                    TwinSegmentedControl(
                        options = listOf(
                            LeaderboardMetric.THIS_WEEK to stringResource(R.string.lb_tab_weekly),
                            LeaderboardMetric.ALL_TIME to stringResource(R.string.lb_tab_all_time)
                        ),
                        selected = metric,
                        onSelect = {
                            container.audioEngine.playUiTap()
                            metric = it
                        },
                        modifier = Modifier.testTag("squad_metric_toggle")
                    )
                }

                if (curDetail.fromCache) {
                    item {
                        Text(
                            text = stringResource(R.string.friends_offline_cache),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                val myRow = curDetail.myRow
                if (myRow != null && (myRow.rank > SocialConfig.SQUAD_TOP_LIMIT || curDetail.pointsToAbove != null)) {
                    item {
                        TwinCard(
                            containerColor = colors.laneB,
                            modifier = Modifier.testTag("squad_pinned_self_card")
                        ) {
                            SquadMemberListRow(
                                row = myRow,
                                isOwnerViewing = false,
                                onInspect = { detailTargetUid = myRow.uid },
                                onRemove = {}
                            )
                            val pts = curDetail.pointsToAbove
                            val aboveRank = curDetail.aboveRank
                            if (pts != null && aboveRank != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.squad_points_to_pass, pts, aboveRank),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.orbA,
                                    modifier = Modifier.testTag("squad_points_to_pass")
                                )
                            }
                        }
                    }
                }

                detailFeedback?.let { msg ->
                    item {
                        TwinCard(containerColor = colors.laneA) {
                            Text(text = msg, style = MaterialTheme.typography.bodyMedium, color = colors.ink)
                        }
                    }
                }

                val isOwner = curDetail.ownerUid == myUid
                items(curDetail.members, key = { it.uid }) { member ->
                    SquadMemberListRow(
                        row = member,
                        isOwnerViewing = isOwner && !member.isMe,
                        onInspect = {
                            container.audioEngine.playUiTap()
                            detailTargetUid = member.uid
                        },
                        onRemove = { removeTarget = member }
                    )
                }

                item {
                    TwinCard {
                        TwinButton(
                            text = stringResource(R.string.squad_leave),
                            onClick = { showLeaveConfirm = true },
                            style = TwinButtonStyle.GHOST,
                            testTag = "squad_leave_button"
                        )
                    }
                }
            }
        }
    }

    if (showLeaveConfirm) {
        TwinConfirmDialog(
            title = stringResource(R.string.squad_leave),
            body = "Leave ${detail?.name ?: "this squad"}?",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showLeaveConfirm = false
                scope.launch {
                    container.socialBackend.leaveSquad(squadId)
                    onBack()
                }
            },
            onDismiss = { showLeaveConfirm = false }
        )
    }

    removeTarget?.let { member ->
        TwinConfirmDialog(
            title = stringResource(R.string.squad_remove_member),
            body = "Remove ${member.name} from this squad?",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                removeTarget = null
                scope.launch {
                    container.socialBackend.removeSquadMember(squadId, member.uid)
                    refreshNonce++
                }
            },
            onDismiss = { removeTarget = null }
        )
    }

    if (showRenameDialog) {
        val validation = remember(renameText, blockedWords) {
            NicknameValidator.validateSquadName(renameText, blockedWords)
        }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = colors.card,
            title = {
                Text(
                    text = stringResource(R.string.squad_rename).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink
                )
            },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { if (it.length <= 28) renameText = it },
                    label = { Text(stringResource(R.string.squad_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("squad_rename_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRenameDialog = false
                        scope.launch {
                            container.socialBackend.renameSquad(squadId, renameText)
                            refreshNonce++
                        }
                    },
                    enabled = validation is NicknameValidationResult.Valid,
                    modifier = Modifier.testTag("squad_rename_confirm_button")
                ) {
                    Text(stringResource(R.string.btn_confirm).uppercase(), color = colors.orbA)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.btn_cancel).uppercase(), color = colors.ink)
                }
            }
        )
    }

    detailTargetUid?.let { targetUid ->
        PlayerDetailBottomSheet(
            container = container,
            targetUid = targetUid,
            myBestScore = maxOf(playerProfile.bestScore, socialProfile?.best ?: 0),
            requestSource = FriendRequestSource.SQUAD,
            onDismiss = { detailTargetUid = null },
            onChallengeSent = { _, targetName ->
                detailFeedback = context.getString(R.string.challenge_sent_to, targetName)
            },
            onBlockedOrUpdated = { refreshNonce++ }
        )
    }
}

@Composable
private fun SquadMemberListRow(
    row: SquadMemberRow,
    isOwnerViewing: Boolean,
    onInspect: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalTwinColors.current
    val bg = when {
        row.isMe -> colors.laneB
        row.rank == 1 -> colors.laneA
        else -> colors.card
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.5.dp, colors.ink, RoundedCornerShape(12.dp))
            .clickable(onClick = onInspect)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("squad_member_${row.uid}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "#${row.rank}",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = if (row.rank <= 3) colors.orbA else colors.ink,
            modifier = Modifier.width(36.dp)
        )
        OrbAvatarCircle(
            orbId = row.avatarOrb,
            label = row.name,
            size = 38.dp,
            desc = "${row.name}, rank ${row.rank}"
        )
        Text(
            text = if (row.isMe) "${row.name} (${stringResource(R.string.lb_you)})" else row.name,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = row.score.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
            if (row.score >= com.example.twin.engine.Config.SCORE_CAP && row.bestDurationMs > 0L) {
                Text(
                    text = WeekClock.formatDurationMs(row.bestDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.orbB
                )
            }
        }
        if (isOwnerViewing) {
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("squad_remove_member_${row.uid}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.squad_remove_member),
                    tint = colors.orbA
                )
            }
        }
    }
}

@Composable
fun ChallengeScreen(
    container: AppContainer,
    challengeCode: String,
    onStartGame: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()
    val playerProfile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = com.example.twin.domain.model.PlayerProfile())
    val localState by container.socialBackend.localState.collectAsStateWithLifecycle(initialValue = com.example.twin.data.prefs.SocialLocalState())
    val outgoingPendingUids by container.socialBackend.outgoingPendingUids.collectAsStateWithLifecycle()

    var challenge by remember { mutableStateOf<ChallengeRecord?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var alsoAddFriend by remember { mutableStateOf(true) }
    var showCreateProfileSheet by remember { mutableStateOf(false) }
    var createProfileForOwnChallenge by remember { mutableStateOf(false) }

    LaunchedEffect(challengeCode) {
        loading = true
        errorMsg = null
        actionNote = null
        container.socialBackend.getChallengeByCode(challengeCode)
            .onSuccess { challenge = it }
            .onFailure { err ->
                errorMsg = if ((err as? com.example.twin.domain.social.SocialException)?.reason ==
                    com.example.twin.domain.social.SocialErrorReason.NOT_FOUND
                ) {
                    context.getString(R.string.friends_player_gone)
                } else {
                    err.message ?: "Challenge not found"
                }
            }
        loading = false
    }

    fun launchAcceptedChallenge(record: ChallengeRecord) {
        scope.launch {
            val myUid = socialProfile?.uid
            val isSelf = myUid == record.fromUid
            val needsAccept = !isSelf && (
                record.toUid == null ||
                    (record.toUid == myUid && record.status == ChallengeStatus.OPEN)
                )
            val accepted = if (needsAccept) {
                container.socialBackend.acceptChallenge(record.id, alsoAddFriend = alsoAddFriend)
                    .getOrElse {
                        errorMsg = it.message
                        return@launch
                    }
            } else {
                if (alsoAddFriend && !isSelf &&
                    record.fromUid !in localState.friendUids &&
                    record.fromUid !in outgoingPendingUids
                ) {
                    runCatching {
                        container.socialBackend.sendFriendRequest(
                            record.fromUid,
                            com.example.twin.domain.social.FriendRequestSource.CHALLENGE
                        )
                    }
                }
                record
            }
            container.socialBackend.startChallengeRun(accepted)
            onStartGame()
        }
    }

    fun makeOwnChallengeFromBest() {
        if (socialProfile == null) {
            createProfileForOwnChallenge = true
            showCreateProfileSheet = true
            return
        }
        val best = maxOf(playerProfile.bestScore, socialProfile?.best ?: 0)
        if (best < SocialConfig.CHALLENGE_MIN_SCORE) {
            actionNote = context.getString(R.string.challenge_toast_need_score)
            return
        }
        scope.launch {
            createOrReuseAndShareChallenge(context, container.socialBackend, best)
                .onFailure { err ->
                    val reason = (err as? com.example.twin.domain.social.SocialException)?.reason
                    errorMsg = if (reason == com.example.twin.domain.social.SocialErrorReason.RATE_LIMITED) {
                        context.getString(R.string.challenge_toast_rate_limit)
                    } else {
                        err.message
                    }
                }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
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
            TwinTopBar(title = stringResource(R.string.challenge_screen_title), onBack = onBack)

            if (!container.socialBackend.isAvailable) {
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = Modifier.testTag("challenge_unavailable_card")
                ) {
                    Text(
                        text = stringResource(R.string.social_unavailable),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = stringResource(R.string.menu_play),
                        onClick = {
                            container.socialBackend.clearActiveChallenge()
                            onStartGame()
                        },
                        testTag = "challenge_play_regular_button"
                    )
                }
            } else if (loading) {
                TwinCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.orbA)
                    }
                }
            } else if (errorMsg != null && challenge == null) {
                TwinCard {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.orbA,
                        modifier = Modifier.testTag("challenge_error_text")
                    )
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = stringResource(R.string.menu_play),
                        onClick = {
                            container.socialBackend.clearActiveChallenge()
                            onStartGame()
                        },
                        testTag = "challenge_play_regular_button"
                    )
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.btn_back),
                        onClick = onBack,
                        style = TwinButtonStyle.SECONDARY
                    )
                }
            }

            val rec = challenge
            if (rec != null) {
                val now = System.currentTimeMillis()
                val expired = rec.isExpiredAt(now)
                val myUid = socialProfile?.uid.orEmpty()
                val isSelf = myUid.isNotEmpty() && myUid == rec.fromUid
                val claimedByOther = rec.toUid != null && (myUid.isEmpty() || rec.toUid != myUid) && !isSelf
                val attemptsLeft = if (myUid.isNotEmpty()) rec.attemptsRemainingFor(myUid) else SocialConfig.CHALLENGE_MAX_ATTEMPTS
                val beaten = myUid.isNotEmpty() && rec.hasBeatenTarget(myUid)

                TwinCard(containerColor = colors.laneA) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OrbAvatarCircle(
                            orbId = rec.fromOrb,
                            label = rec.fromName,
                            size = 64.dp,
                            desc = rec.fromName
                        )
                        Text(
                            text = stringResource(R.string.challenge_from_label, rec.fromName).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.muted
                        )
                        Text(
                            text = stringResource(R.string.challenge_beat_target, rec.targetScore).uppercase(),
                            style = MaterialTheme.typography.displaySmall,
                            color = colors.ink,
                            modifier = Modifier.testTag("challenge_target_score")
                        )
                        TwinChip(
                            text = if (expired) {
                                stringResource(R.string.challenge_expired)
                            } else {
                                WeekClock.formatResetCountdown(rec.expiresAtMs - now)
                            },
                            containerColor = colors.card
                        )
                        if (isSelf) {
                            Text(
                                text = stringResource(R.string.challenge_self_notice),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                                modifier = Modifier.testTag("challenge_self_notice")
                            )
                        } else if (!expired && !claimedByOther) {
                            Text(
                                text = stringResource(R.string.challenge_attempts_left, attemptsLeft),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                modifier = Modifier.testTag("challenge_attempts_text")
                            )
                        }
                    }
                }

                if (claimedByOther) {
                    TwinCard(containerColor = colors.laneB) {
                        Text(
                            text = stringResource(R.string.challenge_claimed_other),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                            modifier = Modifier.testTag("challenge_claimed_other_text")
                        )
                        Spacer(Modifier.height(10.dp))
                        TwinButton(
                            text = stringResource(R.string.challenge_make_own_btn),
                            onClick = {
                                container.audioEngine.playUiTap()
                                makeOwnChallengeFromBest()
                            },
                            testTag = "challenge_make_own_button"
                        )
                    }
                }

                if (!isSelf && !expired && !claimedByOther &&
                    rec.fromUid !in localState.friendUids &&
                    rec.fromUid !in localState.blockedUids &&
                    rec.fromUid !in outgoingPendingUids
                ) {
                    TwinCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = alsoAddFriend,
                                onCheckedChange = { alsoAddFriend = it },
                                modifier = Modifier.testTag("challenge_add_friend_checkbox")
                            )
                            Text(
                                text = stringResource(R.string.challenge_also_add_friend, rec.fromName),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink
                            )
                        }
                    }
                }

                errorMsg?.let { err ->
                    Text(text = err, style = MaterialTheme.typography.bodyMedium, color = colors.orbA)
                }
                actionNote?.let { note ->
                    Text(text = note, style = MaterialTheme.typography.bodyMedium, color = colors.orbB)
                }

                if (!expired && !isSelf && !claimedByOther && !beaten && attemptsLeft > 0) {
                    TwinButton(
                        text = stringResource(R.string.btn_play),
                        onClick = {
                            container.audioEngine.playUiTap()
                            if (socialProfile == null) {
                                createProfileForOwnChallenge = false
                                showCreateProfileSheet = true
                            } else {
                                launchAcceptedChallenge(rec)
                            }
                        },
                        testTag = "challenge_play_button"
                    )
                }

                if (expired && !isSelf) {
                    TwinButton(
                        text = stringResource(R.string.menu_play),
                        onClick = {
                            container.audioEngine.playUiTap()
                            container.socialBackend.clearActiveChallenge()
                            onStartGame()
                        },
                        testTag = "challenge_play_regular_button"
                    )
                }

                if (isSelf) {
                    TwinButton(
                        text = stringResource(R.string.profile_share_invite),
                        onClick = { shareChallengeRecord(context, rec) },
                        testTag = "challenge_share_button"
                    )
                } else if (!claimedByOther && (beaten || attemptsLeft == 0 || expired)) {
                    TwinButton(
                        text = stringResource(R.string.challenge_rematch),
                        onClick = {
                            container.audioEngine.playUiTap()
                            if (socialProfile == null) {
                                createProfileForOwnChallenge = false
                                showCreateProfileSheet = true
                            } else {
                                scope.launch {
                                    container.socialBackend.createRematch(rec)
                                        .onSuccess { rematch ->
                                            if (rematch.toUid != null) {
                                                val oppName = rec.fromName.takeIf { rec.fromUid == rematch.toUid }
                                                    ?: rec.toName
                                                    ?: "Friend"
                                                actionNote = context.getString(R.string.challenge_sent_to, oppName)
                                            } else {
                                                shareChallengeRecord(context, rematch)
                                            }
                                        }
                                        .onFailure { errorMsg = it.message }
                                }
                            }
                        },
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "challenge_rematch_button"
                    )
                }
            }
        }
    }

    if (showCreateProfileSheet) {
        CreateProfileBottomSheet(
            container = container,
            onDismiss = { showCreateProfileSheet = false },
            onCreated = {
                showCreateProfileSheet = false
                if (createProfileForOwnChallenge) {
                    makeOwnChallengeFromBest()
                } else {
                    challenge?.let { launchAcceptedChallenge(it) }
                }
            }
        )
    }
}
