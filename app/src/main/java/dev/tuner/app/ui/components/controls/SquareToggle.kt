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
import dev.tuner.app.ui.components.TunerToggle
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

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
    tier: KeyTier? = null,
    reason: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TunerToggle(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                contentDescriptionText = contentDescriptionText,
            )
            if (tier != null) TierChip(tier = tier)
        }
        if (!enabled && !reason.isNullOrBlank()) {
            MonoText(text = reason, style = TunerType.monoSmall, color = TunerColors.textMuted)
        }
    }
}
