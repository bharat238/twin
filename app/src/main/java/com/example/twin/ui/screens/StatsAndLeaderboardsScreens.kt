package com.example.twin.ui.screens

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.ChallengeRecord
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.LeaderboardSpan
import com.example.twin.platform.games.LeaderboardView
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.games.RankMath
import com.example.twin.platform.games.RankRow
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

internal data class WorldLeaderboardUiState(
    val localBest: Int,
    val recentRuns: List<Pair<Int, Long>>,
    val signedIn: Boolean,
    val rankUpdating: Boolean,
    val rankOffline: Boolean,
    val boardLoadFailed: Boolean,
    val selectedSpan: LeaderboardSpan,
    val onSelectSpan: (LeaderboardSpan) -> Unit,
    val selectedView: LeaderboardView,
    val onSelectView: (LeaderboardView) -> Unit,
    val isLoading: Boolean,
    val worldRows: List<RankRow>,
    val spanRank: MyRank?,
    val onSignInClick: () -> Unit,
    val communityState: WorldBoardSectionState?
)

@Composable
internal fun rememberWorldLeaderboardUiState(
    container: AppContainer,
    refreshNonce: Int,
    onRefreshRequested: () -> Unit,
    showCommunityWorldBoard: Boolean = false,
    onChallengeSent: (ChallengeRecord, String) -> Unit = { _, _ -> },
    cachedWorldSnapshots: MutableMap<String, WorldLeaderboardSnapshot>? = null,
    worldLoadedKeys: MutableMap<String, String>? = null
): WorldLeaderboardUiState {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val profile by container.twinRepository.observeProfile()
        .collectAsStateWithLifecycle(initialValue = null)
    val recentRuns by container.twinRepository.observeRecentRuns(25)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val signedIn by container.playGamesManager.signedIn.collectAsStateWithLifecycle()
    val rankUpdating by container.playGamesManager.rankUpdating.collectAsStateWithLifecycle()
    val rankOffline by container.playGamesManager.rankOffline.collectAsStateWithLifecycle()
    val boardLoadFailed by container.playGamesManager.boardLoadFailed.collectAsStateWithLifecycle()

    var selectedSpan by remember { mutableStateOf(LeaderboardSpan.ALL_TIME) }
    var selectedView by remember { mutableStateOf(LeaderboardView.TOP_25) }
    var isLoading by remember { mutableStateOf(false) }
    var worldRows by remember { mutableStateOf<List<RankRow>>(emptyList()) }
    var spanRank by remember { mutableStateOf<MyRank?>(null) }

    val localBest = profile?.bestScore ?: 0

    LaunchedEffect(signedIn, selectedSpan, selectedView, refreshNonce, localBest) {
        if (!signedIn || !GamesIds.isConfigured()) {
            worldRows = emptyList()
            spanRank = null
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val force = refreshNonce > 0
        spanRank = container.playGamesManager.syncLocalBestAndLoadRank(
            activity = activity,
            localBestScore = localBest,
            span = selectedSpan,
            forceRefresh = force
        )
        worldRows = when (selectedView) {
            LeaderboardView.TOP_25 -> container.playGamesManager.loadTop(activity, selectedSpan, 25, forceRefresh = force)
            LeaderboardView.AROUND_ME -> container.playGamesManager.loadAroundMe(activity, selectedSpan, 11, forceRefresh = force)
        }
        isLoading = false
    }

    val communityState = if (showCommunityWorldBoard) {
        rememberWorldBoardSectionState(
            container = container,
            refreshNonce = refreshNonce,
            myBestScore = localBest,
            onChallengeSent = onChallengeSent,
            cachedSnapshots = cachedWorldSnapshots,
            loadedKeys = worldLoadedKeys
        )
    } else {
        null
    }

    return WorldLeaderboardUiState(
        localBest = localBest,
        recentRuns = recentRuns,
        signedIn = signedIn,
        rankUpdating = rankUpdating,
        rankOffline = rankOffline,
        boardLoadFailed = boardLoadFailed,
        selectedSpan = selectedSpan,
        onSelectSpan = { selectedSpan = it },
        selectedView = selectedView,
        onSelectView = { selectedView = it },
        isLoading = isLoading,
        worldRows = worldRows,
        spanRank = spanRank,
        onSignInClick = {
            scope.launch {
                val ok = container.playGamesManager.signInInteractive(activity)
                if (ok) onRefreshRequested()
            }
        },
        communityState = communityState
    )
}

internal fun LazyListScope.worldLeaderboardLazyItems(
    state: WorldLeaderboardUiState,
    container: AppContainer,
    onRefreshRequested: () -> Unit,
    showCommunityWorldBoard: Boolean = false,
    onOpenProfile: () -> Unit = {},
    itemModifier: Modifier = Modifier
) {
    if (showCommunityWorldBoard && state.communityState != null) {
        communityWorldBoardLazyItems(
            state = state.communityState,
            container = container,
            onOpenProfile = onOpenProfile,
            itemModifier = itemModifier
        )
    }

    if (!showCommunityWorldBoard || GamesIds.isConfigured()) {
        item(key = "pgs_span_selector", contentType = "lb_selector") {
            TwinSegmentedControl(
                options = listOf(
                    LeaderboardSpan.ALL_TIME to stringResource(R.string.lb_tab_all_time),
                    LeaderboardSpan.WEEKLY to stringResource(R.string.lb_tab_weekly),
                    LeaderboardSpan.DAILY to stringResource(R.string.lb_tab_daily)
                ),
                selected = state.selectedSpan,
                onSelect = state.onSelectSpan,
                modifier = itemModifier.padding(top = 12.dp)
            )
        }

        item(key = "pgs_view_selector", contentType = "lb_selector") {
            TwinSegmentedControl(
                options = listOf(
                    LeaderboardView.TOP_25 to stringResource(R.string.lb_view_top),
                    LeaderboardView.AROUND_ME to stringResource(R.string.lb_view_around)
                ),
                selected = state.selectedView,
                onSelect = state.onSelectView,
                modifier = itemModifier.padding(top = 12.dp)
            )
        }

        if (!state.signedIn) {
            item(key = "pgs_signed_out", contentType = "lb_banner") {
                val colors = LocalTwinColors.current
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemModifier.padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lb_signed_out),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.lb_sign_in),
                        onClick = state.onSignInClick,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "lb_signin_button"
                    )
                }
            }
        } else if (!GamesIds.isConfigured()) {
            item(key = "pgs_not_configured", contentType = "lb_banner") {
                val colors = LocalTwinColors.current
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemModifier.padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.lb_not_configured),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                }
            }
        }

        if (state.signedIn && GamesIds.isConfigured()) {
            val currentRank = state.spanRank
            val isStaleMismatch = state.selectedSpan == LeaderboardSpan.ALL_TIME &&
                currentRank != null &&
                state.localBest.toLong() > currentRank.score
            if (state.rankUpdating || (isStaleMismatch && !state.rankOffline)) {
                item(key = "pgs_rank_updating", contentType = "lb_rank") {
                    val colors = LocalTwinColors.current
                    TwinCard(
                        containerColor = colors.laneA,
                        modifier = itemModifier.padding(top = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().testTag("lb_rank_updating"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(R.string.lb_rank_updating),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink
                            )
                        }
                    }
                }
            } else if (currentRank != null) {
                item(key = "pgs_my_rank", contentType = "lb_rank") {
                    val colors = LocalTwinColors.current
                    val spanLabel = when (state.selectedSpan) {
                        LeaderboardSpan.ALL_TIME -> stringResource(R.string.lb_tab_all_time)
                        LeaderboardSpan.WEEKLY -> stringResource(R.string.lb_tab_weekly)
                        LeaderboardSpan.DAILY -> stringResource(R.string.lb_tab_daily)
                    }
                    val total = currentRank.totalPlayers
                    val topPct = if (total != null && total >= currentRank.rank) {
                        RankMath.topPercent(currentRank.rank, total)
                    } else null
                    TwinCard(
                        containerColor = colors.laneA,
                        modifier = itemModifier.padding(top = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TwinChip(
                                    text = stringResource(R.string.lb_span_rank, currentRank.rank, spanLabel),
                                    containerColor = colors.card
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.lb_you).uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.ink
                                    )
                                    if (total != null && topPct != null) {
                                        Text(
                                            text = stringResource(
                                                R.string.lb_of_total_top_pct,
                                                java.text.NumberFormat.getIntegerInstance().format(total),
                                                topPct
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.testTag("lb_rank_percent")
                                        )
                                    }
                                    if (state.rankOffline) {
                                        Text(
                                            text = stringResource(R.string.lb_rank_offline),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.testTag("lb_rank_offline")
                                        )
                                    }
                                }
                            }
                            Text(
                                text = currentRank.score.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink
                            )
                        }
                    }
                }
            }
        }

        if (state.isLoading && state.worldRows.isEmpty()) {
            item(key = "pgs_loading", contentType = "lb_state") {
                val colors = LocalTwinColors.current
                TwinCard(modifier = itemModifier.padding(top = 12.dp)) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(32.dp))
                    }
                }
            }
        } else if (state.signedIn && GamesIds.isConfigured() && state.boardLoadFailed && state.worldRows.isEmpty()) {
            item(key = "pgs_error", contentType = "lb_state") {
                val colors = LocalTwinColors.current
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemModifier.padding(top = 12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.lb_load_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        TwinButton(
                            text = stringResource(R.string.lb_retry),
                            onClick = onRefreshRequested,
                            style = TwinButtonStyle.SECONDARY,
                            testTag = "lb_retry_button"
                        )
                    }
                }
            }
        } else if (state.signedIn && GamesIds.isConfigured() && state.worldRows.isNotEmpty()) {
            val rows = state.worldRows
            itemsIndexed(
                items = rows,
                key = { idx, row -> "pgs_row_${row.rank}_${row.name}_$idx" },
                contentType = { _, _ -> "pgs_row" }
            ) { idx, row ->
                val isFirst = idx == 0
                val isLast = idx == rows.lastIndex
                val edge = when {
                    isFirst && isLast -> LazyCardEdge.SINGLE
                    isFirst -> LazyCardEdge.TOP
                    isLast -> LazyCardEdge.BOTTOM
                    else -> LazyCardEdge.MIDDLE
                }
                LazyCardSlice(
                    edge = edge,
                    modifier = if (isFirst) itemModifier.padding(top = 12.dp) else itemModifier,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (isFirst) 16.dp else 0.dp,
                        bottom = if (isLast) 16.dp else 8.dp
                    )
                ) {
                    RankRowItem(row = row)
                }
            }
        }
    }

    if (state.recentRuns.isEmpty()) {
        item(key = "local_best_empty", contentType = "local_best") {
            val colors = LocalTwinColors.current
            TwinCard(modifier = itemModifier.padding(top = 12.dp)) {
                Text(
                    text = stringResource(R.string.lb_local_best).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No runs recorded yet. Play a run to set your first score!",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.muted
                )
            }
        }
    } else {
        item(key = "local_best_header", contentType = "local_best_header") {
            val colors = LocalTwinColors.current
            LazyCardSlice(
                edge = LazyCardEdge.TOP,
                modifier = itemModifier.padding(top = 12.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.lb_local_best).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
            }
        }
        val runs = state.recentRuns
        itemsIndexed(
            items = runs,
            key = { idx, run -> "local_run_${idx}_${run.second}" },
            contentType = { _, _ -> "local_run" }
        ) { idx, (score, _) ->
            val colors = LocalTwinColors.current
            val isLast = idx == runs.lastIndex
            LazyCardSlice(
                edge = if (isLast) LazyCardEdge.BOTTOM else LazyCardEdge.MIDDLE,
                modifier = itemModifier,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 0.dp,
                    bottom = if (isLast) 16.dp else 8.dp
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TwinChip(text = "#${idx + 1}", containerColor = if (idx == 0) colors.laneA else colors.bg)
                    Text(
                        text = score.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.ink
                    )
                }
            }
        }
    }
}

@Composable
private fun RankRowItem(row: RankRow) {
    val colors = LocalTwinColors.current
    val rowBg = if (row.isMe) colors.laneA else colors.bg
    val initials = remember(row.name) { playerInitials(row.name) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(if (row.isMe) 2.dp else 1.5.dp, if (row.isMe) colors.ink else colors.ink.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TwinChip(
                text = "#${row.rank}",
                containerColor = if (row.rank <= 3L) colors.laneB else colors.card
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (row.isMe) colors.orbA else colors.laneB)
                    .border(1.5.dp, colors.ink, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (row.isMe) androidx.compose.ui.graphics.Color.White else colors.ink,
                    maxLines = 1
                )
            }
            Text(
                text = if (row.isMe) "${row.name} (${stringResource(R.string.lb_you)})" else row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = row.score.toString(),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.ink
        )
    }
}

@Composable
fun WorldLeaderboardBody(
    container: AppContainer,
    refreshNonce: Int,
    onRefreshRequested: () -> Unit,
    showCommunityWorldBoard: Boolean = false,
    onOpenProfile: () -> Unit = {},
    onChallengeSent: (ChallengeRecord, String) -> Unit = { _, _ -> },
    cachedWorldSnapshots: MutableMap<String, WorldLeaderboardSnapshot>? = null,
    worldLoadedKeys: MutableMap<String, String>? = null
) {
    val colors = LocalTwinColors.current
    val state = rememberWorldLeaderboardUiState(
        container = container,
        refreshNonce = refreshNonce,
        onRefreshRequested = onRefreshRequested,
        showCommunityWorldBoard = showCommunityWorldBoard,
        onChallengeSent = onChallengeSent,
        cachedWorldSnapshots = cachedWorldSnapshots,
        worldLoadedKeys = worldLoadedKeys
    )

    val spanLabel = when (state.selectedSpan) {
        LeaderboardSpan.ALL_TIME -> stringResource(R.string.lb_tab_all_time)
        LeaderboardSpan.WEEKLY -> stringResource(R.string.lb_tab_weekly)
        LeaderboardSpan.DAILY -> stringResource(R.string.lb_tab_daily)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showCommunityWorldBoard) {
            CommunityWorldBoardSection(
                container = container,
                refreshNonce = refreshNonce,
                myBestScore = state.localBest,
                onOpenProfile = onOpenProfile,
                onChallengeSent = onChallengeSent,
                cachedSnapshots = cachedWorldSnapshots,
                loadedKeys = worldLoadedKeys
            )
        }

        if (!showCommunityWorldBoard || GamesIds.isConfigured()) {
            TwinSegmentedControl(
                options = listOf(
                    LeaderboardSpan.ALL_TIME to stringResource(R.string.lb_tab_all_time),
                    LeaderboardSpan.WEEKLY to stringResource(R.string.lb_tab_weekly),
                    LeaderboardSpan.DAILY to stringResource(R.string.lb_tab_daily)
                ),
                selected = state.selectedSpan,
                onSelect = state.onSelectSpan
            )

            TwinSegmentedControl(
                options = listOf(
                    LeaderboardView.TOP_25 to stringResource(R.string.lb_view_top),
                    LeaderboardView.AROUND_ME to stringResource(R.string.lb_view_around)
                ),
                selected = state.selectedView,
                onSelect = state.onSelectView
            )

            if (!state.signedIn) {
                TwinCard(containerColor = colors.laneB) {
                    Text(
                        text = stringResource(R.string.lb_signed_out),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.lb_sign_in),
                        onClick = state.onSignInClick,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "lb_signin_button"
                    )
                }
            } else if (!GamesIds.isConfigured()) {
                TwinCard(containerColor = colors.laneB) {
                    Text(
                        text = stringResource(R.string.lb_not_configured),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                }
            }

            if (state.signedIn && GamesIds.isConfigured()) {
                val currentRank = state.spanRank
                val isStaleMismatch = state.selectedSpan == LeaderboardSpan.ALL_TIME &&
                    currentRank != null &&
                    state.localBest.toLong() > currentRank.score
                if (state.rankUpdating || (isStaleMismatch && !state.rankOffline)) {
                    TwinCard(containerColor = colors.laneA) {
                        Row(
                            modifier = Modifier.fillMaxWidth().testTag("lb_rank_updating"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(R.string.lb_rank_updating),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink
                            )
                        }
                    }
                } else if (currentRank != null) {
                    val total = currentRank.totalPlayers
                    val topPct = if (total != null && total >= currentRank.rank) {
                        RankMath.topPercent(currentRank.rank, total)
                    } else null
                    TwinCard(containerColor = colors.laneA) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TwinChip(
                                    text = stringResource(R.string.lb_span_rank, currentRank.rank, spanLabel),
                                    containerColor = colors.card
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.lb_you).uppercase(),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.ink
                                    )
                                    if (total != null && topPct != null) {
                                        Text(
                                            text = stringResource(
                                                R.string.lb_of_total_top_pct,
                                                java.text.NumberFormat.getIntegerInstance().format(total),
                                                topPct
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.testTag("lb_rank_percent")
                                        )
                                    }
                                    if (state.rankOffline) {
                                        Text(
                                            text = stringResource(R.string.lb_rank_offline),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.testTag("lb_rank_offline")
                                        )
                                    }
                                }
                            }
                            Text(
                                text = currentRank.score.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink
                            )
                        }
                    }
                }
            }

            if (state.isLoading && state.worldRows.isEmpty()) {
                TwinCard {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(32.dp))
                    }
                }
            } else if (state.signedIn && GamesIds.isConfigured() && state.boardLoadFailed && state.worldRows.isEmpty()) {
                TwinCard(containerColor = colors.laneB) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.lb_load_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        TwinButton(
                            text = stringResource(R.string.lb_retry),
                            onClick = onRefreshRequested,
                            style = TwinButtonStyle.SECONDARY,
                            testTag = "lb_retry_button"
                        )
                    }
                }
            } else if (state.signedIn && GamesIds.isConfigured() && state.worldRows.isNotEmpty()) {
                TwinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.worldRows.forEach { row -> RankRowItem(row = row) }
                    }
                }
            }
        }

        TwinCard {
            Text(
                text = stringResource(R.string.lb_local_best).uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink
            )
            Spacer(Modifier.height(8.dp))
            if (state.recentRuns.isEmpty()) {
                Text(
                    text = "No runs recorded yet. Play a run to set your first score!",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.muted
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.recentRuns.forEachIndexed { idx, (score, _) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TwinChip(text = "#${idx + 1}", containerColor = if (idx == 0) colors.laneA else colors.bg)
                            Text(
                                text = score.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    var refreshNonce by remember { mutableStateOf(0) }
    val state = rememberWorldLeaderboardUiState(
        container = container,
        refreshNonce = refreshNonce,
        onRefreshRequested = { refreshNonce++ }
    )
    val itemModifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { refreshNonce++ },
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("leaderboards_list"),
            contentPadding = PaddingValues(TwinTokens.ScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            item(key = "lb_topbar", contentType = "topbar") {
                Row(
                    modifier = itemModifier,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        TwinTopBar(title = stringResource(R.string.leaderboards_title), onBack = onBack)
                    }
                    IconButton(
                        onClick = { refreshNonce++ },
                        modifier = Modifier.size(48.dp).testTag("lb_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.lb_refresh),
                            tint = colors.ink
                        )
                    }
                }
            }
            worldLeaderboardLazyItems(
                state = state,
                container = container,
                onRefreshRequested = { refreshNonce++ },
                itemModifier = itemModifier
            )
        }
    }
}

private fun playerInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> "${parts[0].first()}${parts[1].first()}".uppercase()
    }
}
