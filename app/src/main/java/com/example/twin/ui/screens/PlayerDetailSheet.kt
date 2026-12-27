package com.example.twin.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.PlayerPublicProfile
import com.example.twin.domain.social.ReportReason
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.social.SocialErrorReason
import com.example.twin.domain.social.SocialException
import com.example.twin.domain.social.WeekClock
import com.example.twin.engine.Config
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerDetailBottomSheet(
    container: AppContainer,
    targetUid: String,
    myBestScore: Int,
    requestSource: FriendRequestSource = FriendRequestSource.CODE,
    onDismiss: () -> Unit,
    onChallengeSent: (ChallengeRecord, String) -> Unit = { _, _ -> },
    onBlockedOrUpdated: () -> Unit = {}
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val outgoingPendingUids by container.socialBackend.outgoingPendingUids.collectAsStateWithLifecycle()

    var retryNonce by remember(targetUid) { mutableIntStateOf(0) }
    var loading by remember(targetUid) { mutableStateOf(true) }
    var publicProfile by remember(targetUid) { mutableStateOf<PlayerPublicProfile?>(null) }
    var loadError by remember(targetUid) { mutableStateOf<String?>(null) }
    var actionFeedback by remember(targetUid) { mutableStateOf<String?>(null) }
    var actionError by remember(targetUid) { mutableStateOf<String?>(null) }
    var actionBusy by remember(targetUid) { mutableStateOf(false) }
    var showBlockConfirm by remember(targetUid) { mutableStateOf(false) }
    var showReportDialog by remember(targetUid) { mutableStateOf(false) }
    var codeCopied by remember(targetUid) { mutableStateOf(false) }
    var giftSentToday by remember(targetUid) { mutableStateOf(false) }
    var pendingReplaceChallenge by remember(targetUid) { mutableStateOf<Pair<ChallengeRecord, PlayerPublicProfile>?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun performChallengeSend(player: PlayerPublicProfile, replaceExisting: Boolean) {
        actionBusy = true
        actionError = null
        scope.launch {
            container.socialBackend.createChallenge(myBestScore, player.uid, replaceExisting = replaceExisting)
                .onSuccess { rec ->
                    onChallengeSent(rec, player.name)
                    onBlockedOrUpdated()
                    onDismiss()
                }
                .onFailure { err ->
                    actionError = when ((err as? SocialException)?.reason) {
                        SocialErrorReason.FRIEND_REQUIRED ->
                            context.getString(R.string.challenge_friend_add_first, player.name)
                        SocialErrorReason.RATE_LIMITED ->
                            context.getString(R.string.challenge_toast_rate_limit)
                        else -> err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                    }
                }
            actionBusy = false
        }
    }

    LaunchedEffect(targetUid, retryNonce) {
        loading = true
        loadError = null
        container.socialBackend.getPlayerPublicProfile(targetUid)
            .onSuccess { prof ->
                publicProfile = prof
                if (prof.isFriend) {
                    container.socialBackend.loadSentGiftRecipientUidsToday(forceRefresh = false)
                        .onSuccess { sentSet -> giftSentToday = prof.uid in sentSet }
                }
            }
            .onFailure { err ->
                loadError = when ((err as? SocialException)?.reason) {
                    SocialErrorReason.NOT_FOUND -> context.getString(R.string.friends_player_gone)
                    SocialErrorReason.NETWORK_ERROR -> context.getString(R.string.menu_challenge_sub_offline)
                    else -> err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                }
            }
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("player_detail_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.player_detail_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )

            when {
                loading && publicProfile == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                            .testTag("player_detail_loading"),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.orbA)
                    }
                }
                loadError != null && publicProfile == null -> {
                    TwinCard(containerColor = colors.bg) {
                        Text(
                            text = loadError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.orbA,
                            modifier = Modifier.testTag("player_detail_error")
                        )
                        Spacer(Modifier.height(10.dp))
                        TwinButton(
                            text = stringResource(R.string.lb_retry),
                            onClick = { retryNonce++ },
                            style = TwinButtonStyle.SECONDARY,
                            testTag = "player_detail_retry"
                        )
                    }
                }
                publicProfile != null -> {
                    val player = publicProfile!!
                    val pendingNow = player.isPendingOutgoing || player.uid in outgoingPendingUids
                    TwinCard(containerColor = colors.laneA) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OrbAvatarCircle(
                                orbId = player.avatarOrb,
                                label = player.name,
                                size = 72.dp,
                                desc = player.name
                            )
                            Text(
                                text = "${player.name} ${CountryUtils.flagEmoji(player.country)}",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.ink,
                                maxLines = 2,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("player_detail_name")
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "${stringResource(R.string.player_detail_friend_code)}: ${player.friendCode}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.muted,
                                    maxLines = 1,
                                    modifier = Modifier.testTag("player_detail_code")
                                )
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Twin Friend Code", player.friendCode))
                                        codeCopied = true
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("player_detail_copy_code")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = stringResource(R.string.profile_copy_code),
                                        tint = colors.ink,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (codeCopied) {
                                Text(
                                    text = stringResource(R.string.profile_code_copied),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.orbB
                                )
                            }
                            when {
                                player.isMe -> TwinChip(
                                    text = stringResource(R.string.player_detail_you),
                                    containerColor = colors.laneB
                                )
                                player.isFriend -> TwinChip(
                                    text = stringResource(R.string.player_detail_already_friends),
                                    containerColor = colors.laneB
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                            .testTag("player_detail_scores"),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TwinCard(
                            containerColor = colors.bg,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = stringResource(R.string.player_detail_all_time).uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = player.best.toString(),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.ink
                                )
                                if (player.best >= Config.SCORE_CAP && player.bestDurationMs > 0L) {
                                    Text(
                                        text = WeekClock.formatDurationMs(player.bestDurationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.orbB
                                    )
                                }
                            }
                        }
                        TwinCard(
                            containerColor = colors.bg,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = stringResource(R.string.player_detail_this_week).uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.muted,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = player.weekBest.toString(),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.orbA
                                )
                            }
                        }
                    }

                    actionError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.orbA,
                            modifier = Modifier.testTag("player_detail_action_error")
                        )
                    }
                    actionFeedback?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.orbB,
                            modifier = Modifier.testTag("player_detail_action_feedback")
                        )
                    }

                    if (!player.isMe) {
                        when {
                            player.isFriend -> {
                                TwinButton(
                                    text = stringResource(R.string.friend_challenge_btn),
                                    onClick = {
                                        if (myBestScore < SocialConfig.CHALLENGE_MIN_SCORE) {
                                            actionError = context.getString(R.string.challenge_toast_need_score)
                                            return@TwinButton
                                        }
                                        actionBusy = true
                                        actionError = null
                                        scope.launch {
                                            val existing = container.socialBackend.findActiveChallengeForFriend(player.uid)
                                            if (existing != null && myBestScore > existing.targetScore) {
                                                actionBusy = false
                                                pendingReplaceChallenge = existing to player
                                            } else {
                                                performChallengeSend(player, replaceExisting = false)
                                            }
                                        }
                                    },
                                    enabled = !actionBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "player_detail_challenge_button"
                                )
                                TwinButton(
                                    text = if (giftSentToday) {
                                        stringResource(R.string.gifts_sent_today)
                                    } else {
                                        stringResource(R.string.gifts_send_btn)
                                    },
                                    onClick = {
                                        actionBusy = true
                                        actionError = null
                                        actionFeedback = null
                                        scope.launch {
                                            container.socialBackend.sendGift(player.uid)
                                                .onSuccess { gift ->
                                                    giftSentToday = true
                                                    actionFeedback = context.getString(
                                                        R.string.gifts_sent_toast,
                                                        gift.coinAmount,
                                                        player.name
                                                    )
                                                    onBlockedOrUpdated()
                                                }
                                                .onFailure { err ->
                                                    actionError = when ((err as? SocialException)?.reason) {
                                                        SocialErrorReason.ALREADY_REQUESTED -> {
                                                            giftSentToday = true
                                                            context.getString(R.string.gifts_already_sent_today)
                                                        }
                                                        SocialErrorReason.RATE_LIMITED ->
                                                            context.getString(R.string.gifts_daily_limit)
                                                        SocialErrorReason.FRIEND_REQUIRED ->
                                                            context.getString(R.string.gifts_mutual_required)
                                                        else -> err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                                                    }
                                                }
                                            actionBusy = false
                                        }
                                    },
                                    style = TwinButtonStyle.SECONDARY,
                                    enabled = !actionBusy && !giftSentToday,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "player_detail_gift_button"
                                )
                            }
                            pendingNow -> {
                                TwinChip(
                                    text = stringResource(R.string.player_detail_request_pending),
                                    containerColor = colors.laneA,
                                    modifier = Modifier.testTag("player_detail_requested_chip")
                                )
                            }
                            else -> {
                                TwinButton(
                                    text = stringResource(R.string.player_detail_add_friend),
                                    onClick = {
                                        actionBusy = true
                                        actionError = null
                                        actionFeedback = null
                                        scope.launch {
                                            container.socialBackend.sendFriendRequest(player.uid, requestSource)
                                                .onSuccess {
                                                    actionFeedback = context.getString(R.string.friend_request_sent, player.name)
                                                    retryNonce++
                                                    onBlockedOrUpdated()
                                                }
                                                .onFailure { err ->
                                                    actionError = err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                                                }
                                            actionBusy = false
                                        }
                                    },
                                    enabled = !actionBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "player_detail_add_button"
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TwinButton(
                                text = stringResource(R.string.friends_report),
                                onClick = { showReportDialog = true },
                                enabled = !actionBusy,
                                style = TwinButtonStyle.GHOST,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                testTag = "player_detail_report_button"
                            )
                            TwinButton(
                                text = stringResource(R.string.friends_block),
                                onClick = { showBlockConfirm = true },
                                enabled = !actionBusy,
                                style = TwinButtonStyle.GHOST,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                testTag = "player_detail_block_button"
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    val currentPlayer = publicProfile
    if (showBlockConfirm && currentPlayer != null) {
        TwinConfirmDialog(
            title = stringResource(R.string.friends_block),
            body = "Block ${currentPlayer.name}? They will be removed from your friends and filtered from squads.",
            confirmText = stringResource(R.string.btn_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                showBlockConfirm = false
                actionBusy = true
                scope.launch {
                    container.socialBackend.blockUser(currentPlayer.uid)
                        .onSuccess {
                            onBlockedOrUpdated()
                            onDismiss()
                        }
                        .onFailure { err ->
                            actionError = err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                        }
                    actionBusy = false
                }
            },
            onDismiss = { showBlockConfirm = false }
        )
    }

    pendingReplaceChallenge?.let { (existing, player) ->
        TwinConfirmDialog(
            title = stringResource(R.string.challenge_replace_title),
            body = stringResource(R.string.challenge_replace_body, player.name, existing.targetScore, myBestScore),
            confirmText = stringResource(R.string.challenge_replace_confirm),
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                pendingReplaceChallenge = null
                performChallengeSend(player, replaceExisting = true)
            },
            onDismiss = { pendingReplaceChallenge = null }
        )
    }

    if (showReportDialog && currentPlayer != null) {
        ReportReasonDialog(
            targetName = currentPlayer.name,
            onSelectReason = { reason ->
                showReportDialog = false
                scope.launch {
                    container.socialBackend.reportUser(currentPlayer.uid, reason)
                        .onSuccess { actionFeedback = context.getString(R.string.friends_report_sent) }
                        .onFailure { err ->
                            actionError = err.message ?: context.getString(R.string.menu_challenge_sub_offline)
                        }
                }
            },
            onDismiss = { showReportDialog = false }
        )
    }
}

@Composable
fun ReportReasonDialog(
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
