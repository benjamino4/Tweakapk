package dev.tuner.app.ui.screens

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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.boost.ResolutionManager
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.SquareToggle
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

/**
 * Part 6: RESOLUTION section inside BOOST tab.
 */
@Composable
fun ResolutionSection(
    manager: ResolutionManager,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val presets = remember(state.stockWidth, state.stockHeight, state.stockDensity) { manager.presets() }
    var showCustomDialog by remember { mutableStateOf(false) }
    var fpsAfterText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isOnline) {
        if (isOnline) manager.refresh()
    }

    Panel(modifier = modifier.testTag("boost_resolution_section")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = "RESOLUTION (WM SIZE / DENSITY)",
                trailing = {
                    MonoText(
                        text = if (state.busy) "APPLYING..." else "SAFE GUARD",
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                    )
                },
            )
            MonoText(
                text = "CURRENT: ${state.currentLabel}",
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )
            MonoText(
                text = "STOCK:   ${state.stockLabel}",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { p ->
                    val active = state.selectedPresetId == p.id
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .background(if (active) TunerColors.accent else TunerColors.bg.copy(alpha = 0.6f), shape)
                            .border(1.dp, if (active) TunerColors.accent else TunerColors.line, shape)
                            .clickable(role = Role.Tab) { manager.selectPreset(p.id) }
                            .padding(horizontal = 10.dp)
                            .testTag("res_chip_${p.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = p.label,
                            style = TunerType.monoSmall,
                            color = if (active) TunerColors.bg else TunerColors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
                val customActive = state.selectedPresetId == "custom"
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .background(if (customActive) TunerColors.accent else TunerColors.bg.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .border(1.dp, if (customActive) TunerColors.accent else TunerColors.line, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { showCustomDialog = true }
                        .padding(horizontal = 10.dp)
                        .testTag("res_chip_custom"),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "Custom",
                        style = TunerType.monoSmall,
                        color = if (customActive) TunerColors.bg else TunerColors.textPrimary,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(
                        text = "AUTO-APPLY FOR FREE FIRE",
                        style = TunerType.label11,
                        color = TunerColors.textPrimary,
                    )
                    MonoText(
                        text = "Applies selected resolution on FF launch; restores stock on exit.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }
                SquareToggle(
                    checked = state.autoApplyForFf,
                    onCheckedChange = manager::setAutoApplyForFf,
                    contentDescriptionText = "Auto apply resolution for Free Fire",
                    modifier = Modifier.testTag("res_auto_apply_toggle"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TunerButton(
                    label = "TEST APPLY (15s)",
                    accent = true,
                    enabled = isOnline && !state.busy,
                    onClick = {
                        scope.launch {
                            manager.applySelected(armAutoRevert = true)
                            val gfx = AppGraph.boostEngine.sampleGfxFps()
                            fpsAfterText = if (gfx.estimatedFps != null) {
                                "FPS stats after apply: ${"%.1f".format(gfx.avgFrameMs)} ms · ~${"%.0f".format(gfx.estimatedFps)} FPS"
                            } else {
                                "FPS stats after apply: open Free Fire to measure frame time"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("res_test_apply_button"),
                )
                TunerButton(
                    label = "RESTORE STOCK",
                    enabled = isOnline && !state.busy,
                    onClick = {
                        scope.launch {
                            manager.restoreStock()
                            fpsAfterText = null
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("res_restore_stock_button"),
                )
            }

            state.statusText?.let { msg ->
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                )
            }
            fpsAfterText?.let { fpsLine ->
                MonoText(
                    text = fpsLine,
                    style = TunerType.monoSmall,
                    color = TunerColors.accent,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.warn.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
                    .border(1.dp, TunerColors.warn.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                MonoText(
                    text = "⚠ ${ResolutionManager.HONESTY_NOTE}",
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                )
            }
        }
    }

    if (showCustomDialog) {
        var wText by remember { mutableStateOf(state.customWidth.toString()) }
        var hText by remember { mutableStateOf(state.customHeight.toString()) }
        var dText by remember { mutableStateOf(state.customDensity.toString()) }
        Dialog(onDismissRequest = { showCustomDialog = false }) {
            Panel(borderColor = TunerColors.accent, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = "CUSTOM RESOLUTION")
                    ResInput("WIDTH (360-1440)", wText) { wText = it.filter(Char::isDigit).take(4) }
                    ResInput("HEIGHT (640-3200)", hText) { hText = it.filter(Char::isDigit).take(4) }
                    ResInput("DPI (120-640)", dText) { dText = it.filter(Char::isDigit).take(3) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(label = "CANCEL", onClick = { showCustomDialog = false }, modifier = Modifier.weight(1f))
                        TunerButton(
                            label = "SELECT",
                            accent = true,
                            onClick = {
                                val w = wText.toIntOrNull() ?: state.customWidth
                                val h = hText.toIntOrNull() ?: state.customHeight
                                val d = dText.toIntOrNull() ?: state.customDensity
                                manager.updateCustom(w, h, d)
                                showCustomDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResInput(label: String, value: String, onValueChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(text = label, style = TunerType.monoSmall, color = TunerColors.textMuted, modifier = Modifier.weight(0.5f))
        Box(
            modifier = Modifier
                .weight(0.5f)
                .heightIn(min = 48.dp)
                .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                cursorBrush = SolidColor(TunerColors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
