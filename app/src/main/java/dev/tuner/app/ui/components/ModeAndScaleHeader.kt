package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.curve.IosSensiScaleMapper
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.glass.LiquidGlassSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Compact persisted toggle between SIMPLE MODE (default ON) and ADVANCED MODE.
 * Switching modes never discards user values.
 */
@Composable
fun SimpleAdvancedModeToggle(
    simpleMode: Boolean,
    onSelectSimpleMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mode_toggle_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ModeOptionChip(
            label = "SIMPLE MODE",
            selected = simpleMode,
            onClick = { onSelectSimpleMode(true) },
            modifier = Modifier
                .weight(1f)
                .testTag("mode_toggle_simple"),
        )
        ModeOptionChip(
            label = "ADVANCED MODE",
            selected = !simpleMode,
            onClick = { onSelectSimpleMode(false) },
            modifier = Modifier
                .weight(1f)
                .testTag("mode_toggle_advanced"),
        )
    }
}

@Composable
private fun ModeOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(
                if (selected) TunerColors.accent.copy(alpha = 0.16f) else TunerColors.surface.copy(alpha = 0.72f),
                shape,
            )
            .border(
                1.dp,
                if (selected) TunerColors.accent else TunerColors.line,
                shape,
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = label,
            style = TunerType.label11.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) TunerColors.accent else TunerColors.textMuted,
            maxLines = 1,
        )
    }
}

/**
 * Beginner-friendly single iOS Sensi Scale (0..100) slider card that maps to pointer speed,
 * X/Y gain, smoothness, and sample count while keeping Android DPI at device default.
 */
@Composable
fun IosSensiScaleCard(
    scale: Int,
    onScaleChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val mapped = IosSensiScaleMapper.map(scale)
    LiquidGlassCard(
        cornerRadius = 16.dp,
        contentPadding = 12.dp,
        borderColor = TunerColors.accent.copy(alpha = 0.55f),
        glow = true,
        modifier = modifier
            .fillMaxWidth()
            .testTag("ios_sensi_scale_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = "iOS SENSI SCALE",
                    style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                    color = TunerColors.textPrimary,
                )
                LiquidGlassPill(
                    active = true,
                    tint = TunerColors.accent,
                    horizontalPadding = 10.dp,
                    verticalPadding = 3.dp,
                ) {
                    MonoText(
                        text = "$scale / 100",
                        style = TunerType.value13.copy(fontWeight = FontWeight.Bold),
                        color = TunerColors.accent,
                    )
                }
            }
            LiquidGlassSlider(
                value = scale.toFloat(),
                range = 0f..100f,
                defaultValue = 65f,
                isInteger = true,
                onValueChange = { onScaleChange(it.roundToInt()) },
                modifier = Modifier.testTag("ios_sensi_scale_slider"),
            )
            MonoText(
                text = mapped.formatRawEquivalent(),
                style = TunerType.monoSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                color = TunerColors.accent,
                modifier = Modifier.testTag("ios_sensi_scale_readout"),
            )
            MonoText(
                text = "One slider tunes aim speed, drag pull, and smoothness while keeping Android DPI at default so UI stays sharp.",
                style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                color = TunerColors.textMuted,
            )
        }
    }
}
