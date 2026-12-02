package com.example.twin.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.twin.domain.model.ConsentStatus
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    settingsReady: Boolean,
    consentStatus: ConsentStatus,
    tutorialCompleted: Boolean,
    onDone: (goToConsent: Boolean, goToTutorial: Boolean) -> Unit
) {
    val colors = LocalTwinColors.current
    val transition = rememberInfiniteTransition(label = "splash_orbs")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit"
    )

    val latestConsent by rememberUpdatedState(consentStatus)
    val latestTutorialDone by rememberUpdatedState(tutorialCompleted)
    val latestOnDone by rememberUpdatedState(onDone)

    LaunchedEffect(settingsReady) {
        if (!settingsReady) return@LaunchedEffect
        delay(650L)
        latestOnDone(latestConsent == ConsentStatus.UNKNOWN, !latestTutorialDone)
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

@Composable
fun ConsentGateScreen(
    onChooseConsent: (personalised: Boolean) -> Unit
) {
    val colors = LocalTwinColors.current
    var submitted by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        TwinCard(modifier = Modifier.widthIn(max = 380.dp)) {
            Text(
                text = stringResource(R.string.consent_title).uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.consent_body),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.muted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TwinButton(
                    text = stringResource(R.string.consent_accept),
                    enabled = !submitted,
                    onClick = {
                        if (!submitted) {
                            submitted = true
                            onChooseConsent(true)
                        }
                    },
                    testTag = "consent_accept_button"
                )
                TwinButton(
                    text = stringResource(R.string.consent_non_personalised),
                    enabled = !submitted,
                    onClick = {
                        if (!submitted) {
                            submitted = true
                            onChooseConsent(false)
                        }
                    },
                    style = TwinButtonStyle.GHOST,
                    testTag = "consent_non_personalised_button"
                )
            }
        }
    }
}
