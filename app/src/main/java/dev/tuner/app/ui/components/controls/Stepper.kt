package dev.tuner.app.ui.components.controls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tuner.app.ui.components.TunerStepper

/**
 * Hairline "- [value] +" stepper box with 48dp touch targets.
 */
@Composable
fun Stepper(
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TunerStepper(
        valueText = valueText,
        onDecrement = onDecrement,
        onIncrement = onIncrement,
        modifier = modifier,
        enabled = enabled,
    )
}
