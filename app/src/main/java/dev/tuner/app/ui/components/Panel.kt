package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors

/**
 * Lightweight liquid glass panel:
 * - In normal mode: translucent layered gradient (#161B22 -> #0E1116) with 1px specular
 *   refraction border (#2A3340 top-left -> #10141A bottom-right). Optional cheap radial inner glow.
 * - In LOW RAM MODE: pure solid dark panel (#12161C) with flat hairline border.
 * Zero GPU blur / RenderEffect overhead.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    backgroundColor: Color = TunerColors.surface,
    borderColor: Color = TunerColors.line,
    cornerRadius: Dp = 2.dp,
    contentPadding: Dp = 12.dp,
    glow: Boolean = false,
    glowColor: Color = TunerColors.accent,
    content: @Composable BoxScope.() -> Unit,
) {
    val lowRam = LocalLowRamMode.current
    val shape = RoundedCornerShape(cornerRadius)

    val isDefaultSurface = backgroundColor == TunerColors.surface || backgroundColor == TunerColors.surfaceSolid
    val isDefaultBorder = borderColor == TunerColors.line

    val bgModifier = if (lowRam || !isDefaultSurface) {
        val solidBg = if (lowRam && isDefaultSurface) TunerColors.surfaceSolid else backgroundColor
        Modifier.background(solidBg)
    } else {
        Modifier.background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    TunerColors.surfaceRaised,
                    TunerColors.surfaceBottom,
                ),
            ),
        )
    }

    val glowModifier = if (!lowRam && glow) {
        Modifier.drawBehind {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = 0.09f), Color.Transparent),
                    center = Offset(size.width * 0.15f, 0f),
                    radius = (size.width * 0.7f).coerceAtLeast(1f),
                ),
                center = Offset(size.width * 0.15f, 0f),
                radius = (size.width * 0.7f).coerceAtLeast(1f),
            )
        }
    } else {
        Modifier
    }

    val borderModifier = if (lowRam || !isDefaultBorder) {
        Modifier.border(width = 1.dp, color = borderColor, shape = shape)
    } else {
        Modifier.border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    TunerColors.line,
                    TunerColors.line.copy(alpha = 0.45f),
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
            .then(glowModifier)
            .then(borderModifier)
            .padding(contentPadding),
        content = content,
    )
}
