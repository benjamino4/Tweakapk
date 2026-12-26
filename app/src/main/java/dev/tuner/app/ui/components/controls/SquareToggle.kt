package dev.tuner.app.ui.components.controls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tuner.app.ui.components.TunerToggle

/**
 * Rectangular 28x14dp instrument toggle with sliding square (48dp touch target).
 */
@Composable
fun SquareToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String = "Toggle",
) {
    TunerToggle(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        contentDescriptionText = contentDescriptionText,
    )
}
