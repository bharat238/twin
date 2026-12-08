package com.example.twin.ui.screens

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.platform.games.GamesIds
import com.example.twin.platform.games.LeaderboardSpan
import com.example.twin.platform.games.LeaderboardView
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.games.RankRow
import com.example.twin.ui.theme.AdaptiveBanner
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

@Composable
fun LeaderboardsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val recentRuns by container.twinRepository.observeRecentRuns(25)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val signedIn by container.playGamesManager.signedIn.collectAsStateWithLifecycle()
    val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
    val isAdFree = adFreeState.isAdFree
    val canRequestAds by container.consentController.canRequestAds.collectAsStateWithLifecycle()

    var selectedSpan by remember { mutableStateOf(LeaderboardSpan.ALL_TIME) }
    var selectedView by remember { mutableStateOf(LeaderboardView.TOP_25) }
    var isLoading by remember { mutableStateOf(false) }
    var worldRows by remember { mutableStateOf<List<RankRow>>(emptyList()) }
    var spanRank by remember { mutableStateOf<MyRank?>(null) }
    var refreshNonce by remember { mutableStateOf(0) }

    LaunchedEffect(signedIn, selectedSpan, selectedView, refreshNonce) {
        if (!signedIn || !GamesIds.isConfigured()) {
            worldRows = emptyList()
            spanRank = null
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val force = refreshNonce > 0
        container.playGamesManager.flushPendingScore(activity)
        spanRank = container.playGamesManager.loadMyRank(activity, selectedSpan, forceRefresh = force)
        worldRows = when (selectedView) {
            LeaderboardView.TOP_25 -> container.playGamesManager.loadTop(activity, selectedSpan, 25, forceRefresh = force)
            LeaderboardView.AROUND_ME -> container.playGamesManager.loadAroundMe(activity, selectedSpan, 11, forceRefresh = force)
        }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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

            TwinSegmentedControl(
                options = listOf(
                    LeaderboardSpan.ALL_TIME to stringResource(R.string.lb_tab_all_time),
                    LeaderboardSpan.WEEKLY to stringResource(R.string.lb_tab_weekly),
                    LeaderboardSpan.DAILY to stringResource(R.string.lb_tab_daily)
                ),
                selected = selectedSpan,
                onSelect = { selectedSpan = it }
            )

            TwinSegmentedControl(
                options = listOf(
                    LeaderboardView.TOP_25 to stringResource(R.string.lb_view_top),
                    LeaderboardView.AROUND_ME to stringResource(R.string.lb_view_around)
                ),
                selected = selectedView,
                onSelect = { selectedView = it }
            )

            if (!signedIn) {
                TwinCard(containerColor = colors.laneB) {
                    Text(
                        text = stringResource(R.string.lb_signed_out),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.lb_sign_in),
                        onClick = {
                            scope.launch {
                                val ok = container.playGamesManager.signInInteractive(activity)
                                if (ok) refreshNonce++
                            }
                        },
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

            spanRank?.let { me ->
                val topPct = com.example.twin.platform.games.RankMath.topPercent(me.rank, me.totalPlayers)
                TwinCard(containerColor = colors.laneA) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TwinChip(text = "#${me.rank}", containerColor = colors.card)
                            Column {
                                Text(
                                    text = stringResource(R.string.lb_you).uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink
                                )
                                val total = me.totalPlayers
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
                            }
                        }
                        Text(
                            text = me.score.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.ink
                        )
                    }
                }
            }

            if (isLoading) {
                TwinCard {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = colors.orbA, modifier = Modifier.size(32.dp))
                    }
                }
            } else if (signedIn && GamesIds.isConfigured() && worldRows.isNotEmpty()) {
                TwinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        worldRows.forEach { row ->
                            val rowBg = if (row.isMe) colors.laneA else colors.bg
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(rowBg)
                                    .border(1.5.dp, if (row.isMe) colors.ink else colors.ink.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TwinChip(
                                        text = "#${row.rank}",
                                        containerColor = if (row.rank <= 3L) colors.laneB else colors.card
                                    )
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
                    }
                }
            }

            // Local top runs always available offline or as personal fallback
            TwinCard {
                Text(
                    text = stringResource(R.string.lb_local_best).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
                Spacer(Modifier.height(8.dp))
                if (recentRuns.isEmpty()) {
                    Text(
                        text = "No runs recorded yet. Play a run to set your first score!",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.muted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        recentRuns.forEachIndexed { idx, (score, _) ->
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
    AdaptiveBanner(
        isAdFree = isAdFree,
        canRequestAds = canRequestAds,
        billingFirstCheckDone = adFreeState.firstCheckDone
    )
    }
}
