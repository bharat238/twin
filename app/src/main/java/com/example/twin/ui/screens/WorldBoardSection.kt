package com.example.twin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.twin.domain.social.CountryUtils
import com.example.twin.domain.social.FriendRequestSource
import com.example.twin.domain.social.LeaderboardMetric
import com.example.twin.domain.social.SocialProfile
import com.example.twin.domain.social.WeekClock
import com.example.twin.domain.social.WorldBoardEntry
import com.example.twin.domain.social.WorldLeaderboardSnapshot
import com.example.twin.domain.social.WorldScope
import com.example.twin.engine.Config
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSegmentedControl

internal data class WorldBoardSectionState(
    val socialProfile: SocialProfile?,
    val myCountry: String,
    val myCountryFlag: String,
    val selectedMetric: LeaderboardMetric,
    val onSelectMetric: (LeaderboardMetric) -> Unit,
    val selectedScope: WorldScope,
    val onSelectScope: (WorldScope) -> Unit,
    val loading: Boolean,
    val snapshot: WorldLeaderboardSnapshot?,
    val errorMessage: String?,
    val onRetry: () -> Unit,
    val onInspectPlayer: (String) -> Unit
)

@Composable
internal fun rememberWorldBoardSectionState(
    container: AppContainer,
    refreshNonce: Int,
    myBestScore: Int,
    onChallengeSent: (ChallengeRecord, String) -> Unit,
    cachedSnapshots: MutableMap<String, WorldLeaderboardSnapshot>? = null,
    loadedKeys: MutableMap<String, String>? = null
): WorldBoardSectionState {
    val context = LocalContext.current
    val socialProfile by container.socialBackend.profile.collectAsStateWithLifecycle()

    val myCountry = remember(socialProfile?.country) {
        CountryUtils.normalizeCountryCode(socialProfile?.country)
    }
    val myCountryFlag = remember(myCountry) { CountryUtils.flagEmoji(myCountry) }

    var selectedMetric by remember { mutableStateOf(LeaderboardMetric.ALL_TIME) }
    var selectedScope by remember { mutableStateOf(WorldScope.GLOBAL) }
    var localRefresh by remember { mutableIntStateOf(0) }

    val cacheKey = "${selectedMetric.name}:${selectedScope.name}:$myCountry"
    val loadSignature = "${refreshNonce}:${localRefresh}:${socialProfile?.uid.orEmpty()}:${socialProfile?.showOnWorldBoard}"

    var loading by remember { mutableStateOf(cachedSnapshots?.get(cacheKey) == null) }
    var snapshot by remember(cacheKey) { mutableStateOf(cachedSnapshots?.get(cacheKey)) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedPlayerUid by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedMetric, selectedScope, myCountry, refreshNonce, localRefresh, socialProfile?.uid, socialProfile?.showOnWorldBoard) {
        val cached = cachedSnapshots?.get(cacheKey)
        if (cached != null && loadedKeys?.get(cacheKey) == loadSignature) {
            snapshot = cached
            loading = false
            return@LaunchedEffect
        }
        loading = cached == null
        errorMessage = null
        val force = refreshNonce > 0 || localRefresh > 0
        val countryArg = if (selectedScope == WorldScope.COUNTRY) myCountry else null
        container.socialBackend.loadWorldLeaderboard(
            metric = selectedMetric,
            countryCode = countryArg,
            forceRefresh = force
        ).onSuccess { snap ->
            snapshot = snap
            cachedSnapshots?.put(cacheKey, snap)
            loadedKeys?.put(cacheKey, loadSignature)
        }.onFailure {
            errorMessage = if (!container.socialBackend.isAvailable) {
                context.getString(R.string.world_unavailable)
            } else {
                context.getString(R.string.world_load_error)
            }
        }
        loading = false
    }

    selectedPlayerUid?.let { uid ->
        PlayerDetailBottomSheet(
            container = container,
            targetUid = uid,
            myBestScore = myBestScore,
            requestSource = FriendRequestSource.NAME_SEARCH,
            onDismiss = { selectedPlayerUid = null },
            onChallengeSent = onChallengeSent,
            onBlockedOrUpdated = {
                selectedPlayerUid = null
                localRefresh++
            }
        )
    }

    return WorldBoardSectionState(
        socialProfile = socialProfile,
        myCountry = myCountry,
        myCountryFlag = myCountryFlag,
        selectedMetric = selectedMetric,
        onSelectMetric = { metric ->
            container.audioEngine.playUiTap()
            selectedMetric = metric
        },
        selectedScope = selectedScope,
        onSelectScope = { scope ->
            container.audioEngine.playUiTap()
            selectedScope = scope
        },
        loading = loading,
        snapshot = snapshot,
        errorMessage = errorMessage,
        onRetry = { localRefresh++ },
        onInspectPlayer = { uid ->
            container.audioEngine.playUiTap()
            selectedPlayerUid = uid
        }
    )
}

internal fun LazyListScope.communityWorldBoardLazyItems(
    state: WorldBoardSectionState,
    container: AppContainer,
    onOpenProfile: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    item(key = "world_metric_selector", contentType = "world_selector") {
        TwinSegmentedControl(
            options = listOf(
                LeaderboardMetric.ALL_TIME to stringResource(R.string.world_metric_all_time),
                LeaderboardMetric.THIS_WEEK to stringResource(R.string.world_metric_week)
            ),
            selected = state.selectedMetric,
            onSelect = state.onSelectMetric,
            modifier = itemModifier.testTag("world_metric_selector")
        )
    }

    item(key = "world_scope_selector", contentType = "world_selector") {
        TwinSegmentedControl(
            options = listOf(
                WorldScope.GLOBAL to stringResource(R.string.world_scope_global),
                WorldScope.COUNTRY to stringResource(R.string.world_scope_country, state.myCountryFlag, state.myCountry)
            ),
            selected = state.selectedScope,
            onSelect = state.onSelectScope,
            modifier = itemModifier.padding(top = 10.dp).testTag("world_scope_selector")
        )
    }

    val currentSnap = state.snapshot
    if (currentSnap != null && currentSnap.fromCache) {
        item(key = "world_offline_banner", contentType = "world_banner") {
            val colors = LocalTwinColors.current
            TwinCard(
                containerColor = colors.laneB,
                modifier = itemModifier.padding(top = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.world_offline_banner),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    modifier = Modifier.testTag("world_offline_banner")
                )
            }
        }
    }

    if (state.socialProfile == null && container.socialBackend.isAvailable) {
        item(key = "world_create_profile_banner", contentType = "world_banner") {
            val colors = LocalTwinColors.current
            TwinCard(
                containerColor = colors.laneA,
                modifier = itemModifier.padding(top = 10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("world_create_profile_banner"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.world_create_profile_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    TwinButton(
                        text = stringResource(R.string.world_open_profile_btn),
                        onClick = onOpenProfile,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "world_open_profile_btn"
                    )
                }
            }
        }
    } else if (currentSnap != null && !currentSnap.myShowOnWorldBoard) {
        item(key = "world_hidden_banner", contentType = "world_banner") {
            val colors = LocalTwinColors.current
            TwinCard(
                containerColor = colors.laneB,
                modifier = itemModifier.padding(top = 10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("world_hidden_banner"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.world_hidden_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    TwinButton(
                        text = stringResource(R.string.world_open_profile_btn),
                        onClick = onOpenProfile,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "world_open_profile_btn"
                    )
                }
            }
        }
    } else if (currentSnap?.myRow != null) {
        item(key = "world_my_rank_card", contentType = "world_rank") {
            val colors = LocalTwinColors.current
            val myRow = currentSnap.myRow
            TwinCard(
                containerColor = colors.laneA,
                modifier = itemModifier.padding(top = 10.dp)
            ) {
                WorldMyRankRow(myRow = myRow, totalRankedPlayers = currentSnap.totalRankedPlayers)
            }
        }
    } else if (currentSnap != null && currentSnap.myShowOnWorldBoard && (currentSnap.myExactRank != null || currentSnap.pointsToTop50 != null)) {
        item(key = "world_outside_top50_card", contentType = "world_rank") {
            TwinCard(
                containerColor = LocalTwinColors.current.card,
                modifier = itemModifier.padding(top = 10.dp)
            ) {
                WorldOutsideTop50Content(currentSnap = currentSnap)
            }
        }
    }

    when {
        state.loading && (currentSnap == null || currentSnap.entries.isEmpty()) -> {
            item(key = "world_loading", contentType = "world_state") {
                val colors = LocalTwinColors.current
                TwinCard(modifier = itemModifier.padding(top = 10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                            .testTag("world_loading"),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = colors.orbA,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }

        state.errorMessage != null && (currentSnap == null || currentSnap.entries.isEmpty()) -> {
            item(key = "world_error_card", contentType = "world_state") {
                val colors = LocalTwinColors.current
                TwinCard(
                    containerColor = colors.laneB,
                    modifier = itemModifier.padding(top = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().testTag("world_error_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        if (container.socialBackend.isAvailable) {
                            TwinButton(
                                text = stringResource(R.string.world_retry_btn),
                                onClick = state.onRetry,
                                style = TwinButtonStyle.SECONDARY,
                                testTag = "world_retry_button"
                            )
                        }
                    }
                }
            }
        }

        currentSnap != null && currentSnap.entries.isEmpty() -> {
            item(key = "world_empty_card", contentType = "world_state") {
                val colors = LocalTwinColors.current
                val emptyText = when {
                    state.selectedMetric == LeaderboardMetric.THIS_WEEK -> stringResource(R.string.world_empty_week)
                    state.selectedScope == WorldScope.COUNTRY -> stringResource(R.string.world_empty_country, state.myCountry)
                    else -> stringResource(R.string.world_empty_global)
                }
                TwinCard(modifier = itemModifier.padding(top = 10.dp)) {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("world_empty_card")
                    )
                }
            }
        }

        currentSnap != null -> {
            val entries = currentSnap.entries
            item(key = "world_board_header", contentType = "world_header") {
                LazyCardSlice(
                    edge = LazyCardEdge.TOP,
                    modifier = itemModifier.padding(top = 10.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.world_board_title).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalTwinColors.current.ink
                    )
                }
            }
            itemsIndexed(
                items = entries,
                key = { _, entry -> "world_row_${entry.uid}" },
                contentType = { _, _ -> "world_row" }
            ) { idx, entry ->
                val isLast = idx == entries.lastIndex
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
                    WorldBoardRowItem(
                        entry = entry,
                        onClick = { state.onInspectPlayer(entry.uid) }
                    )
                }
            }
        }
    }
}

@Composable
fun CommunityWorldBoardSection(
    container: AppContainer,
    refreshNonce: Int,
    myBestScore: Int,
    onOpenProfile: () -> Unit,
    onChallengeSent: (ChallengeRecord, String) -> Unit,
    cachedSnapshots: MutableMap<String, WorldLeaderboardSnapshot>? = null,
    loadedKeys: MutableMap<String, String>? = null
) {
    val colors = LocalTwinColors.current
    val state = rememberWorldBoardSectionState(
        container = container,
        refreshNonce = refreshNonce,
        myBestScore = myBestScore,
        onChallengeSent = onChallengeSent,
        cachedSnapshots = cachedSnapshots,
        loadedKeys = loadedKeys
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TwinSegmentedControl(
            options = listOf(
                LeaderboardMetric.ALL_TIME to stringResource(R.string.world_metric_all_time),
                LeaderboardMetric.THIS_WEEK to stringResource(R.string.world_metric_week)
            ),
            selected = state.selectedMetric,
            onSelect = state.onSelectMetric,
            modifier = Modifier.testTag("world_metric_selector")
        )

        TwinSegmentedControl(
            options = listOf(
                WorldScope.GLOBAL to stringResource(R.string.world_scope_global),
                WorldScope.COUNTRY to stringResource(R.string.world_scope_country, state.myCountryFlag, state.myCountry)
            ),
            selected = state.selectedScope,
            onSelect = state.onSelectScope,
            modifier = Modifier.testTag("world_scope_selector")
        )

        val currentSnap = state.snapshot
        if (currentSnap != null && currentSnap.fromCache) {
            TwinCard(containerColor = colors.laneB) {
                Text(
                    text = stringResource(R.string.world_offline_banner),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    modifier = Modifier.testTag("world_offline_banner")
                )
            }
        }

        if (state.socialProfile == null && container.socialBackend.isAvailable) {
            TwinCard(containerColor = colors.laneA) {
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("world_create_profile_banner"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.world_create_profile_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    TwinButton(
                        text = stringResource(R.string.world_open_profile_btn),
                        onClick = onOpenProfile,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "world_open_profile_btn"
                    )
                }
            }
        } else if (currentSnap != null && !currentSnap.myShowOnWorldBoard) {
            TwinCard(containerColor = colors.laneB) {
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("world_hidden_banner"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.world_hidden_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink
                    )
                    TwinButton(
                        text = stringResource(R.string.world_open_profile_btn),
                        onClick = onOpenProfile,
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "world_open_profile_btn"
                    )
                }
            }
        } else if (currentSnap?.myRow != null) {
            TwinCard(containerColor = colors.laneA) {
                WorldMyRankRow(myRow = currentSnap.myRow, totalRankedPlayers = currentSnap.totalRankedPlayers)
            }
        } else if (currentSnap != null && currentSnap.myShowOnWorldBoard && (currentSnap.myExactRank != null || currentSnap.pointsToTop50 != null)) {
            TwinCard(containerColor = colors.card) {
                WorldOutsideTop50Content(currentSnap = currentSnap)
            }
        }

        when {
            state.loading && (currentSnap == null || currentSnap.entries.isEmpty()) -> {
                TwinCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                            .testTag("world_loading"),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = colors.orbA,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }

            state.errorMessage != null && (currentSnap == null || currentSnap.entries.isEmpty()) -> {
                TwinCard(containerColor = colors.laneB) {
                    Column(
                        modifier = Modifier.fillMaxWidth().testTag("world_error_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        if (container.socialBackend.isAvailable) {
                            TwinButton(
                                text = stringResource(R.string.world_retry_btn),
                                onClick = state.onRetry,
                                style = TwinButtonStyle.SECONDARY,
                                testTag = "world_retry_button"
                            )
                        }
                    }
                }
            }

            currentSnap != null && currentSnap.entries.isEmpty() -> {
                val emptyText = when {
                    state.selectedMetric == LeaderboardMetric.THIS_WEEK -> stringResource(R.string.world_empty_week)
                    state.selectedScope == WorldScope.COUNTRY -> stringResource(R.string.world_empty_country, state.myCountry)
                    else -> stringResource(R.string.world_empty_global)
                }
                TwinCard {
                    Text(
                        text = emptyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("world_empty_card")
                    )
                }
            }

            currentSnap != null -> {
                TwinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.world_board_title).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink
                        )
                        currentSnap.entries.forEach { entry ->
                            key(entry.uid) {
                                WorldBoardRowItem(
                                    entry = entry,
                                    onClick = { state.onInspectPlayer(entry.uid) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorldMyRankRow(myRow: WorldBoardEntry, totalRankedPlayers: Long?) {
    val colors = LocalTwinColors.current
    Row(
        modifier = Modifier.fillMaxWidth().testTag("world_my_rank_card"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            TwinChip(
                text = if (totalRankedPlayers != null) {
                    stringResource(R.string.world_exact_rank_of_total, myRow.rank, totalRankedPlayers)
                } else {
                    "#${myRow.rank}"
                },
                containerColor = colors.card
            )
            Column {
                Text(
                    text = stringResource(R.string.world_my_rank_label).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
                Text(
                    text = "${CountryUtils.flagEmoji(myRow.country)} ${myRow.name}",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = myRow.score.toString(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink
            )
            if (myRow.score >= Config.SCORE_CAP && myRow.bestDurationMs > 0L) {
                Text(
                    text = WeekClock.formatDurationMs(myRow.bestDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }
    }
}

@Composable
private fun WorldOutsideTop50Content(currentSnap: WorldLeaderboardSnapshot) {
    val colors = LocalTwinColors.current
    Column(
        modifier = Modifier.fillMaxWidth().testTag("world_outside_top50_card"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val exactRank = currentSnap.myExactRank
        val total = currentSnap.totalRankedPlayers
        val rankHeading = when {
            exactRank != null && total != null ->
                "${stringResource(R.string.world_my_rank_label)}: ${stringResource(R.string.world_exact_rank_of_total, exactRank, total)}"
            exactRank != null ->
                stringResource(R.string.world_exact_rank_outside_top50, exactRank)
            else ->
                stringResource(R.string.world_outside_top50)
        }
        Text(
            text = rankHeading,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
            modifier = Modifier.testTag("world_exact_rank_text")
        )
        if (currentSnap.pointsToTop50 != null) {
            Text(
                text = stringResource(R.string.world_points_to_top50, currentSnap.pointsToTop50),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
    }
}

@Composable
private fun WorldBoardRowItem(
    entry: WorldBoardEntry,
    onClick: () -> Unit
) {
    val colors = LocalTwinColors.current
    val rowBg = if (entry.isMe) colors.laneA else colors.bg
    val borderColor = if (entry.isMe) colors.ink else colors.ink.copy(alpha = 0.25f)
    val flag = remember(entry.country) { CountryUtils.flagEmoji(entry.country) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .border(if (entry.isMe) 2.dp else 1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("world_row_${entry.uid}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TwinChip(
                text = "#${entry.rank}",
                containerColor = if (entry.rank <= 3) colors.laneB else colors.card
            )
            OrbAvatarCircle(
                orbId = entry.avatarOrb,
                label = entry.name,
                size = 32.dp,
                desc = stringResource(R.string.profile_avatar_desc, entry.name)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (entry.isMe) "${entry.name} (${stringResource(R.string.lb_you)})" else entry.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (entry.isMe) FontWeight.Bold else FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$flag ${entry.country}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = entry.score.toString(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink
            )
            if (entry.score >= Config.SCORE_CAP && entry.bestDurationMs > 0L) {
                Text(
                    text = WeekClock.formatDurationMs(entry.bestDurationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }
    }
}
