package com.example.twin.ui.screens

import android.app.Activity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.twin.platform.ads.ConsentController
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.OrbPairBadge
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    settingsReady: Boolean,
    consentController: ConsentController,
    canShowFormNow: () -> Boolean = { true },
    onDone: () -> Unit
) {
    val colors = LocalTwinColors.current
    val context = LocalContext.current
    val activity = context as? Activity
    val transition = rememberInfiniteTransition(label = "splash_orbs")
    val angleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit"
    )

    val latestOnDone by rememberUpdatedState(onDone)
    val latestCanShowForm by rememberUpdatedState(canShowFormNow)

    LaunchedEffect(settingsReady) {
        if (!settingsReady) return@LaunchedEffect
        val animDeferred = async { delay(600L) }
        val consentJob = consentController.startGatherConsent(
            activity = activity,
            canShowFormNow = { latestCanShowForm() }
        )
        withTimeoutOrNull(1_500L) {
            consentJob.join()
        }
        animDeferred.await()
        latestOnDone()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(modifier = Modifier.size(110.dp)) {
                val angle = angleState.value
                val cx = size.width / 2f
                val cy = size.height / 2f
                val orbit = 28.dp.toPx()
                val r = 14.dp.toPx()
                val ax = cx + cos(angle) * orbit
                val ay = cy + sin(angle) * orbit
                val bx = cx - cos(angle) * orbit
                val by = cy - sin(angle) * orbit
                drawCircle(colors.orbA, r, Offset(ax, ay))
                drawCircle(colors.ink, r, Offset(ax, ay), style = Stroke(3.dp.toPx()))
                drawCircle(colors.orbB, r, Offset(bx, by))
                drawCircle(colors.ink, r, Offset(bx, by), style = Stroke(3.dp.toPx()))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_name).uppercase(),
                style = MaterialTheme.typography.displayLarge,
                color = colors.ink
            )
            Text(
                text = stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.muted
            )
        }
    }
}

private data class HowToCardContent(
    val titleRes: Int,
    val bodyRes: Int
)

/**
 * First-launch 3-card dismissible How-To overlay shown once when !settings.hasSeenHowTo.
 */
@Composable
fun HowToOverlay(
    onDismiss: () -> Unit
) {
    val colors = LocalTwinColors.current
    var page by remember { mutableIntStateOf(0) }
    val cards = remember {
        listOf(
            HowToCardContent(R.string.howto_card1_title, R.string.howto_card1_body),
            HowToCardContent(R.string.howto_card2_title, R.string.howto_card2_body),
            HowToCardContent(R.string.howto_card3_title, R.string.howto_card3_body)
        )
    }
    val card = cards[page]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.78f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .testTag("howto_overlay"),
        contentAlignment = Alignment.Center
    ) {
        TwinCard(modifier = Modifier.widthIn(max = 360.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.how_to_title).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in cards.indices) {
                        Box(
                            modifier = Modifier
                                .size(if (i == page) 10.dp else 8.dp)
                                .clip(CircleShape)
                                .background(if (i == page) colors.orbA else colors.muted.copy(alpha = 0.35f))
                                .border(1.5.dp, colors.ink, CircleShape)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Visual mini-board diagram per card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(2.dp, colors.ink, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(colors.laneA, Offset.Zero, Size(size.width / 2f, size.height))
                    drawRect(colors.laneB, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height))
                    drawLine(colors.ink, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 3f)
                    if (page == 1) {
                        drawRect(colors.bar, Offset(6.dp.toPx(), 20.dp.toPx()), Size(size.width * 0.16f, 10.dp.toPx()))
                        drawRect(colors.bar, Offset(size.width * 0.32f, 20.dp.toPx()), Size(size.width * 0.15f, 10.dp.toPx()))
                    }
                }
                OrbPairBadge(orbSize = 28.dp)
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(card.titleRes).uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(card.bodyRes),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TwinButton(
                    text = stringResource(R.string.btn_skip),
                    onClick = onDismiss,
                    style = TwinButtonStyle.GHOST,
                    modifier = Modifier.weight(1f),
                    testTag = "howto_skip_button"
                )
                if (page < cards.lastIndex) {
                    TwinButton(
                        text = stringResource(R.string.btn_next),
                        onClick = { page++ },
                        modifier = Modifier.weight(1f),
                        testTag = "howto_next_button"
                    )
                } else {
                    TwinButton(
                        text = stringResource(R.string.how_to_got_it),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        testTag = "howto_got_it_button"
                    )
                }
            }
        }
    }
}
