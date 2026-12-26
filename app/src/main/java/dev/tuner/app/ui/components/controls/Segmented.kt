package dev.tuner.app.ui.components.controls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tuner.app.ui.components.TunerSegmented

/**
 * Hairline segmented selector; active segment displays a 2dp accent underline.
 */
@Composable
fun Segmented(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TunerSegmented(
        options = options,
        selected = selected,
        onSelect = onSelect,
        modifier = modifier,
        enabled = enabled,
    )
}
