package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.boost.BoostRawSnapshot
import dev.tuner.app.core.curve.GraphTuneState
import dev.tuner.app.core.curve.phaseWord
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCollapsibleCard
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Collapsible "MATH DETAIL" card showing live curve formulas and timing math.
 */
@Composable
fun MathDetailCard(
    state: GraphTuneState,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val samples = state.sampleCount()
    val stepDelay = state.stepDelayMs.coerceIn(1, 100)
    val totalMs = samples * stepDelay
    val dzPct = (state.deadzone.endInclusive * 100f).roundToInt()

    LiquidGlassCollapsibleCard(
        title = "MATH DETAIL",
        badge = "$samples evt · ${totalMs}ms",
        expanded = expanded,
        onToggle = { expanded = !expanded },
        badgeColor = TunerColors.accent,
        modifier = modifier.testTag("curve_math_detail_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MathLine("Input", "t in 0.00..1.00 (remapped after Deadzone $dzPct%)")
            MathLine("Curve f(t)", "Piecewise monotone Hermite (${state.points.size} pts)")
            MathLine(
                "OutX",
                "startX + (endX-startX) * f(t) * ${"%.2f".format(state.xGain)} * phaseMul",
            )
            MathLine(
                "OutY",
                "startY + (endY-startY) * f(t) * ${"%.2f".format(state.yGain)} * phaseMul",
            )
            MathLine(
                "Max Pull clamp",
                "min(Out, ${"%.2f".format(state.limit)}x)  ·  range 0.10..10.00x",
            )
            MathLine(
                "Phases",
                "Start ${phaseWord(state.phases.start)} (${"%.2f".format(state.phases.start)}) · " +
                    "Mid ${phaseWord(state.phases.mid)} (${"%.2f".format(state.phases.mid)}) · " +
                    "End ${phaseWord(state.phases.end)} (${"%.2f".format(state.phases.end)})",
            )
            HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
            MathLine("Samples", "6 + ${"%.2f".format(state.smoothness)} * 54 = $samples")
            MathLine("Step delay", "$stepDelay ms per MOVE event")
            MathLine("Total duration", "$samples * $stepDelay = $totalMs ms")
        }
    }
}

/**
 * Expandable PC-regedit-style "MATH / RAW VALUES" card for CURVE with editable numeric fields.
 */
@Composable
fun CurveRawValuesCard(
    state: GraphTuneState,
    onApplyRaw: (xGain: Float, yGain: Float, limit: Float, deadzonePct: Float, samples: Int, stepDelayMs: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var xText by remember { mutableStateOf("%.2f".format(state.xGain)) }
    var yText by remember { mutableStateOf("%.2f".format(state.yGain)) }
    var limText by remember { mutableStateOf("%.2f".format(state.limit)) }
    var dzText by remember { mutableStateOf((state.deadzone.endInclusive * 100f).roundToInt().toString()) }
    var sampText by remember { mutableStateOf(state.sampleCount().toString()) }
    var delayText by remember { mutableStateOf(state.stepDelayMs.toString()) }

    LaunchedEffect(state.xGain, state.yGain, state.limit, state.deadzone.endInclusive, state.smoothness, state.stepDelayMs) {
        xText = "%.2f".format(state.xGain)
        yText = "%.2f".format(state.yGain)
        limText = "%.2f".format(state.limit)
        dzText = (state.deadzone.endInclusive * 100f).roundToInt().toString()
        sampText = state.sampleCount().toString()
        delayText = state.stepDelayMs.toString()
    }

    LiquidGlassCollapsibleCard(
        title = "MATH / RAW VALUES",
        badge = "REGEDIT",
        expanded = expanded,
        onToggle = { expanded = !expanded },
        badgeColor = TunerColors.warn,
        modifier = modifier.testTag("curve_raw_values_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoText(
                text = "OutY = (endY-startY) * curve(t) * yGain * phaseMul, then clamp to limit",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.accent,
            )
            MonoText(
                text = "Type exact numbers and tap APPLY RAW to push directly into the curve engine.",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.textMuted,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RawNumericField("X Gain (0.05..50)", xText, { xText = it }, Modifier.weight(1f))
                RawNumericField("Y Gain (0.05..50)", yText, { yText = it }, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RawNumericField("Max Pull (0.1..10)", limText, { limText = it }, Modifier.weight(1f))
                RawNumericField("Deadzone % (0..50)", dzText, { dzText = it }, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RawNumericField("Samples (6..60)", sampText, { sampText = it }, Modifier.weight(1f))
                RawNumericField("Step Delay ms", delayText, { delayText = it }, Modifier.weight(1f))
            }
            LiquidGlassButton(
                label = "APPLY RAW VALUES",
                filledAccent = true,
                minHeight = 48.dp,
                onClick = {
                    val xg = xText.toFloatOrNull()?.coerceIn(0.05f, 50.00f) ?: state.xGain
                    val yg = yText.toFloatOrNull()?.coerceIn(0.05f, 50.00f) ?: state.yGain
                    val lim = limText.toFloatOrNull()?.coerceIn(0.10f, 10.00f) ?: state.limit
                    val dz = dzText.toFloatOrNull()?.coerceIn(0f, 50f) ?: (state.deadzone.endInclusive * 100f)
                    val samp = sampText.toIntOrNull()?.coerceIn(6, 60) ?: state.sampleCount()
                    val dMs = delayText.toIntOrNull()?.coerceIn(1, 100) ?: state.stepDelayMs
                    onApplyRaw(xg, yg, lim, dz, samp, dMs)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("curve_apply_raw_button"),
            )
        }
    }
}

/**
 * Expandable PC-regedit-style "MATH / RAW VALUES" card for BOOST showing live system values.
 */
@Composable
fun BoostRawValuesCard(
    raw: BoostRawSnapshot,
    checking: Boolean,
    isOnline: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    LiquidGlassCollapsibleCard(
        title = "MATH / RAW VALUES",
        badge = if (checking) "READING" else "SYSTEM",
        expanded = expanded,
        onToggle = { expanded = !expanded },
        badgeColor = if (isOnline) TunerColors.accent else TunerColors.warn,
        modifier = modifier.testTag("boost_raw_values_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MonoText(
                text = "What this does for Free Fire: shows exact raw Android values so you can confirm every FPS tweak took effect.",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.textMuted,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MathLine("window_animation_scale", raw.windowAnimScale)
                MathLine("transition_animation_scale", raw.transitionAnimScale)
                MathLine("animator_duration_scale", raw.animatorDurationScale)
                MathLine("low_power (battery saver)", raw.lowPower)
                MathLine("touch_exploration_enabled", raw.touchExplore)
                MathLine("wm density", raw.density)
                MathLine("wm size", raw.size)
                MathLine("CPU %", raw.cpuPercent)
                MathLine("FPS estimate", raw.fpsEstimate)
            }
            MonoText(
                text = "Formula: estFPS = 1000 / avgFrameTimeMs  (from dumpsys gfxinfo)",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.accent,
            )
            LiquidGlassButton(
                label = if (checking) "READING..." else "READ RAW VALUES",
                accent = true,
                enabled = isOnline && !checking,
                minHeight = 48.dp,
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("boost_refresh_raw_button"),
            )
        }
    }
}

@Composable
private fun MathLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        MonoText(
            text = label,
            style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = TunerColors.textMuted,
            modifier = Modifier.weight(0.42f),
        )
        MonoText(
            text = value,
            style = TunerType.monoSmall.copy(fontSize = 10.sp),
            color = TunerColors.accent,
            modifier = Modifier.weight(0.58f),
        )
    }
}

@Composable
private fun RawNumericField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        MonoText(
            text = label,
            style = TunerType.monoSmall.copy(fontSize = 9.sp),
            color = TunerColors.textMuted,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(TunerColors.bg.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
                .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { next ->
                    onValueChange(next.filter { it.isDigit() || it == '.' }.take(6))
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = TunerType.value13.copy(color = TunerColors.accent),
                cursorBrush = SolidColor(TunerColors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
