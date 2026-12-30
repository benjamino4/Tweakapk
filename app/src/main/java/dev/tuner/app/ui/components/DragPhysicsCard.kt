package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.curve.DragPhysics
import dev.tuner.app.core.curve.VelocityProfile
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCollapsibleCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.glass.LiquidGlassSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.roundToInt

/**
 * Collapsible DRAG PHYSICS card exposing distance/duration/samples/accel, velocity profile,
 * max speed, brake distance, end taper, overshoot guard, rail Y clamp, and two-stage drag
 * (Pull -> X micro-correct).
 */
@Composable
fun DragPhysicsCard(
    channelLabel: String,
    physics: DragPhysics,
    onPhysicsChange: (DragPhysics) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }

    LiquidGlassCollapsibleCard(
        title = "DRAG PHYSICS ($channelLabel)",
        badge = "${physics.samples} pts · ${physics.durationMs}ms",
        badgeColor = if (physics.overshootGuard) TunerColors.accent else TunerColors.warn,
        expanded = expanded,
        onToggle = { expanded = !expanded },
        glow = physics.twoStageDrag || physics.overshootGuard,
        modifier = modifier.testTag("curve_drag_physics_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MonoText(
                text = "Physical limits for scripted drag & swipe playback: clamps distance, caps speed, tapers the end, and prevents overshoot.",
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.textMuted,
            )

            // Velocity profile chip selector (horizontal scroll prevents clipping at 720x1440)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MonoText(
                    text = "VELOCITY PROFILE",
                    style = TunerType.label11,
                    color = TunerColors.textPrimary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VelocityProfile.entries.forEach { profile ->
                        val active = physics.velocityProfile == profile
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .background(
                                    if (active) TunerColors.accent.copy(alpha = 0.18f) else TunerColors.bg.copy(alpha = 0.65f),
                                    shape,
                                )
                                .border(
                                    1.dp,
                                    if (active) TunerColors.accent else TunerColors.line,
                                    shape,
                                )
                                .clickable(role = Role.RadioButton) {
                                    onPhysicsChange(physics.copy(velocityProfile = profile))
                                }
                                .padding(horizontal = 10.dp)
                                .testTag("physics_profile_${profile.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = profile.label,
                                style = TunerType.monoSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = if (active) TunerColors.accent else TunerColors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            PhysicsSliderRow(
                label = "Distance Clamp",
                valueText = "${physics.distancePx.roundToInt()} px",
                value = physics.distancePx,
                range = 10f..2000f,
                defaultValue = 260f,
                isInteger = true,
                onValueChange = { onPhysicsChange(physics.copy(distancePx = it)) },
            )
            PhysicsSliderRow(
                label = "Duration",
                valueText = "${physics.durationMs} ms",
                value = physics.durationMs.toFloat(),
                range = 50f..2000f,
                defaultValue = 160f,
                isInteger = true,
                onValueChange = { onPhysicsChange(physics.copy(durationMs = it.roundToInt().toLong())) },
            )
            PhysicsSliderRow(
                label = "Samples (events)",
                valueText = "${physics.samples} pts",
                value = physics.samples.toFloat(),
                range = 6f..60f,
                defaultValue = 24f,
                isInteger = true,
                onValueChange = { onPhysicsChange(physics.copy(samples = it.roundToInt())) },
            )
            PhysicsSliderRow(
                label = "Initial Accel",
                valueText = "${physics.accelMs} ms",
                value = physics.accelMs.toFloat(),
                range = 0f..500f,
                defaultValue = 35f,
                isInteger = true,
                onValueChange = { onPhysicsChange(physics.copy(accelMs = it.roundToInt().toLong())) },
            )
            PhysicsSliderRow(
                label = "Max Speed Cap",
                valueText = "${"%.1f".format(physics.maxSpeed)} px/ms",
                value = physics.maxSpeed,
                range = 0.5f..12.0f,
                defaultValue = 4.0f,
                isInteger = false,
                onValueChange = { onPhysicsChange(physics.copy(maxSpeed = it)) },
            )
            PhysicsSliderRow(
                label = "Brake Zone",
                valueText = if (physics.brakeZonePx > 0f) {
                    "${physics.brakeZonePx.roundToInt()} px (${(physics.effectiveBrakeFraction() * 100f).roundToInt()}%)"
                } else {
                    "${(physics.brakeDistance * 100f).roundToInt()}%"
                },
                value = physics.effectiveBrakeFraction(),
                range = 0f..0.60f,
                defaultValue = 0.22f,
                isInteger = false,
                onValueChange = { onPhysicsChange(physics.copy(brakeDistance = it, brakeZonePx = 0f)) },
            )
            PhysicsSliderRow(
                label = "Brake Zone (px override)",
                valueText = if (physics.brakeZonePx > 0f) "${physics.brakeZonePx.roundToInt()} px" else "AUTO (%)",
                value = physics.brakeZonePx,
                range = 0f..160f,
                defaultValue = 0f,
                isInteger = true,
                onValueChange = { px ->
                    val frac = if (px > 0f) (px / physics.distancePx.coerceAtLeast(40f)).coerceIn(0f, 0.60f) else physics.brakeDistance
                    onPhysicsChange(physics.copy(brakeZonePx = px, brakeDistance = frac))
                },
            )
            PhysicsSliderRow(
                label = "End Taper",
                valueText = "${(physics.endTaper * 100f).roundToInt()}%",
                value = physics.endTaper,
                range = 0f..1.0f,
                defaultValue = 0.35f,
                isInteger = false,
                onValueChange = { onPhysicsChange(physics.copy(endTaper = it)) },
            )
            PhysicsSliderRow(
                label = "Rail Y Clamp",
                valueText = "${(physics.railYClampNorm * 100f).roundToInt()}%",
                value = physics.railYClampNorm,
                range = 0.30f..1.0f,
                defaultValue = 1.0f,
                isInteger = false,
                onValueChange = { onPhysicsChange(physics.copy(railYClampNorm = it)) },
            )

            // Guard toggles
            HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
            PhysicsToggleRow(
                title = "OVERSHOOT GUARD",
                subtitle = "Keeps every step inside [start, target] so aim never overshoots head level.",
                checked = physics.overshootGuard,
                onToggle = { onPhysicsChange(physics.copy(overshootGuard = !physics.overshootGuard)) },
                testTag = "physics_overshoot_toggle",
            )
            PhysicsToggleRow(
                title = "TWO-STAGE DRAG",
                subtitle = "Stage 1: Vertical pull to rail Y · Stage 2: X micro-correct.",
                checked = physics.twoStageDrag,
                onToggle = { onPhysicsChange(physics.copy(twoStageDrag = !physics.twoStageDrag)) },
                testTag = "physics_two_stage_toggle",
            )
            if (physics.twoStageDrag) {
                PhysicsSliderRow(
                    label = "Stage 2 X Micro-Correct",
                    valueText = "${physics.xMicroCorrectPx.roundToInt()} px",
                    value = physics.xMicroCorrectPx,
                    range = -120f..120f,
                    defaultValue = 18f,
                    isInteger = true,
                    onValueChange = { onPhysicsChange(physics.copy(xMicroCorrectPx = it)) },
                )
            }

            // Plain summary readout
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                MonoText(
                    text = physics.formatPlainSummary(),
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.accent,
                )
            }

            LiquidGlassButton(
                label = "RESET PHYSICS DEFAULTS",
                minHeight = 48.dp,
                onClick = onReset,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("physics_reset_button"),
            )
        }
    }
}

@Composable
private fun PhysicsSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    isInteger: Boolean,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = label,
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.textPrimary,
            )
            MonoText(
                text = valueText,
                style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = TunerColors.accent,
            )
        }
        LiquidGlassSlider(
            value = value,
            range = range,
            defaultValue = defaultValue,
            isInteger = isInteger,
            onValueChange = onValueChange,
        )
    }
}

@Composable
private fun PhysicsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (checked) TunerColors.accent.copy(alpha = 0.12f) else TunerColors.bg.copy(alpha = 0.55f),
                RoundedCornerShape(10.dp),
            )
            .border(
                1.dp,
                if (checked) TunerColors.accent.copy(alpha = 0.72f) else TunerColors.line,
                RoundedCornerShape(10.dp),
            )
            .clickable(role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            MonoText(
                text = title,
                style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                color = if (checked) TunerColors.accent else TunerColors.textPrimary,
            )
            MonoText(
                text = subtitle,
                style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                color = TunerColors.textMuted,
            )
        }
        LiquidGlassPill(
            active = checked,
            tint = TunerColors.accent,
            horizontalPadding = 8.dp,
            verticalPadding = 3.dp,
        ) {
            MonoText(
                text = if (checked) "ON" else "OFF",
                style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                color = if (checked) TunerColors.accent else TunerColors.textMuted,
            )
        }
    }
}
