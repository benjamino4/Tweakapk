package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

/**
 * Rectangular frosted-glass hacker button: 1px neon border when active/accent,
 * muted glass border when neutral/off. Zero pills, zero elevation, 48dp min touch target.
 */
@Composable
fun TunerButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val lowRam = LocalLowRamMode.current
    val shape = RoundedCornerShape(2.dp)

    val borderColor = when {
        !enabled -> TunerColors.line.copy(alpha = 0.45f)
        accent -> TunerColors.accent
        else -> TunerColors.line
    }
    val textColor: Color = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.55f)
        accent -> TunerColors.accent
        else -> TunerColors.textPrimary
    }

    val bgModifier = when {
        !enabled -> Modifier.background(if (lowRam) TunerColors.surfaceSolid else TunerColors.bg.copy(alpha = 0.55f))
        accent -> if (lowRam) {
            Modifier.background(TunerColors.accent.copy(alpha = 0.14f))
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        TunerColors.accent.copy(alpha = 0.18f),
                        TunerColors.accent.copy(alpha = 0.08f),
                    ),
                ),
            )
        }
        else -> if (lowRam) {
            Modifier.background(TunerColors.surfaceRaisedSolid)
        } else {
            Modifier.background(
                Brush.verticalGradient(
                    listOf(
                        TunerColors.surfaceRaised,
                        TunerColors.surfaceBottom,
                    ),
                ),
            )
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .then(bgModifier)
            .border(1.dp, borderColor, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.22f)),
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(
            text = label.uppercase(),
            style = TunerType.label11,
            color = textColor,
            maxLines = 1,
        )
    }
}
