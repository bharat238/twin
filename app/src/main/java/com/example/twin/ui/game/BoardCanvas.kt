package com.example.twin.ui.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.twin.domain.model.CosmeticCatalog
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.OrbTrailStyle
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.engine.Config
import com.example.twin.engine.Phase
import com.example.twin.engine.RenderSnapshot
import com.example.twin.ui.theme.BoardPalette
import com.example.twin.ui.theme.BoardPalettes
import com.example.twin.ui.theme.LocalTwinColors
import kotlinx.coroutines.flow.first

/**
 * Full-screen responsive Compose Canvas rendering the Twin board edge-to-edge.
 * Reads [RenderSnapshot] only inside the draw lambda to avoid recomposing per frame.
 */
@Composable
fun BoardCanvas(
    viewModel: GameViewModel,
    settings: GameSettings,
    profile: PlayerProfile,
    showDebugOverlay: Boolean = false,
    inputEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val bottomSafePx = WindowInsets.safeDrawing.getBottom(density).toFloat()
    var frameCounter by remember { mutableLongStateOf(0L) }

    val zonePalettes = remember(
        profile.equippedOrbId,
        colors.isDark,
        settings.colorBlindPalette,
        settings.customSkinEnabled,
        settings.customOrbAHex,
        settings.customOrbBHex
    ) {
        val base = BoardPalettes.basePalette(
            orbId = profile.equippedOrbId,
            darkTheme = colors.isDark,
            colorBlindMode = settings.colorBlindPalette,
            customEnabled = settings.customSkinEnabled,
            customOrbAHex = settings.customOrbAHex,
            customOrbBHex = settings.customOrbBHex
        )
        Array(5) { idx ->
            BoardPalettes.forZone(base, idx, colors.isDark, settings.colorBlindPalette)
        }
    }

    val equippedSkin = remember(profile.equippedOrbId) {
        CosmeticCatalog.byId(profile.equippedOrbId)
    }
    val trailStyle = remember(settings.customSkinEnabled, settings.customTrailStyle, equippedSkin) {
        if (settings.customSkinEnabled) settings.customTrailStyle
        else equippedSkin?.trailStyle ?: OrbTrailStyle.DOTS
    }
    val dynamicPaletteHexes = remember(
        settings.colorBlindPalette,
        settings.customSkinEnabled,
        settings.customRainbowMode,
        equippedSkin
    ) {
        when {
            settings.colorBlindPalette -> emptyList()
            settings.customSkinEnabled && settings.customRainbowMode -> CosmeticCatalog.vibgyorHexes
            !settings.customSkinEnabled && equippedSkin?.isRainbow == true -> CosmeticCatalog.vibgyorHexes
            !settings.customSkinEnabled && (equippedSkin?.paletteColors?.size ?: 0) >= 3 -> equippedSkin?.paletteColors.orEmpty()
            else -> emptyList()
        }
    }
    val isRainbowAnimated = !settings.colorBlindPalette && (
        (settings.customSkinEnabled && settings.customRainbowMode) ||
            (!settings.customSkinEnabled && equippedSkin?.isRainbow == true)
        )

    // Preallocated geometry values (zero allocations inside draw)
    val barCorner = remember { CornerRadius(Config.BAR_CORNER_RADIUS.toFloat(), Config.BAR_CORNER_RADIUS.toFloat()) }
    val ringStroke = remember { Stroke(width = 0.7f) }
    val orbOutlineStroke = remember { Stroke(width = 0.65f) }
    val notchStroke = remember { Stroke(width = 0.7f) }
    val pulseStroke = remember { Stroke(width = 0.55f) }
    val bestDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(2.4f, 2.2f), 0f) }
    val starOffsets = remember {
        floatArrayOf(
            12f, 18f, 38f, 32f, 71f, 22f, 88f, 44f, 19f, 67f,
            62f, 75f, 81f, 92f, 27f, 108f, 74f, 129f, 42f, 138f
        )
    }
    val texCache = remember { LaneTextureCache() }
    val palColorCache = remember { PaletteAlphaCache() }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Single frame loop driving the deterministic 120 Hz Engine, paused below RESUMED
    LaunchedEffect(viewModel, lifecycleOwner, showDebugOverlay) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNanos = 0L
            var lastDrawnPhase: Phase? = null
            var lastSnapshotHash = 0
            while (true) {
                val ph = viewModel.engine.phase
                if (ph == Phase.READY || ph == Phase.PAUSED) {
                    viewModel.stepFrame(0.0, trackFps = false)
                    lastDrawnPhase = ph
                    frameCounter++
                    lastNanos = 0L
                    viewModel.uiState.first { state ->
                        (viewModel.engine.phase != Phase.READY && viewModel.engine.phase != Phase.PAUSED) ||
                            (state.phase != Phase.READY && state.phase != Phase.PAUSED)
                    }
                    continue
                }
                withFrameNanos { now ->
                    val dt = if (lastNanos == 0L) 0.016 else (now - lastNanos) / 1_000_000_000.0
                    lastNanos = now
                    viewModel.stepFrame(dt, trackFps = showDebugOverlay)
                    val snap = viewModel.snapshot()
                    val simAnimating = snap.phase == Phase.PLAYING ||
                        snap.phase == Phase.COUNTDOWN ||
                        (snap.phase == Phase.DEAD && snap.deathSlowMoProgress < 1f)
                    val stateSig = (snap.phase.ordinal * 31) +
                        snap.orbAX.toBits() +
                        snap.invulnerableRemainingSec.toBits()
                    if (simAnimating || snap.phase != lastDrawnPhase || stateSig != lastSnapshotHash) {
                        lastDrawnPhase = snap.phase
                        lastSnapshotHash = stateSig
                        frameCounter++
                    }
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("game_board_canvas")
            .semantics {
                contentDescription = "Twin game board. Slide left and right to steer both orbs in mirror."
            }
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionLeft, Key.A -> {
                            viewModel.onKeyNudge(-1, 0.04)
                            true
                        }
                        Key.DirectionRight, Key.D -> {
                            viewModel.onKeyNudge(1, 0.04)
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .then(
                if (inputEnabled) {
                    Modifier.pointerInput(viewModel) {
                        awaitPointerEventScope {
                            var activePointerId: PointerId? = null
                            while (true) {
                                val event = awaitPointerEvent()
                                val changes = event.changes
                                val boardW = size.width.toFloat().coerceAtLeast(1f)
                                val boardH = size.height.toFloat().coerceAtLeast(1f)
                                val logicalScale = responsiveBoardScale(boardW, boardH)
                                val drawnW = 100f * logicalScale
                                val leftOffset = (boardW - drawnW) / 2f

                                var claimedNewThisEvent = false
                                if (activePointerId == null || !changes.any { it.id == activePointerId && it.pressed }) {
                                    for (i in changes.indices) {
                                        val ch = changes[i]
                                        if (ch.id == activePointerId && !ch.pressed) {
                                            ch.consume()
                                        }
                                    }
                                    activePointerId = null
                                    val nextDown = changes.firstOrNull { it.pressed }
                                    if (nextDown != null) {
                                        activePointerId = nextDown.id
                                        val norm = ((nextDown.position.x - leftOffset) / drawnW).toDouble().coerceIn(0.0, 1.0)
                                        viewModel.onPointerDown(norm)
                                        nextDown.consume()
                                        claimedNewThisEvent = true
                                    }
                                }

                                if (!claimedNewThisEvent && activePointerId != null) {
                                    for (i in changes.indices) {
                                        val ch = changes[i]
                                        if (ch.id == activePointerId) {
                                            if (!ch.pressed) {
                                                activePointerId = null
                                            } else {
                                                val norm = ((ch.position.x - leftOffset) / drawnW).toDouble().coerceIn(0.0, 1.0)
                                                viewModel.onPointerMove(norm)
                                            }
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        @Suppress("UNUSED_VARIABLE")
        val tickRead = frameCounter
        val snap = viewModel.snapshot()

        val scaleFactor = responsiveBoardScale(size.width, size.height)
        val drawnW = 100f * scaleFactor
        val offsetX = (size.width - drawnW) / 2f
        val visibleLogicalH = (size.height / scaleFactor).coerceAtLeast(150f)
        val bottomSafeLogical = bottomSafePx / scaleFactor
        val orbScreenY = ((visibleLogicalH - bottomSafeLogical) * 0.86f)
            .coerceIn(112f, visibleLogicalH - 12f)
        val yScaleRatio = orbScreenY / Config.OY.toFloat()

        val prevPal = zonePalettes[snap.prevZoneIndex.coerceIn(0, 4)]
        val currPal = zonePalettes[snap.currentZoneIndex.coerceIn(0, 4)]
        val pal = when {
            snap.zoneBlend >= 1f || prevPal === currPal -> currPal
            snap.zoneBlend <= 0f -> prevPal
            else -> BoardPalettes.blend(prevPal, currPal, snap.zoneBlend)
        }
        palColorCache.ensure(pal)

        drawRect(color = pal.laneA, topLeft = Offset.Zero, size = Size(size.width / 2f, size.height))
        drawRect(color = pal.laneB, topLeft = Offset(size.width / 2f, 0f), size = Size(size.width / 2f, size.height))

        val uiStateSnapshot = viewModel.uiState.value
        val showBestLine = snap.phase == Phase.PLAYING &&
            uiStateSnapshot.bestScore >= 10 &&
            snap.score < uiStateSnapshot.bestScore
        val showChallengeLine = snap.phase == Phase.PLAYING &&
            uiStateSnapshot.activeChallengeTargetScore != null &&
            snap.score < uiStateSnapshot.activeChallengeTargetScore
        val showRivalLine = snap.phase == Phase.PLAYING &&
            uiStateSnapshot.activeChallengeTargetScore == null &&
            uiStateSnapshot.rivalTargetScore != null &&
            snap.score < uiStateSnapshot.rivalTargetScore

        translate(left = offsetX, top = 0f) {
            scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero) {
                val isDeathZoom = snap.phase == Phase.DEAD && !settings.reducedMotion && snap.deathSlowMoProgress < 1f
                if (isDeathZoom) {
                    val zoom = 1f + 0.14f * snap.deathSlowMoProgress
                    translate(left = snap.shakeOffsetX, top = snap.shakeOffsetY) {
                        scale(
                            scaleX = zoom,
                            scaleY = zoom,
                            pivot = Offset(snap.deathOrbX, orbScreenY)
                        ) {
                            drawBoardContent(
                                snap = snap,
                                pal = pal,
                                visibleLogicalH = visibleLogicalH,
                                orbScreenY = orbScreenY,
                                yScaleRatio = yScaleRatio,
                                hasSideGutters = offsetX > 1f,
                                showBestLine = showBestLine,
                                showChallengeLine = showChallengeLine,
                                showRivalLine = showRivalLine,
                                bestDashEffect = bestDashEffect,
                                settings = settings,
                                trailStyle = trailStyle,
                                dynamicPaletteHexes = dynamicPaletteHexes,
                                isRainbowAnimated = isRainbowAnimated,
                                barCorner = barCorner,
                                ringStroke = ringStroke,
                                orbOutlineStroke = orbOutlineStroke,
                                notchStroke = notchStroke,
                                pulseStroke = pulseStroke,
                                starOffsets = starOffsets,
                                texCache = texCache,
                                palColorCache = palColorCache
                            )
                        }
                    }
                } else {
                    drawBoardContent(
                        snap = snap,
                        pal = pal,
                        visibleLogicalH = visibleLogicalH,
                        orbScreenY = orbScreenY,
                        yScaleRatio = yScaleRatio,
                        hasSideGutters = offsetX > 1f,
                        showBestLine = showBestLine,
                        showChallengeLine = showChallengeLine,
                        showRivalLine = showRivalLine,
                        bestDashEffect = bestDashEffect,
                        settings = settings,
                        trailStyle = trailStyle,
                        dynamicPaletteHexes = dynamicPaletteHexes,
                        isRainbowAnimated = isRainbowAnimated,
                        barCorner = barCorner,
                        ringStroke = ringStroke,
                        orbOutlineStroke = orbOutlineStroke,
                        notchStroke = notchStroke,
                        pulseStroke = pulseStroke,
                        starOffsets = starOffsets,
                        texCache = texCache,
                        palColorCache = palColorCache
                    )
                }
            }
        }
    }
}

private val VoidStarColor = Color.White.copy(alpha = 0.25f)
private val BarThicknessF = Config.TH.toFloat()
private val BarHalfThicknessF = BarThicknessF * 0.5f
private val BarMarginF = Config.BAR_MARGIN.toFloat()

private class LaneTextureCache {
    private var cachedMaxY: Int = -1
    var linePoints: List<Offset> = emptyList()
        private set
    var dotPoints: List<Offset> = emptyList()
        private set

    fun ensure(maxTexY: Int) {
        if (maxTexY == cachedMaxY) return
        cachedMaxY = maxTexY
        val lines = ArrayList<Offset>((maxTexY / 12 + 2) * 2)
        val dots = ArrayList<Offset>((maxTexY / 12 + 2) * 4)
        for (y in 8..maxTexY step 12) {
            val yf = y.toFloat()
            lines.add(Offset(4f, yf))
            lines.add(Offset(46f, yf - 6f))
            for (x in 58..94 step 12) {
                dots.add(Offset(x.toFloat(), yf))
            }
        }
        linePoints = lines
        dotPoints = dots
    }
}

private class PaletteAlphaCache {
    private var lastPal: BoardPalette? = null
    var edgeColor: Color = Color.Transparent
        private set
    var texColor: Color = Color.Transparent
        private set
    var bestLineColor: Color = Color.Transparent
        private set
    var challengeLineColor: Color = Color.Transparent
        private set
    var rivalLineColor: Color = Color.Transparent
        private set

    fun ensure(pal: BoardPalette) {
        if (pal === lastPal) return
        lastPal = pal
        edgeColor = pal.bar.copy(alpha = 0.18f)
        texColor = pal.bar.copy(alpha = 0.045f)
        bestLineColor = pal.orbA.copy(alpha = 0.35f)
        challengeLineColor = pal.orbB.copy(alpha = 0.55f)
        rivalLineColor = pal.orbB.copy(alpha = 0.42f)
    }
}

private fun responsiveBoardScale(widthPx: Float, heightPx: Float): Float {
    val safeW = widthPx.coerceAtLeast(1f)
    val safeH = heightPx.coerceAtLeast(1f)
    return if (safeH / safeW >= 1.5f) safeW / 100f else safeH / 150f
}

private fun DrawScope.drawBoardContent(
    snap: RenderSnapshot,
    pal: BoardPalette,
    visibleLogicalH: Float,
    orbScreenY: Float,
    yScaleRatio: Float,
    hasSideGutters: Boolean,
    showBestLine: Boolean,
    showChallengeLine: Boolean,
    showRivalLine: Boolean,
    bestDashEffect: PathEffect,
    settings: GameSettings,
    trailStyle: OrbTrailStyle,
    dynamicPaletteHexes: List<Long>,
    isRainbowAnimated: Boolean,
    barCorner: CornerRadius,
    ringStroke: Stroke,
    orbOutlineStroke: Stroke,
    notchStroke: Stroke,
    pulseStroke: Stroke,
    starOffsets: FloatArray,
    texCache: LaneTextureCache,
    palColorCache: PaletteAlphaCache
) {
    drawRect(color = pal.laneA, topLeft = Offset.Zero, size = Size(50f, visibleLogicalH))
    drawRect(color = pal.laneB, topLeft = Offset(50f, 0f), size = Size(50f, visibleLogicalH))

    if (hasSideGutters) {
        drawLine(palColorCache.edgeColor, Offset(0f, 0f), Offset(0f, visibleLogicalH), strokeWidth = 0.5f)
        drawLine(palColorCache.edgeColor, Offset(100f, 0f), Offset(100f, visibleLogicalH), strokeWidth = 0.5f)
    }

    if (settings.laneTexturesEnabled) {
        texCache.ensure(visibleLogicalH.toInt())
        drawPoints(
            points = texCache.linePoints,
            pointMode = PointMode.Lines,
            color = palColorCache.texColor,
            strokeWidth = 0.4f
        )
        drawPoints(
            points = texCache.dotPoints,
            pointMode = PointMode.Points,
            color = palColorCache.texColor,
            strokeWidth = 1.1f,
            cap = StrokeCap.Round
        )
    }
    if (pal.isVoidZone && !settings.reducedMotion) {
        val hScale = visibleLogicalH / 150f
        var i = 0
        while (i < starOffsets.size) {
            drawCircle(
                color = VoidStarColor,
                radius = 0.45f,
                center = Offset(starOffsets[i], starOffsets[i + 1] * hScale)
            )
            i += 2
        }
    }

    if (showBestLine) {
        val bestY = (orbScreenY * 0.28f).coerceAtLeast(18f)
        drawLine(
            color = palColorCache.bestLineColor,
            start = Offset(2f, bestY),
            end = Offset(98f, bestY),
            strokeWidth = 0.55f,
            pathEffect = bestDashEffect
        )
    }
    if (showChallengeLine) {
        val chY = (orbScreenY * 0.34f).coerceAtLeast(24f)
        drawLine(
            color = palColorCache.challengeLineColor,
            start = Offset(2f, chY),
            end = Offset(98f, chY),
            strokeWidth = 0.65f,
            pathEffect = bestDashEffect
        )
    } else if (showRivalLine) {
        val rivalY = (orbScreenY * 0.34f).coerceAtLeast(24f)
        drawLine(
            color = palColorCache.rivalLineColor,
            start = Offset(2f, rivalY),
            end = Offset(98f, rivalY),
            strokeWidth = 0.55f,
            pathEffect = bestDashEffect
        )
    }

    drawRect(
        color = palColorCache.edgeColor,
        topLeft = Offset(0f, orbScreenY + snap.orbR + 2.0f),
        size = Size(100f, 0.5f)
    )

    if (snap.syncLevel >= 1) {
        val glowAlpha = (0.14f + snap.syncLevel * 0.08f).coerceAtMost(0.55f)
        drawRect(
            color = pal.dividerGlow.copy(alpha = glowAlpha),
            topLeft = Offset(50f - (0.6f + snap.syncLevel * 0.25f), 0f),
            size = Size(1.2f + snap.syncLevel * 0.5f, visibleLogicalH)
        )
    }
    drawRect(color = pal.bar, topLeft = Offset(49.6f, 0f), size = Size(0.8f, visibleLogicalH))

    val pool = snap.bars
    for (i in 0 until pool.capacity) {
        val bar = pool.items[i]
        if (!bar.active) continue
        val centerY = (snap.barInterpolatedY[i] + BarHalfThicknessF) * yScaleRatio
        val y = centerY - BarHalfThicknessF
        val x0 = bar.lane * 50f
        val leftW = (bar.gapCentre - bar.gapWidth / 2.0 - Config.BAR_MARGIN).toFloat().coerceAtLeast(0f)
        val rightStart = (bar.gapCentre + bar.gapWidth / 2.0).toFloat()
        val rightW = (50f - BarMarginF - rightStart).coerceAtLeast(0f)

        if (leftW > 0.2f) {
            drawRoundRect(
                color = pal.bar,
                topLeft = Offset(x0 + 2f, y),
                size = Size(leftW, BarThicknessF),
                cornerRadius = barCorner
            )
        }
        if (rightW > 0.2f) {
            drawRoundRect(
                color = pal.bar,
                topLeft = Offset(x0 + rightStart, y),
                size = Size(rightW, BarThicknessF),
                cornerRadius = barCorner
            )
        }
    }

    val colorPhase = if (isRainbowAnimated && !settings.reducedMotion) {
        ((snap.elapsedPlaySec * 0.28) % 1.0).toFloat()
    } else {
        0f
    }
    val liveOrbAColor = if (isRainbowAnimated) {
        BoardPalettes.multiColorAt(dynamicPaletteHexes, colorPhase)
    } else {
        pal.orbA
    }
    val liveOrbBColor = if (isRainbowAnimated) {
        BoardPalettes.multiColorAt(dynamicPaletteHexes, colorPhase + 0.5f)
    } else {
        pal.orbB
    }

    if (!settings.reducedMotion && snap.trail.count > 0) {
        val trail = snap.trail
        val cap = trail.capacity
        val cnt = trail.count
        for (idx in 0 until cnt) {
            val bufIdx = (trail.head + idx) % cap
            val frac = (idx + 1).toFloat() / cnt.toFloat()
            val alpha = Config.TRAIL_MAX_ALPHA.toFloat() * frac
            val rTrail = if (trailStyle == OrbTrailStyle.RIBBON) snap.orbR * (0.4f + 0.5f * frac) else snap.orbR
            val ax = trail.ax[bufIdx].toFloat()
            val bx = trail.bx[bufIdx].toFloat()
            val trailColorA = if (dynamicPaletteHexes.size >= 3) {
                BoardPalettes.multiColorAt(dynamicPaletteHexes, colorPhase + (1f - frac) * 0.85f)
            } else {
                liveOrbAColor
            }
            val trailColorB = if (dynamicPaletteHexes.size >= 3) {
                BoardPalettes.multiColorAt(dynamicPaletteHexes, colorPhase + 0.5f + (1f - frac) * 0.85f)
            } else {
                liveOrbBColor
            }
            if (trailStyle == OrbTrailStyle.RINGS) {
                drawCircle(trailColorA.copy(alpha = alpha), rTrail, Offset(ax, orbScreenY), style = ringStroke)
                drawCircle(trailColorB.copy(alpha = alpha), rTrail, Offset(bx, orbScreenY), style = ringStroke)
            } else {
                drawCircle(trailColorA.copy(alpha = alpha), rTrail, Offset(ax, orbScreenY))
                drawCircle(trailColorB.copy(alpha = alpha), rTrail, Offset(bx, orbScreenY))
            }
        }
    }

    val orbAlpha = if (snap.invulnerableRemainingSec > 0f) {
        if (((snap.invulnerableRemainingSec * 10f).toInt() % 2) == 0) 0.45f else 1.0f
    } else 1.0f

    val orbACenter = Offset(snap.orbAX, orbScreenY)
    val orbBCenter = Offset(snap.orbBX, orbScreenY)

    val notchColorA = if (BoardPalettes.relativeLuminance(liveOrbAColor) > 0.65) Color(0xFF101319) else Color.White
    val dotColorB = if (BoardPalettes.relativeLuminance(liveOrbBColor) > 0.65) Color(0xFF101319) else Color.White

    drawCircle(liveOrbAColor.copy(alpha = orbAlpha), snap.orbR, orbACenter)
    drawCircle(pal.bar.copy(alpha = orbAlpha * 0.85f), snap.orbR, orbACenter, style = orbOutlineStroke)
    drawArc(
        color = notchColorA.copy(alpha = orbAlpha * 0.92f),
        startAngle = 120f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(orbACenter.x - snap.orbR * 0.55f, orbACenter.y - snap.orbR * 0.55f),
        size = Size(snap.orbR * 1.1f, snap.orbR * 1.1f),
        style = notchStroke
    )

    drawCircle(liveOrbBColor.copy(alpha = orbAlpha), snap.orbR, orbBCenter)
    drawCircle(pal.bar.copy(alpha = orbAlpha * 0.85f), snap.orbR, orbBCenter, style = orbOutlineStroke)
    drawCircle(dotColorB.copy(alpha = orbAlpha * 0.92f), snap.orbR * 0.30f, orbBCenter)

    if (!settings.reducedMotion) {
        val pPool = snap.particles
        val oyOffset = orbScreenY - Config.OY.toFloat()
        for (i in 0 until pPool.capacity) {
            val p = pPool.items[i]
            if (!p.active) continue
            val t = (p.ageSec / p.lifeSec).toFloat().coerceIn(0f, 1f)
            val pColor = if (dynamicPaletteHexes.size >= 3) {
                BoardPalettes.multiColorAt(dynamicPaletteHexes, colorPhase + i * 0.17f)
            } else if (p.lane == 0) {
                liveOrbAColor
            } else {
                liveOrbBColor
            }
            val py = p.y.toFloat() + oyOffset
            when (p.kind) {
                1 -> {
                    drawCircle(
                        color = pColor.copy(alpha = (1f - t) * 0.65f),
                        radius = snap.orbR + t * 5.0f,
                        center = Offset(p.x.toFloat(), py),
                        style = pulseStroke
                    )
                }
                2 -> {
                    if (settings.nearMissEffects) {
                        drawCircle(
                            color = Color.White.copy(alpha = (1f - t) * 0.8f),
                            radius = (p.radius * (1f + t)).toFloat(),
                            center = Offset(p.x.toFloat(), py),
                            style = pulseStroke
                        )
                    }
                }
                else -> {
                    drawCircle(
                        color = pColor.copy(alpha = 1f - t),
                        radius = (p.radius * (1f - t * 0.5f)).toFloat(),
                        center = Offset(p.x.toFloat(), py)
                    )
                }
            }
        }
    }
}
