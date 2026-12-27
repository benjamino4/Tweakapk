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
import dev.tuner.app.ui.components.TunerStepper
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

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
    tier: KeyTier? = null,
    reason: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TunerStepper(
                valueText = valueText,
                onDecrement = onDecrement,
                onIncrement = onIncrement,
                enabled = enabled,
            )
            if (tier != null) TierChip(tier = tier)
        }
        if (!enabled && !reason.isNullOrBlank()) {
            MonoText(text = reason, style = TunerType.monoSmall, color = TunerColors.textMuted)
        }
    }
}
