package dev.tuner.app.ui.glass

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Glass rendering tier:
 * - [AUTO]: Uses FULL on API 31+ (extra sheen + soft glow layers) and LITE on API 24-30
 *   (translucent multi-stop glass + crisp specular edge, zero heavy blur for 2GB RAM safety).
 * - [LITE]: Lightweight translucent frosted glass with specular rims.
 * - [FULL]: Rich multi-layer frosted glass with soft specular highlights and glow.
 * - [OFF]: Solid dark flat cards for LOW RAM MODE.
 */
enum class GlassTier {
    AUTO,
    FULL,
    LITE,
    OFF,
}

val LocalGlassTier = compositionLocalOf { GlassTier.LITE }

fun resolveGlassTier(requested: GlassTier, apiLevel: Int = Build.VERSION.SDK_INT): GlassTier =
    when (requested) {
        GlassTier.AUTO -> if (apiLevel >= Build.VERSION_CODES.S) GlassTier.FULL else GlassTier.LITE
        else -> requested
    }

@Composable
fun LiquidGlassTheme(
    tier: GlassTier = GlassTier.AUTO,
    content: @Composable () -> Unit,
) {
    val resolved = remember(tier) { resolveGlassTier(tier) }
    CompositionLocalProvider(LocalGlassTier provides resolved, content = content)
}

/**
 * Translucent rounded glass surface with inner top specular sheen, dual-tone rim border,
 * and optional neon accent glow. Falls back to crisp solid dark cards when [GlassTier.OFF].
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    contentPadding: Dp = 16.dp,
    backgroundColor: Color = TunerColors.surface,
    borderColor: Color = TunerColors.line,
    glow: Boolean = false,
    glowColor: Color = TunerColors.accent,
    content: @Composable BoxScope.() -> Unit,
) {
    val tier = LocalGlassTier.current
    val shape = RoundedCornerShape(cornerRadius)
    val isOff = tier == GlassTier.OFF
    val isFull = tier == GlassTier.FULL
    val isDefaultBorder = borderColor == TunerColors.line
    val isDefaultBg = backgroundColor == TunerColors.surface || backgroundColor == TunerColors.surfaceSolid

    val bgModifier = if (isOff || !isDefaultBg) {
        val solid = if (isOff && isDefaultBg) TunerColors.surfaceSolid else backgroundColor
        Modifier.background(solid, shape)
    } else {
        Modifier.background(
            brush = Brush.linearGradient(
                colors = listOf(
                    TunerColors.glassTop.copy(alpha = if (isFull) 0.84f else 0.86f),
                    TunerColors.glassMid.copy(alpha = if (isFull) 0.72f else 0.78f),
                    TunerColors.glassBottom.copy(alpha = if (isFull) 0.78f else 0.84f),
                ),
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            ),
            shape = shape,
        )
    }

    val sheenModifier = if (isOff) {
        Modifier
    } else {
        Modifier.drawWithContent {
            // Top glass specular sheen (subtle light catching the upper bevel)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isFull) 0.085f else 0.055f),
                        Color.White.copy(alpha = 0.015f),
                        Color.Transparent,
                    ),
                    startY = 0f,
                    endY = size.height * 0.42f,
                ),
            )
            // Soft neon inner radial wash when active/glowing
            if (glow) {
                val r = (size.maxDimension * 0.85f).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = if (isFull) 0.14f else 0.10f),
                            glowColor.copy(alpha = 0.03f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.18f, 0f),
                        radius = r,
                    ),
                    center = Offset(size.width * 0.18f, 0f),
                    radius = r,
                )
            }
            drawContent()
            // Top specular hairline highlight
            val inset = 14.dp.toPx().coerceAtMost(size.width * 0.25f)
            if (size.width > inset * 2f) {
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            (if (glow) glowColor else Color.White).copy(alpha = if (glow) 0.45f else 0.26f),
                            Color.Transparent,
                        ),
                    ),
                    start = Offset(inset, 1.dp.toPx()),
                    end = Offset(size.width - inset, 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
    }

    val borderModifier = if (isOff) {
        Modifier.border(
            width = 1.dp,
            color = if (glow) glowColor.copy(alpha = 0.7f) else borderColor,
            shape = shape,
        )
    } else if (!isDefaultBorder) {
        Modifier.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    borderColor.copy(alpha = 0.95f),
                    borderColor.copy(alpha = 0.45f),
                    borderColor.copy(alpha = 0.70f),
                ),
            ),
            shape = shape,
        )
    } else {
        Modifier.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    TunerColors.line,
                    TunerColors.line.copy(alpha = 0.55f),
                    TunerColors.lineDark,
                ),
            ),
            shape = shape,
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(bgModifier)
            .then(sheenModifier)
            .then(borderModifier)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Tactile rounded liquid glass action / toggle button. Minimum 48dp touch target (52dp default).
 */
@Composable
fun LiquidGlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    filledAccent: Boolean = false,
    danger: Boolean = false,
    flashSuccess: Boolean = false,
    cornerRadius: Dp = 12.dp,
    minHeight: Dp = 52.dp,
) {
    val tier = LocalGlassTier.current
    val isOff = tier == GlassTier.OFF
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!isOff && pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = if (isOff) 0 else 90),
        label = "btn_press_scale",
    )

    val tint = if (danger) TunerColors.danger else TunerColors.accent

    val textColor: Color = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.55f)
        filledAccent -> TunerColors.bg
        flashSuccess -> TunerColors.accent
        accent || danger -> tint
        else -> TunerColors.textPrimary
    }

    val bgModifier = when {
        !enabled -> Modifier.background(
            if (isOff) TunerColors.surfaceSolid else TunerColors.bg.copy(alpha = 0.45f),
            shape,
        )
        flashSuccess -> Modifier.background(TunerColors.accent.copy(alpha = 0.22f), shape)
        filledAccent -> if (isOff) {
            Modifier.background(tint, shape)
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    colors = listOf(
                        tint.copy(alpha = 0.96f),
                        tint.copy(alpha = 0.80f),
                    ),
                ),
                shape,
            )
        }
        accent || danger -> if (isOff) {
            Modifier.background(tint.copy(alpha = 0.14f), shape)
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    colors = listOf(
                        tint.copy(alpha = 0.24f),
                        tint.copy(alpha = 0.10f),
                    ),
                ),
                shape,
            )
        }
        else -> if (isOff) {
            Modifier.background(TunerColors.surfaceRaisedSolid, shape)
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    colors = listOf(
                        TunerColors.glassTop.copy(alpha = 0.86f),
                        TunerColors.glassBottom.copy(alpha = 0.80f),
                    ),
                ),
                shape,
            )
        }
    }

    val borderModifier = if (isOff) {
        Modifier.border(
            1.dp,
            when {
                !enabled -> TunerColors.line.copy(alpha = 0.45f)
                flashSuccess -> TunerColors.accent
                filledAccent || accent || danger -> tint
                else -> TunerColors.line
            },
            shape,
        )
    } else {
        val topBorder = when {
            !enabled -> TunerColors.line.copy(alpha = 0.3f)
            flashSuccess -> TunerColors.accent
            filledAccent -> Color.White.copy(alpha = 0.5f)
            accent || danger -> tint.copy(alpha = 0.95f)
            else -> TunerColors.line
        }
        val bottomBorder = when {
            !enabled -> TunerColors.lineDark.copy(alpha = 0.4f)
            flashSuccess -> TunerColors.accent.copy(alpha = 0.6f)
            filledAccent || accent || danger -> tint.copy(alpha = 0.45f)
            else -> TunerColors.lineDark
        }
        Modifier.border(
            1.dp,
            Brush.linearGradient(colors = listOf(topBorder, bottomBorder)),
            shape,
        )
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .heightIn(min = minHeight.coerceAtLeast(48.dp))
            .clip(shape)
            .then(bgModifier)
            .then(borderModifier)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = if (filledAccent) TunerColors.bg.copy(alpha = 0.25f) else tint.copy(alpha = 0.24f)),
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(
            text = label.uppercase(),
            style = TunerType.label11.copy(fontWeight = if (accent || filledAccent || flashSuccess) FontWeight.Bold else FontWeight.Medium),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Compact rounded frosted glass pill badge (used in header, tab bar, chips, and status indicators).
 */
@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color = TunerColors.accent,
    cornerRadius: Dp = 14.dp,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 5.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val tier = LocalGlassTier.current
    val isOff = tier == GlassTier.OFF
    val shape = RoundedCornerShape(cornerRadius)

    val bgModifier = when {
        active -> if (isOff) {
            Modifier.background(tint.copy(alpha = 0.16f), shape)
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.08f)),
                ),
                shape,
            )
        }
        isOff -> Modifier.background(TunerColors.surfaceSolid, shape)
        else -> Modifier.background(
            Brush.verticalGradient(
                listOf(
                    TunerColors.glassTop.copy(alpha = 0.78f),
                    TunerColors.glassBottom.copy(alpha = 0.68f),
                ),
            ),
            shape,
        )
    }

    val borderBrush = if (isOff) {
        Brush.linearGradient(
            listOf(
                if (active) tint else TunerColors.line,
                if (active) tint else TunerColors.line,
            ),
        )
    } else {
        Brush.linearGradient(
            listOf(
                if (active) tint.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.22f),
                if (active) tint.copy(alpha = 0.45f) else TunerColors.line.copy(alpha = 0.55f),
            ),
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(bgModifier)
            .border(1.dp, borderBrush, shape)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Glossy translucent glass horizontal slider with neon active fill, default tick notch,
 * and luminous glass thumb ring (48dp touch height).
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    enabled: Boolean = true,
    isInteger: Boolean = false,
    accentColor: Color = TunerColors.accent,
) {
    val tier = LocalGlassTier.current
    val isOff = tier == GlassTier.OFF
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val defaultFraction = defaultValue?.let { ((it - range.start) / span).coerceIn(0f, 1f) }
    val latestOnChange by rememberUpdatedState(onValueChange)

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
                        latestOnChange(if (isInteger) raw.roundToInt().toFloat() else raw)
                    }
                }
                .pointerInput(enabled, range) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val nextFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val raw = range.start + nextFrac * span
                        latestOnChange(if (isInteger) raw.roundToInt().toFloat() else raw)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            ) {
                val trackY = size.height / 2f
                val trackH = 7.dp.toPx()
                val pad = 10.dp.toPx()
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
                val activeCol = if (enabled) accentColor else TunerColors.textMuted.copy(alpha = 0.45f)
                val thumbX = pad + usableW * fraction

                // Recessed glass track capsule
                drawRoundRect(
                    color = if (isOff) TunerColors.bg else Color(0xCC0A0D12),
                    topLeft = Offset(pad, trackY - trackH / 2f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                drawRoundRect(
                    color = if (isOff) TunerColors.line else Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(pad, trackY - trackH / 2f),
                    size = Size(usableW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Soft neon active glow behind fill
                if (!isOff && enabled && fraction > 0.01f) {
                    drawRoundRect(
                        color = activeCol.copy(alpha = 0.22f),
                        topLeft = Offset(pad - 1.dp.toPx(), trackY - trackH),
                        size = Size((usableW * fraction + 2.dp.toPx()).coerceAtLeast(trackH), trackH * 2f),
                        cornerRadius = CornerRadius(trackH, trackH),
                    )
                }

                // Active neon fill track
                if (fraction > 0.005f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(activeCol.copy(alpha = 0.72f), activeCol),
                            startX = pad,
                            endX = thumbX,
                        ),
                        topLeft = Offset(pad, trackY - trackH / 2f),
                        size = Size((usableW * fraction).coerceAtLeast(trackH), trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                    )
                }

                // Default notch tick
                if (defaultFraction != null) {
                    val dx = pad + usableW * defaultFraction
                    drawLine(
                        color = Color.White.copy(alpha = 0.75f),
                        start = Offset(dx, trackY - 9.dp.toPx()),
                        end = Offset(dx, trackY + 9.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // Luminous glass thumb ring
                val outerR = 10.dp.toPx()
                if (!isOff && enabled) {
                    drawCircle(
                        color = activeCol.copy(alpha = 0.24f),
                        radius = outerR + 4.dp.toPx(),
                        center = Offset(thumbX, trackY),
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF222C38),
                            Color(0xFF0C1016),
                        ),
                        center = Offset(thumbX - 2.dp.toPx(), trackY - 2.dp.toPx()),
                        radius = outerR * 1.4f,
                    ),
                    radius = outerR,
                    center = Offset(thumbX, trackY),
                )
                drawCircle(
                    color = activeCol,
                    radius = outerR,
                    center = Offset(thumbX, trackY),
                    style = Stroke(width = 2.dp.toPx()),
                )
                // Inner core dot
                drawCircle(
                    color = if (enabled) Color.White.copy(alpha = 0.9f) else TunerColors.textMuted,
                    radius = 3.dp.toPx(),
                    center = Offset(thumbX, trackY),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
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
 * Large 140dp premium Canvas rotary knob with 270° arc, outer tick marks, default notch,
 * neon active arc with subtle glow, glass center cap, and crisp mono readout.
 */
@Composable
fun LiquidGlassKnob(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    unit: String = "",
    stockText: String? = null,
    enabled: Boolean = true,
    hapticsEnabled: Boolean = true,
    accentColor: Color = TunerColors.accent,
    dialSize: Dp = 140.dp,
    contentDescriptionText: String = "Rotary dial",
) {
    val tier = LocalGlassTier.current
    val isOff = tier == GlassTier.OFF
    val haptics = LocalHapticFeedback.current
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val defaultFraction = defaultValue?.let { ((it - range.start) / span).coerceIn(0f, 1f) }
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinish by rememberUpdatedState(onValueChangeFinished)
    var dragAccumulator by remember { mutableFloatStateOf(value) }

    val startAngleDeg = 135f
    val sweepTotalDeg = 270f
    val activeCol = if (enabled) accentColor else TunerColors.graphGhost

    Box(
        modifier = modifier
            .size(dialSize)
            .semantics { contentDescription = contentDescriptionText }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val angle = (atan2((offset.y - cy).toDouble(), (offset.x - cx).toDouble()) * 180.0 / PI).toFloat()
                    var rel = angle - startAngleDeg
                    while (rel < 0f) rel += 360f
                    if (rel > sweepTotalDeg) {
                        rel = if (rel - sweepTotalDeg < (360f - sweepTotalDeg) / 2f) sweepTotalDeg else 0f
                    }
                    val nextFrac = (rel / sweepTotalDeg).coerceIn(0f, 1f)
                    val snapped = (range.start + nextFrac * span).roundToInt().toFloat().coerceIn(range.start, range.endInclusive)
                    if (snapped.roundToInt() != latestValue.roundToInt()) {
                        latestOnChange(snapped)
                        if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    latestOnFinish()
                }
            }
            .pointerInput(enabled, range) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { dragAccumulator = latestValue },
                    onDragEnd = { latestOnFinish() },
                    onDragCancel = { latestOnFinish() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val delta = (-dragAmount.y + dragAmount.x * 0.55f) / 145f * span
                        dragAccumulator = (dragAccumulator + delta).coerceIn(range.start, range.endInclusive)
                        val snapped = dragAccumulator.roundToInt().toFloat().coerceIn(range.start, range.endInclusive)
                        if (snapped.roundToInt() != latestValue.roundToInt()) {
                            latestOnChange(snapped)
                            if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val tickOuterR = maxR - 2.dp.toPx()
            val tickInnerR = maxR - 9.dp.toPx()
            val arcR = maxR - 17.dp.toPx()
            val capR = maxR - 30.dp.toPx()
            val arcTopLeft = Offset(center.x - arcR, center.y - arcR)
            val arcSize = Size(arcR * 2f, arcR * 2f)

            // 1. Outer tick marks (25 ticks across 270°)
            val tickCount = 24
            for (i in 0..tickCount) {
                val t = i.toFloat() / tickCount
                val deg = startAngleDeg + t * sweepTotalDeg
                val rad = deg * PI / 180.0
                val isMajor = i % 6 == 0
                val inActive = t <= fraction + 0.001f
                val inner = if (isMajor) tickInnerR - 2.dp.toPx() else tickInnerR + 1.5.dp.toPx()
                drawLine(
                    color = when {
                        inActive && enabled -> activeCol.copy(alpha = if (isMajor) 0.95f else 0.7f)
                        isMajor -> Color.White.copy(alpha = 0.28f)
                        else -> TunerColors.line.copy(alpha = 0.75f)
                    },
                    start = Offset(
                        center.x + (cos(rad) * inner).toFloat(),
                        center.y + (sin(rad) * inner).toFloat(),
                    ),
                    end = Offset(
                        center.x + (cos(rad) * tickOuterR).toFloat(),
                        center.y + (sin(rad) * tickOuterR).toFloat(),
                    ),
                    strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 2. Inactive 270° track arc
            drawArc(
                color = if (isOff) TunerColors.line else Color(0xFF1A222D),
                startAngle = startAngleDeg,
                sweepAngle = sweepTotalDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
            )

            // 3. Soft neon glow behind active arc
            val activeSweep = sweepTotalDeg * fraction
            if (!isOff && enabled && activeSweep > 1f) {
                drawArc(
                    color = activeCol.copy(alpha = 0.24f),
                    startAngle = startAngleDeg,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // 4. Active neon arc
            if (activeSweep > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            activeCol.copy(alpha = 0.65f),
                            activeCol,
                            activeCol,
                        ),
                        center = center,
                    ),
                    startAngle = startAngleDeg,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // 5. Default notch marker on the arc
            if (defaultFraction != null) {
                val deg = startAngleDeg + defaultFraction * sweepTotalDeg
                val rad = deg * PI / 180.0
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(
                        center.x + (cos(rad) * (arcR - 6.dp.toPx())).toFloat(),
                        center.y + (sin(rad) * (arcR - 6.dp.toPx())).toFloat(),
                    ),
                    end = Offset(
                        center.x + (cos(rad) * (arcR + 6.dp.toPx())).toFloat(),
                        center.y + (sin(rad) * (arcR + 6.dp.toPx())).toFloat(),
                    ),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // 6. Center glass cap
            drawCircle(
                brush = if (isOff) {
                    Brush.radialGradient(listOf(TunerColors.surfaceRaisedSolid, TunerColors.surfaceSolid), center = center, radius = capR)
                } else {
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF232F3E),
                            Color(0xFF10151D),
                            Color(0xFF090C11),
                        ),
                        center = Offset(center.x - capR * 0.25f, center.y - capR * 0.3f),
                        radius = capR * 1.4f,
                    )
                },
                radius = capR,
                center = center,
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isOff) 0.08f else 0.25f),
                        TunerColors.line.copy(alpha = 0.5f),
                        Color.Transparent,
                    ),
                    start = Offset(center.x - capR, center.y - capR),
                    end = Offset(center.x + capR, center.y + capR),
                ),
                radius = capR,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            // 7. Pointer thumb bead along arc
            val pRad = (startAngleDeg + activeSweep) * PI / 180.0
            val pPos = Offset(
                center.x + (cos(pRad) * arcR).toFloat(),
                center.y + (sin(pRad) * arcR).toFloat(),
            )
            drawCircle(color = TunerColors.bg, radius = 6.5.dp.toPx(), center = pPos)
            drawCircle(color = activeCol, radius = 5.dp.toPx(), center = pPos)
            drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 2.dp.toPx(), center = pPos)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MonoText(
                text = value.roundToInt().toString(),
                style = TunerType.value14.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                MonoText(
                    text = unit.uppercase(),
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = if (enabled) activeCol else TunerColors.textMuted,
                    maxLines = 1,
                )
            } else if (!stockText.isNullOrBlank()) {
                MonoText(
                    text = stockText,
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Collapsible frosted liquid glass accordion card used on SENSI for secondary sections.
 */
@Composable
fun LiquidGlassCollapsibleCard(
    title: String,
    badge: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    badgeColor: Color = TunerColors.accent,
    glow: Boolean = false,
    content: @Composable () -> Unit,
) {
    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = 0.dp,
        glow = glow,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.18f)),
                        onClick = onToggle,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    MonoText(
                        text = if (expanded) "▾" else "▸",
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = title.uppercase(),
                        style = TunerType.label11.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.06.sp),
                        color = TunerColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LiquidGlassPill(
                    active = badgeColor == TunerColors.accent,
                    tint = badgeColor,
                    horizontalPadding = 8.dp,
                    verticalPadding = 3.dp,
                ) {
                    MonoText(
                        text = badge,
                        style = TunerType.monoSmall.copy(fontSize = 10.sp),
                        color = badgeColor,
                        maxLines = 1,
                    )
                }
            }
            if (expanded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * Ambient atmospheric dark background with faint teal/neon radial depths + subtle dot grid.
 * Pure solid #07080A when [GlassTier.OFF] (LOW RAM MODE).
 */
@Composable
fun Modifier.liquidGlassBackdrop(): Modifier {
    val tier = LocalGlassTier.current
    if (tier == GlassTier.OFF) {
        return this.background(TunerColors.bg)
    }
    return this.drawBehind {
        drawRect(color = TunerColors.bg)
        // Soft top-right neon emerald atmospheric depth
        val r1 = size.width * 0.95f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    TunerColors.accent.copy(alpha = 0.085f),
                    TunerColors.accent.copy(alpha = 0.02f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.88f, size.height * 0.08f),
                radius = r1.coerceAtLeast(1f),
            ),
            center = Offset(size.width * 0.88f, size.height * 0.08f),
            radius = r1.coerceAtLeast(1f),
        )
        // Soft mid-left cool cyan-slate glass refraction orb
        val r2 = size.width * 1.05f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF1A4B63).copy(alpha = 0.16f),
                    Color(0xFF102A3A).copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.10f, size.height * 0.45f),
                radius = r2.coerceAtLeast(1f),
            ),
            center = Offset(size.width * 0.10f, size.height * 0.45f),
            radius = r2.coerceAtLeast(1f),
        )
        // Subtle lower-right emerald anchor
        val r3 = size.width * 0.85f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    TunerColors.accent.copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.82f, size.height * 0.86f),
                radius = r3.coerceAtLeast(1f),
            ),
            center = Offset(size.width * 0.82f, size.height * 0.86f),
            radius = r3.coerceAtLeast(1f),
        )
        // Subtle static dot-grid for Liquid-in-Glass dark matte aesthetic
        val step = 28.dp.toPx()
        val dotRadius = 0.9.dp.toPx()
        val dotColor = Color.White.copy(alpha = if (tier == GlassTier.FULL) 0.042f else 0.028f)
        var y = step * 0.5f
        while (y < size.height) {
            var x = step * 0.5f
            while (x < size.width) {
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}
