package dev.tuner.app.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.theme.TunerColors

/**
 * Delegates directly to [LiquidGlassCard] with 16dp rounded corners and 12dp inner padding
 * so every screen and dialog receives frosted glass styling (solid in LOW RAM MODE).
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    backgroundColor: Color = TunerColors.surface,
    borderColor: Color = TunerColors.line,
    cornerRadius: Dp = 16.dp,
    contentPadding: Dp = 12.dp,
    glow: Boolean = false,
    glowColor: Color = TunerColors.accent,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassCard(
        modifier = modifier,
        cornerRadius = cornerRadius,
        contentPadding = contentPadding,
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        glow = glow,
        glowColor = glowColor,
        content = content,
    )
}
