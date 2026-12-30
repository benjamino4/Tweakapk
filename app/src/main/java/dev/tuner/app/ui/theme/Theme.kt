package dev.tuner.app.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.glass.GlassTier
import dev.tuner.app.ui.glass.LiquidGlassTheme
import dev.tuner.app.ui.glass.liquidGlassBackdrop

/**
 * When true (LOW RAM MODE), disables translucent glass gradients, radial glows,
 * dot-grid shader overlay, and pulsing animations across the UI.
 */
val LocalLowRamMode = compositionLocalOf { false }

private val TunerDarkColorScheme = darkColorScheme(
    primary = TunerColors.accent,
    onPrimary = TunerColors.bg,
    primaryContainer = TunerColors.surfaceRaisedSolid,
    onPrimaryContainer = TunerColors.accent,
    secondary = TunerColors.textPrimary,
    onSecondary = TunerColors.bg,
    secondaryContainer = TunerColors.surfaceRaisedSolid,
    onSecondaryContainer = TunerColors.textPrimary,
    tertiary = TunerColors.warn,
    onTertiary = TunerColors.bg,
    background = TunerColors.bg,
    onBackground = TunerColors.textPrimary,
    surface = TunerColors.surfaceSolid,
    onSurface = TunerColors.textPrimary,
    surfaceVariant = TunerColors.surfaceRaisedSolid,
    onSurfaceVariant = TunerColors.textMuted,
    surfaceContainerLowest = TunerColors.bg,
    surfaceContainerLow = TunerColors.surfaceSolid,
    surfaceContainer = TunerColors.surfaceSolid,
    surfaceContainerHigh = TunerColors.surfaceRaisedSolid,
    surfaceContainerHighest = TunerColors.surfaceRaisedSolid,
    outline = TunerColors.line,
    outlineVariant = TunerColors.lineDark,
    error = TunerColors.danger,
    onError = TunerColors.bg,
    surfaceTint = TunerColors.bg,
)

private val TunerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun TunerTheme(
    lowRamMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tier = if (lowRamMode) GlassTier.OFF else GlassTier.AUTO
    MaterialTheme(
        colorScheme = TunerDarkColorScheme,
        typography = TunerMaterialTypography,
        shapes = TunerShapes,
    ) {
        LiquidGlassTheme(tier = tier) {
            CompositionLocalProvider(
                LocalContentColor provides TunerColors.textPrimary,
                LocalTextStyle provides TunerType.value13,
                LocalLowRamMode provides lowRamMode,
                content = content,
            )
        }
    }
}

/**
 * Ambient atmospheric liquid glass backdrop + ultra-light static dot-grid tile.
 * Draws pure solid #07080A when LOW RAM MODE is active.
 */
@Composable
fun Modifier.tunerDotGridBackground(): Modifier {
    val lowRam = LocalLowRamMode.current
    if (lowRam) return this.liquidGlassBackdrop()

    val paint = remember {
        val tileSize = 24
        val bmp = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, 0x0CFFFFFF)
        bmp.setPixel(1, 0, 0x05FFFFFF)
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        Paint().apply {
            this.shader = shader
            isAntiAlias = false
        }
    }

    return this
        .liquidGlassBackdrop()
        .drawBehind {
            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
}
