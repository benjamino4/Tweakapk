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
import dev.tuner.app.ui.components.TunerSegmented
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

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
    tier: KeyTier? = null,
    reason: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TunerSegmented(
            options = options,
            selected = selected,
            onSelect = onSelect,
            enabled = enabled,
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
