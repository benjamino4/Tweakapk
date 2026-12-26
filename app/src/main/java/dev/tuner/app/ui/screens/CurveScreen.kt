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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.components.controls.Stepper
import dev.tuner.app.ui.graph.CurveTestPad
import dev.tuner.app.ui.graph.InteractiveCurveCanvas
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_curve"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Inline feedback banner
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

        // Preset segmented selector bar
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Segmented(
                options = CurvePreset.entries.map { it.label },
                selected = ui.curve.preset.label,
                onSelect = { label ->
                    CurvePreset.entries.firstOrNull { it.label == label }?.let(viewModel::selectPreset)
                },
                modifier = Modifier.testTag("curve_preset_bar"),
            )
        }

        // Full-bleed curve editor canvas
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "RESPONSE CURVE // INPUT → OUTPUT",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MonoText(
                                text = "PTS:${ui.curve.points.size}",
                                style = TunerType.monoSmall,
                                color = TunerColors.textMuted,
                            )
                            ui.solverResult?.let { sr ->
                                StatusBadge(
                                    text = "FID:${sr.fidelityScore}%",
                                    on = sr.fidelityScore >= 70,
                                    onColor = if (sr.fidelityScore >= 70) TunerColors.accent else TunerColors.warn,
                                )
                            }
                        }
                    },
                )

                InteractiveCurveCanvas(
                    curve = ui.curve,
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
                    height = 240.dp,
                )

                // Legend row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot("TARGET", TunerColors.accent)
                    LegendDot("SOLVED", TunerColors.warn)
                    LegendDot("ACTUAL", TunerColors.textPrimary)
                    LegendDot("GHOST", TunerColors.graphGhost)
                }

                // Fidelity bar gauge
                ui.solverResult?.let { sr ->
                    FidelityGauge(score = sr.fidelityScore)
                }

                // Canvas tool buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = if (ui.showHandles) "HANDLES:ON" else "HANDLES:OFF",
                        onClick = viewModel::toggleHandles,
                        accent = ui.showHandles,
                        modifier = Modifier.testTag("curve_handles_button"),
                    )
                    TunerButton(
                        label = "GHOST",
                        onClick = viewModel::snapshotGhost,
                        modifier = Modifier.testTag("curve_ghost_button"),
                    )
                    if (ui.ghostCurve != null) {
                        TunerButton(label = "CLR GHOST", onClick = viewModel::clearGhost)
                    }
                    val sel = ui.selectedPointIndex
                    if (sel != null && sel > 0 && sel < ui.curve.points.lastIndex) {
                        TunerButton(
                            label = "DEL PT",
                            onClick = viewModel::removeSelectedPoint,
                            modifier = Modifier.testTag("curve_delete_point_button"),
                        )
                    }
                }

                MonoText(
                    text = "DRAG SQUARE POINTS / HANDLES · DOUBLE-TAP TO ADD POINT",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                // Tension & Gamma hairline sliders
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MonoText(
                        text = "TENSION ${"%.2f".format(ui.curve.tension)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        modifier = Modifier.width(88.dp),
                    )
                    HairSlider(
                        value = ui.curve.tension,
                        range = 0f..1f,
                        defaultValue = 0.5f,
                        onValueChange = viewModel::updateTension,
                        modifier = Modifier.weight(1f).testTag("curve_tension_slider"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MonoText(
                        text = "GAMMA   ${"%.2f".format(ui.curve.gamma)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        modifier = Modifier.width(88.dp),
                    )
                    HairSlider(
                        value = ui.curve.gamma,
                        range = 0.25f..3.0f,
                        defaultValue = 1.0f,
                        onValueChange = viewModel::updateGamma,
                        modifier = Modifier.weight(1f).testTag("curve_gamma_slider"),
                    )
                }
            }
        }

        // Panel: Auto-solve -> tweaks
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "AUTO-SOLVE → TWEAKS",
                    trailing = { TierChip(tier = KeyTier.REAL) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (ui.solving) "SOLVING..." else "AUTO-SOLVE",
                        onClick = viewModel::runSolver,
                        enabled = !ui.solving,
                        accent = true,
                        modifier = Modifier.weight(1f).testTag("curve_solve_button"),
                    )
                    TunerButton(
                        label = if (ui.applying) "APPLYING..." else "APPLY KEYS",
                        onClick = viewModel::applySolverResult,
                        enabled = ui.solverResult != null && !ui.applying,
                        modifier = Modifier.weight(1f).testTag("curve_apply_button"),
                    )
                }

                ui.solverResult?.let { sr ->
                    MonoText(
                        text = "FIDELITY: ${sr.fidelityScore}/100  ·  MSE: ${"%.5f".format(sr.mse)}",
                        style = TunerType.monoSmall,
                        color = if (sr.needsHook) TunerColors.warn else TunerColors.accent,
                    )
                    sr.deltas.forEach { d ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            MonoText(text = d.label, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                            MonoText(
                                text = "${d.currentValue} → ${d.targetValue} (${d.deltaLabel})",
                                style = TunerType.monoSmall,
                                color = TunerColors.textMuted,
                            )
                        }
                    }
                    sr.recommendation?.let { rec ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TunerColors.warn.copy(alpha = 0.12f), RoundedCornerShape(2.dp))
                                .border(1.dp, TunerColors.warn, RoundedCornerShape(2.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("curve_hook_recommendation"),
                        ) {
                            MonoText(
                                text = "NOTICE: $rec",
                                style = TunerType.monoSmall,
                                color = TunerColors.warn,
                            )
                        }
                    }
                }
            }
        }

        // Panel: Play as scripted curve
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "PLAY AS SCRIPTED CURVE",
                    trailing = { TierChip(tier = KeyTier.SCRIPTED) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoText(text = "SAMPLES", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = "${ui.sampleCount}",
                            onDecrement = { viewModel.stepSampleCount(-2) },
                            onIncrement = { viewModel.stepSampleCount(2) },
                            enabled = !isPlaying,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoText(text = "DURATION", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = "${ui.durationMs}ms",
                            onDecrement = { viewModel.stepDurationMs(-100L) },
                            onIncrement = { viewModel.stepDurationMs(100L) },
                            enabled = !isPlaying,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (isPlaying) "STOP PLAY" else "PLAY CURVE",
                        onClick = {
                            if (isPlaying) {
                                onStopCurve()
                            } else {
                                onPlayCurve(ui.curve, viewModel.buildPlayConfig())
                            }
                        },
                        accent = !isPlaying,
                        modifier = Modifier.weight(1f).testTag("curve_play_button"),
                    )
                    TunerButton(
                        label = if (ui.showTestPad) "HIDE PAD" else "TEST PAD",
                        onClick = viewModel::toggleTestPad,
                        modifier = Modifier.testTag("curve_test_pad_toggle"),
                    )
                }

                if (ui.showTestPad) {
                    CurveTestPad(playPath = playPath, progress = playProgress)
                }
            }
        }

        // Panel: Live hook (LSPosed bridge)
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = if (ui.hookStatus.isAvailable) TunerColors.accent.copy(alpha = 0.6f) else TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(
                    title = "LIVE HOOK (LSPOSED BRIDGE)",
                    trailing = { TierChip(tier = KeyTier.HOOK) },
                )
                val hookReason = (ui.hookStatus as? HookStatus.Unavailable)?.reason
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = hookReason ?: if (ui.liveHookActive) "HOOK ACTIVE" else "MODULE READY",
                        style = TunerType.monoSmall,
                        color = if (ui.hookStatus.isAvailable) TunerColors.accent else TunerColors.textMuted,
                        modifier = Modifier.weight(1f).testTag("curve_hook_status_text"),
                    )
                    Spacer(Modifier.width(8.dp))
                    TunerButton(
                        label = if (ui.liveHookActive) "CLEAR HOOK" else "SEND HOOK",
                        onClick = viewModel::toggleLiveHook,
                        enabled = ui.hookStatus.isAvailable,
                        accent = ui.liveHookActive,
                        modifier = Modifier.testTag("curve_hook_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.width(8.dp).height(2.dp).background(color))
        MonoText(text = label, style = TunerType.monoSmall, color = TunerColors.textMuted)
    }
}

@Composable
private fun FidelityGauge(score: Int) {
    val barColor = when {
        score >= 85 -> TunerColors.accent
        score >= 70 -> TunerColors.textPrimary
        else -> TunerColors.warn
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(TunerColors.bg)
                .border(1.dp, TunerColors.line),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((score / 100f).coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(barColor),
            )
        }
    }
}
