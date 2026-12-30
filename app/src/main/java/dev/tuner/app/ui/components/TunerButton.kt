package dev.tuner.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.glass.LiquidGlassButton

/**
 * Delegates directly to [LiquidGlassButton] (rounded glass button, >=48dp touch target).
 */
@Composable
fun TunerButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    filledAccent: Boolean = false,
    danger: Boolean = false,
    minHeight: Dp = 48.dp,
) {
    LiquidGlassButton(
        label = label,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        accent = accent,
        filledAccent = filledAccent,
        danger = danger,
        cornerRadius = 12.dp,
        minHeight = minHeight,
    )
}
