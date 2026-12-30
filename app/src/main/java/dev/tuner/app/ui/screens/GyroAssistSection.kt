package dev.tuner.app.ui.screens

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.touch.GyroAssistService
import dev.tuner.app.core.touch.GyroCurve
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.components.controls.SquareToggle
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Part 5: GYRO ASSIST card inside SENSI tab.
 * Automatically disables controls with NO_GYRO if TYPE_GYROSCOPE is absent.
 */
@Composable
fun GyroAssistSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val runtime by GyroAssistService.runtimeState.collectAsStateWithLifecycle()
    var testResult by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        GyroAssistService.refreshHardwareAvailability(context)
    }

    // Stop injecting while app goes to background (when user leaves without explicitly running)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (runtime.running) {
            GyroAssistService.stop(context)
        }
    }

    DisposableEffect(Unit) {
        onDispose { /* Keep explicit stop controlled by ON_STOP / toggle */ }
    }

    val cfg = runtime.config
    val available = runtime.hasGyro

    Panel(
        borderColor = if (runtime.running) TunerColors.accent.copy(alpha = 0.7f) else TunerColors.line,
        glow = runtime.running,
        modifier = modifier.testTag("gyro_assist_section"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = "GYRO ASSIST",
                trailing = {
                    MonoText(
                        text = if (!available) "NO_GYRO" else runtime.statusText,
                        style = TunerType.monoSmall,
                        color = when {
                            !available -> TunerColors.danger
                            runtime.running -> TunerColors.accent
                            runtime.calibrating -> TunerColors.warn
                            else -> TunerColors.textMuted
                        },
                    )
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(
                        text = "ENABLE GYRO LOOK SWIPES",
                        style = TunerType.label11,
                        color = if (available) TunerColors.textPrimary else TunerColors.textMuted,
                    )
                    MonoText(
                        text = if (available) "Uses SENSOR_DELAY_GAME + Accessibility dispatchGesture." else "NO_GYRO: gyroscope sensor not present on this device.",
                        style = TunerType.monoSmall,
                        color = if (available) TunerColors.textMuted else TunerColors.danger,
                    )
                }
                SquareToggle(
                    checked = runtime.running,
                    enabled = available,
                    onCheckedChange = { enable ->
                        if (enable) GyroAssistService.start(context)
                        else GyroAssistService.stop(context)
                    },
                    contentDescriptionText = "Toggle Gyro Assist",
                    modifier = Modifier.testTag("gyro_assist_toggle"),
                )
            }

            // Sensitivity 0.1..5.0 (default 1.0)
            GyroSliderRow(
                label = "Sensitivity",
                valueText = "%.2f".format(cfg.sensitivity),
                hint = "How much the gyro moves your aim.",
                value = cfg.sensitivity,
                range = 0.1f..5.0f,
                defaultValue = 1.0f,
                enabled = available,
                onValueChange = { v -> GyroAssistService.saveConfig(context, cfg.copy(sensitivity = v)) },
            )

            // Deadzone 0.0..0.2 (default 0.02)
            GyroSliderRow(
                label = "Deadzone",
                valueText = "%.3f".format(cfg.deadzone),
                hint = "Ignore small movements.",
                value = cfg.deadzone,
                range = 0.0f..0.2f,
                defaultValue = 0.02f,
                enabled = available,
                onValueChange = { v -> GyroAssistService.saveConfig(context, cfg.copy(deadzone = v)) },
            )

            // Smoothing 0.0..1.0 (default 0.4)
            GyroSliderRow(
                label = "Smoothing",
                valueText = "%.2f".format(cfg.smoothing),
                hint = "Smooth movement.",
                value = cfg.smoothing,
                range = 0.0f..1.0f,
                defaultValue = 0.4f,
                enabled = available,
                onValueChange = { v -> GyroAssistService.saveConfig(context, cfg.copy(smoothing = v)) },
            )

            // Max step 1..40 px (default 12)
            GyroSliderRow(
                label = "Max Step",
                valueText = "${cfg.maxStepPx} px",
                hint = "Move per frame.",
                value = cfg.maxStepPx.toFloat(),
                range = 1f..40f,
                defaultValue = 12f,
                isInteger = true,
                enabled = available,
                onValueChange = { v -> GyroAssistService.saveConfig(context, cfg.copy(maxStepPx = v.roundToInt().coerceIn(1, 40))) },
            )

            // Curve selector
            Segmented(
                options = GyroCurve.entries.map { it.label },
                selected = cfg.curve.label,
                enabled = available,
                onSelect = { label ->
                    val chosen = GyroCurve.entries.firstOrNull { it.label == label } ?: GyroCurve.LINEAR
                    GyroAssistService.saveConfig(context, cfg.copy(curve = chosen))
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TunerButton(
                    label = if (runtime.calibrating) "CALIBRATING..." else "CALIBRATE (2s)",
                    enabled = available && !runtime.calibrating,
                    onClick = {
                        val intent = Intent(context, GyroAssistService::class.java)
                            .setAction(GyroAssistService.ACTION_CALIBRATE)
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                context.startForegroundService(intent)
                            } else {
                                context.startService(intent)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("gyro_calibrate_button"),
                )
                TunerButton(
                    label = "TEST",
                    accent = available,
                    enabled = available,
                    onClick = {
                        GyroAssistService.dispatchTestSwipe(cfg.maxStepPx) { result ->
                            testResult = result
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("gyro_test_button"),
                )
            }

            testResult?.let { msg ->
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = if (msg.contains("OK")) TunerColors.accent else TunerColors.danger,
                    modifier = Modifier.testTag("gyro_test_result"),
                )
            }

            // Honesty note
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.warn.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
                    .border(1.dp, TunerColors.warn.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                MonoText(
                    text = GyroAssistService.HONESTY_NOTE,
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                )
            }
        }
    }
}

@Composable
private fun GyroSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    enabled: Boolean,
    isInteger: Boolean = false,
    hint: String? = null,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(
                text = label,
                style = TunerType.monoSmall,
                color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
            )
            MonoText(
                text = valueText,
                style = TunerType.monoSmall,
                color = if (enabled) TunerColors.accent else TunerColors.textMuted,
            )
        }
        HairSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            range = range,
            defaultValue = defaultValue,
            enabled = enabled,
            isInteger = isInteger,
            onValueChange = onValueChange,
        )
        if (!hint.isNullOrBlank()) {
            MonoText(
                text = hint,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
    }
}
