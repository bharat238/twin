package com.example.twin.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.engine.GameMode
import com.example.twin.engine.SeedCode
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.LockedBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar

@Composable
fun ModesScreen(
    bests: Map<GameMode, Int>,
    onBack: () -> Unit,
    onPlayMode: (GameMode, Int?) -> Unit,
    onOpenDaily: () -> Unit
) {
    val colors = LocalTwinColors.current
    var seedInput by remember { mutableStateOf("") }
    var seedError by remember { mutableStateOf(false) }
    val classicBest = bests[GameMode.CLASSIC] ?: 0
    val echoUnlocked = BuildConfig.ENABLE_ECHO_MODE && classicBest >= 40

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.modes_title), onBack = onBack)

            ModeCard(
                title = stringResource(R.string.mode_classic_name),
                desc = stringResource(R.string.mode_classic_desc),
                best = bests[GameMode.CLASSIC] ?: 0,
                onPlay = { onPlayMode(GameMode.CLASSIC, null) }
            )
            ModeCard(
                title = stringResource(R.string.mode_daily_name),
                desc = stringResource(R.string.mode_daily_desc),
                best = bests[GameMode.DAILY] ?: 0,
                onPlay = onOpenDaily
            )
            ModeCard(
                title = stringResource(R.string.mode_hardcore_name),
                desc = stringResource(R.string.mode_hardcore_desc),
                best = bests[GameMode.HARDCORE] ?: 0,
                onPlay = { onPlayMode(GameMode.HARDCORE, null) }
            )
            ModeCard(
                title = stringResource(R.string.mode_zen_name),
                desc = stringResource(R.string.mode_zen_desc),
                best = null,
                onPlay = { onPlayMode(GameMode.ZEN, null) }
            )

            // Practice Seed card (F7)
            TwinCard {
                Text(
                    text = stringResource(R.string.mode_seed_name).uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.mode_seed_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = seedInput,
                    onValueChange = {
                        seedInput = it.uppercase().take(SeedCode.LENGTH)
                        seedError = false
                    },
                    label = { Text(stringResource(R.string.seed_enter_label)) },
                    singleLine = true,
                    isError = seedError,
                    modifier = Modifier.fillMaxWidth().testTag("seed_code_input")
                )
                if (seedError) {
                    Text(
                        text = stringResource(R.string.seed_invalid),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.orbA
                    )
                }
                Spacer(Modifier.height(10.dp))
                TwinButton(
                    text = stringResource(R.string.seed_play),
                    onClick = {
                        val decoded = SeedCode.decode(seedInput)
                        if (decoded == null) {
                            seedError = true
                        } else {
                            onPlayMode(GameMode.PRACTICE_SEED, decoded.first)
                        }
                    },
                    style = TwinButtonStyle.SECONDARY
                )
            }

            // Echo mode card (flag gated for v1.1 unless enabled)
            TwinCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.mode_echo_name).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink
                    )
                    if (!echoUnlocked) {
                        LockedBadge(if (BuildConfig.ENABLE_ECHO_MODE) "Classic 40" else "v1.1")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.mode_echo_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                if (echoUnlocked) {
                    Spacer(Modifier.height(10.dp))
                    TwinButton(
                        text = stringResource(R.string.btn_play),
                        onClick = { onPlayMode(GameMode.ECHO, null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeCard(
    title: String,
    desc: String,
    best: Int?,
    onPlay: () -> Unit
) {
    val colors = LocalTwinColors.current
    TwinCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title.uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
            if (best != null) {
                TwinChip(text = stringResource(R.string.best_label, best))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(text = desc, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Spacer(Modifier.height(12.dp))
        TwinButton(text = stringResource(R.string.btn_play), onClick = onPlay)
    }
}

@Composable
fun DailyScreen(
    container: AppContainer,
    dayKey: String,
    profile: PlayerProfile,
    clockConsistent: Boolean,
    onBack: () -> Unit,
    onPlayScored: () -> Unit,
    onPlayPractice: () -> Unit,
    onOpenLeaderboards: () -> Unit
) {
    val colors = LocalTwinColors.current
    val dailyRecord by container.twinRepository.observeDailyRecord(dayKey)
        .collectAsStateWithLifecycle(initialValue = null)
    val modifier = remember(dayKey) { DailySchedule.modifierForDay(dayKey) }
    val alreadyCompleted = dailyRecord?.completed == true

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.daily_title), onBack = onBack)

            TwinCard {
                Text(text = dayKey, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.daily_modifier, modifier.id).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = modifierDescription(modifier.id),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.muted
                )
                Spacer(Modifier.height(14.dp))

                if (!clockConsistent) {
                    Text(
                        text = stringResource(R.string.daily_clock_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.orbA
                    )
                    Spacer(Modifier.height(10.dp))
                }

                TwinButton(
                    text = if (alreadyCompleted) {
                        stringResource(R.string.daily_scored_done, dailyRecord?.scoredResult ?: 0)
                    } else {
                        stringResource(R.string.daily_scored_btn)
                    },
                    onClick = onPlayScored,
                    enabled = !alreadyCompleted && clockConsistent,
                    testTag = "daily_scored_button"
                )
                Spacer(Modifier.height(10.dp))
                TwinButton(
                    text = stringResource(R.string.daily_practice_btn),
                    onClick = onPlayPractice,
                    style = TwinButtonStyle.SECONDARY,
                    testTag = "daily_practice_button"
                )
            }

            // 7-day Streak Calendar with Grace Token (F9)
            TwinCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.daily_streak, profile.dailyStreak).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink
                    )
                    TwinChip(
                        text = if (profile.graceTokenUsed) {
                            stringResource(R.string.daily_grace_used)
                        } else {
                            stringResource(R.string.daily_grace_available)
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val litDays = (profile.dailyStreak % 7).let { if (it == 0 && profile.dailyStreak > 0) 7 else it }
                    for (day in 1..7) {
                        val lit = day <= litDays
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (lit) colors.orbA else colors.bg)
                                .border(2.dp, colors.ink, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "D$day",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (lit) Color.White else colors.ink
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TwinButton(
                    text = stringResource(R.string.menu_leaderboards),
                    onClick = onOpenLeaderboards,
                    style = TwinButtonStyle.GHOST
                )
            }
        }
    }
}

private fun modifierDescription(id: String): String = when (id) {
    "WIDE" -> "Gap widths are 10% wider today."
    "BRISK" -> "Speed +12% with 6% wider gaps."
    "NARROW" -> "Tighter gaps (-8%) at slightly calmer speed (-6%)."
    "FLUTTER" -> "Bar rhythm alternates 0.9x and 1.1x."
    "MIRROR_DAY" -> "Balanced mirror rhythm showcase."
    "GLASS" -> "Obstacle bars are 30% translucent."
    "MARATHON" -> "Double coin bonus kicks in after score 30."
    else -> "Standard daily challenge rules."
}
