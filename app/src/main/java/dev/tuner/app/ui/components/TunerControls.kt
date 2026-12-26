package dev.tuner.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Compact 1dp bordered tier badge displayed on every key/setting row.
 */
@Composable
fun TierChip(
    tier: KeyTier,
    modifier: Modifier = Modifier,
) {
    val color = when (tier) {
        KeyTier.REAL -> TunerColors.accent
        KeyTier.EXPERIMENTAL -> TunerColors.warn
        KeyTier.ROOT -> TunerColors.danger
        KeyTier.SCRIPTED -> TunerColors.textPrimary
        KeyTier.HOOK -> TunerColors.textMuted
    }
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.08f), shape)
            .border(1.dp, color.copy(alpha = 0.55f), shape)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = when (tier) {
                KeyTier.REAL -> "REAL"
                KeyTier.EXPERIMENTAL -> "EXP"
                KeyTier.ROOT -> "ROOT"
                KeyTier.SCRIPTED -> "SCR"
                KeyTier.HOOK -> "HOOK"
            },
            style = TunerType.monoSmall.copy(fontSize = 9.sp, letterSpacing = 0.06.sp),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * Custom 28x14dp rectangular instrument switch with sliding square indicator.
 * Outer touch target preserves 48dp accessibility minimum.
 */
@Composable
fun TunerToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String = "Toggle switch",
) {
    val slide by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "tuner_toggle_slide",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> TunerColors.line.copy(alpha = 0.45f)
            checked -> TunerColors.accent
            else -> TunerColors.line
        },
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "tuner_toggle_border",
    )
    val thumbColor = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.45f)
        checked -> TunerColors.accent
        else -> TunerColors.textMuted
    }

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f), bounded = false, radius = 24.dp),
                onClick = { onCheckedChange(!checked) },
            )
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(width = 28.dp, height = 14.dp)) {
            val strokePx = 1.dp.toPx()
            drawRect(color = TunerColors.bg, size = size)
            drawRect(
                color = borderColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(size.width - strokePx, size.height - strokePx),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx),
            )
            val pad = 2.dp.toPx()
            val thumbSize = size.height - pad * 2f
            val travel = size.width - pad * 2f - thumbSize
            drawRect(
                color = thumbColor,
                topLeft = Offset(pad + travel * slide, pad),
                size = Size(thumbSize, thumbSize),
            )
        }
    }
}

/**
 * Custom hairline horizontal slider: 2dp track, square thumb, default tick notch, safe-range tint.
 */
@Composable
fun TunerSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    enabled: Boolean = true,
    isInteger: Boolean = false,
) {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val defaultFraction = defaultValue?.let { ((it - range.start) / span).coerceIn(0f, 1f) }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pointerInput(enabled, range) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val nextFrac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val raw = range.start + nextFrac * span
                        onValueChange(if (isInteger) raw.roundToInt().toFloat() else raw)
                    }
                }
                .pointerInput(enabled, range) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val nextFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val raw = range.start + nextFrac * span
                        onValueChange(if (isInteger) raw.roundToInt().toFloat() else raw)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
            ) {
                val trackY = size.height / 2f
                val trackH = 2.dp.toPx()
                val activeColor = if (enabled) TunerColors.accent else TunerColors.textMuted.copy(alpha = 0.5f)

                // Safe-range subtle tint band
                drawRect(
                    color = TunerColors.accent.copy(alpha = if (enabled) 0.12f else 0.04f),
                    topLeft = Offset(0f, trackY - trackH),
                    size = Size(size.width, trackH * 2f),
                )

                // Base 2dp track
                drawRect(
                    color = TunerColors.line,
                    topLeft = Offset(0f, trackY - trackH / 2f),
                    size = Size(size.width, trackH),
                )

                // Active fill track
                drawRect(
                    color = activeColor,
                    topLeft = Offset(0f, trackY - trackH / 2f),
                    size = Size(size.width * fraction, trackH),
                )

                // Default notch tick
                if (defaultFraction != null) {
                    val dx = size.width * defaultFraction
                    drawLine(
                        color = TunerColors.textPrimary.copy(alpha = 0.85f),
                        start = Offset(dx, trackY - 7.dp.toPx()),
                        end = Offset(dx, trackY + 7.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // Square thumb
                val thumbSize = 12.dp.toPx()
                val thumbX = (size.width * fraction - thumbSize / 2f).coerceIn(0f, size.width - thumbSize)
                drawRect(
                    color = TunerColors.bg,
                    topLeft = Offset(thumbX, trackY - thumbSize / 2f),
                    size = Size(thumbSize, thumbSize),
                )
                drawRect(
                    color = activeColor,
                    topLeft = Offset(thumbX, trackY - thumbSize / 2f),
                    size = Size(thumbSize, thumbSize),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(
                text = if (isInteger) range.start.roundToInt().toString() else "%.2f".format(range.start),
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
            if (defaultValue != null) {
                MonoText(
                    text = "DEF ${if (isInteger) defaultValue.roundToInt().toString() else "%.2f".format(defaultValue)}",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            }
            MonoText(
                text = if (isInteger) range.endInclusive.roundToInt().toString() else "%.2f".format(range.endInclusive),
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
    }
}

/**
 * Custom "− [value] +" hairline stepper with 48dp touch targets.
 */
@Composable
fun TunerStepper(
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(2.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TunerColors.line, shape)
            .background(TunerColors.bg, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onDecrement,
                )
                .semantics { contentDescription = "Decrement value" },
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = "−",
                style = TunerType.value14,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
            )
        }
        HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = valueText,
                style = TunerType.value14,
                color = if (enabled) TunerColors.accent else TunerColors.textMuted,
            )
        }
        HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onIncrement,
                )
                .semantics { contentDescription = "Increment value" },
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = "+",
                style = TunerType.value14,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
            )
        }
    }
}

/**
 * Hairline segmented selector; active segment receives a 2dp accent underline.
 */
@Composable
fun TunerSegmented(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(2.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TunerColors.line, shape)
            .background(TunerColors.bg, shape),
    ) {
        options.forEachIndexed { idx, opt ->
            val isActive = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .background(if (isActive) TunerColors.surfaceRaised else Color.Transparent)
                    .clickable(
                        enabled = enabled,
                        role = Role.RadioButton,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                        onClick = { onSelect(opt) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = opt.uppercase(),
                    style = TunerType.monoSmall,
                    color = when {
                        !enabled -> TunerColors.textMuted.copy(alpha = 0.5f)
                        isActive -> TunerColors.accent
                        else -> TunerColors.textPrimary
                    },
                    maxLines = 1,
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (enabled) TunerColors.accent else TunerColors.textMuted),
                    )
                }
            }
            if (idx < options.lastIndex) {
                HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
            }
        }
    }
}
