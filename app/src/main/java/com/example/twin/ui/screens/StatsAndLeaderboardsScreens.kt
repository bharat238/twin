package com.example.twin.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.StatsSummary
import com.example.twin.engine.GameMode
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

@Composable
fun StatsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val stats by container.twinRepository.observeStats()
        .collectAsStateWithLifecycle(initialValue = StatsSummary())
    val totalMins = (stats.totalPlayTimeMs / 60_000L).toInt()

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
            TwinTopBar(title = stringResource(R.string.stats_title), onBack = onBack)

            TwinCard {
                StatPairRow("Games Played", stats.gamesPlayed.toString(), "Total Passes", stats.totalPasses.toString())
                Spacer(Modifier.height(10.dp))
                StatPairRow("Classic Best", stats.bestClassic.toString(), "Hardcore Best", stats.bestHardcore.toString())
                Spacer(Modifier.height(10.dp))
                StatPairRow("Daily Best", stats.bestDaily.toString(), "Average Score", "%.1f".format(stats.averageScore))
                Spacer(Modifier.height(10.dp))
                StatPairRow(
                    "Perfect Rate",
                    "%.0f%%".format(stats.perfectRate * 100.0),
                    "Play Time",
                    "$totalMins min"
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Lifetime Near-Misses: ${stats.lifetimeNearMisses}",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink
                )
            }

            // 7-day activity chart drawn directly in Compose Canvas
            TwinCard {
                Text(
                    text = "7-DAY RUNS",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink
                )
                Spacer(Modifier.height(10.dp))
                val maxVal = (stats.sevenDayCounts.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                    val count = stats.sevenDayCounts.size.coerceAtLeast(1)
                    val slotW = size.width / count
                    val barW = slotW * 0.55f
                    stats.sevenDayCounts.forEachIndexed { idx, (_, runs) ->
                        val hFrac = runs.toFloat() / maxVal.toFloat()
                        val barH = (size.height - 12f) * hFrac.coerceAtLeast(0.06f)
                        val x = idx * slotW + (slotW - barW) / 2f
                        drawRoundRect(
                            color = if (runs > 0) colors.orbA else colors.muted.copy(alpha = 0.25f),
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(8f, 8f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    stats.sevenDayCounts.forEach { (day, runs) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(runs.toString(), style = MaterialTheme.typography.labelSmall, color = colors.ink)
                            Text(day, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPairRow(l1: String, v1: String, l2: String, v2: String) {
    val colors = LocalTwinColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(l1.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Text(v1, style = MaterialTheme.typography.headlineMedium, color = colors.ink)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(l2.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Text(v2, style = MaterialTheme.typography.headlineMedium, color = colors.ink)
        }
    }
}

@Composable
fun LeaderboardsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    var selectedMode by remember { mutableStateOf(GameMode.CLASSIC) }
    val topRuns by container.twinRepository.observeTopRuns(selectedMode, 10)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val signedIn by container.playGamesManager.isSignedIn.collectAsStateWithLifecycle()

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
            TwinTopBar(title = stringResource(R.string.leaderboards_title), onBack = onBack)

            TwinSegmentedControl(
                options = listOf(
                    GameMode.CLASSIC to "Classic",
                    GameMode.HARDCORE to "Hardcore",
                    GameMode.DAILY to "Daily"
                ),
                selected = selectedMode,
                onSelect = { selectedMode = it }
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
                        onClick = { scope.launch { container.playGamesManager.signIn() } },
                        style = TwinButtonStyle.SECONDARY
                    )
                }
            }

            TwinCard {
                if (topRuns.isEmpty()) {
                    Text(
                        text = "No ranked runs yet in ${selectedMode.name}. Play a run to record your first score!",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.muted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        topRuns.forEachIndexed { idx, (score, _) ->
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
}

@Composable
fun HowToPlayScreen(
    onBack: () -> Unit,
    onReplayTutorial: () -> Unit
) {
    val colors = LocalTwinColors.current
    val cards = listOf(
        "1. One Finger, Two Orbs" to "Drag left or right anywhere on the board. The orange orb follows you directly; the blue orb moves in exact mirror.",
        "2. Slip Through Both Gaps" to "Bars alternate between the left and right lanes. Watch the incoming bar's lane and line up its orb.",
        "3. Sync & Near-Misses" to "Centering the orb inside a gap lands a Perfect pass and builds Sync (up to x3 coins). Skimming an edge grants Near-Miss bonus coins.",
        "4. Accessibility & Modes" to "Try Relative Drag in Settings if you prefer thumb delta movement, or Zen mode for relaxed no-death practice."
    )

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
            TwinTopBar(title = stringResource(R.string.how_to_title), onBack = onBack)

            TwinCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    OrbPairBadge(orbSize = 32.dp)
                }
            }

            cards.forEach { (title, body) ->
                TwinCard {
                    Text(text = title.uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                    Spacer(Modifier.height(4.dp))
                    Text(text = body, style = MaterialTheme.typography.bodyLarge, color = colors.muted)
                }
            }

            TwinButton(
                text = stringResource(R.string.how_to_replay_tutorial),
                onClick = onReplayTutorial
            )
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val colors = LocalTwinColors.current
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
            TwinTopBar(title = stringResource(R.string.about_title), onBack = onBack)
            TwinCard {
                Text("TWIN · v1.0.0", style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Native Kotlin + Jetpack Compose arcade game built around a deterministic 120 Hz mirror simulation. No WebView, offline-first, no pay-to-win.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.muted
                )
            }
            TwinCard {
                Text("OPEN SOURCE LICENCES", style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    "• Jetpack Compose, Navigation, Room, DataStore (Apache 2.0)\n• Kotlin Coroutines (Apache 2.0)\n• Archivo & Archivo Black Fonts (SIL Open Font License 1.1)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
        }
    }
}
