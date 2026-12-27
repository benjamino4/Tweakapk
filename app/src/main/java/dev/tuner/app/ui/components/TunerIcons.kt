package dev.tuner.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.TunerColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class TunerIconKind {
    TUNER,
    BOOST,
    EXPLORER,
    CURVE,
    PRO,
    SHAPER,
    LOCK,
    SHELL,
    TELEMETRY,
    PROFILES,
    SETTINGS,
    COLLAPSE,
    EXPAND,
}

/**
 * Top-bar small square precision glyph mark with subtle layered depth and live pulse.
 */
@Composable
fun TunerGlyphMark(
    active: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    val transition = rememberInfiniteTransition(label = "glyph_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glyph_pulse_alpha",
    )
    val accentColor = if (active) TunerColors.accent else TunerColors.textMuted

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "TUNER mark" },
    ) {
        val w = this.size.width
        val h = this.size.height
        val strokePx = 1.4.dp.toPx()

        // Depth backplate
        drawRect(
            color = TunerColors.surfaceRaised,
            topLeft = Offset(0f, 0f),
            size = this.size,
        )
        // Outer 1dp hairline square
        drawRect(
            color = TunerColors.line,
            topLeft = Offset(strokePx / 2f, strokePx / 2f),
            size = Size(w - strokePx, h - strokePx),
            style = Stroke(width = 1.dp.toPx()),
        )
        // Subtle offset depth crosshair
        translate(left = 0.8.dp.toPx(), top = 0.8.dp.toPx()) {
            drawLine(
                color = TunerColors.graphGhost,
                start = Offset(w * 0.22f, h * 0.5f),
                end = Offset(w * 0.78f, h * 0.5f),
                strokeWidth = strokePx,
            )
        }
        // Primary precision arc
        drawArc(
            color = accentColor.copy(alpha = 0.78f + pulse * 0.22f),
            startAngle = 140f,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.20f),
            size = Size(w * 0.60f, h * 0.60f),
            style = Stroke(width = strokePx, cap = StrokeCap.Square),
        )
        // Center notch
        drawLine(
            color = TunerColors.textPrimary,
            start = Offset(w * 0.5f, h * 0.5f),
            end = Offset(w * 0.5f, h * 0.24f),
            strokeWidth = strokePx,
            cap = StrokeCap.Square,
        )
        drawCircle(
            color = accentColor,
            radius = 1.3.dp.toPx(),
            center = Offset(w * 0.5f, h * 0.5f),
        )
    }
}

/**
 * Custom 1.5dp stroke geometric vector icons with recessed depth layer,
 * crisp active highlights, and 120ms linear motion (no bounce/spring).
 */
@Composable
fun TunerGeometricIcon(
    kind: TunerIconKind,
    selected: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    contentDescription: String? = null,
) {
    val activeProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "icon_progress_${kind.name}",
    )
    val primaryColor by animateColorAsState(
        targetValue = if (selected) TunerColors.accent else TunerColors.textPrimary,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "icon_primary_${kind.name}",
    )
    val secondaryColor by animateColorAsState(
        targetValue = if (selected) TunerColors.textPrimary else TunerColors.textMuted,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "icon_secondary_${kind.name}",
    )

    val semanticModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semanticModifier.size(size)) {
        val strokeWidth = 1.5.dp.toPx()
        val depthOffset = 1.dp.toPx()
        val depthColor = TunerColors.graphGhost.copy(alpha = 0.55f)

        // Subtle recessed depth layer offset down-right
        translate(left = depthOffset, top = depthOffset) {
            drawIconGeometry(
                kind = kind,
                primary = depthColor,
                secondary = depthColor,
                strokeWidth = strokeWidth,
                progress = activeProgress,
                fillDepth = true,
            )
        }

        // Foreground geometric stroke layer
        drawIconGeometry(
            kind = kind,
            primary = primaryColor,
            secondary = secondaryColor,
            strokeWidth = strokeWidth,
            progress = activeProgress,
            fillDepth = false,
        )
    }
}

private fun DrawScope.drawIconGeometry(
    kind: TunerIconKind,
    primary: Color,
    secondary: Color,
    strokeWidth: Float,
    progress: Float,
    fillDepth: Boolean,
) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Square, join = StrokeJoin.Miter)

    when (kind) {
        TunerIconKind.TUNER -> {
            // 270-degree rotary dial + animated pointer needle
            val inset = w * 0.14f
            if (!fillDepth) {
                drawArc(
                    color = secondary.copy(alpha = 0.35f),
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2f, h - inset * 2f),
                    style = stroke,
                )
            }
            drawArc(
                color = primary,
                startAngle = 135f,
                sweepAngle = 110f + (160f * progress),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(w - inset * 2f, h - inset * 2f),
                style = stroke,
            )
            // Needle angle sweeps smoothly over 120ms when selected
            val deg = 215f + (85f * progress)
            val rad = deg * PI.toFloat() / 180f
            val cx = w / 2f
            val cy = h / 2f
            val r = w * 0.28f
            drawLine(
                color = secondary,
                start = Offset(cx, cy),
                end = Offset(cx + cos(rad) * r, cy + sin(rad) * r),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Square,
            )
            drawCircle(color = primary, radius = 1.4.dp.toPx(), center = Offset(cx, cy))
        }

        TunerIconKind.BOOST -> {
            // Precision geometric lightning bolt inside square reticle corners
            val bolt = Path().apply {
                moveTo(w * 0.56f, h * 0.14f)
                lineTo(w * 0.24f, h * 0.54f)
                lineTo(w * 0.48f, h * 0.54f)
                lineTo(w * 0.42f, h * 0.86f)
                lineTo(w * 0.76f, h * 0.44f)
                lineTo(w * 0.52f, h * 0.44f)
                close()
            }
            drawPath(bolt, color = primary, style = stroke)
            if (progress > 0.2f && !fillDepth) {
                drawLine(
                    color = secondary,
                    start = Offset(w * 0.14f, h * 0.14f),
                    end = Offset(w * 0.26f, h * 0.14f),
                    strokeWidth = 1.dp.toPx(),
                )
                drawLine(
                    color = secondary,
                    start = Offset(w * 0.74f, h * 0.86f),
                    end = Offset(w * 0.86f, h * 0.86f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }

        TunerIconKind.PRO -> {
            // Precision 2x2 hairline grid of instrument modules
            val gap = w * 0.10f
            val box = (w * 0.68f - gap) / 2f
            val x0 = w * 0.16f
            val y0 = h * 0.16f
            drawRect(primary, Offset(x0, y0), Size(box, box), style = stroke)
            drawRect(secondary, Offset(x0 + box + gap, y0), Size(box, box), style = stroke)
            drawRect(secondary, Offset(x0, y0 + box + gap), Size(box, box), style = stroke)
            drawRect(primary, Offset(x0 + box + gap, y0 + box + gap), Size(box, box), style = stroke)
            if (!fillDepth) {
                val dot = 1.4.dp.toPx()
                drawRect(
                    color = primary,
                    topLeft = Offset(x0 + box / 2f - dot / 2f, y0 + box / 2f - dot / 2f),
                    size = Size(dot, dot),
                )
            }
        }

        TunerIconKind.EXPLORER -> {
            // Hierarchical registry tree with branch nodes
            val stemX = w * 0.26f
            drawLine(secondary, Offset(stemX, h * 0.18f), Offset(stemX, h * 0.80f), strokeWidth)
            drawLine(secondary, Offset(stemX, h * 0.28f), Offset(w * 0.56f, h * 0.28f), strokeWidth)
            drawLine(secondary, Offset(stemX, h * 0.54f), Offset(w * 0.50f, h * 0.54f), strokeWidth)
            drawLine(secondary, Offset(stemX, h * 0.80f), Offset(w * 0.62f, h * 0.80f), strokeWidth)

            // Root square node + leaf boxes
            drawRect(primary, Offset(w * 0.16f, h * 0.14f), Size(w * 0.20f, h * 0.16f), style = stroke)
            val slide = progress * w * 0.06f
            drawRect(primary, Offset(w * 0.56f + slide, h * 0.20f), Size(w * 0.26f, h * 0.16f), style = stroke)
            drawRect(secondary, Offset(w * 0.50f, h * 0.46f), Size(w * 0.30f, h * 0.16f), style = stroke)
            drawRect(primary, Offset(w * 0.62f, h * 0.72f), Size(w * 0.22f, h * 0.16f), style = stroke)
        }

        TunerIconKind.CURVE -> {
            // Axes + Bezier response curve + animated control handle
            drawLine(secondary, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.16f, h * 0.84f), strokeWidth)
            drawLine(secondary, Offset(w * 0.16f, h * 0.84f), Offset(w * 0.84f, h * 0.84f), strokeWidth)

            val cpY = h * (0.48f - 0.24f * progress)
            val curvePath = Path().apply {
                moveTo(w * 0.16f, h * 0.82f)
                cubicTo(
                    w * 0.38f, h * 0.78f,
                    w * 0.48f, cpY,
                    w * 0.84f, h * 0.20f,
                )
            }
            drawPath(curvePath, color = primary, style = stroke)
            if (!fillDepth) {
                drawLine(
                    color = secondary.copy(alpha = 0.5f),
                    start = Offset(w * 0.48f, cpY),
                    end = Offset(w * 0.84f, h * 0.20f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            drawRect(
                color = primary,
                topLeft = Offset(w * 0.43f, cpY - h * 0.05f),
                size = Size(w * 0.10f, h * 0.10f),
            )
        }

        TunerIconKind.SHAPER -> {
            // Dual SWIPE (solid) + DRAG (segmented) shaping curves with limit rail
            val limitY = h * (0.28f - 0.04f * progress)
            drawLine(secondary, Offset(w * 0.14f, limitY), Offset(w * 0.86f, limitY), 1.dp.toPx())
            drawLine(secondary, Offset(w * 0.14f, h * 0.82f), Offset(w * 0.86f, h * 0.82f), strokeWidth)

            val swipePath = Path().apply {
                moveTo(w * 0.14f, h * 0.82f)
                cubicTo(w * 0.28f, h * 0.42f, w * 0.56f, limitY, w * 0.86f, limitY)
            }
            drawPath(swipePath, color = primary, style = stroke)

            // Segmented drag response preview beneath swipe
            val dragPath = Path().apply {
                moveTo(w * 0.14f, h * 0.82f)
                lineTo(w * 0.30f, h * 0.82f)
                moveTo(w * 0.40f, h * 0.72f)
                lineTo(w * 0.54f, h * 0.58f)
                moveTo(w * 0.64f, h * 0.44f)
                lineTo(w * 0.84f, h * 0.32f)
            }
            drawPath(dragPath, color = secondary, style = stroke)

            val dzX = w * (0.26f + 0.04f * progress)
            drawRect(
                color = primary,
                topLeft = Offset(dzX - w * 0.04f, h * 0.78f),
                size = Size(w * 0.08f, h * 0.08f),
            )
        }

        TunerIconKind.LOCK -> {
            // Precision fixed-endpoint crosshair reticle with corner brackets
            val cx = w * 0.50f
            val cy = h * 0.50f
            val r = w * (0.24f - 0.03f * progress)
            val arm = w * 0.14f

            drawRect(
                color = secondary,
                topLeft = Offset(w * 0.16f, h * 0.16f),
                size = Size(w * 0.68f, h * 0.68f),
                style = stroke,
            )
            drawCircle(
                color = primary,
                radius = r,
                center = Offset(cx, cy),
                style = stroke,
            )
            drawLine(primary, Offset(cx, h * 0.08f), Offset(cx, cy - r + arm * 0.25f), strokeWidth)
            drawLine(primary, Offset(cx, cy + r - arm * 0.25f), Offset(cx, h * 0.92f), strokeWidth)
            drawLine(primary, Offset(w * 0.08f, cy), Offset(cx - r + arm * 0.25f, cy), strokeWidth)
            drawLine(primary, Offset(cx + r - arm * 0.25f, cy), Offset(w * 0.92f, cy), strokeWidth)
            drawRect(
                color = primary,
                topLeft = Offset(cx - 1.5.dp.toPx(), cy - 1.5.dp.toPx()),
                size = Size(3.dp.toPx(), 3.dp.toPx()),
            )
        }

        TunerIconKind.SHELL -> {
            // Framed terminal box + prompt chevron + animated cursor bar
            drawRoundRect(
                color = secondary,
                topLeft = Offset(w * 0.12f, h * 0.18f),
                size = Size(w * 0.76f, h * 0.64f),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                style = stroke,
            )
            val chevron = Path().apply {
                moveTo(w * 0.28f, h * 0.38f)
                lineTo(w * 0.44f, h * 0.50f)
                lineTo(w * 0.28f, h * 0.62f)
            }
            drawPath(chevron, color = primary, style = stroke)
            val cursorWidth = w * (0.20f + 0.06f * progress)
            drawLine(
                color = primary,
                start = Offset(w * 0.50f, h * 0.62f),
                end = Offset(w * 0.50f + cursorWidth, h * 0.62f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Square,
            )
        }

        TunerIconKind.TELEMETRY -> {
            // Dual-rail oscilloscope frame + sharp waveform trace
            if (!fillDepth) {
                drawLine(
                    color = secondary.copy(alpha = 0.35f),
                    start = Offset(w * 0.12f, h * 0.50f),
                    end = Offset(w * 0.88f, h * 0.50f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            drawLine(secondary, Offset(w * 0.12f, h * 0.20f), Offset(w * 0.88f, h * 0.20f), strokeWidth)
            drawLine(secondary, Offset(w * 0.12f, h * 0.80f), Offset(w * 0.88f, h * 0.80f), strokeWidth)

            val peak = h * (0.30f - 0.10f * progress)
            val trough = h * (0.70f + 0.08f * progress)
            val wave = Path().apply {
                moveTo(w * 0.12f, h * 0.50f)
                lineTo(w * 0.28f, h * 0.50f)
                lineTo(w * 0.38f, peak)
                lineTo(w * 0.52f, trough)
                lineTo(w * 0.64f, h * 0.40f)
                lineTo(w * 0.72f, h * 0.50f)
                lineTo(w * 0.88f, h * 0.50f)
            }
            drawPath(wave, color = primary, style = stroke)
        }

        TunerIconKind.PROFILES -> {
            // Stacked configuration plates with active shift
            val shift = progress * w * 0.05f
            drawRect(
                color = secondary,
                topLeft = Offset(w * 0.24f + shift, h * 0.18f - shift),
                size = Size(w * 0.58f, h * 0.54f),
                style = stroke,
            )
            if (!fillDepth) {
                drawRect(
                    color = TunerColors.surface,
                    topLeft = Offset(w * 0.14f, h * 0.30f),
                    size = Size(w * 0.58f, h * 0.52f),
                )
            }
            drawRect(
                color = primary,
                topLeft = Offset(w * 0.14f, h * 0.30f),
                size = Size(w * 0.58f, h * 0.52f),
                style = stroke,
            )
            drawLine(secondary, Offset(w * 0.24f, h * 0.48f), Offset(w * 0.60f, h * 0.48f), strokeWidth)
            drawLine(primary, Offset(w * 0.24f, h * 0.64f), Offset(w * 0.48f, h * 0.64f), strokeWidth)
        }

        TunerIconKind.SETTINGS -> {
            val cx = w / 2f
            val cy = h / 2f
            val outer = w * 0.34f
            val inner = w * 0.16f
            val hex = Path().apply {
                for (i in 0..5) {
                    val ang = (i * 60f - 30f + progress * 30f) * PI.toFloat() / 180f
                    val px = cx + cos(ang) * outer
                    val py = cy + sin(ang) * outer
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(hex, color = primary, style = stroke)
            drawCircle(color = secondary, radius = inner, center = Offset(cx, cy), style = stroke)
        }

        TunerIconKind.COLLAPSE -> {
            val path = Path().apply {
                moveTo(w * 0.66f, h * 0.24f)
                lineTo(w * 0.38f, h * 0.50f)
                lineTo(w * 0.66f, h * 0.76f)
            }
            drawPath(path, color = secondary, style = stroke)
            drawLine(primary, Offset(w * 0.26f, h * 0.22f), Offset(w * 0.26f, h * 0.78f), strokeWidth)
        }

        TunerIconKind.EXPAND -> {
            val path = Path().apply {
                moveTo(w * 0.34f, h * 0.24f)
                lineTo(w * 0.62f, h * 0.50f)
                lineTo(w * 0.34f, h * 0.76f)
            }
            drawPath(path, color = secondary, style = stroke)
            drawLine(primary, Offset(w * 0.74f, h * 0.22f), Offset(w * 0.74f, h * 0.78f), strokeWidth)
        }
    }
}
