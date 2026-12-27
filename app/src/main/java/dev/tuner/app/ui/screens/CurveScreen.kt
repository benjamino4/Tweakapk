package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.graph.CurveTestPad
import dev.tuner.app.ui.graph.InteractiveCurveCanvas
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.abs

private val SIMPLE_PRESETS = listOf(
    "Linear" to CurvePreset.LINEAR,
    "Ease-Out" to CurvePreset.EASE_OUT,
    "S-Curve" to CurvePreset.S_CURVE,
)

private data class XyRatioPreset(
    val label: String,
    val xGain: Float,
    val yGain: Float,
    val testTag: String,
)

private val XY_RATIO_PRESETS = listOf(
    XyRatioPreset("Balanced 1.00", 1.00f, 1.00f, "xy_preset_balanced"),
    XyRatioPreset("Vertical +20% (Y/X 1.20)", 1.00f, 1.20f, "xy_preset_vertical_20"),
    XyRatioPreset("Recoil Heavy (Y/X 1.35)", 1.00f, 1.35f, "xy_preset_recoil_heavy"),
    XyRatioPreset("Horizontal Fast (Y/X 0.80)", 1.25f, 1.00f, "xy_preset_horizontal_fast"),
    XyRatioPreset("Fast Flick (X 1.32, Y/X 0.46)", 1.32f, 0.61f, "xy_preset_fast_flick"),
    XyRatioPreset("BlueStacks FF MAX (0.30 / 0.18)", 0.30f, 0.18f, "xy_preset_bluestacks_ffmax"),
)

private val DPI_PRESETS = listOf(
    "Low 240" to 240,
    "Medium 320" to 320,
    "High 480" to 480,
)

private const val XY_HONEST_NOTE =
    "Non-root: X/Y gains apply to scripted drag/swipe playback only. They do not reshape your real finger movement live. Live finger X/Y filtering requires root (not included)."

@Composable
fun CurveScreen(
    viewModel: CurveViewModel,
    onPlayCurve: (CurveModel, CurvePlayConfig) -> Unit,
    onStopCurve: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playProgress by viewModel.playProgress.collectAsStateWithLifecycle()
    val playPath by viewModel.playPath.collectAsStateWithLifecycle()

    val activeCurve = if (ui.activeChannel == "DRAG") ui.dragCurve else ui.curve
    val selectedPresetLabel = SIMPLE_PRESETS.firstOrNull { it.second == activeCurve.preset }?.first ?: ""
    val xGain = ui.activeXGain
    val yGain = ui.activeYGain
    val yxRatio = ui.activeYxRatio
    val isOnline = ui.isBackendOnline
    var showCustomDpiDialog by remember { mutableStateOf(false) }
    var customDpiText by remember { mutableStateOf("420") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
            .testTag("screen_curve"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!isOnline) {
            SensiOfflineBanner()
        }

        // Feedback strip
        (ui.errorMessage ?: ui.statusMessage)?.let { msg ->
            val isErr = ui.errorMessage != null
            val borderCol = if (isErr) TunerColors.danger else TunerColors.accent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(borderCol.copy(alpha = 0.12f), RoundedCornerShape(2.dp))
                    .border(1.dp, borderCol, RoundedCornerShape(2.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = borderCol,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MonoText(
                    text = "[OK]",
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = viewModel::dismissMessages)
                        .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                )
            }
        }

        // Channel selector (SWIPE solid vs DRAG dashed) + 3 simple presets
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "SWIPE & DRAG CURVES",
                    trailing = {
                        MonoText(
                            text = "EDITING: ${ui.activeChannel}",
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RectOptionButton(
                        label = "SWIPE (SOLID)",
                        active = ui.activeChannel == "SWIPE",
                        enabled = true,
                        onClick = { viewModel.selectChannel("SWIPE") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_channel_swipe"),
                    )
                    RectOptionButton(
                        label = "DRAG (DASHED)",
                        active = ui.activeChannel == "DRAG",
                        enabled = true,
                        onClick = { viewModel.selectChannel("DRAG") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_channel_drag"),
                    )
                }
                Segmented(
                    options = SIMPLE_PRESETS.map { it.first },
                    selected = selectedPresetLabel,
                    onSelect = { label ->
                        SIMPLE_PRESETS.firstOrNull { it.first == label }?.second?.let(viewModel::selectPreset)
                    },
                    modifier = Modifier.testTag("curve_preset_bar"),
                )
            }
        }

        // Main interactive curve editor (2 curves, max 4 points)
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "AIM FEEL CURVE",
                    trailing = { TierChip(tier = KeyTier.SCRIPTED) },
                )

                // Live X/Y gain summary in curve preview
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.accent.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("curve_xy_preview_readout"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "${ui.activeChannel} GAIN",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    MonoText(
                        text = "X:${"%.2f".format(xGain)} Y:${"%.2f".format(yGain)} (Y/X ${"%.2f".format(yxRatio)})",
                        style = TunerType.label11,
                        color = TunerColors.accent,
                    )
                }

                InteractiveCurveCanvas(
                    curve = ui.curve,
                    dragCurve = ui.dragCurve,
                    ghostCurve = ui.ghostCurve,
                    predictedSamples = ui.solverResult?.predictedCurve,
                    actualTrace = ui.actualTrace,
                    playPath = playPath,
                    selectedPointIndex = ui.selectedPointIndex,
                    showHandles = ui.showHandles,
                    onSelectPoint = viewModel::selectPoint,
                    onMovePoint = viewModel::movePoint,
                    onMoveHandle = viewModel::moveHandle,
                    onAddPoint = viewModel::addPoint,
                    height = 220.dp,
                )

                // Simple legend
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendLine("SWIPE", TunerColors.accent, dashed = false)
                    LegendLine("DRAG", TunerColors.warn, dashed = true)
                    MonoText(
                        text = "${activeCurve.points.size}/4 points",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }

                MonoText(
                    text = "Drag the square points to shape feel. Double-tap to add (max 4 points).",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = if (ui.showHandles) "HANDLES ON" else "HANDLES OFF",
                        onClick = viewModel::toggleHandles,
                        accent = ui.showHandles,
                        modifier = Modifier.weight(1f),
                    )
                    val sel = ui.selectedPointIndex
                    if (sel != null && sel > 0 && sel < activeCurve.points.lastIndex) {
                        TunerButton(
                            label = "REMOVE PT",
                            onClick = viewModel::removeSelectedPoint,
                            modifier = Modifier.testTag("curve_delete_point_button"),
                        )
                    }
                }

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                // Response Shape slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoText(text = "Response Shape", style = TunerType.value13, color = TunerColors.textPrimary)
                        MonoText(
                            text = "${"%.2f".format(activeCurve.gamma)}",
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                        )
                    }
                    HairSlider(
                        value = activeCurve.gamma,
                        range = 0.25f..3.0f,
                        defaultValue = 1.0f,
                        onValueChange = viewModel::updateResponseShape,
                        modifier = Modifier.testTag("curve_shape_slider"),
                    )
                }
            }
        }

        // X/Y Drag Tuning (BlueStacks-style aim ratio for SWIPE and DRAG independently)
        Panel(
            borderColor = if (isOnline) TunerColors.accent.copy(alpha = 0.45f) else TunerColors.line,
            modifier = Modifier.testTag("curve_xy_tuning_panel"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "X/Y DRAG TUNING (${ui.activeChannel})",
                    trailing = {
                        MonoText(
                            text = "Y/X = ${"%.2f".format(yxRatio)}",
                            style = TunerType.value13,
                            color = TunerColors.accent,
                            modifier = Modifier.testTag("curve_yx_ratio_readout"),
                        )
                    },
                )

                // Preset chips row above sliders
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XY_RATIO_PRESETS.forEach { preset ->
                        val active = abs(xGain - preset.xGain) < 0.015f && abs(yGain - preset.yGain) < 0.015f
                        val shape = RoundedCornerShape(2.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .background(
                                    when {
                                        !isOnline -> TunerColors.surface
                                        active -> TunerColors.accent
                                        else -> TunerColors.bg
                                    },
                                    shape,
                                )
                                .border(
                                    1.dp,
                                    when {
                                        !isOnline -> TunerColors.line.copy(alpha = 0.5f)
                                        active -> TunerColors.accent
                                        else -> TunerColors.line
                                    },
                                    shape,
                                )
                                .clickable(
                                    enabled = isOnline,
                                    role = Role.Button,
                                    onClick = { viewModel.applyXyPreset(preset.xGain, preset.yGain, preset.label) },
                                )
                                .padding(horizontal = 10.dp)
                                .testTag(preset.testTag),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = preset.label,
                                style = TunerType.monoSmall,
                                color = when {
                                    !isOnline -> TunerColors.textMuted.copy(alpha = 0.55f)
                                    active -> TunerColors.bg
                                    else -> TunerColors.textPrimary
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Y/X ratio plain-English readout box
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MonoText(
                        text = "Y/X = ${"%.2f".format(yxRatio)}",
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = "Vertical compared to horizontal strength. BlueStacks uses this to make vertical aim 20–35% stronger for recoil control. Example: Y/X = 1.20 means vertical is 20% stronger than horizontal.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }

                // X Gain slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoText(text = "X Gain", style = TunerType.value13, color = TunerColors.textPrimary)
                        MonoText(
                            text = "${"%.2f".format(xGain)}",
                            style = TunerType.label11,
                            color = if (isOnline) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                    MonoText(
                        text = "Horizontal drag strength. Higher = faster left/right aim.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary.copy(alpha = 0.85f),
                    )
                    HairSlider(
                        value = xGain,
                        range = 0.10f..1.50f,
                        defaultValue = 1.00f,
                        enabled = isOnline,
                        reason = if (!isOnline) "BACKEND OFFLINE" else null,
                        onValueChange = viewModel::updateXGain,
                        modifier = Modifier.testTag("curve_x_gain_slider"),
                    )
                    MonoText(
                        text = "Scales how far left/right your drag moves the crosshair. In Free Fire: higher helps quick turns and wide flicks; too high causes overshoot.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                // Y Gain slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoText(text = "Y Gain", style = TunerType.value13, color = TunerColors.textPrimary)
                        MonoText(
                            text = "${"%.2f".format(yGain)}",
                            style = TunerType.label11,
                            color = if (isOnline) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                    MonoText(
                        text = "Vertical drag strength (recoil pull). Higher = stronger down pull.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary.copy(alpha = 0.85f),
                    )
                    HairSlider(
                        value = yGain,
                        range = 0.10f..1.50f,
                        defaultValue = 1.00f,
                        enabled = isOnline,
                        reason = if (!isOnline) "BACKEND OFFLINE" else null,
                        onValueChange = viewModel::updateYGain,
                        modifier = Modifier.testTag("curve_y_gain_slider"),
                    )
                    MonoText(
                        text = "Scales how far up/down your drag moves the crosshair. In Free Fire: higher makes recoil pull stronger; lower reduces accidental vertical drift.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                // Smoothness slider (controls script sample count & tension)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MonoText(text = "Smoothness", style = TunerType.value13, color = TunerColors.textPrimary)
                        MonoText(
                            text = "${"%.2f".format(activeCurve.tension)} (${ui.sampleCount} pts)",
                            style = TunerType.label11,
                            color = if (isOnline) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                    HairSlider(
                        value = activeCurve.tension,
                        range = 0f..1f,
                        defaultValue = 0.5f,
                        enabled = isOnline,
                        reason = if (!isOnline) "BACKEND OFFLINE" else null,
                        onValueChange = viewModel::updateSmoothness,
                        modifier = Modifier.testTag("curve_smoothness_slider"),
                    )
                    MonoText(
                        text = "How gradual the drag accelerates. Higher = smoother pull; lower = snappier flick.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }

                // Per-gesture summary + save button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = "SWIPE: X ${"%.2f".format(ui.swipeXGain)} / Y ${"%.2f".format(ui.swipeYGain)} · DRAG: X ${"%.2f".format(ui.dragXGain)} / Y ${"%.2f".format(ui.dragYGain)}",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                        ui.xyStatusMessage?.let { msg ->
                            MonoText(text = msg, style = TunerType.monoSmall, color = TunerColors.accent)
                        }
                    }
                    TunerButton(
                        label = "SAVE",
                        onClick = viewModel::saveXyToProfile,
                        accent = true,
                        modifier = Modifier.testTag("curve_xy_save_button"),
                    )
                }

                // Honest note
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.warn.copy(alpha = 0.10f), RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.warn.copy(alpha = 0.65f), RoundedCornerShape(2.dp))
                        .padding(8.dp)
                        .testTag("curve_xy_honest_note"),
                ) {
                    MonoText(
                        text = XY_HONEST_NOTE,
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                    )
                }
            }
        }

        // TEST SWIPE & match settings
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "TEST SWIPE & MATCH")
                // DPI Preset Chips (15s auto-revert)
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(
                            text = "DPI PRESETS (15s AUTO-REVERT)",
                            style = TunerType.label11,
                            color = TunerColors.textPrimary,
                        )
                        ui.currentDpi?.let { dpi ->
                            MonoText(
                                text = "DPI: $dpi",
                                style = TunerType.monoSmall,
                                color = TunerColors.accent,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DPI_PRESETS.forEach { (label, dpi) ->
                            val active = ui.currentDpi == dpi
                            val shape = RoundedCornerShape(2.dp)
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .background(
                                        when {
                                            !isOnline -> TunerColors.surface
                                            active -> TunerColors.accent
                                            else -> TunerColors.bg
                                        },
                                        shape,
                                    )
                                    .border(
                                        1.dp,
                                        when {
                                            !isOnline -> TunerColors.line.copy(alpha = 0.5f)
                                            active -> TunerColors.accent
                                            else -> TunerColors.line
                                        },
                                        shape,
                                    )
                                    .clickable(
                                        enabled = isOnline && !ui.dpiBusy,
                                        role = Role.Button,
                                        onClick = { viewModel.applyDpiPreset(dpi) },
                                    )
                                    .padding(horizontal = 10.dp)
                                    .testTag("curve_dpi_preset_$dpi"),
                                contentAlignment = Alignment.Center,
                            ) {
                                MonoText(
                                    text = label,
                                    style = TunerType.monoSmall,
                                    color = when {
                                        !isOnline -> TunerColors.textMuted.copy(alpha = 0.55f)
                                        active -> TunerColors.bg
                                        else -> TunerColors.textPrimary
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .background(if (isOnline) TunerColors.bg else TunerColors.surface, RoundedCornerShape(2.dp))
                                .border(1.dp, if (isOnline) TunerColors.line else TunerColors.line.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                                .clickable(
                                    enabled = isOnline && !ui.dpiBusy,
                                    role = Role.Button,
                                    onClick = { showCustomDpiDialog = true },
                                )
                                .padding(horizontal = 10.dp)
                                .testTag("curve_dpi_preset_custom"),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = "Custom",
                                style = TunerType.monoSmall,
                                color = if (isOnline) TunerColors.textPrimary else TunerColors.textMuted.copy(alpha = 0.55f),
                                maxLines = 1,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .background(if (isOnline) TunerColors.bg else TunerColors.surface, RoundedCornerShape(2.dp))
                                .border(1.dp, if (isOnline) TunerColors.warn.copy(alpha = 0.6f) else TunerColors.line.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                                .clickable(
                                    enabled = isOnline && !ui.dpiBusy,
                                    role = Role.Button,
                                    onClick = viewModel::resetDpi,
                                )
                                .padding(horizontal = 10.dp)
                                .testTag("curve_dpi_reset"),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = "Reset",
                                style = TunerType.monoSmall,
                                color = if (isOnline) TunerColors.warn else TunerColors.textMuted.copy(alpha = 0.55f),
                                maxLines = 1,
                            )
                        }
                    }
                    ui.dpiStatusMessage?.let { msg ->
                        MonoText(
                            text = msg,
                            style = TunerType.monoSmall,
                            color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                            modifier = Modifier.testTag("curve_dpi_status"),
                        )
                    }
                }

                // TEST SWIPE & FREE LOOK TEST actions
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (ui.testingSwipe) "SENDING..." else "TEST SWIPE",
                        accent = true,
                        enabled = !ui.testingSwipe,
                        onClick = viewModel::testSwipe,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_test_swipe_button"),
                    )
                    TunerButton(
                        label = if (ui.testingFreeLook) "LOOKING..." else "FREE LOOK TEST",
                        enabled = !ui.testingFreeLook,
                        onClick = viewModel::freeLookTest,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_free_look_test_button"),
                    )
                }
                TunerButton(
                    label = if (isPlaying) "STOP PLAYBACK" else "PLAY CURVE",
                    enabled = isOnline || isPlaying,
                    onClick = {
                        if (isPlaying) onStopCurve()
                        else onPlayCurve(activeCurve, viewModel.buildPlayConfig())
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("curve_play_button"),
                )
                ui.testSwipeResult?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.value13,
                        color = if (msg.contains("OK")) TunerColors.accent else TunerColors.danger,
                        modifier = Modifier.testTag("curve_test_swipe_result"),
                    )
                }
                ui.freeLookResult?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.contains("OK")) TunerColors.accent else TunerColors.danger,
                        modifier = Modifier.testTag("curve_free_look_result"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (ui.solving) "MATCHING..." else "MATCH SETTINGS",
                        enabled = !ui.solving,
                        onClick = viewModel::runSolver,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_solve_button"),
                    )
                    TunerButton(
                        label = if (ui.applying) "APPLYING..." else "APPLY MATCH",
                        enabled = ui.solverResult != null && !ui.applying && isOnline,
                        onClick = viewModel::applySolverResult,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("curve_apply_button"),
                    )
                }
                ui.solverResult?.let { sr ->
                    MonoText(
                        text = "Match: ${sr.fidelityScore}%",
                        style = TunerType.monoSmall,
                        color = if (sr.approximateMatch) TunerColors.warn else TunerColors.accent,
                    )
                    sr.recommendation?.let { rec ->
                        MonoText(
                            text = rec,
                            style = TunerType.monoSmall,
                            color = TunerColors.warn,
                        )
                    }
                }
                if (ui.showTestPad || isPlaying) {
                    CurveTestPad(playPath = playPath, progress = playProgress)
                }
            }
        }

        // Verbatim compliance note
        Panel(
            borderColor = TunerColors.line,
            modifier = Modifier.testTag("curve_compliance_panel"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showCustomDpiDialog) {
        Dialog(onDismissRequest = { showCustomDpiDialog = false }) {
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.accent,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "CUSTOM DPI (180–640)")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = customDpiText,
                            onValueChange = { raw -> customDpiText = raw.filter { it.isDigit() }.take(3) },
                            singleLine = true,
                            textStyle = TunerType.value14.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("curve_custom_dpi_input"),
                        )
                    }
                    MonoText(
                        text = "Applies wm density <n> with 15-second auto-revert safety guard.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(
                            label = "CANCEL",
                            onClick = { showCustomDpiDialog = false },
                            modifier = Modifier.weight(1f),
                        )
                        TunerButton(
                            label = "APPLY",
                            accent = true,
                            onClick = {
                                val parsed = customDpiText.toIntOrNull()
                                showCustomDpiDialog = false
                                if (parsed != null) viewModel.applyDpiPreset(parsed)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("curve_custom_dpi_apply"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendLine(label: String, color: androidx.compose.ui.graphics.Color, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (dashed) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(modifier = Modifier.width(4.dp).height(2.dp).background(color))
                Box(modifier = Modifier.width(4.dp).height(2.dp).background(color))
            }
        } else {
            Box(modifier = Modifier.width(12.dp).height(2.dp).background(color))
        }
        MonoText(text = label, style = TunerType.monoSmall, color = TunerColors.textPrimary)
    }
}
