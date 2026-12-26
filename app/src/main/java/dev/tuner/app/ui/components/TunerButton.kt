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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

/**
 * Flat hairline instrument button (no pills, no shadows, 48dp minimum touch target).
 */
@Composable
fun TunerButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val shape = RoundedCornerShape(2.dp)
    val bgColor = when {
        !enabled -> TunerColors.surface
        accent -> TunerColors.accent
        else -> TunerColors.surfaceRaised
    }
    val borderColor = when {
        !enabled -> TunerColors.line.copy(alpha = 0.6f)
        accent -> TunerColors.accent
        else -> TunerColors.line
    }
    val textColor: Color = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.6f)
        accent -> TunerColors.bg
        else -> TunerColors.textPrimary
    }

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(
                    color = if (accent) TunerColors.bg.copy(alpha = 0.25f) else TunerColors.accent.copy(alpha = 0.2f),
                ),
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
