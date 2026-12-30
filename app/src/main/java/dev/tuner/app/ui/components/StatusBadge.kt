package dev.tuner.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

@Composable
fun StatusBadge(
    text: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    onColor: Color = TunerColors.accent,
    pulse: Boolean = false,
) {
    val lowRam = LocalLowRamMode.current
    val dotColor by animateColorAsState(
        targetValue = if (on) onColor else TunerColors.textMuted,
        animationSpec = tween(durationMillis = if (lowRam) 0 else 120, easing = LinearEasing),
        label = "status_badge_dot",
    )
    val borderColor by animateColorAsState(
        targetValue = if (on) onColor.copy(alpha = 0.7f) else TunerColors.line,
        animationSpec = tween(durationMillis = if (lowRam) 0 else 120, easing = LinearEasing),
        label = "status_badge_border",
    )
    val textColor by animateColorAsState(
        targetValue = if (on) TunerColors.textPrimary else TunerColors.textMuted,
        animationSpec = tween(durationMillis = if (lowRam) 0 else 120, easing = LinearEasing),
        label = "status_badge_text",
    )

    val dotAlpha = if (on && pulse && !lowRam) {
        val transition = rememberInfiniteTransition(label = "adb_dot_pulse")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "adb_dot_alpha",
        ).value
    } else {
        1f
    }

    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .background(if (lowRam) TunerColors.surfaceSolid else TunerColors.glassTop.copy(alpha = 0.78f), shape)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics {
                contentDescription = "$text ${if (on) "active" else "inactive"}"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        MonoText(
            text = text.uppercase(),
            style = TunerType.monoSmall,
            color = textColor,
            maxLines = 1,
        )
        Canvas(modifier = Modifier.size(7.dp)) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            if (on) {
                drawCircle(color = dotColor.copy(alpha = 0.25f * dotAlpha), radius = r, center = center)
                drawCircle(color = dotColor.copy(alpha = dotAlpha), radius = r * 0.72f, center = center)
            } else {
                drawCircle(
                    color = dotColor,
                    radius = r * 0.68f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
    }
}
