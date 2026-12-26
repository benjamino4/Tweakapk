package dev.tuner.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Bundled JetBrains Mono font family (installed locally into res/font via font-util).
 */
val JetBrainsMono = FontFamily(
    Font(resId = R.font.jetbrains_mono, weight = FontWeight.Normal),
    Font(resId = R.font.jetbrains_mono, weight = FontWeight.Medium),
    Font(resId = R.font.jetbrains_mono, weight = FontWeight.Bold),
)

/**
 * Core TUNER typography tokens with tabular numerals ("tnum").
 */
object TunerType {
    val label11 = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.12.em,
        color = TunerColors.textMuted,
        fontFeatureSettings = "tnum",
    )

    val value13 = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.01.em,
        color = TunerColors.textPrimary,
        fontFeatureSettings = "tnum",
    )

    val value14 = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.04.em,
        color = TunerColors.textPrimary,
        fontFeatureSettings = "tnum",
    )

    val monoSmall = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.06.em,
        color = TunerColors.textMuted,
        fontFeatureSettings = "tnum",
    )
}

/**
 * Material3 Typography fallback mapped exclusively to JetBrains Mono so Roboto never appears.
 */
val TunerMaterialTypography = Typography(
    displayLarge = TunerType.value14,
    displayMedium = TunerType.value14,
    displaySmall = TunerType.value14,
    headlineLarge = TunerType.value14,
    headlineMedium = TunerType.value14,
    headlineSmall = TunerType.value14,
    titleLarge = TunerType.value14,
    titleMedium = TunerType.value14,
    titleSmall = TunerType.value13,
    bodyLarge = TunerType.value13,
    bodyMedium = TunerType.value13,
    bodySmall = TunerType.monoSmall,
    labelLarge = TunerType.value13,
    labelMedium = TunerType.label11,
    labelSmall = TunerType.monoSmall,
)
