package com.example.twin.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinTokens

enum class LazyCardEdge { SINGLE, TOP, MIDDLE, BOTTOM }

/**
 * Renders one visual slice of a [TwinCard] so large lists inside a card can be emitted
 * as individual lazy items in a [androidx.compose.foundation.lazy.LazyColumn] with the
 * same outline width, corner radius, fill, and bottom hard offset shadow.
 */
@Composable
internal fun LazyCardSlice(
    edge: LazyCardEdge,
    modifier: Modifier = Modifier,
    containerColor: Color = LocalTwinColors.current.card,
    borderColor: Color = LocalTwinColors.current.ink,
    shadowColor: Color = LocalTwinColors.current.ink,
    borderWidth: Dp = TwinTokens.OutlineWidth,
    cornerRadius: Dp = TwinTokens.CardRadius,
    shadowOffset: Dp = TwinTokens.CardShadowOffset,
    contentPadding: PaddingValues = when (edge) {
        LazyCardEdge.SINGLE -> PaddingValues(16.dp)
        LazyCardEdge.TOP -> PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp)
        LazyCardEdge.MIDDLE -> PaddingValues(start = 16.dp, end = 16.dp)
        LazyCardEdge.BOTTOM -> PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)
    },
    content: @Composable ColumnScope.() -> Unit
) {
    if (edge == LazyCardEdge.SINGLE) {
        TwinCard(
            modifier = modifier,
            containerColor = containerColor,
            shadowOffset = shadowOffset,
            borderWidth = borderWidth,
            borderColor = borderColor,
            shadowColor = shadowColor,
            contentPadding = contentPadding,
            content = content
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokePx = borderWidth.toPx()
                val halfStroke = strokePx / 2f
                val r = cornerRadius.toPx().coerceAtMost(size.width / 2f)
                val w = size.width
                val h = size.height
                val overlap = 1f // prevent hairline seam between adjacent lazy items

                when (edge) {
                    LazyCardEdge.TOP -> {
                        val cr = CornerRadius(r, r)
                        val fillPath = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    rect = Rect(0f, 0f, w, h + overlap),
                                    topLeft = cr,
                                    topRight = cr,
                                    bottomRight = CornerRadius.Zero,
                                    bottomLeft = CornerRadius.Zero
                                )
                            )
                        }
                        drawPath(fillPath, color = containerColor)

                        val borderPath = Path().apply {
                            moveTo(halfStroke, h + overlap)
                            lineTo(halfStroke, r)
                            arcTo(
                                rect = Rect(halfStroke, halfStroke, r * 2f - halfStroke, r * 2f - halfStroke),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false
                            )
                            lineTo(w - r, halfStroke)
                            arcTo(
                                rect = Rect(w - r * 2f + halfStroke, halfStroke, w - halfStroke, r * 2f - halfStroke),
                                startAngleDegrees = 270f,
                                sweepAngleDegrees = 90f,
                                forceMoveTo = false
                            )
                            lineTo(w - halfStroke, h + overlap)
                        }
                        drawPath(borderPath, color = borderColor, style = Stroke(width = strokePx))
                    }

                    LazyCardEdge.MIDDLE -> {
                        drawRect(
                            color = containerColor,
                            topLeft = Offset(0f, -overlap),
                            size = Size(w, h + overlap * 2f)
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(halfStroke, -overlap),
                            end = Offset(halfStroke, h + overlap),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = borderColor,
                            start = Offset(w - halfStroke, -overlap),
                            end = Offset(w - halfStroke, h + overlap),
                            strokeWidth = strokePx
                        )
                    }

                    LazyCardEdge.BOTTOM -> {
                        val cr = CornerRadius(r, r)
                        val shPx = shadowOffset.toPx()
                        if (shPx > 0f) {
                            val shadowPath = Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        rect = Rect(0f, 0f, w, h + shPx),
                                        topLeft = CornerRadius.Zero,
                                        topRight = CornerRadius.Zero,
                                        bottomRight = cr,
                                        bottomLeft = cr
                                    )
                                )
                            }
                            drawPath(shadowPath, color = shadowColor)
                        }

                        val fillPath = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    rect = Rect(0f, -overlap, w, h),
                                    topLeft = CornerRadius.Zero,
                                    topRight = CornerRadius.Zero,
                                    bottomRight = cr,
                                    bottomLeft = cr
                                )
                            )
                        }
                        drawPath(fillPath, color = containerColor)

                        val borderPath = Path().apply {
                            moveTo(halfStroke, -overlap)
                            lineTo(halfStroke, h - r)
                            arcTo(
                                rect = Rect(halfStroke, h - r * 2f + halfStroke, r * 2f - halfStroke, h - halfStroke),
                                startAngleDegrees = 180f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false
                            )
                            lineTo(w - r, h - halfStroke)
                            arcTo(
                                rect = Rect(w - r * 2f + halfStroke, h - r * 2f + halfStroke, w - halfStroke, h - halfStroke),
                                startAngleDegrees = 90f,
                                sweepAngleDegrees = -90f,
                                forceMoveTo = false
                            )
                            lineTo(w - halfStroke, -overlap)
                        }
                        drawPath(borderPath, color = borderColor, style = Stroke(width = strokePx))
                    }

                    LazyCardEdge.SINGLE -> Unit
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}
