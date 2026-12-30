package dev.tuner.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import dev.tuner.app.ui.theme.tunerDotGridBackground
import kotlinx.coroutines.delay

/**
 * Unique "Liquid Glass Hacker" splash screen (~2.0s on cold start, short fade on warm resume).
 * Skippable on tap. Respects LOW RAM MODE with a static, zero-animation fallback.
 */
@Composable
fun SplashScreen(
    shizukuOnline: Boolean,
    warmResumeOnly: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lowRam = LocalLowRamMode.current
    val progress = remember { Animatable(if (lowRam || warmResumeOnly) 1f else 0f) }
    var visibleLineCount by remember { mutableIntStateOf(if (lowRam || warmResumeOnly) 4 else 1) }

    val statusLines = remember {
        listOf(
            "$ init tuner...",
            "$ probing shizuku...",
            "$ loading profiles...",
            "> ready",
        )
    }
    val nodes = remember {
        listOf("TOUCH SHAPE", "SYSTEM TUNE", "GAME BOOST")
    }

    LaunchedEffect(warmResumeOnly, lowRam) {
        if (lowRam) {
            delay(350L)
            onFinished()
            return@LaunchedEffect
        }
        if (warmResumeOnly) {
            delay(280L)
            onFinished()
            return@LaunchedEffect
        }
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1950, easing = LinearEasing),
        )
        delay(120L)
        onFinished()
    }

    LaunchedEffect(warmResumeOnly, lowRam) {
        if (lowRam || warmResumeOnly) return@LaunchedEffect
        delay(380L); visibleLineCount = 2
        delay(480L); visibleLineCount = 3
        delay(560L); visibleLineCount = 4
    }

    val p = progress.value
    val activeNodeIdx = when {
        p < 0.34f -> 0
        p < 0.67f -> 1
        else -> 2
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .tunerDotGridBackground()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished,
            )
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .testTag("splash_screen"),
    ) {
        // Top live Shizuku status badge + version tag
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "TUNER v6",
                style = TunerType.label11.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.14.sp,
                ),
                color = TunerColors.accent,
            )
            LiquidGlassPill(
                active = shizukuOnline,
                tint = if (shizukuOnline) TunerColors.accent else TunerColors.warn,
                horizontalPadding = 10.dp,
                verticalPadding = 5.dp,
                modifier = Modifier.testTag("splash_shizuku_badge"),
            ) {
                MonoText(
                    text = if (shizukuOnline) "SHIZUKU ●" else "SHIZUKU ○",
                    style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (shizukuOnline) TunerColors.accent else TunerColors.warn,
                )
            }
        }

        // Centered Liquid Glass Core + S-curve canvas + pulsing nodes + terminal lines
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 360.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val coreShape = RoundedCornerShape(24.dp)
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .background(
                        brush = if (lowRam) {
                            Brush.linearGradient(listOf(TunerColors.surfaceSolid, TunerColors.surfaceSolid))
                        } else {
                            Brush.linearGradient(
                                listOf(
                                    Color(0xD812161C),
                                    Color(0xB80A0D12),
                                ),
                            )
                        },
                        shape = coreShape,
                    )
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                TunerColors.accent.copy(alpha = 0.90f),
                                Color(0xFF2A3340),
                                TunerColors.accent.copy(alpha = 0.35f),
                            ),
                        ),
                        shape = coreShape,
                    )
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Low-CPU S-curve drag path trace (Path + moving dot, no blur/shader)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("splash_curve_canvas"),
                ) {
                    val w = size.width
                    val h = size.height
                    val gridColor = Color(0xFF1F2732)
                    val steps = 4
                    for (i in 0..steps) {
                        val x = w * i / steps
                        val y = h * i / steps
                        drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    }

                    // Diagonal reference
                    drawLine(
                        color = gridColor.copy(alpha = 0.9f),
                        start = Offset(0f, h),
                        end = Offset(w, 0f),
                        strokeWidth = 1.2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
                    )

                    fun sCurveY(t: Float): Float {
                        // Smooth S-curve normalized (0,0) -> (1,1)
                        val clamped = t.coerceIn(0f, 1f)
                        val yNorm = clamped * clamped * (3f - 2f * clamped)
                        return h - (yNorm * h)
                    }

                    val maxT = if (lowRam || warmResumeOnly) 1f else p.coerceIn(0.05f, 1f)
                    val path = Path()
                    val segments = 36
                    for (i in 0..segments) {
                        val frac = i / segments.toFloat()
                        val t = frac * maxT
                        val px = t * w
                        val py = sCurveY(t)
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }

                    // Subtle outer stroke halo (no blur)
                    drawPath(
                        path = path,
                        color = TunerColors.accent.copy(alpha = 0.25f),
                        style = Stroke(width = 7f, cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = path,
                        color = TunerColors.accent,
                        style = Stroke(width = 2.8f, cap = StrokeCap.Round),
                    )

                    val dotX = maxT * w
                    val dotY = sCurveY(maxT)
                    drawCircle(
                        color = TunerColors.accent.copy(alpha = 0.28f),
                        radius = 11f,
                        center = Offset(dotX, dotY),
                    )
                    drawCircle(
                        color = TunerColors.accent,
                        radius = 5f,
                        center = Offset(dotX, dotY),
                    )
                }
            }

            // Pulsing node chain: [ TOUCH SHAPE ] → [ SYSTEM TUNE ] → [ GAME BOOST ]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                nodes.forEachIndexed { idx, label ->
                    val isLit = idx <= activeNodeIdx || lowRam || warmResumeOnly
                    val isCurrent = idx == activeNodeIdx && !lowRam && !warmResumeOnly
                    Box(
                        modifier = Modifier
                            .background(
                                if (isCurrent) TunerColors.accent.copy(alpha = 0.16f)
                                else Color(0xCC12161C),
                                RoundedCornerShape(8.dp),
                            )
                            .border(
                                1.dp,
                                if (isLit) TunerColors.accent.copy(alpha = if (isCurrent) 0.9f else 0.45f)
                                else TunerColors.line,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        MonoText(
                            text = label,
                            style = TunerType.monoSmall.copy(
                                fontSize = 8.5.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isLit) TunerColors.accent else TunerColors.textMuted,
                            maxLines = 1,
                        )
                    }
                    if (idx < nodes.lastIndex) {
                        MonoText(
                            text = " → ",
                            style = TunerType.monoSmall,
                            color = if (idx < activeNodeIdx) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                }
            }

            // Terminal status lines
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xD812161C), RoundedCornerShape(14.dp))
                    .border(
                        width = 1.dp,
                        color = Color(0xFF2A3340),
                        shape = RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                statusLines.forEachIndexed { idx, line ->
                    val shown = idx < visibleLineCount
                    MonoText(
                        text = line,
                        style = TunerType.monoSmall.copy(
                            fontWeight = if (idx == 3) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (idx == 3) TunerColors.accent else TunerColors.textPrimary,
                        modifier = Modifier.alpha(if (shown) 1f else 0.14f),
                    )
                }
            }

            // Thin horizontal neon progress bar
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0xFF1A2029), RoundedCornerShape(50)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(p.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(TunerColors.accent, RoundedCornerShape(50)),
                    )
                }
                MonoText(
                    text = if (lowRam) "LOW RAM MODE · tap to skip" else "tap anywhere to skip",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            }
        }
    }
}
