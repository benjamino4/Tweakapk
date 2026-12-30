package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.IosNormalDpiPreset
import dev.tuner.app.core.curve.phaseWord
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.CurveRawValuesCard
import dev.tuner.app.ui.components.DragPhysicsCard
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.HeadLevelQuickCard
import dev.tuner.app.ui.components.HowItWorksCard
import dev.tuner.app.ui.components.IosSensiScaleCard
import dev.tuner.app.ui.components.MathDetailCard
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.SimpleAdvancedModeToggle
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.glass.GlassTier
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassCollapsibleCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.glass.LocalGlassTier
import dev.tuner.app.ui.graph.CurveTestPad
import dev.tuner.app.ui.graph.InteractiveCurveCanvas
import dev.tuner.app.ui.graph.PresetThumbnailCard
import dev.tuner.app.ui.graph.VelocityProfileMiniGraph
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.abs
import kotlin.math.roundToInt

private data class XyRatioPreset(
    val label: String,
    val xGain: Float,
    val yGain: Float,
    val testTag: String,
)

private val XY_RATIO_PRESETS = listOf(
    XyRatioPreset("Balanced", 1.00f, 1.00f, "xy_preset_balanced"),
    XyRatioPreset("Vertical +20%", 1.00f, 1.20f, "xy_preset_vertical_20"),
    XyRatioPreset("Recoil Heavy", 1.00f, 1.35f, "xy_preset_recoil_heavy"),
    XyRatioPreset("Fast Flick", 1.32f, 0.61f, "xy_preset_fast_flick"),
    XyRatioPreset("High Pull", 1.00f, 3.00f, "xy_preset_high_pull"),
    XyRatioPreset("BlueStacks FF MAX", 0.30f, 0.18f, "xy_preset_bluestacks_ffmax"),
)

private val DPI_PRESETS = listOf(
    "Low 240" to 240,
    "Medium 320" to 320,
    "High 480" to 480,
)

private const val XY_HONEST_NOTE =
    "Scripted gestures only: X/Y gains, phases, deadzone, and limit apply to scripted drag/swipe playback. They do not reshape your real finger movement live."

@OptIn(ExperimentalLayoutApi::class)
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
    val appSettings by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
    val simpleMode = appSettings.simpleMode
    val iosScale = appSettings.iosSensiScale
    val lowRam = LocalLowRamMode.current

    val isDragActive = ui.activeChannel == "DRAG"
    val activeState = ui.activeState
    val activeCurve = ui.activeCurve
    val sortedPoints = remember(activeState.points) { activeState.points.sortedBy { it.x } }
    val isRegistered = ui.isActiveRegistered
    val activeAccent = if (isDragActive) TunerColors.warn else TunerColors.accent
    val isOnline = ui.isBackendOnline

    var toolsExpanded by rememberSaveable { mutableStateOf(false) }
    var showCustomDpiDialog by remember { mutableStateOf(false) }
    var customDpiText by remember { mutableStateOf("420") }

    val glassTier = LocalGlassTier.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("screen_curve"),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        // Feedback strip
        (ui.errorMessage ?: ui.statusMessage)?.let { msg ->
            val isErr = ui.errorMessage != null
            val borderCol = if (isErr) TunerColors.danger else TunerColors.accent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(borderCol.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .border(1.dp, borderCol.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                        .padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }

        // 0. SIMPLE / ADVANCED toggle + collapsible How It Works guide
        SimpleAdvancedModeToggle(
            simpleMode = simpleMode,
            onSelectSimpleMode = { AppGraph.appSettings.setSimpleMode(it) },
        )
        HowItWorksCard(
            title = "HOW DRAG CURVES WORK",
            badge = "GUIDE",
            bullets = listOf(
                "Drag = start → curve → stop. We shape the speed and stop so it lands on the head instead of sliding past.",
                "iOS presets keep Android DPI at default so UI stays sharp while drag feels fast.",
                "Switch to ADVANCED MODE anytime for phases, deadzone, split X/Y, Drag Physics, and math formulas.",
            ),
            testTag = "curve_how_it_works",
        )
        if (simpleMode) {
            IosSensiScaleCard(
                scale = iosScale,
                onScaleChange = { newScale ->
                    AppGraph.appSettings.setIosSensiScale(newScale)
                    viewModel.applyIosSensiScale(newScale)
                },
            )
        }

        // 1. Editing target toggle: [ SWIPE ] [ DRAG ]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChannelTogglePill(
                label = "SWIPE",
                active = !isDragActive,
                tint = TunerColors.accent,
                onClick = { viewModel.selectChannel("SWIPE") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("curve_channel_swipe"),
            )
            ChannelTogglePill(
                label = "DRAG",
                active = isDragActive,
                tint = TunerColors.warn,
                onClick = { viewModel.selectChannel("DRAG") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("curve_channel_drag"),
            )
        }

        // 2. Preset thumbnails: 2x2 grid
        Column(
            modifier = Modifier.testTag("curve_preset_grid"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetThumbnailCard(
                    label = CurveQuickPreset.LINEAR.label,
                    subtitle = CurveQuickPreset.LINEAR.subtitle,
                    points = remember { CurveModel.defaultPointsFor(CurvePreset.LINEAR) },
                    smoothness = 0f,
                    selected = ui.activePresetTag == CurveQuickPreset.LINEAR,
                    lowRamMode = lowRam,
                    onClick = { viewModel.selectQuickPreset(CurveQuickPreset.LINEAR) },
                    modifier = Modifier.weight(1f).testTag("curve_preset_linear"),
                )
                PresetThumbnailCard(
                    label = CurveQuickPreset.EASE_OUT.label,
                    subtitle = CurveQuickPreset.EASE_OUT.subtitle,
                    points = remember { CurveModel.defaultPointsFor(CurvePreset.EASE_OUT) },
                    smoothness = 0.85f,
                    selected = ui.activePresetTag == CurveQuickPreset.EASE_OUT,
                    lowRamMode = lowRam,
                    onClick = { viewModel.selectQuickPreset(CurveQuickPreset.EASE_OUT) },
                    modifier = Modifier.weight(1f).testTag("curve_preset_ease_out"),
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetThumbnailCard(
                    label = CurveQuickPreset.S_CURVE.label,
                    subtitle = CurveQuickPreset.S_CURVE.subtitle,
                    points = remember { CurveModel.defaultPointsFor(CurvePreset.S_CURVE) },
                    smoothness = 0.85f,
                    selected = ui.activePresetTag == CurveQuickPreset.S_CURVE,
                    lowRamMode = lowRam,
                    onClick = { viewModel.selectQuickPreset(CurveQuickPreset.S_CURVE) },
                    modifier = Modifier.weight(1f).testTag("curve_preset_scurve"),
                )
                PresetThumbnailCard(
                    label = CurveQuickPreset.RECOIL_HEAVY.label,
                    subtitle = CurveQuickPreset.RECOIL_HEAVY.subtitle,
                    points = remember { CurveModel.recoilHeavyPoints() },
                    smoothness = 0.80f,
                    selected = ui.activePresetTag == CurveQuickPreset.RECOIL_HEAVY,
                    lowRamMode = lowRam,
                    onClick = { viewModel.selectQuickPreset(CurveQuickPreset.RECOIL_HEAVY) },
                    modifier = Modifier.weight(1f).testTag("curve_preset_recoil_heavy"),
                )
            }
        }

        // 2b. iOS Normal DPI preset system (never alters wm density)
        LiquidGlassCard(
            cornerRadius = 16.dp,
            contentPadding = 12.dp,
            borderColor = if (ui.activeIosPreset != null) TunerColors.accent.copy(alpha = 0.82f) else TunerColors.line,
            glow = ui.activeIosPreset != null && !lowRam,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("curve_ios_normal_dpi_card"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "iOS NORMAL DPI",
                        style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                        color = TunerColors.textPrimary,
                    )
                    LiquidGlassPill(
                        active = ui.activeIosPreset != null,
                        tint = TunerColors.accent,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = "DPI UNCHANGED",
                            style = TunerType.monoSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = if (ui.activeIosPreset != null) TunerColors.accent else TunerColors.textMuted,
                            maxLines = 1,
                        )
                    }
                }
                MonoText(
                    text = IosNormalDpiPreset.EXPLANATION,
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.textMuted,
                    modifier = Modifier.testTag("curve_ios_normal_dpi_explainer"),
                )
                IosNormalDpiPreset.entries.forEach { preset ->
                    val active = ui.activeIosPreset == preset
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(shape)
                            .background(
                                if (active) TunerColors.accent.copy(alpha = 0.14f) else TunerColors.bg.copy(alpha = 0.62f),
                                shape,
                            )
                            .border(
                                1.dp,
                                if (active) TunerColors.accent else TunerColors.line,
                                shape,
                            )
                            .clickable(role = Role.Button) { viewModel.applyIosPreset(preset) }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                            .testTag(preset.testTag),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                MonoText(
                                    text = preset.displayName,
                                    style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) TunerColors.accent else TunerColors.textPrimary,
                                )
                                MonoText(
                                    text = preset.summary,
                                    style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                                    color = TunerColors.textMuted,
                                )
                            }
                            LiquidGlassPill(
                                active = active,
                                tint = TunerColors.accent,
                                horizontalPadding = 8.dp,
                                verticalPadding = 3.dp,
                            ) {
                                MonoText(
                                    text = if (active) "ACTIVE" else "LOAD",
                                    style = TunerType.monoSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                    color = if (active) TunerColors.accent else TunerColors.textPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Main Liquid-Glass Graph Card (>= 280dp)
        Panel(
            borderColor = if (isRegistered) activeAccent.copy(alpha = 0.82f) else TunerColors.line,
            glow = isRegistered && !lowRam,
            glowColor = activeAccent,
            modifier = Modifier.testTag("curve_main_card"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Status header + A/B toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LiquidGlassPill(
                        active = isRegistered,
                        tint = if (isRegistered) TunerColors.accent else TunerColors.warn,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = if (ui.abShowPrevious) "VIEW: PREVIOUS (B)" else ui.activeBadgeText,
                            style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (isRegistered || ui.abShowPrevious) TunerColors.accent else TunerColors.warn,
                            maxLines = 1,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        MonoText(
                            text = "${sortedPoints.size}/6 points",
                            style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                            color = TunerColors.textMuted,
                            modifier = Modifier.testTag("curve_point_count"),
                        )
                        // [A/B] compare toggle
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (ui.abShowPrevious) TunerColors.accent.copy(alpha = 0.22f) else TunerColors.bg.copy(alpha = 0.65f),
                                    RoundedCornerShape(10.dp),
                                )
                                .border(
                                    1.dp,
                                    if (ui.abShowPrevious) TunerColors.accent else TunerColors.line,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable(role = Role.Button, onClick = viewModel::toggleAB)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("curve_ab_toggle"),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = if (ui.abShowPrevious) "B:PREV" else "A/B",
                                style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = if (ui.abShowPrevious) TunerColors.accent else TunerColors.textPrimary,
                            )
                        }
                    }
                }

                // Main interactive canvas
                InteractiveCurveCanvas(
                    curve = activeCurve,
                    dragCurve = ui.secondaryCurve,
                    ghostCurve = null,
                    predictedSamples = null,
                    actualTrace = ui.actualTrace,
                    playPath = playPath,
                    selectedPointIndex = ui.selectedPointIndex,
                    showHandles = ui.showHandles,
                    isDragChannelActive = isDragActive,
                    isRegistered = isRegistered,
                    phases = activeState.phases,
                    deadzoneEnd = activeState.deadzone.endInclusive,
                    onDeadzoneChange = { viewModel.updateDeadzoneEnd(it) },
                    limit = activeState.limit,
                    onLimitChange = { viewModel.updateLimit(it) },
                    gainPreview = if (isDragActive) activeState.yGain else activeState.xGain,
                    previousPoints = ui.activePreviousPoints,
                    abShowPrevious = ui.abShowPrevious,
                    showPhaseZones = true,
                    lowRamMode = lowRam,
                    onSelectPoint = { viewModel.selectPoint(it) },
                    onMovePoint = { idx, nx, ny -> viewModel.movePoint(idx, nx, ny) },
                    onMoveHandle = { idx, isOut, hx, hy -> viewModel.moveHandle(idx, isOut, hx, hy) },
                    onAddPoint = { nx, ny -> viewModel.addPoint(nx, ny) },
                    onRemovePoint = { idx -> viewModel.removePointAt(idx) },
                    height = 300.dp,
                )

                // Compact points list + dz/lim live readout
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                        .border(1.dp, TunerColors.line.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("curve_points_list"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    sortedPoints.forEachIndexed { idx, pt ->
                        val selected = idx == ui.selectedPointIndex
                        MonoText(
                            text = "p${idx + 1}(${"%.2f".format(pt.x)}, ${"%.2f".format(pt.y)})",
                            style = TunerType.monoSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (selected) TunerColors.accent else TunerColors.textPrimary.copy(alpha = 0.85f),
                            maxLines = 1,
                        )
                    }
                    MonoText(
                        text = "DZ:${"%.2f".format(activeState.deadzone.endInclusive)}",
                        style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = TunerColors.warn,
                    )
                    MonoText(
                        text = "LIM:${"%.2f".format(activeState.limit)}x",
                        style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = Color(0xFFFF6E40),
                    )
                }

                // Handles ON/OFF + Remove pt
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TunerButton(
                        label = if (ui.showHandles) "HANDLES ON" else "HANDLES OFF",
                        onClick = viewModel::toggleHandles,
                        accent = ui.showHandles,
                        modifier = Modifier.weight(1f),
                    )
                    val sel = ui.selectedPointIndex
                    if (sel != null && sel > 0 && sel < sortedPoints.lastIndex) {
                        TunerButton(
                            label = "REMOVE PT",
                            onClick = viewModel::removeSelectedPoint,
                            modifier = Modifier.testTag("curve_delete_point_button"),
                        )
                    }
                }

                MonoText(
                    text = "Drag nodes, orange DZ band, or red LIM line · 2x-tap add (max 6) · long-press interior del.",
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.textMuted,
                )

                if (!simpleMode) {
                // 4. Phase sliders row under graph: START / MID / END (0.50..2.00)
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
                MonoText(
                    text = "Start: ${phaseWord(activeState.phases.start)} · Middle: ${phaseWord(activeState.phases.mid)} · End: ${phaseWord(activeState.phases.end)}",
                    style = TunerType.label11.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = TunerColors.accent,
                )
                MonoText(
                    text = "How strong the pull is at the beginning, middle, and end of the drag.",
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PhaseSliderColumn(
                        label = "Start Strength · ${phaseWord(activeState.phases.start)}",
                        value = activeState.phases.start,
                        color = TunerColors.accent,
                        onValueChange = viewModel::updatePhaseStart,
                        modifier = Modifier.weight(1f).testTag("curve_phase_start"),
                    )
                    PhaseSliderColumn(
                        label = "Middle Strength · ${phaseWord(activeState.phases.mid)}",
                        value = activeState.phases.mid,
                        color = TunerColors.textPrimary,
                        onValueChange = viewModel::updatePhaseMid,
                        modifier = Modifier.weight(1f).testTag("curve_phase_mid"),
                    )
                    PhaseSliderColumn(
                        label = "End Softness · ${phaseWord(activeState.phases.end)}",
                        value = activeState.phases.end,
                        color = Color(0xFF4BA3FF),
                        onValueChange = viewModel::updatePhaseEnd,
                        modifier = Modifier.weight(1f).testTag("curve_phase_end"),
                    )
                }

                // 5. X/Y Gain (0.05..50.00) + Y/X ratio + Deadzone (%) + Max Pull (x) + Smoothness
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
                LabeledSliderRow(
                    label = "X Gain (left / right)",
                    valueText = "${"%.2f".format(activeState.xGain)}x",
                    value = activeState.xGain,
                    range = 0.05f..50.00f,
                    defaultValue = 1.00f,
                    hint = "X Gain — how far left/right your drag moves. Higher = faster aim.",
                    onValueChange = viewModel::updateXGain,
                    modifier = Modifier.testTag("curve_x_gain_slider"),
                )
                LabeledSliderRow(
                    label = "Y Gain (up / down)",
                    valueText = "${"%.2f".format(activeState.yGain)}x",
                    value = activeState.yGain,
                    range = 0.05f..50.00f,
                    defaultValue = 1.00f,
                    hint = "How far up/down the drag goes (0.05..50.00).",
                    onValueChange = viewModel::updateYGain,
                    modifier = Modifier.testTag("curve_y_gain_slider"),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .border(1.dp, TunerColors.accent.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("curve_yx_ratio_readout"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(text = "Y/X Ratio (auto)", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    MonoText(
                        text = "Y/X = ${"%.2f".format(activeState.yxRatio)}",
                        style = TunerType.value13.copy(fontWeight = FontWeight.Bold),
                        color = TunerColors.accent,
                    )
                }
                LabeledSliderRow(
                    label = "Deadzone (%)",
                    valueText = "${(activeState.deadzone.endInclusive * 100f).roundToInt()}%",
                    value = activeState.deadzone.endInclusive,
                    range = 0f..0.50f,
                    defaultValue = 0.05f,
                    hint = "How far you must move before drag starts. 5% = tiny delay to avoid accidental taps.",
                    onValueChange = { viewModel.updateDeadzoneEnd(it) },
                    modifier = Modifier.testTag("curve_deadzone_slider"),
                )
                LabeledSliderRow(
                    label = "Max Pull (x)",
                    valueText = "${"%.2f".format(activeState.limit)}x",
                    value = activeState.limit,
                    range = 0.10f..10.00f,
                    defaultValue = 1.50f,
                    hint = "Caps the output distance so the drag never overshoots the head (0.10..10.00x).",
                    onValueChange = { viewModel.updateLimit(it) },
                    modifier = Modifier.testTag("curve_limit_slider"),
                )
                LabeledSliderRow(
                    label = "Smoothness",
                    valueText = "${(activeState.smoothness * 100f).roundToInt()}% (${activeState.sampleCount()} evt)",
                    value = activeState.smoothness,
                    range = 0f..1f,
                    defaultValue = 0.65f,
                    hint = "How many touch samples are sent; higher = smoother.",
                    onValueChange = viewModel::updateSmoothness,
                    modifier = Modifier.testTag("curve_smoothness_slider"),
                )

                // 6. SPLIT X/Y CURVES toggle
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (activeState.splitXY) TunerColors.accent.copy(alpha = 0.14f) else TunerColors.bg.copy(alpha = 0.55f),
                            RoundedCornerShape(12.dp),
                        )
                        .border(
                            1.dp,
                            if (activeState.splitXY) TunerColors.accent.copy(alpha = 0.80f) else TunerColors.line,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable(role = Role.Switch, onClick = viewModel::toggleSplitXY)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("curve_split_xy_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = "SPLIT X/Y CURVES",
                            style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                            color = if (activeState.splitXY) TunerColors.accent else TunerColors.textPrimary,
                        )
                        MonoText(
                            text = "Independent points, deadzone, and limit for X & Y",
                            style = TunerType.monoSmall.copy(fontSize = 10.sp),
                            color = TunerColors.textMuted,
                        )
                    }
                    LiquidGlassPill(
                        active = activeState.splitXY,
                        tint = TunerColors.accent,
                        horizontalPadding = 10.dp,
                        verticalPadding = 4.dp,
                    ) {
                        MonoText(
                            text = if (activeState.splitXY) "ON" else "OFF",
                            style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (activeState.splitXY) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                }

                // Split X & Y dual mini-graphs (side by side if wide, stacked if narrow)
                if (activeState.splitXY) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val useRow = maxWidth >= 520.dp
                        val xCurve = remember(activeState.xPoints, activeState.points, activeState.smoothness) {
                            CurveModel.fromPoints(activeState.effectiveXPoints(), activeState.smoothness)
                        }
                        val yCurve = remember(activeState.yPoints, activeState.points, activeState.smoothness) {
                            CurveModel.fromPoints(activeState.effectiveYPoints(), activeState.smoothness)
                        }
                        val xCard: @Composable (Modifier) -> Unit = { m ->
                            Column(modifier = m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                InteractiveCurveCanvas(
                                    curve = xCurve,
                                    ghostCurve = null,
                                    predictedSamples = null,
                                    actualTrace = emptyList(),
                                    playPath = emptyList(),
                                    selectedPointIndex = ui.selectedXPointIndex,
                                    showHandles = false,
                                    phases = activeState.phases,
                                    deadzoneEnd = activeState.effectiveXDeadzone().endInclusive,
                                    onDeadzoneChange = { viewModel.updateDeadzoneEnd(it, axis = "X") },
                                    limit = activeState.effectiveXLimit(),
                                    onLimitChange = { viewModel.updateLimit(it, axis = "X") },
                                    gainPreview = activeState.xGain,
                                    showPhaseZones = true,
                                    lowRamMode = lowRam,
                                    accentOverride = TunerColors.accent,
                                    axisLabel = "X (${activeState.effectiveXPoints().size}/6)",
                                    onSelectPoint = { viewModel.selectPoint(it, axis = "X") },
                                    onMovePoint = { i, nx, ny -> viewModel.movePoint(i, nx, ny, axis = "X") },
                                    onMoveHandle = { i, o, hx, hy -> viewModel.moveHandle(i, o, hx, hy, axis = "X") },
                                    onAddPoint = { nx, ny -> viewModel.addPoint(nx, ny, axis = "X") },
                                    onRemovePoint = { i -> viewModel.removePointAt(i, axis = "X") },
                                    height = 196.dp,
                                )
                                MonoText(
                                    text = "X Gain ${"%.2f".format(activeState.xGain)} · DZ ${"%.2f".format(activeState.effectiveXDeadzone().endInclusive)} · LIM ${"%.2f".format(activeState.effectiveXLimit())}x",
                                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                                    color = TunerColors.accent,
                                )
                            }
                        }
                        val yCard: @Composable (Modifier) -> Unit = { m ->
                            Column(modifier = m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                InteractiveCurveCanvas(
                                    curve = yCurve,
                                    ghostCurve = null,
                                    predictedSamples = null,
                                    actualTrace = emptyList(),
                                    playPath = emptyList(),
                                    selectedPointIndex = ui.selectedYPointIndex,
                                    showHandles = false,
                                    phases = activeState.phases,
                                    deadzoneEnd = activeState.effectiveYDeadzone().endInclusive,
                                    onDeadzoneChange = { viewModel.updateDeadzoneEnd(it, axis = "Y") },
                                    limit = activeState.effectiveYLimit(),
                                    onLimitChange = { viewModel.updateLimit(it, axis = "Y") },
                                    gainPreview = activeState.yGain,
                                    showPhaseZones = true,
                                    lowRamMode = lowRam,
                                    accentOverride = Color(0xFF4BA3FF),
                                    axisLabel = "Y (${activeState.effectiveYPoints().size}/6)",
                                    onSelectPoint = { viewModel.selectPoint(it, axis = "Y") },
                                    onMovePoint = { i, nx, ny -> viewModel.movePoint(i, nx, ny, axis = "Y") },
                                    onMoveHandle = { i, o, hx, hy -> viewModel.moveHandle(i, o, hx, hy, axis = "Y") },
                                    onAddPoint = { nx, ny -> viewModel.addPoint(nx, ny, axis = "Y") },
                                    onRemovePoint = { i -> viewModel.removePointAt(i, axis = "Y") },
                                    height = 196.dp,
                                )
                                MonoText(
                                    text = "Y Gain ${"%.2f".format(activeState.yGain)} · DZ ${"%.2f".format(activeState.effectiveYDeadzone().endInclusive)} · LIM ${"%.2f".format(activeState.effectiveYLimit())}x",
                                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                                    color = Color(0xFF4BA3FF),
                                )
                            }
                        }
                        if (useRow) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                xCard(Modifier.weight(1f))
                                yCard(Modifier.weight(1f))
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                xCard(Modifier.fillMaxWidth())
                                yCard(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                // 7. Live velocity profile mini-graph (80dp)
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
                VelocityProfileMiniGraph(
                    curve = activeCurve,
                    phases = activeState.phases,
                    deadzoneEnd = activeState.deadzone.endInclusive,
                    gain = if (isDragActive) activeState.yGain else activeState.xGain,
                    limit = activeState.limit,
                    lowRamMode = lowRam,
                    accentColor = activeAccent,
                )
                } // end ADVANCED MODE inner graph controls

                // Registration status box (plain English)
                val regLine = ui.registerStatusMessage
                    ?: if (isRegistered) activeState.formatRegisteredStatus()
                    else activeState.formatUnregisteredStatus()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = (if (isRegistered) TunerColors.accent else TunerColors.warn).copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .border(
                            width = 1.dp,
                            color = (if (isRegistered) TunerColors.accent else TunerColors.warn).copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("curve_registration_status"),
                ) {
                    MonoText(
                        text = regLine,
                        style = TunerType.monoSmall,
                        color = if (isRegistered) TunerColors.accent else TunerColors.warn,
                    )
                }

                // Test result readout
                ui.testSwipeResult?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = when {
                            msg.contains("Shell: OK") -> TunerColors.accent
                            msg.contains("OFFLINE") -> TunerColors.warn
                            else -> TunerColors.danger
                        },
                        modifier = Modifier.testTag("curve_test_swipe_result"),
                    )
                }

                if (ui.showTestPad || isPlaying) {
                    CurveTestPad(playPath = playPath, progress = playProgress)
                }
            }
        }

        // 9. Collapsible DPI Presets & Free Look Test (horizontal scroll row fixes clipped "Reset")
        LiquidGlassCollapsibleCard(
            title = "DPI PRESETS & FREE LOOK TEST",
            badge = ui.currentDpi?.let { "$it DPI" } ?: "TOOLS",
            expanded = toolsExpanded,
            onToggle = { toolsExpanded = !toolsExpanded },
            badgeColor = if (isOnline) TunerColors.accent else TunerColors.warn,
            modifier = Modifier.testTag("curve_tools_collapsible"),
        ) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DPI_PRESETS.forEach { (label, dpi) ->
                        val active = ui.currentDpi == dpi
                        val shape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .background(
                                    when {
                                        !isOnline -> TunerColors.surface
                                        active -> TunerColors.accent
                                        else -> TunerColors.bg.copy(alpha = 0.72f)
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
                                .padding(horizontal = 14.dp)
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
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isOnline) TunerColors.bg.copy(alpha = 0.72f) else TunerColors.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, if (isOnline) TunerColors.line else TunerColors.line.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable(
                                enabled = isOnline && !ui.dpiBusy,
                                role = Role.Button,
                                onClick = { showCustomDpiDialog = true },
                            )
                            .padding(horizontal = 14.dp)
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
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isOnline) TunerColors.bg.copy(alpha = 0.72f) else TunerColors.surface, RoundedCornerShape(12.dp))
                            .border(1.dp, if (isOnline) TunerColors.warn.copy(alpha = 0.65f) else TunerColors.line.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable(
                                enabled = isOnline && !ui.dpiBusy,
                                role = Role.Button,
                                onClick = viewModel::resetDpi,
                            )
                            .padding(horizontal = 16.dp)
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

            HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MonoText(
                    text = "QUICK X/Y GAIN PRESETS",
                    style = TunerType.label11,
                    color = TunerColors.textPrimary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XY_RATIO_PRESETS.forEach { preset ->
                        val active = abs(activeState.xGain - preset.xGain) < 0.015f && abs(activeState.yGain - preset.yGain) < 0.015f
                        val shape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(shape)
                                .background(if (active) TunerColors.accent else TunerColors.bg.copy(alpha = 0.72f), shape)
                                .border(1.dp, if (active) TunerColors.accent else TunerColors.line, shape)
                                .clickable(
                                    role = Role.Button,
                                    onClick = { viewModel.applyXyPreset(preset.xGain, preset.yGain, preset.label) },
                                )
                                .padding(horizontal = 12.dp)
                                .testTag(preset.testTag),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = preset.label,
                                style = TunerType.monoSmall,
                                color = if (active) TunerColors.bg else TunerColors.textPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TunerButton(
                    label = if (ui.testingFreeLook) "LOOKING..." else "FREE LOOK TEST",
                    minHeight = 52.dp,
                    enabled = !ui.testingFreeLook,
                    onClick = viewModel::freeLookTest,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("curve_free_look_test_button"),
                )
                TunerButton(
                    label = if (isPlaying) "STOP" else "PLAY",
                    filledAccent = isPlaying,
                    minHeight = 52.dp,
                    enabled = isOnline || isPlaying,
                    onClick = {
                        if (isPlaying) onStopCurve()
                        else onPlayCurve(activeCurve, viewModel.buildPlayConfig())
                    },
                    modifier = Modifier.testTag("curve_play_button"),
                )
            }
            ui.freeLookResult?.let { msg ->
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = when {
                        msg.contains("OK") -> TunerColors.accent
                        msg.contains("OFFLINE") -> TunerColors.warn
                        else -> TunerColors.danger
                    },
                    modifier = Modifier.testTag("curve_free_look_result"),
                )
            }
        }

        // 11. Honesty note + verbatim compliance note
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(TunerColors.warn.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                .border(1.dp, TunerColors.warn.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                .padding(12.dp)
                .testTag("curve_xy_honest_note"),
        ) {
            MonoText(
                text = XY_HONEST_NOTE,
                style = TunerType.monoSmall,
                color = TunerColors.warn,
            )
        }

        // Drag Physics + Math Detail + PC-regedit-style Raw Values + Head-Level Rail (Advanced Mode)
        if (!simpleMode) {
            DragPhysicsCard(
                channelLabel = ui.activeChannel,
                physics = ui.activePhysics,
                onPhysicsChange = viewModel::updateDragPhysics,
                onReset = viewModel::resetDragPhysics,
            )
            MathDetailCard(state = activeState)
            CurveRawValuesCard(
                state = activeState,
                onApplyRaw = { xg, yg, lim, dzPct, samp, delayMs ->
                    viewModel.applyRawValues(xg, yg, lim, dzPct, samp, delayMs)
                },
            )
        }
        HeadLevelQuickCard()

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

    // Sticky glass bottom action bar: [ REGISTER CURVE ] [ TEST SWIPE ] [ TEST DRAG ]
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        LiquidGlassCard(
            cornerRadius = 18.dp,
            contentPadding = 10.dp,
            backgroundColor = if (glassTier == GlassTier.OFF) TunerColors.surfaceSolid else TunerColors.glassBottom.copy(alpha = 0.90f),
            glow = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CurveActionTile(
                    label = if (isRegistered) "REGISTERED" else "REGISTER\nCURVE",
                    accent = true,
                    filled = isRegistered,
                    enabled = true,
                    onClick = viewModel::registerCurve,
                    modifier = Modifier
                        .weight(1.08f)
                        .testTag("curve_xy_save_button"),
                )
                CurveActionTile(
                    label = if (ui.testingSwipe) "SEND..." else "TEST\nSWIPE",
                    accent = true,
                    filled = false,
                    enabled = !ui.testingSwipe,
                    onClick = viewModel::testSwipe,
                    modifier = Modifier
                        .weight(0.96f)
                        .testTag("curve_test_swipe_button"),
                )
                CurveActionTile(
                    label = if (ui.testingSwipe) "SEND..." else "TEST\nDRAG",
                    accent = true,
                    filled = false,
                    enabled = !ui.testingSwipe,
                    onClick = viewModel::testDrag,
                    modifier = Modifier
                        .weight(0.96f)
                        .testTag("curve_test_drag_button"),
                )
            }
        }
    }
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
                            .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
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
private fun PhaseSliderColumn(
    label: String,
    value: Float,
    color: Color,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(TunerColors.bg.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(
                text = label,
                style = TunerType.monoSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = color,
            )
            MonoText(
                text = "${"%.2f".format(value)}",
                style = TunerType.monoSmall.copy(fontSize = 9.sp),
                color = TunerColors.textPrimary,
            )
        }
        HairSlider(
            value = value,
            range = 0.50f..2.00f,
            defaultValue = 1.00f,
            onValueChange = onValueChange,
        )
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(text = label, style = TunerType.value13, color = TunerColors.textPrimary)
            MonoText(text = valueText, style = TunerType.label11, color = TunerColors.accent)
        }
        HairSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            range = range,
            defaultValue = defaultValue,
            onValueChange = onValueChange,
        )
        if (!hint.isNullOrBlank()) {
            MonoText(
                text = hint,
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = TunerColors.textMuted,
            )
        }
    }
}

@Composable
private fun ChannelTogglePill(
    label: String,
    active: Boolean,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(
                color = if (active) tint.copy(alpha = 0.20f) else TunerColors.surface.copy(alpha = 0.78f),
                shape = shape,
            )
            .border(
                width = 1.dp,
                color = if (active) tint.copy(alpha = 0.90f) else Color(0xFF2A3340),
                shape = shape,
            )
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = tint.copy(alpha = 0.24f)),
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = label,
            style = TunerType.label11.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
            color = if (active) tint else TunerColors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun CurveActionTile(
    label: String,
    accent: Boolean,
    filled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val bgColor = when {
        !enabled -> TunerColors.surface.copy(alpha = 0.45f)
        filled -> TunerColors.accent
        accent -> TunerColors.accent.copy(alpha = 0.14f)
        else -> TunerColors.bg.copy(alpha = 0.65f)
    }
    val borderColor = when {
        !enabled -> TunerColors.line.copy(alpha = 0.45f)
        filled -> TunerColors.accent
        accent -> TunerColors.accent.copy(alpha = 0.78f)
        else -> TunerColors.line
    }
    val textColor = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.55f)
        filled -> TunerColors.bg
        accent -> TunerColors.accent
        else -> TunerColors.textPrimary
    }
    Box(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.24f)),
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = label,
            style = TunerType.monoSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = textColor,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}
