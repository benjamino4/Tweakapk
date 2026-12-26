package dev.tuner.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

private val TunerDarkColorScheme = darkColorScheme(
    primary = TunerColors.accent,
    onPrimary = TunerColors.bg,
    primaryContainer = TunerColors.surfaceRaised,
    onPrimaryContainer = TunerColors.accent,
    secondary = TunerColors.textPrimary,
    onSecondary = TunerColors.bg,
    secondaryContainer = TunerColors.surfaceRaised,
    onSecondaryContainer = TunerColors.textPrimary,
    tertiary = TunerColors.warn,
    onTertiary = TunerColors.bg,
    background = TunerColors.bg,
    onBackground = TunerColors.textPrimary,
    surface = TunerColors.surface,
    onSurface = TunerColors.textPrimary,
    surfaceVariant = TunerColors.surfaceRaised,
    onSurfaceVariant = TunerColors.textMuted,
    surfaceContainerLowest = TunerColors.bg,
    surfaceContainerLow = TunerColors.surface,
    surfaceContainer = TunerColors.surface,
    surfaceContainerHigh = TunerColors.surfaceRaised,
    surfaceContainerHighest = TunerColors.surfaceRaised,
    outline = TunerColors.line,
    outlineVariant = TunerColors.line,
    error = TunerColors.danger,
    onError = TunerColors.bg,
    surfaceTint = TunerColors.bg,
)

private val TunerShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(4.dp),
    extraLarge = RoundedCornerShape(4.dp),
)

@Composable
fun TunerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TunerDarkColorScheme,
        typography = TunerMaterialTypography,
        shapes = TunerShapes,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides TunerColors.textPrimary,
            LocalTextStyle provides TunerType.value13,
            content = content,
        )
    }
}
