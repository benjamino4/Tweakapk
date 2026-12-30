package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.thermal.ThermalLevel
import dev.tuner.app.core.thermal.ThermalSnapshot
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

/**
 * Slim warning strip shown on SENSI and BOOST when device temperature reaches WARN or HOT.
 */
@Composable
fun ThermalBanner(
    snapshot: ThermalSnapshot,
    modifier: Modifier = Modifier,
) {
    val text = snapshot.bannerText ?: return
    val isHot = snapshot.level == ThermalLevel.HOT
    val tint = if (isHot) TunerColors.danger else TunerColors.warn

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .border(1.dp, tint.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("thermal_warning_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MonoText(
            text = "⚠ $text",
            style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MonoText(
            text = if (snapshot.autoCooldownEnabled) "COOL:AUTO" else "WARN",
            style = TunerType.monoSmall,
            color = tint,
        )
    }
}
