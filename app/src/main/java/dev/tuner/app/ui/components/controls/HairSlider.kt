package dev.tuner.app.ui.components.controls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tuner.app.ui.components.TunerSlider

/**
 * Hairline horizontal slider control (2dp track, square thumb, default notch, safe-range tint).
 */
@Composable
fun HairSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    enabled: Boolean = true,
    isInteger: Boolean = false,
) {
    TunerSlider(
        value = value,
        range = range,
        onValueChange = onValueChange,
        modifier = modifier,
        defaultValue = defaultValue,
        enabled = enabled,
        isInteger = isInteger,
    )
}
