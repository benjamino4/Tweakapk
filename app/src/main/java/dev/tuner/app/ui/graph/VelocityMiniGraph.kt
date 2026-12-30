package dev.tuner.app.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePhase
import dev.tuner.app.core.curve.CurvePoint
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.abs

/**
 * Live 80dp velocity profile mini-graph derived strictly from the real derivative dy/dt
 * of the current curve (with phases, deadzone, gain, and limit clamp applied).
 */
@Composable
fun VelocityProfileMiniGraph(
    curve: CurveModel,
    phases: CurvePhase,
    deadzoneEnd: Float,
    gain: Float,
    limit: Float,
    lowRamMode: Boolean,
    modifier: Modifier = Modifier,
    accentColor: Color = TunerColors.accent,
) {
    val samples = remember(curve, phases, deadzoneEnd, gain, limit) {
        val count = 64
        val raw = FloatArray(count + 1) { i ->
            val t = i.toFloat() / count
            abs(curve.derivative(t, phases, 0f..deadzoneEnd, gain, limit))
        }
        val peak = raw.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
        val normalized = FloatArray(count + 1) { i -> (raw[i] / peak).coerceIn(0f, 1f) }
        normalized to peak
    }
    val shape = remember { RoundedCornerShape(12.dp) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("curve_velocity_mini_graph"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "VELOCITY (speed over progress)",
                style = TunerType.label11.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = TunerColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MonoText(
                text = "peak ${"%.2f".format(samples.second)}x",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = accentColor,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
                .clip(shape)
                .background(
                    if (lowRamMode) TunerColors.bg else TunerColors.bg.copy(alpha = 0.88f),
                    shape,
                )
                .border(1.dp, TunerColors.line.copy(alpha = 0.72f), shape),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = 10.dp.toPx()
                val padY = 8.dp.toPx()
                val w = (size.width - padX * 2f).coerceAtLeast(1f)
                val h = (size.height - padY * 2f).coerceAtLeast(1f)

                // Phase zone tint bands
                if (!lowRamMode) {
                    drawRect(
                        color = TunerColors.accent.copy(alpha = 0.055f),
                        topLeft = Offset(padX, padY),
                        size = androidx.compose.ui.geometry.Size(w * 0.2f, h),
                    )
                    drawRect(
                        color = Color(0xFF4BA3FF).copy(alpha = 0.055f),
                        topLeft = Offset(padX + w * 0.8f, padY),
                        size = androidx.compose.ui.geometry.Size(w * 0.2f, h),
                    )
                }

                // Mid baseline
                drawLine(
                    color = TunerColors.graphGrid,
                    start = Offset(padX, padY + h * 0.5f),
                    end = Offset(padX + w, padY + h * 0.5f),
                    strokeWidth = 1.dp.toPx(),
                )

                val data = samples.first
                val linePath = Path()
                val fillPath = Path()
                data.forEachIndexed { idx, v ->
                    val x = padX + (idx.toFloat() / data.lastIndex) * w
                    val y = padY + (1f - v) * h
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, padY + h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(padX + w, padY + h)
                fillPath.close()

                if (!lowRamMode) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.28f),
                                accentColor.copy(alpha = 0.02f),
                            ),
                            startY = padY,
                            endY = padY + h,
                        ),
                    )
                }
                drawPath(
                    path = linePath,
                    color = accentColor,
                    style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
                )
            }
        }
        MonoText(
            text = "front-loaded = fast start; back-loaded = fast finish",
            style = TunerType.monoSmall.copy(fontSize = 10.sp),
            color = TunerColors.textMuted,
        )
    }
}

/**
 * Tiny Liquid-Glass thumbnail card showing a live mini preview of a curve preset.
 */
@Composable
fun PresetThumbnailCard(
    label: String,
    subtitle: String,
    points: List<CurvePoint>,
    smoothness: Float,
    selected: Boolean,
    lowRamMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val previewModel = remember(points, smoothness) { CurveModel.fromPoints(points, smoothness) }
    val borderColor = if (selected) TunerColors.accent.copy(alpha = 0.90f) else Color(0xFF2A3340)

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(
                color = when {
                    lowRamMode && selected -> TunerColors.accent.copy(alpha = 0.14f)
                    lowRamMode -> TunerColors.surfaceSolid
                    selected -> TunerColors.accent.copy(alpha = 0.16f)
                    else -> Color(0xD912161C)
                },
                shape = shape,
            )
            .border(width = 1.dp, color = borderColor, shape = shape)
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.22f)),
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Mini curve preview box
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.32f)
                .height(34.dp)
                .background(TunerColors.bg.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                .border(0.5.dp, TunerColors.line.copy(alpha = 0.6f), RoundedCornerShape(8.dp)),
        ) {
            val pad = 4.dp.toPx()
            val w = (size.width - pad * 2f).coerceAtLeast(1f)
            val h = (size.height - pad * 2f).coerceAtLeast(1f)
            val path = Path()
            val n = 24
            for (i in 0..n) {
                val x = i.toFloat() / n
                val y = previewModel.evaluate(x)
                val px = pad + x * w
                val py = pad + (1f - y) * h
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(
                path = path,
                color = if (selected) TunerColors.accent else TunerColors.textPrimary.copy(alpha = 0.8f),
                style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            MonoText(
                text = label,
                style = TunerType.label11.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 11.sp,
                ),
                color = if (selected) TunerColors.accent else TunerColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MonoText(
                text = subtitle,
                style = TunerType.monoSmall.copy(fontSize = 9.sp),
                color = TunerColors.textMuted,
                maxLines = 1,
            )
        }
    }
}
