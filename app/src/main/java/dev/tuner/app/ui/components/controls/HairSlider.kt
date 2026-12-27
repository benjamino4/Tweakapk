package dev.tuner.app.ui.components.controls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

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
    tier: KeyTier? = null,
    reason: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TunerSlider(
            value = value,
            range = range,
            onValueChange = onValueChange,
            defaultValue = defaultValue,
            enabled = enabled,
            isInteger = isInteger,
        )
        if (tier != null || (!enabled && !reason.isNullOrBlank())) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tier != null) TierChip(tier = tier)
                if (!enabled && !reason.isNullOrBlank()) {
                    MonoText(text = reason, style = TunerType.monoSmall, color = TunerColors.textMuted)
                }
            }
        }
    }
}
