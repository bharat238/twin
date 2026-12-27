package com.example.twin.ui.screens.menu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.social.RivalPromptInfo
import com.example.twin.domain.social.SocialConfig
import com.example.twin.domain.usecase.StreakTracker
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.games.RankMath
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import java.text.NumberFormat

const val STALE_RANK_THRESHOLD_MS = 10L * 60L * 1000L
const val FIRST_RANK_TARGET_SCORE = 10

@Immutable
data class StreakSnapshot(
    val streakCount: Int = 0,
    val bestStreak: Int = 0,
    val lastPlayDayEpoch: Long = -1L,
    val playedDaysMask: Int = 0,
    val todayEpochDay: Long = 0L
)

fun GameSettings.toStreakSnapshot(todayEpochDay: Long): StreakSnapshot = StreakSnapshot(
    streakCount = streakCount,
    bestStreak = bestStreak,
    lastPlayDayEpoch = lastPlayDayEpoch,
    playedDaysMask = playedDaysMask,
    todayEpochDay = todayEpochDay
)

@Immutable
sealed interface RankHeroState {
    val rival: RivalPromptInfo?

    data class Ranked(
        val rank: Long,
        val bestScore: Int,
        val topPercent: Int?,
        val updatedAgoText: String?,
        override val rival: RivalPromptInfo? = null
    ) : RankHeroState

    data class Record(
        val bestScore: Int,
        val showSignInHint: Boolean,
        val rankUpdating: Boolean = false,
        override val rival: RivalPromptInfo? = null
    ) : RankHeroState

    data class FirstRun(
        val bestScore: Int = 0,
        val targetScore: Int = FIRST_RANK_TARGET_SCORE,
        override val rival: RivalPromptInfo? = null
    ) : RankHeroState {
        val progress: Float
            get() = if (targetScore <= 0) 0f else (bestScore.toFloat() / targetScore.toFloat()).coerceIn(0f, 1f)
    }
}

@Immutable
sealed interface ChallengeCardState {
    data object NoProfile : ChallengeCardState
    data class Locked(val bestScore: Int, val minScore: Int = SocialConfig.CHALLENGE_MIN_SCORE) : ChallengeCardState
    data class Ready(val bestScore: Int) : ChallengeCardState
    data class RequestsWaiting(
        val pendingCount: Int,
        val previewName: String?,
        val bestScore: Int,
        val incomingChallengesCount: Int = 0
    ) : ChallengeCardState
    data object Offline : ChallengeCardState
}

@Immutable
data class StreakStripState(
    val streakDays: Int,
    val lastSevenDays: List<Boolean>,
    val playedToday: Boolean
) {
    val playedDaysInWeek: Int get() = lastSevenDays.count { it }
}

@Immutable
data class MenuModulesState(
    val rankHero: RankHeroState,
    val streak: StreakStripState?,
    val dailyTipIndex: Int?
) {
    val hasBottomModule: Boolean
        get() = streak != null || dailyTipIndex != null
}

/**
 * Pure decision builder for Home ChallengeFriendCard state (S0..S4, first match wins).
 */
fun buildChallengeCardState(
    hasProfile: Boolean,
    isBackendAvailable: Boolean,
    isOffline: Boolean,
    bestScore: Int,
    pendingRequestCount: Int,
    pendingRequestPreviewName: String?,
    minScore: Int = SocialConfig.CHALLENGE_MIN_SCORE,
    incomingChallengeCount: Int = 0,
    incomingChallengePreviewName: String? = null
): ChallengeCardState {
    val combinedCount = (pendingRequestCount + incomingChallengeCount).coerceAtLeast(0)
    val effectivePreview = if (incomingChallengeCount > 0) {
        incomingChallengePreviewName ?: pendingRequestPreviewName
    } else {
        pendingRequestPreviewName
    }
    return when {
        !isBackendAvailable -> ChallengeCardState.Offline
        !hasProfile -> ChallengeCardState.NoProfile
        bestScore < minScore -> ChallengeCardState.Locked(bestScore = bestScore, minScore = minScore)
        isOffline -> ChallengeCardState.Offline
        combinedCount > 0 -> ChallengeCardState.RequestsWaiting(
            pendingCount = combinedCount,
            previewName = effectivePreview,
            bestScore = bestScore,
            incomingChallengesCount = incomingChallengeCount
        )
        else -> ChallengeCardState.Ready(bestScore = bestScore)
    }
}

/**
 * Pure decision builder for Menu modules (M1 RankHero, Streak strip / DailyTip).
 * Never invents numbers; stale/missing fields degrade cleanly or hide.
 */
fun buildMenuModules(
    profile: PlayerProfile,
    myRank: MyRank?,
    signedIn: Boolean,
    streak: StreakSnapshot,
    now: Long,
    rankAtMs: Long = now,
    cachedRank: MyRank? = null,
    cachedRankAtMs: Long = 0L,
    rankUpdating: Boolean = false,
    rival: RivalPromptInfo? = null,
    dayOfYear: Int = 1
): MenuModulesState {
    val (effectiveRank, effectiveRankAtMs) = when {
        myRank != null -> myRank to rankAtMs
        signedIn && cachedRank != null && cachedRank.rank > 0L -> cachedRank to cachedRankAtMs
        else -> null to 0L
    }

    val rankHero: RankHeroState = when {
        signedIn && effectiveRank != null && effectiveRank.rank > 0L -> {
            val pct = RankMath.topPercent(effectiveRank.rank, effectiveRank.totalPlayers)
            val ageMs = if (effectiveRankAtMs > 0L) (now - effectiveRankAtMs).coerceAtLeast(0L) else 0L
            val staleText = if (effectiveRankAtMs > 0L && ageMs > STALE_RANK_THRESHOLD_MS) {
                formatAgeShort(ageMs)
            } else {
                null
            }
            RankHeroState.Ranked(
                rank = effectiveRank.rank,
                bestScore = maxOf(profile.bestScore, effectiveRank.score.toInt()),
                topPercent = pct,
                updatedAgoText = staleText,
                rival = rival
            )
        }
        profile.bestScore > 0 -> {
            RankHeroState.Record(
                bestScore = profile.bestScore,
                showSignInHint = !signedIn,
                rankUpdating = rankUpdating,
                rival = rival
            )
        }
        else -> {
            RankHeroState.FirstRun(
                bestScore = 0,
                targetScore = FIRST_RANK_TARGET_SCORE,
                rival = rival
            )
        }
    }

    val activeStreak = if (profile.bestScore > 0) {
        StreakTracker.activeStreakCount(
            lastPlayDayEpoch = streak.lastPlayDayEpoch,
            streakCount = streak.streakCount,
            nowEpochDay = streak.todayEpochDay
        )
    } else {
        0
    }

    val streakState = if (activeStreak > 0 && profile.bestScore > 0) {
        val sevenDays = StreakTracker.lastSevenDaysPlayed(
            lastPlayDayEpoch = streak.lastPlayDayEpoch,
            playedDaysMask = streak.playedDaysMask,
            nowEpochDay = streak.todayEpochDay
        )
        StreakStripState(
            streakDays = activeStreak,
            lastSevenDays = sevenDays,
            playedToday = sevenDays.lastOrNull() == true
        )
    } else {
        null
    }

    val dailyTipIdx = if (profile.bestScore == 0) {
        ((dayOfYear % 6) + 6) % 6
    } else {
        null
    }

    return MenuModulesState(
        rankHero = rankHero,
        streak = streakState,
        dailyTipIndex = dailyTipIdx
    )
}

internal fun formatAgeShort(ageMs: Long): String {
    val totalMinutes = (ageMs / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    return if (hours >= 1L) "${hours}h ago" else "${totalMinutes}m ago"
}

@Composable
fun RankHero(
    state: RankHeroState,
    reducedMotion: Boolean,
    onSignInClick: () -> Unit,
    onRivalClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val colors = LocalTwinColors.current
    val intSpec = if (reducedMotion) snap<Int>() else tween<Int>(durationMillis = 400)
    val floatSpec = if (reducedMotion) snap<Float>() else tween<Float>(durationMillis = 500)

    val cardAccessibilityDesc = when (state) {
        is RankHeroState.Ranked -> {
            if (state.topPercent != null) {
                "Your best ${state.bestScore}, world rank ${state.rank}, top ${state.topPercent} percent"
            } else {
                "Your best ${state.bestScore}, world rank ${state.rank}"
            }
        }
        is RankHeroState.Record -> "Your record, best ${state.bestScore}"
        is RankHeroState.FirstRun -> "First run, score ${state.targetScore} to enter the ranking"
    }

    TwinCard(
        containerColor = colors.card.copy(alpha = 0.55f),
        shadowOffset = 3.dp,
        borderWidth = 2.dp,
        borderColor = colors.ink.copy(alpha = 0.5f),
        shadowColor = colors.ink.copy(alpha = 0.22f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = cardAccessibilityDesc }
            .testTag("menu_rank_hero")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            when (state) {
                is RankHeroState.Ranked -> {
                    val animRank by animateIntAsState(
                        targetValue = state.rank.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        animationSpec = intSpec,
                        label = "hero_rank"
                    )
                    val animBest by animateIntAsState(
                        targetValue = state.bestScore,
                        animationSpec = intSpec,
                        label = "hero_best"
                    )
                    Text(
                        text = stringResource(R.string.menu_rank_best_caption).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 1
                    )
                    Text(
                        text = animBest.toString(),
                        style = if (compact) {
                            MaterialTheme.typography.displayLarge.copy(fontSize = 36.sp, lineHeight = 38.sp)
                        } else {
                            MaterialTheme.typography.displayLarge.copy(lineHeight = 46.sp)
                        },
                        color = colors.ink,
                        maxLines = 1
                    )
                    val rankText = NumberFormat.getIntegerInstance().format(animRank)
                    val subBase = if (state.topPercent != null) {
                        stringResource(R.string.menu_rank_world_pct, rankText, state.topPercent)
                    } else {
                        stringResource(R.string.menu_rank_world_only, rankText)
                    }
                    val subFull = if (state.updatedAgoText != null) {
                        "$subBase · ${stringResource(R.string.menu_rank_updated_ago, state.updatedAgoText)}"
                    } else {
                        subBase
                    }
                    Text(
                        text = subFull,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }

                is RankHeroState.Record -> {
                    val animBest by animateIntAsState(
                        targetValue = state.bestScore,
                        animationSpec = intSpec,
                        label = "hero_record_best"
                    )
                    Text(
                        text = stringResource(R.string.menu_rank_record_caption).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 1
                    )
                    Text(
                        text = stringResource(R.string.best_label, animBest).uppercase(),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp, lineHeight = 42.sp),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (state.showSignInHint) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onSignInClick)
                                .padding(horizontal = 8.dp)
                                .testTag("menu_rank_signin"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.menu_rank_signin_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted,
                                maxLines = 2,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else if (state.rankUpdating) {
                        Text(
                            text = stringResource(R.string.lb_rank_updating),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("menu_rank_updating")
                        )
                    }
                }

                is RankHeroState.FirstRun -> {
                    val animProgress by animateFloatAsState(
                        targetValue = state.progress,
                        animationSpec = floatSpec,
                        label = "hero_first_progress"
                    )
                    Text(
                        text = stringResource(R.string.menu_rank_first_caption).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 1
                    )
                    Text(
                        text = stringResource(R.string.menu_rank_first_line),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(0.78f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SlimGoalProgressBar(
                            progress = animProgress,
                            rawProgress = state.progress,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${state.bestScore}/${state.targetScore}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                }
            }

            state.rival?.let { rival ->
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRivalClick)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("menu_rival_prompt"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(
                            R.string.menu_rival_prompt,
                            rival.rivalName.uppercase(),
                            rival.rivalScore,
                            rival.pointsNeeded
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChallengeFriendCard(
    state: ChallengeCardState,
    inFlight: Boolean,
    compact: Boolean,
    onCardClick: () -> Unit,
    onSendClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    onChooseFriendClick: (() -> Unit)? = null
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(16.dp)
    val isLocked = state is ChallengeCardState.Locked

    val subtitle = when (state) {
        ChallengeCardState.NoProfile -> stringResource(R.string.menu_challenge_sub_profile)
        is ChallengeCardState.Locked -> stringResource(R.string.menu_challenge_sub_locked)
        is ChallengeCardState.Ready -> stringResource(R.string.menu_challenge_sub_ready, state.bestScore)
        is ChallengeCardState.RequestsWaiting -> {
            val preview = state.previewName
            when {
                state.incomingChallengesCount == 1 && state.pendingCount == 1 && !preview.isNullOrBlank() ->
                    stringResource(R.string.menu_challenge_sub_incoming_single, preview.uppercase())
                state.incomingChallengesCount == state.pendingCount && state.incomingChallengesCount > 0 ->
                    pluralStringResource(R.plurals.menu_challenge_sub_incoming, state.incomingChallengesCount, state.incomingChallengesCount)
                state.incomingChallengesCount == 0 && state.pendingCount == 1 && !preview.isNullOrBlank() ->
                    stringResource(R.string.menu_challenge_sub_request_single, preview.uppercase())
                state.incomingChallengesCount == 0 ->
                    pluralStringResource(R.plurals.menu_challenge_sub_requests, state.pendingCount, state.pendingCount)
                else ->
                    pluralStringResource(R.plurals.menu_challenge_sub_waiting, state.pendingCount, state.pendingCount)
            }
        }
        ChallengeCardState.Offline -> stringResource(R.string.menu_challenge_sub_offline)
    }

    val showChooseFriend = !compact &&
        onChooseFriendClick != null &&
        state !is ChallengeCardState.NoProfile &&
        state !is ChallengeCardState.Locked &&
        state != ChallengeCardState.Offline

    val sendBg = when {
        isLocked -> if (colors.isDark) com.example.twin.ui.theme.TwinTokens.DarkDisabledBg else com.example.twin.ui.theme.TwinTokens.LightDisabledBg
        else -> colors.orbB
    }
    val sendFg = when {
        isLocked -> if (colors.isDark) com.example.twin.ui.theme.TwinTokens.DarkDisabledFg else com.example.twin.ui.theme.TwinTokens.LightDisabledFg
        else -> Color.White
    }
    val sendButton: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 76.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(sendBg)
                .border(2.dp, if (isLocked) colors.muted.copy(alpha = 0.65f) else colors.ink, RoundedCornerShape(12.dp))
                .clickable(enabled = !inFlight, role = Role.Button, onClick = onSendClick)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("menu_challenge_send"),
            contentAlignment = Alignment.Center
        ) {
            if (inFlight) {
                CircularProgressIndicator(
                    color = sendFg,
                    strokeWidth = 2.dp,
                    modifier = Modifier.width(18.dp).height(18.dp)
                )
            } else {
                Text(
                    text = stringResource(R.string.menu_challenge_send),
                    style = MaterialTheme.typography.labelLarge,
                    color = sendFg,
                    maxLines = 1
                )
            }
        }
    }

    val cardModifier = modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = if (compact) 56.dp else 72.dp)
        .alpha(if (isLocked) 0.6f else 1f)
        .clip(shape)
        .background(colors.card.copy(alpha = 0.85f))
        .border(2.dp, colors.ink, shape)
        .combinedClickable(
            onClick = onCardClick,
            onLongClick = onLongPress
        )
        .padding(horizontal = 14.dp, vertical = 6.dp)
        .testTag("menu_challenge_card")

    Row(
        modifier = cardModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!compact) {
            OverlappingMiniOrbs(
                orbAColor = colors.orbA,
                orbBColor = colors.orbB,
                inkColor = colors.ink
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(R.string.menu_challenge_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                maxLines = 2
            )
            if (!compact) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    maxLines = 2,
                    modifier = Modifier.testTag("menu_challenge_subtitle")
                )
            }
            if (showChooseFriend) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button, onClick = onChooseFriendClick)
                        .padding(vertical = 4.dp)
                        .testTag("menu_challenge_choose_friend"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = stringResource(R.string.challenge_choose_friend),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.orbB,
                        maxLines = 2
                    )
                }
            }
        }
        sendButton()
    }
}

@Composable
private fun OverlappingMiniOrbs(
    orbAColor: Color,
    orbBColor: Color,
    inkColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .width(34.dp)
            .height(24.dp)
    ) {
        val r = 10.dp.toPx()
        val cy = size.height / 2f
        val leftX = r + 1.dp.toPx()
        val rightX = size.width - r - 1.dp.toPx()
        drawCircle(color = orbBColor, radius = r, center = Offset(rightX, cy))
        drawCircle(color = inkColor, radius = r, center = Offset(rightX, cy), style = Stroke(width = 1.6.dp.toPx()))
        drawCircle(color = orbAColor, radius = r, center = Offset(leftX, cy))
        drawCircle(color = inkColor, radius = r, center = Offset(leftX, cy), style = Stroke(width = 1.6.dp.toPx()))
    }
}

@Composable
fun MenuStreakAndTipStrip(
    state: MenuModulesState,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(14.dp)
    val streak = state.streak
    val tipIndex = state.dailyTipIndex
    if (streak == null && tipIndex == null) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card.copy(alpha = 0.45f))
            .border(1.5.dp, colors.ink.copy(alpha = 0.28f), shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        if (streak != null) {
            val fontScale = LocalDensity.current.fontScale
            val stackVertically = maxWidth < 268.dp || fontScale > 1.3001f
            if (stackVertically) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TwinChip(
                            text = pluralStringResource(
                                R.plurals.menu_streak_day,
                                streak.streakDays,
                                streak.streakDays
                            ),
                            containerColor = colors.card.copy(alpha = 0.85f),
                            modifier = Modifier.testTag("menu_streak_chip")
                        )
                        StreakDotsRow(
                            lastSevenDays = streak.lastSevenDays,
                            playedCount = streak.playedDaysInWeek
                        )
                    }
                    Text(
                        text = stringResource(R.string.menu_streak_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 2,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val maxChipWidth = ((maxWidth - 62.dp - 16.dp) * 0.52f).coerceAtLeast(80.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TwinChip(
                        text = pluralStringResource(
                            R.plurals.menu_streak_day,
                            streak.streakDays,
                            streak.streakDays
                        ),
                        containerColor = colors.card.copy(alpha = 0.85f),
                        modifier = Modifier
                            .widthIn(max = maxChipWidth)
                            .testTag("menu_streak_chip")
                    )
                    StreakDotsRow(
                        lastSevenDays = streak.lastSevenDays,
                        playedCount = streak.playedDaysInWeek
                    )
                    Text(
                        text = stringResource(R.string.menu_streak_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 2,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("menu_streak_hint")
                    )
                }
            }
        } else if (tipIndex != null) {
            val tipRes = when (tipIndex) {
                0 -> R.string.menu_tip_1
                1 -> R.string.menu_tip_2
                2 -> R.string.menu_tip_3
                3 -> R.string.menu_tip_4
                4 -> R.string.menu_tip_5
                else -> R.string.menu_tip_6
            }
            Text(
                text = stringResource(tipRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("menu_daily_tip"),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SlimGoalProgressBar(
    progress: Float,
    rawProgress: Float,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val shape = RoundedCornerShape(8.dp)
    val clamped = rawProgress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(shape)
            .background(colors.ink.copy(alpha = 0.12f))
            .progressSemantics(clamped)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(8.dp)
                .clip(shape)
                .background(colors.orbA)
        )
    }
}

@Composable
private fun StreakDotsRow(
    lastSevenDays: List<Boolean>,
    playedCount: Int,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val desc = stringResource(R.string.menu_streak_dots_desc, playedCount)
    Canvas(
        modifier = modifier
            .width(62.dp)
            .height(12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = desc
            }
    ) {
        val count = 7
        val radius = 3.2.dp.toPx()
        val step = if (count > 1) (size.width - radius * 2f) / (count - 1) else 0f
        val cy = size.height / 2f
        for (i in 0 until count) {
            val played = lastSevenDays.getOrNull(i) == true
            val isToday = i == count - 1
            val cx = radius + i * step
            if (played) {
                drawCircle(
                    color = if (isToday) colors.ink else colors.ink.copy(alpha = 0.72f),
                    radius = radius,
                    center = Offset(cx, cy)
                )
            } else {
                drawCircle(
                    color = if (isToday) colors.ink.copy(alpha = 0.85f) else colors.muted.copy(alpha = 0.35f),
                    radius = radius - 0.8.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = if (isToday) 1.6.dp.toPx() else 1.dp.toPx())
                )
            }
            if (isToday && played) {
                drawCircle(
                    color = colors.ink,
                    radius = radius + 1.5.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}
