package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurveSolver
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.HookBridge
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.curve.ShaperPreset
import dev.tuner.app.core.curve.toHookPayload
import dev.tuner.app.core.curve.toMotionScript
import dev.tuner.app.core.curve.toSettingsKeys
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.components.controls.Knob
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.components.controls.Stepper
import dev.tuner.app.ui.curve.ShaperCanvas
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.ui.graph.CurveTestPad
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ShaperScreen(
    modifier: Modifier = Modifier,
) {
    val params by AppGraph.shaperParams.collectAsStateWithLifecycle()
    val appPrefs by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
    val shellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var activeClass by remember { mutableStateOf(GestureClass.SWIPE) }
    var selectedTier by remember { mutableStateOf("REAL") }
    var ghostCurve by remember { mutableStateOf<CurveModel?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var playingScript by remember { mutableStateOf(false) }
    var playJob by remember { mutableStateOf<Job?>(null) }
    var playPath by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var editVersion by remember { mutableStateOf(0) }

    val hookStatus = remember(shellTier) {
        val raw = AppGraph.hookBridge.probe()
        if (shellTier != ShellTier.ROOT && raw !is HookStatus.Available) {
            HookStatus.Unavailable("${HookBridge.REASON_MISSING_MODULE} (ROOT required)")
        } else {
            raw
        }
    }

    val solverResult = remember(params.dragCurve) {
        CurveSolver.solve(params.dragCurve)
    }
    val realKeys = remember(params) {
        params.toSettingsKeys()
    }

    // Debounced 100ms live apply notification / timeline marker on edits
    LaunchedEffect(editVersion) {
        if (editVersion == 0) return@LaunchedEffect
        delay(100L)
        AppGraph.impactTimeline.record(
            keyId = "shaper.${activeClass.name.lowercase()}.${params.preset.name.lowercase()}",
            before = null,
            after = "g=${"%.2f".format(params.gainFor(activeClass))} l=${"%.2f".format(params.limitFor(activeClass))}",
            source = ImpactSource.CURVE,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_shaper"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Prominent compliance block (always visible)
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.warn.copy(alpha = 0.5f),
            contentPadding = 8.dp,
            modifier = Modifier.testTag("shaper_compliance_note"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }

        // Preset chips + Gesture toggle
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Segmented(
                options = ShaperPreset.entries.map { it.label },
                selected = params.preset.label,
                onSelect = { label ->
                    ShaperPreset.entries.firstOrNull { it.label == label }?.let { preset ->
                        ghostCurve = params.curveFor(activeClass)
                        AppGraph.updateShaperParams(ShaperParams.fromPreset(preset))
                        editVersion++
                    }
                },
                modifier = Modifier.testTag("shaper_preset_bar"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Segmented(
                options = GestureClass.entries.map { it.label },
                selected = activeClass.label,
                onSelect = { label ->
                    GestureClass.entries.firstOrNull { it.label == label }?.let { activeClass = it }
                },
                modifier = Modifier.testTag("shaper_gesture_toggle"),
            )
            StatusBadge(
                text = "FID:${solverResult.fidelityScore}%",
                on = solverResult.fidelityScore >= 70,
                onColor = if (solverResult.fidelityScore >= 70) TunerColors.accent else TunerColors.warn,
            )
        }

        // Shaper Canvas
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "SHAPER // SWIPE (SOLID) · DRAG (DASHED)",
                    trailing = {
                        MonoText(
                            text = if (activeClass == GestureClass.SWIPE) "EDIT:SWIPE" else "EDIT:DRAG",
                            style = TunerType.monoSmall,
                            color = if (activeClass == GestureClass.SWIPE) TunerColors.accent else TunerColors.warn,
                        )
                    },
                )
                ShaperCanvas(
                    params = params,
                    activeClass = activeClass,
                    ghostCurve = ghostCurve,
                    actualTrace = playPath,
                    onUpdateCurve = { cls, next ->
                        ghostCurve = params.curveFor(cls)
                        AppGraph.updateShaperParams(
                            if (cls == GestureClass.SWIPE) {
                                params.copy(swipeCurve = next, preset = ShaperPreset.CUSTOM)
                            } else {
                                params.copy(dragCurve = next, preset = ShaperPreset.CUSTOM)
                            },
                        )
                        editVersion++
                    },
                    onUpdateLimit = { cls, lim ->
                        AppGraph.updateShaperParams(
                            if (cls == GestureClass.SWIPE) params.copy(swipeLimit = lim) else params.copy(dragLimit = lim),
                        )
                        editVersion++
                    },
                    onUpdateDeadzoneEnd = { cls, dzEnd ->
                        AppGraph.updateShaperParams(
                            if (cls == GestureClass.SWIPE) {
                                params.copy(swipeDeadzone = 0f..dzEnd)
                            } else {
                                params.copy(dragDeadzone = 0f..dzEnd)
                            },
                        )
                        editVersion++
                    },
                )
                MonoText(
                    text = "DRAG POINTS / LIMIT LINE / DEADZONE · 2x-TAP RESET/ADD · LONG-PRESS DEL",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            }
        }

        // Gain Knobs + Limit/Deadzone Sliders + Sample/Delay Steppers
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "GAIN / LIMIT / DEADZONE / TIMING")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Knob(
                        value = params.swipeGain,
                        range = 0.2f..2.5f,
                        defaultValue = 1.0f,
                        label = "SWIPE GAIN",
                        unitSuffix = "x",
                        knobSize = 84.dp,
                        hapticsEnabled = appPrefs.hapticsEnabled,
                        onValueChange = { AppGraph.updateShaperParams(params.copy(swipeGain = it)) },
                        onValueChangeFinished = { editVersion++ },
                    )
                    Knob(
                        value = params.dragGain,
                        range = 0.2f..2.5f,
                        defaultValue = 1.0f,
                        label = "DRAG GAIN",
                        unitSuffix = "x",
                        knobSize = 84.dp,
                        hapticsEnabled = appPrefs.hapticsEnabled,
                        onValueChange = { AppGraph.updateShaperParams(params.copy(dragGain = it)) },
                        onValueChangeFinished = { editVersion++ },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MonoText(
                        text = "LIMIT ${"%.2f".format(params.limitFor(activeClass))}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        modifier = Modifier.width(86.dp),
                    )
                    HairSlider(
                        value = params.limitFor(activeClass),
                        range = 0.2f..1.0f,
                        defaultValue = 1.0f,
                        onValueChange = { v ->
                            AppGraph.updateShaperParams(
                                if (activeClass == GestureClass.SWIPE) params.copy(swipeLimit = v) else params.copy(dragLimit = v),
                            )
                            editVersion++
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MonoText(
                        text = "DZ    ${"%.2f".format(params.deadzoneFor(activeClass).endInclusive)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        modifier = Modifier.width(86.dp),
                    )
                    HairSlider(
                        value = params.deadzoneFor(activeClass).endInclusive,
                        range = 0.0f..0.4f,
                        defaultValue = 0.04f,
                        onValueChange = { v ->
                            AppGraph.updateShaperParams(
                                if (activeClass == GestureClass.SWIPE) {
                                    params.copy(swipeDeadzone = 0f..v)
                                } else {
                                    params.copy(dragDeadzone = 0f..v)
                                },
                            )
                            editVersion++
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(text = "SAMPLES", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = "${params.sampleCountFor(activeClass)}",
                            onDecrement = {
                                val next = (params.sampleCountFor(activeClass) - 2).coerceIn(4, 80)
                                AppGraph.updateShaperParams(
                                    if (activeClass == GestureClass.SWIPE) params.copy(swipeSampleCount = next) else params.copy(dragSampleCount = next),
                                )
                            },
                            onIncrement = {
                                val next = (params.sampleCountFor(activeClass) + 2).coerceIn(4, 80)
                                AppGraph.updateShaperParams(
                                    if (activeClass == GestureClass.SWIPE) params.copy(swipeSampleCount = next) else params.copy(dragSampleCount = next),
                                )
                            },
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(text = "STEP MS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = "${params.stepDelayFor(activeClass)}ms",
                            onDecrement = {
                                val next = (params.stepDelayFor(activeClass) - 2).coerceIn(4, 64)
                                AppGraph.updateShaperParams(
                                    if (activeClass == GestureClass.SWIPE) params.copy(swipeStepDelayMs = next) else params.copy(dragStepDelayMs = next),
                                )
                            },
                            onIncrement = {
                                val next = (params.stepDelayFor(activeClass) + 2).coerceIn(4, 64)
                                AppGraph.updateShaperParams(
                                    if (activeClass == GestureClass.SWIPE) params.copy(swipeStepDelayMs = next) else params.copy(dragStepDelayMs = next),
                                )
                            },
                        )
                    }
                }
            }
        }

        // Tier Switch: REAL / SCRIPTED / HOOK
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "OUTPUT TIER",
                    trailing = {
                        TierChip(
                            tier = when (selectedTier) {
                                "REAL" -> KeyTier.REAL
                                "SCRIPTED" -> KeyTier.SCRIPTED
                                else -> KeyTier.HOOK
                            },
                        )
                    },
                )
                Segmented(
                    options = listOf("REAL", "SCRIPTED", "HOOK"),
                    selected = selectedTier,
                    onSelect = { selectedTier = it },
                    modifier = Modifier.testTag("shaper_tier_switch"),
                )

                when (selectedTier) {
                    "REAL" -> {
                        realKeys.forEach { (k, v) ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                MonoText(text = k.substringAfterLast('.'), style = TunerType.monoSmall, color = TunerColors.textPrimary)
                                MonoText(text = v, style = TunerType.monoSmall, color = TunerColors.textMuted)
                            }
                        }
                    }
                    "SCRIPTED" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            TunerButton(
                                label = if (playingScript) "STOP" else "PLAY TEST",
                                onClick = {
                                    if (playingScript) {
                                        playJob?.cancel()
                                        playingScript = false
                                    } else {
                                        val script = params.toMotionScript(activeClass, 160f to 1100f, 920f to 1100f)
                                        playingScript = true
                                        playPath = emptyList()
                                        statusText = "SCRIPTING ${script.size} cmds"
                                        playJob = scope.launch(Dispatchers.IO) {
                                            val pts = mutableListOf<Pair<Float, Float>>()
                                            try {
                                                script.forEachIndexed { idx, cmd ->
                                                    AppGraph.shellRouter.activeBackend.exec(cmd)
                                                    val parts = cmd.split(' ')
                                                    val x = parts.getOrNull(3)?.toFloatOrNull() ?: 160f
                                                    val u = ((x - 160f) / 760f).coerceIn(0f, 1f)
                                                    pts += (idx.toFloat() / script.lastIndex.coerceAtLeast(1)) to u
                                                    playPath = pts.toList()
                                                    delay(params.stepDelayFor(activeClass).toLong())
                                                }
                                                statusText = "SCRIPT_DONE (${script.size} cmds)"
                                            } finally {
                                                playingScript = false
                                            }
                                        }
                                    }
                                },
                                accent = !playingScript,
                                modifier = Modifier.weight(1f).testTag("shaper_play_button"),
                            )
                        }
                        CurveTestPad(playPath = playPath, progress = if (playingScript) 0.5f else 0f)
                    }
                    "HOOK" -> {
                        val reason = (hookStatus as? HookStatus.Unavailable)?.reason
                        MonoText(
                            text = reason ?: "HOOK payload ready (${params.toHookPayload(activeClass).size} bytes)",
                            style = TunerType.monoSmall,
                            color = if (hookStatus.isAvailable) TunerColors.accent else TunerColors.textMuted,
                        )
                        TunerButton(
                            label = "PUSH HOOK PAYLOAD",
                            onClick = {
                                AppGraph.hookBridge.setCurve(params.curveFor(activeClass))
                                    .onSuccess { statusText = it }
                                    .onFailure { statusText = it.message }
                            },
                            enabled = hookStatus.isAvailable,
                            modifier = Modifier.fillMaxWidth().testTag("shaper_hook_button"),
                        )
                    }
                }

                statusText?.let { msg ->
                    MonoText(text = msg, style = TunerType.monoSmall, color = TunerColors.accent)
                }
            }
        }
    }
}
