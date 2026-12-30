package dev.tuner.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.ui.glass.LiquidGlassCollapsibleCard
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

/**
 * Collapsible plain-English guide card explaining how a tab's settings work in Free Fire.
 * Remembers expanded/collapsed state via rememberSaveable.
 */
@Composable
fun HowItWorksCard(
    title: String = "HOW IT WORKS",
    badge: String = "GUIDE",
    bullets: List<String>,
    testTag: String = "how_it_works_card",
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(testTag) { mutableStateOf(false) }
    LiquidGlassCollapsibleCard(
        title = title,
        badge = badge,
        badgeColor = TunerColors.accent,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        modifier = modifier.testTag(testTag),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            bullets.forEach { line ->
                MonoText(
                    text = "• $line",
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.textPrimary.copy(alpha = 0.88f),
                )
            }
        }
    }
}
