package com.example.twin.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

private val CardShape = RoundedCornerShape(TwinTokens.CardRadius)
private val ButtonShape = RoundedCornerShape(TwinTokens.ButtonRadius)
private val PillShape = RoundedCornerShape(999.dp)
private val SegmentedOuterShape = RoundedCornerShape(12.dp)
private val SegmentedItemShape = RoundedCornerShape(9.dp)
private val ProgressShape = RoundedCornerShape(8.dp)

/**
 * Thick ink-outlined card with hard offset shadow matching Twin_Demo.html (Section 16).
 */
@Composable
fun TwinCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalTwinColors.current.card,
    shadowOffset: Dp = TwinTokens.CardShadowOffset,
    borderWidth: Dp = TwinTokens.OutlineWidth,
    borderColor: Color = LocalTwinColors.current.ink,
    shadowColor: Color = LocalTwinColors.current.ink,
    contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier = modifier) {
        if (shadowOffset > 0.dp) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { translationY = shadowOffset.toPx() }
                    .clip(CardShape)
                    .background(shadowColor)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CardShape)
                .background(containerColor)
                .border(borderWidth, borderColor, CardShape)
                .padding(contentPadding),
            content = content
        )
    }
}

enum class TwinButtonStyle { PRIMARY, SECONDARY, GHOST }

/**
 * Tactile Twin button with 3dp outline, hard offset shadow, and 3dp press depression.
 */
@Composable
fun TwinButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: TwinButtonStyle = TwinButtonStyle.PRIMARY,
    enabled: Boolean = true,
    minHeight: Dp = 52.dp,
    testTag: String? = null
) {
    val colors = LocalTwinColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = tween(durationMillis = 55),
        label = "btn_press"
    )

    val bg = when {
        !enabled -> if (colors.isDark) TwinTokens.DarkDisabledBg else TwinTokens.LightDisabledBg
        style == TwinButtonStyle.PRIMARY -> colors.orbA
        style == TwinButtonStyle.SECONDARY -> colors.orbB
        else -> colors.card
    }
    val fg = when {
        !enabled -> if (colors.isDark) TwinTokens.DarkDisabledFg else TwinTokens.LightDisabledFg
        style == TwinButtonStyle.PRIMARY || style == TwinButtonStyle.SECONDARY -> Color.White
        style == TwinButtonStyle.GHOST -> colors.ink
        else -> readableOnAccent(bg)
    }
    val borderColor = if (enabled) colors.ink else colors.muted.copy(alpha = 0.65f)
    val shadowColor = if (enabled) colors.ink else colors.muted.copy(alpha = 0.4f)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val rest = TwinTokens.ButtonShadowOffset.toPx()
                    val pressedY = 1.dp.toPx()
                    translationY = rest + (pressedY - rest) * pressProgress
                }
                .clip(ButtonShape)
                .background(shadowColor)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = minHeight)
                .graphicsLayer {
                    translationY = TwinTokens.ButtonPressedShift.toPx() * pressProgress
                }
                .clip(ButtonShape)
                .background(bg)
                .border(TwinTokens.OutlineWidth, borderColor, ButtonShape)
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Visual pair of distinct-shape orbs: A has a ring notch, B has a centre dot (Section 21).
 */
@Composable
fun OrbPairBadge(
    orbAColor: Color = LocalTwinColors.current.orbA,
    orbBColor: Color = LocalTwinColors.current.orbB,
    inkColor: Color = LocalTwinColors.current.ink,
    orbSize: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(modifier = Modifier.size(orbSize)) {
            val r = size.minDimension / 2f
            drawCircle(color = orbAColor, radius = r)
            drawCircle(color = inkColor, radius = r, style = Stroke(width = r * 0.18f))
            drawArc(
                color = Color.White,
                startAngle = 120f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(r * 0.38f, r * 0.38f),
                size = androidx.compose.ui.geometry.Size(r * 1.24f, r * 1.24f),
                style = Stroke(width = r * 0.22f)
            )
        }
        Text(
            text = "↔",
            style = MaterialTheme.typography.titleLarge,
            color = inkColor
        )
        Canvas(modifier = Modifier.size(orbSize)) {
            val r = size.minDimension / 2f
            drawCircle(color = orbBColor, radius = r)
            drawCircle(color = inkColor, radius = r, style = Stroke(width = r * 0.18f))
            drawCircle(color = Color.White, radius = r * 0.26f)
        }
    }
}

@Composable
fun TwinTopBar(
    title: String,
    onBack: () -> Unit,
    trailing: (@Composable BoxScope.() -> Unit)? = null
) {
    val colors = LocalTwinColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(48.dp)
                .testTag("top_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.btn_back),
                tint = colors.ink
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.headlineMedium,
            color = colors.ink,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (trailing != null) {
            Box(contentAlignment = Alignment.CenterEnd, content = trailing)
        }
    }
}

@Composable
fun TwinChip(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = LocalTwinColors.current.card,
    textColor: Color = LocalTwinColors.current.ink
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .clip(PillShape)
            .background(containerColor)
            .border(2.dp, colors.ink, PillShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TwinToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    val colors = LocalTwinColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            if (subtitle != null) {
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.orbA,
                uncheckedThumbColor = colors.ink,
                uncheckedTrackColor = colors.bg
            )
        )
    }
}

@Composable
fun TwinSliderRow(
    title: String,
    valueLabel: (Float) -> String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit = {},
    onValueChangeFinished: ((Float) -> Unit)? = null
) {
    val colors = LocalTwinColors.current
    var localValue by remember(value) { mutableFloatStateOf(value) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Text(text = valueLabel(localValue), style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
        Slider(
            value = localValue,
            onValueChange = { next ->
                localValue = next
                onValueChange(next)
            },
            onValueChangeFinished = {
                onValueChangeFinished?.invoke(localValue)
            },
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = colors.orbA,
                activeTrackColor = colors.orbA,
                inactiveTrackColor = colors.muted.copy(alpha = 0.25f)
            )
        )
    }
}

@Composable
fun <T> TwinSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTwinColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(SegmentedOuterShape)
            .background(colors.bg)
            .border(2.dp, colors.ink, SegmentedOuterShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (item, label) ->
            val active = item == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(SegmentedItemShape)
                    .background(if (active) colors.ink else Color.Transparent)
                    .clickable { onSelect(item) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) colors.card else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TwinProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    fillColor: Color = LocalTwinColors.current.orbB
) {
    val colors = LocalTwinColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(ProgressShape)
            .background(colors.bg)
            .border(2.dp, colors.ink, ProgressShape)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(12.dp)
                .background(fillColor)
        )
    }
}

@Composable
fun LockedBadge(text: String, modifier: Modifier = Modifier) {
    val colors = LocalTwinColors.current
    Row(
        modifier = modifier
            .clip(PillShape)
            .background(colors.bg)
            .border(2.dp, colors.ink, PillShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = colors.muted
        )
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}

@Composable
fun TwinConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalTwinColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(title.uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink) },
        text = { Text(body, style = MaterialTheme.typography.bodyLarge, color = colors.muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                val confirmColor = if (BoardPalettes.contrastRatio(colors.orbB, colors.card) >= 4.5) {
                    colors.orbB
                } else {
                    colors.ink
                }
                Text(confirmText.uppercase(), style = MaterialTheme.typography.labelLarge, color = confirmColor)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText.uppercase(), style = MaterialTheme.typography.labelLarge, color = colors.ink)
            }
        }
    )
}

internal fun readableOnAccent(background: Color): Color {
    val lightContrast = com.example.twin.ui.theme.BoardPalettes.contrastRatio(Color.White, background)
    val darkContrast = com.example.twin.ui.theme.BoardPalettes.contrastRatio(TwinTokens.LightInk, background)
    return if (darkContrast >= lightContrast) TwinTokens.LightInk else Color.White
}

