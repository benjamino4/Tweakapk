package dev.tuner.app.ui.components.controls

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Precision 270-degree rotary knob drawn with Canvas.
 * Drag vertically to adjust smoothly; calls [onValueChangeFinished] on pointer release.
 */
@Composable
fun Knob(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    stockValue: Float? = null,
    isInteger: Boolean = false,
    enabled: Boolean = true,
    isDirty: Boolean = false,
    knobSize: Dp = 92.dp,
    label: String = "",
    unitSuffix: String = "",
    hapticsEnabled: Boolean = true,
    tier: KeyTier? = null,
    reason: String? = null,
) {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val haptics = LocalHapticFeedback.current
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinish by rememberUpdatedState(onValueChangeFinished)
    val latestHaptics by rememberUpdatedState(hapticsEnabled)

    val formattedValue = if (isInteger) {
        "${value.roundToInt()}$unitSuffix"
    } else {
        "${"%.2f".format(value)}$unitSuffix"
    }

    val activeColor = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.45f)
        isDirty -> TunerColors.warn
        else -> TunerColors.accent
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(knobSize)
                .pointerInput(enabled, range, isInteger) {
                    if (!enabled) return@pointerInput
                    var dragFraction = ((latestValue - range.start) / span).coerceIn(0f, 1f)
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragFraction = ((latestValue - range.start) / span).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            val raw = range.start + dragFraction * span
                            val finalVal = if (isInteger) raw.roundToInt().toFloat() else raw
                            latestOnFinish(finalVal.coerceIn(range.start, range.endInclusive))
                        },
                        onDragCancel = {
                            val raw = range.start + dragFraction * span
                            val finalVal = if (isInteger) raw.roundToInt().toFloat() else raw
                            latestOnFinish(finalVal.coerceIn(range.start, range.endInclusive))
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val sensitivity = 180.dp.toPx().coerceAtLeast(1f)
                            dragFraction = (dragFraction - dragAmount / sensitivity).coerceIn(0f, 1f)
                            val raw = range.start + dragFraction * span
                            val snapped = (if (isInteger) raw.roundToInt().toFloat() else raw)
                                .coerceIn(range.start, range.endInclusive)
                            if (latestHaptics && isInteger && snapped != latestValue) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            latestOnChange(snapped)
                        },
                    )
                }
                .semantics {
                    contentDescription = "$label knob $formattedValue${if (!enabled) " disabled" else ""}"
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(knobSize)) {
                val pad = 8.dp.toPx()
                val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                val arcTopLeft = Offset(pad, pad)
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = (size.minDimension / 2f) - 2.dp.toPx()
                val tickInnerR = outerR - 4.dp.toPx()
                val startAngle = 135f
                val sweepTotal = 270f

                // Outer tick marks (11 ticks across 270 degrees)
                for (i in 0..10) {
                    val deg = startAngle + (sweepTotal * i / 10f)
                    val rad = deg * PI.toFloat() / 180f
                    val isMajor = i == 0 || i == 5 || i == 10
                    val inner = if (isMajor) tickInnerR - 1.5.dp.toPx() else tickInnerR
                    drawLine(
                        color = if (isMajor) TunerColors.textMuted else TunerColors.line,
                        start = Offset(center.x + cos(rad) * inner, center.y + sin(rad) * inner),
                        end = Offset(center.x + cos(rad) * outerR, center.y + sin(rad) * outerR),
                        strokeWidth = 1.dp.toPx(),
                        cap = StrokeCap.Square,
                    )
                }

                // Safe-range subtle tint band
                drawArc(
                    color = TunerColors.accent.copy(alpha = if (enabled) 0.14f else 0.04f),
                    startAngle = startAngle,
                    sweepAngle = sweepTotal,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Butt),
                )

                // Base 270-degree track
                drawArc(
                    color = TunerColors.line,
                    startAngle = startAngle,
                    sweepAngle = sweepTotal,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Square),
                )

                // Active sweep arc
                drawArc(
                    color = activeColor,
                    startAngle = startAngle,
                    sweepAngle = sweepTotal * fraction,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Square),
                )

                // Default notch marker (subtle pale steel tick)
                defaultValue?.let { def ->
                    val defFrac = ((def - range.start) / span).coerceIn(0f, 1f)
                    val deg = startAngle + sweepTotal * defFrac
                    val rad = deg * PI.toFloat() / 180f
                    val r0 = (arcSize.minDimension / 2f) - 5.dp.toPx()
                    val r1 = (arcSize.minDimension / 2f) + 5.dp.toPx()
                    drawLine(
                        color = TunerColors.textPrimary.copy(alpha = 0.7f),
                        start = Offset(center.x + cos(rad) * r0, center.y + sin(rad) * r0),
                        end = Offset(center.x + cos(rad) * r1, center.y + sin(rad) * r1),
                        strokeWidth = 1.2.dp.toPx(),
                        cap = StrokeCap.Square,
                    )
                }

                // Stock notch marker (amber tick if different from default)
                stockValue?.let { stk ->
                    val stkFrac = ((stk - range.start) / span).coerceIn(0f, 1f)
                    val deg = startAngle + sweepTotal * stkFrac
                    val rad = deg * PI.toFloat() / 180f
                    val r0 = (arcSize.minDimension / 2f) - 6.dp.toPx()
                    val r1 = (arcSize.minDimension / 2f) + 2.dp.toPx()
                    drawLine(
                        color = TunerColors.warn,
                        start = Offset(center.x + cos(rad) * r0, center.y + sin(rad) * r0),
                        end = Offset(center.x + cos(rad) * r1, center.y + sin(rad) * r1),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Square,
                    )
                }

                // Inner plate circle
                val plateR = arcSize.minDimension / 2f - 8.dp.toPx()
                drawCircle(color = TunerColors.bg, radius = plateR, center = center)
                drawCircle(
                    color = TunerColors.line,
                    radius = plateR,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Short pointer indicator line on dial perimeter
                val pointerDeg = startAngle + sweepTotal * fraction
                val pRad = pointerDeg * PI.toFloat() / 180f
                drawLine(
                    color = activeColor,
                    start = Offset(center.x + cos(pRad) * (plateR - 6.dp.toPx()), center.y + sin(pRad) * (plateR - 6.dp.toPx())),
                    end = Offset(center.x + cos(pRad) * plateR, center.y + sin(pRad) * plateR),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Square,
                )
            }

            // Center mono readout
            MonoText(
                text = if (enabled) formattedValue else "--",
                style = TunerType.value13,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
                maxLines = 1,
            )
        }

        // Range floor / ceiling strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(
                text = if (isInteger) range.start.roundToInt().toString() else "%.1f".format(range.start),
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
            MonoText(
                text = if (isInteger) range.endInclusive.roundToInt().toString() else "%.1f".format(range.endInclusive),
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }

        if (tier != null || (!enabled && !reason.isNullOrBlank())) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tier != null) {
                    TierChip(tier = tier)
                }
                if (!enabled && !reason.isNullOrBlank()) {
                    MonoText(
                        text = reason,
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}
