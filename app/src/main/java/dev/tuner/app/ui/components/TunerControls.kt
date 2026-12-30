package dev.tuner.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.glass.LiquidGlassSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Compact 1dp bordered tier badge displayed on every key/setting row.
 */
@Composable
fun TierChip(
    tier: KeyTier,
    modifier: Modifier = Modifier,
) {
    val color = when (tier) {
        KeyTier.REAL -> TunerColors.accent
        KeyTier.EXPERIMENTAL -> TunerColors.warn
        KeyTier.SCRIPTED -> TunerColors.textPrimary
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.12f), shape)
            .border(1.dp, color.copy(alpha = 0.55f), shape)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = when (tier) {
                KeyTier.REAL -> "REAL"
                KeyTier.EXPERIMENTAL -> "EXP"
                KeyTier.SCRIPTED -> "SCR"
            },
            style = TunerType.monoSmall.copy(fontSize = 9.sp, letterSpacing = 0.06.sp),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * Custom 28x14dp rectangular instrument switch with sliding square indicator.
 * Outer touch target preserves 48dp accessibility minimum.
 */
@Composable
fun TunerToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescriptionText: String = "Toggle switch",
) {
    val slide by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "tuner_toggle_slide",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> TunerColors.line.copy(alpha = 0.45f)
            checked -> TunerColors.accent
            else -> TunerColors.line
        },
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "tuner_toggle_border",
    )
    val thumbColor = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.45f)
        checked -> TunerColors.accent
        else -> TunerColors.textMuted
    }

    Box(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f), bounded = false, radius = 24.dp),
                onClick = { onCheckedChange(!checked) },
            )
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(width = 28.dp, height = 14.dp)) {
            val strokePx = 1.dp.toPx()
            drawRect(color = TunerColors.bg, size = size)
            drawRect(
                color = borderColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(size.width - strokePx, size.height - strokePx),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx),
            )
            val pad = 2.dp.toPx()
            val thumbSize = size.height - pad * 2f
            val travel = size.width - pad * 2f - thumbSize
            drawRect(
                color = thumbColor,
                topLeft = Offset(pad + travel * slide, pad),
                size = Size(thumbSize, thumbSize),
            )
        }
    }
}

/**
 * Delegates to [LiquidGlassSlider] for glossy rounded glass track and luminous thumb ring.
 */
@Composable
fun TunerSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    defaultValue: Float? = null,
    enabled: Boolean = true,
    isInteger: Boolean = false,
) {
    LiquidGlassSlider(
        value = value,
        range = range,
        onValueChange = onValueChange,
        modifier = modifier,
        defaultValue = defaultValue,
        enabled = enabled,
        isInteger = isInteger,
    )
}

/**
 * Custom "− [value] +" hairline stepper with 48dp touch targets.
 */
@Composable
fun TunerStepper(
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TunerColors.line, shape)
            .background(TunerColors.bg.copy(alpha = 0.65f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onDecrement,
                )
                .semantics { contentDescription = "Decrement value" },
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = "−",
                style = TunerType.value14,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
            )
        }
        HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = valueText,
                style = TunerType.value14,
                color = if (enabled) TunerColors.accent else TunerColors.textMuted,
            )
        }
        HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onIncrement,
                )
                .semantics { contentDescription = "Increment value" },
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = "+",
                style = TunerType.value14,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
            )
        }
    }
}

/**
 * Hairline segmented selector; active segment receives a 2dp accent underline.
 */
@Composable
fun TunerSegmented(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TunerColors.line, shape)
            .background(TunerColors.bg.copy(alpha = 0.55f), shape),
    ) {
        options.forEachIndexed { idx, opt ->
            val isActive = opt == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .background(if (isActive) TunerColors.surfaceRaised else Color.Transparent)
                    .clickable(
                        enabled = enabled,
                        role = Role.RadioButton,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                        onClick = { onSelect(opt) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = opt.uppercase(),
                    style = TunerType.monoSmall,
                    color = when {
                        !enabled -> TunerColors.textMuted.copy(alpha = 0.5f)
                        isActive -> TunerColors.accent
                        else -> TunerColors.textPrimary
                    },
                    maxLines = 1,
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (enabled) TunerColors.accent else TunerColors.textMuted),
                    )
                }
            }
            if (idx < options.lastIndex) {
                HairlineDivider(vertical = true, modifier = Modifier.height(48.dp))
            }
        }
    }
}
