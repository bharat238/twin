package com.example.twin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.usecase.EconomyConfig
import com.example.twin.domain.usecase.MissionGenerator
import com.example.twin.domain.usecase.TrailCatalog
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.LockedBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinProgressBar
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

@Composable
fun TrailScreen(
    container: AppContainer,
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val claimedIndices by container.twinRepository.observeClaimedTrailIndices()
        .collectAsStateWithLifecycle(initialValue = emptySet())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()) {
            TwinTopBar(
                title = stringResource(R.string.trail_title),
                onBack = onBack,
                trailing = {
                    TwinChip(
                        text = stringResource(R.string.trail_progress, profile.lifetimePasses),
                        containerColor = colors.laneA
                    )
                }
            )
            Spacer(Modifier.height(10.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(TrailCatalog.milestones, key = { it.index }) { node ->
                    val reached = profile.lifetimePasses >= node.requiredPasses
                    val claimed = node.index in claimedIndices
                    val progress = (profile.lifetimePasses.toFloat() / node.requiredPasses.toFloat()).coerceIn(0f, 1f)

                    TwinCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "#${node.index} · ${node.rewardLabel}".uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink
                                )
                                Text(
                                    text = "${minOf(profile.lifetimePasses, node.requiredPasses)} / ${node.requiredPasses} passes",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.muted
                                )
                            }
                            when {
                                claimed -> TwinChip(text = stringResource(R.string.btn_claimed), containerColor = colors.laneB)
                                reached -> TwinButton(
                                    text = stringResource(R.string.btn_claim),
                                    onClick = {
                                        scope.launch {
                                            if (container.twinRepository.claimTrailMilestone(node.index)) {
                                                container.audioEngine.playUnlock()
                                            }
                                        }
                                    },
                                    modifier = Modifier.widthIn(min = 96.dp, max = 116.dp)
                                )
                                else -> LockedBadge("${node.requiredPasses}")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TwinProgressBar(progress = progress, fillColor = if (reached) colors.orbA else colors.orbB)
                    }
                }
            }
        }
    }
}

@Composable
fun MissionsScreen(
    container: AppContainer,
    dayKey: String,
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val missions by container.twinRepository.observeMissions(dayKey)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(
                title = stringResource(R.string.missions_title),
                onBack = onBack,
                trailing = { TwinChip(text = dayKey) }
            )

            TwinChip(
                text = stringResource(R.string.daily_cap_note, profile.dailyCoinsEarnedToday, EconomyConfig.DAILY_RUN_COIN_CAP),
                containerColor = colors.laneA
            )

            missions.forEach { mission ->
                TwinCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TwinChip(text = mission.tier.name, containerColor = colors.laneB)
                        val rewardText = buildString {
                            append("+${mission.rewardCoins} Coins")
                            if (mission.rewardShards > 0) append(" · +${mission.rewardShards} Shard")
                        }
                        Text(text = rewardText, style = MaterialTheme.typography.labelSmall, color = colors.orbA)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = MissionGenerator.labelFor(mission),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(6.dp))
                    TwinProgressBar(
                        progress = mission.progress.toFloat() / mission.target.toFloat(),
                        fillColor = if (mission.completed) colors.orbA else colors.orbB
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${mission.progress} / ${mission.target}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                    Spacer(Modifier.height(10.dp))

                    when {
                        mission.claimed -> TwinChip(text = stringResource(R.string.btn_claimed))
                        mission.completed -> TwinButton(
                            text = stringResource(R.string.btn_claim),
                            onClick = {
                                scope.launch {
                                    if (container.twinRepository.claimMission(dayKey, mission.slot)) {
                                        container.audioEngine.playUnlock()
                                    }
                                }
                            }
                        )
                        !mission.rerolled -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TwinButton(
                                text = stringResource(R.string.missions_reroll_coins, EconomyConfig.MISSION_REROLL_COINS),
                                onClick = {
                                    scope.launch { container.twinRepository.rerollMission(dayKey, mission.slot, payWithCoins = true) }
                                },
                                enabled = profile.coins >= EconomyConfig.MISSION_REROLL_COINS,
                                style = TwinButtonStyle.GHOST,
                                modifier = Modifier.weight(1f)
                            )
                            TwinButton(
                                text = stringResource(R.string.missions_reroll_ad),
                                onClick = {
                                    scope.launch {
                                        if (container.adsManager.showRewarded("Reroll Mission")) {
                                            container.twinRepository.rerollMission(dayKey, mission.slot, payWithCoins = false)
                                        }
                                    }
                                },
                                style = TwinButtonStyle.SECONDARY,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AchievementsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val achievements by container.twinRepository.observeAchievements()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val unlockedCount = achievements.count { it.unlocked }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()) {
            TwinTopBar(
                title = stringResource(R.string.achievements_title),
                onBack = onBack,
                trailing = { TwinChip(text = "$unlockedCount / ${achievements.size}", containerColor = colors.laneA) }
            )
            Spacer(Modifier.height(10.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(achievements, key = { it.def.id }) { item ->
                    TwinCard(containerColor = if (item.unlocked) colors.card else colors.card.copy(alpha = 0.72f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.def.title.uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink
                                )
                                Text(
                                    text = item.def.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.muted
                                )
                            }
                            if (item.unlocked) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Unlocked",
                                    tint = colors.orbA
                                )
                            } else {
                                LockedBadge("Locked")
                            }
                        }
                    }
                }
            }
        }
    }
}
