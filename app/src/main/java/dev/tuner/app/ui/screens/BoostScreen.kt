package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.boost.BoostToggleSpec
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

@Composable
fun BoostScreen(
    boostEngine: BoostEngine,
    shellRouter: ShellRouter,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val state by boostEngine.state.collectAsStateWithLifecycle()
    val shellTier by shellRouter.currentTier.collectAsStateWithLifecycle()
    val isOnline = shellTier != ShellTier.EXPORT

    var confirmSpec by remember { mutableStateOf<BoostToggleSpec?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
            .testTag("boost_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!isOnline) {
            SensiOfflineBanner()
        }

        // Detected Free Fire package + master GAME BOOST / RESTORE ALL
        Panel(borderColor = if (state.ffDetectedLive) TunerColors.accent.copy(alpha = 0.7f) else TunerColors.line) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "TARGET GAME & MASTER BOOST",
                    trailing = {
                        MonoText(
                            text = if (state.checkingStates) "SYNCING..." else if (state.ffDetectedLive) "DETECTED" else "DEFAULT",
                            style = TunerType.monoSmall,
                            color = if (state.ffDetectedLive) TunerColors.accent else TunerColors.textMuted,
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = state.shortFfLabel,
                            style = TunerType.value14,
                            color = TunerColors.accent,
                        )
                        MonoText(
                            text = state.detectedFfPackage,
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TunerButton(
                        label = "DETECT",
                        enabled = isOnline && !state.checkingStates,
                        onClick = { scope.launch { boostEngine.refreshAllStates() } },
                        modifier = Modifier.testTag("boost_detect_button"),
                    )
                }

                // Section E: Master GAME BOOST and RESTORE ALL
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (state.runningMaster) "RUNNING..." else "GAME BOOST",
                        accent = true,
                        enabled = isOnline && !state.runningMaster,
                        onClick = { scope.launch { boostEngine.runGameBoost() } },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("master_game_boost_button"),
                    )
                    TunerButton(
                        label = "RESTORE ALL",
                        enabled = isOnline && !state.runningMaster,
                        onClick = { scope.launch { boostEngine.restoreAll() } },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("master_restore_all_button"),
                    )
                }

                state.masterStatus?.let { summary ->
                    MonoText(
                        text = summary,
                        style = TunerType.label11,
                        color = if (summary.contains("FAILED") || summary.contains("OFFLINE")) TunerColors.warn else TunerColors.accent,
                    )
                }

                if (state.stepLog.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        state.stepLog.forEach { step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                MonoText(
                                    text = step.label,
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                MonoText(
                                    text = step.detail,
                                    style = TunerType.monoSmall,
                                    color = if (step.ok) TunerColors.accent else TunerColors.danger,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section A: Game Priority
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "A) GAME PRIORITY")
                BoostEngine.GAME_PRIORITY_SPECS.forEachIndexed { idx, spec ->
                    BoostToggleRow(
                        spec = spec,
                        isOn = state.toggleStates[spec.id] == true,
                        isBusy = spec.id in state.toggleBusy,
                        enabled = isOnline,
                        resultText = state.toggleResults[spec.id]
                            ?: if (!isOnline) "BACKEND OFFLINE — start Shizuku" else null,
                        onToggle = { next ->
                            scope.launch { boostEngine.toggle(spec, next) }
                        },
                    )
                    if (idx < BoostEngine.GAME_PRIORITY_SPECS.lastIndex) {
                        HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                    }
                }
            }
        }

        // Section B: Performance
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "B) PERFORMANCE")
                BoostEngine.PERF_SPECS.forEach { spec ->
                    BoostToggleRow(
                        spec = spec,
                        isOn = state.toggleStates[spec.id] == true,
                        isBusy = spec.id in state.toggleBusy,
                        enabled = isOnline,
                        resultText = state.toggleResults[spec.id]
                            ?: if (!isOnline) "BACKEND OFFLINE — start Shizuku" else null,
                        onToggle = { next ->
                            scope.launch { boostEngine.toggle(spec, next) }
                        },
                    )
                    HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = "Clear RAM Before Match",
                            style = TunerType.value13,
                            color = TunerColors.textPrimary,
                        )
                        MonoText(
                            text = "Runs am kill-all to free cached background apps.",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    }
                    TunerButton(
                        label = if ("clear_ram" in state.toggleBusy) "WAIT..." else "CLEAR",
                        enabled = isOnline && "clear_ram" !in state.toggleBusy,
                        onClick = { scope.launch { boostEngine.clearRamBeforeMatch() } },
                        modifier = Modifier.testTag("boost_clear_ram_button"),
                    )
                }
                state.toggleResults["clear_ram"]?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                    )
                }
            }
        }

        // Section C: Freeze Heavy Background Services
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "C) FREEZE HEAVY BACKGROUND SERVICES")
                MonoText(
                    text = "Temporarily disables RAM-heavy background apps. RESTORE ALL re-enables everything.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                BoostEngine.FREEZE_HEAVY_SPECS.forEachIndexed { idx, spec ->
                    BoostToggleRow(
                        spec = spec,
                        isOn = state.toggleStates[spec.id] == true,
                        isBusy = spec.id in state.toggleBusy,
                        enabled = isOnline,
                        onLabel = "FROZEN",
                        offLabel = "ACTIVE",
                        resultText = state.toggleResults[spec.id]
                            ?: if (!isOnline) "BACKEND OFFLINE — start Shizuku" else null,
                        onToggle = { next ->
                            if (next && spec.requiresConfirm) {
                                confirmSpec = spec
                            } else {
                                scope.launch { boostEngine.toggle(spec, next) }
                            }
                        },
                    )
                    if (idx < BoostEngine.FREEZE_HEAVY_SPECS.lastIndex) {
                        HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                    }
                }
            }
        }

        // Section D: Safe TECNO/HiOS Debloat (exact 18 packages)
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "D) SAFE TECNO / HiOS DEBLOAT",
                    trailing = {
                        val frozenCount = BoostEngine.DEBLOAT_SPECS.count { state.toggleStates[it.id] == true }
                        MonoText(
                            text = "$frozenCount/${BoostEngine.DEBLOAT_SPECS.size} OFF",
                            style = TunerType.monoSmall,
                            color = if (frozenCount > 0) TunerColors.accent else TunerColors.textMuted,
                        )
                    },
                )
                MonoText(
                    text = "Protected system packages (batterylab, zahooc, SystemUI, Settings, launchers, providers) are never listed or disabled.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                BoostEngine.DEBLOAT_SPECS.forEachIndexed { idx, spec ->
                    BoostToggleRow(
                        spec = spec,
                        isOn = state.toggleStates[spec.id] == true,
                        isBusy = spec.id in state.toggleBusy,
                        enabled = isOnline,
                        onLabel = "DISABLED",
                        offLabel = "ENABLED",
                        resultText = state.toggleResults[spec.id],
                        onToggle = { next ->
                            scope.launch { boostEngine.toggle(spec, next) }
                        },
                    )
                    if (idx < BoostEngine.DEBLOAT_SPECS.lastIndex) {
                        HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                    }
                }
            }
        }

        // Verbatim compliance note
        Panel(
            borderColor = TunerColors.line,
            modifier = Modifier.testTag("boost_compliance_panel"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    confirmSpec?.let { spec ->
        Dialog(onDismissRequest = { confirmSpec = null }) {
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.warn,
                contentPadding = 14.dp,
                modifier = Modifier.testTag("confirm_freeze_dialog"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "FREEZE ${spec.label.uppercase()}?")
                    MonoText(
                        text = spec.confirmMessage ?: "Freeze ${spec.pkg} until you press RESTORE ALL?",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(
                            label = "CANCEL",
                            onClick = { confirmSpec = null },
                            modifier = Modifier.weight(1f),
                        )
                        TunerButton(
                            label = "FREEZE",
                            accent = true,
                            onClick = {
                                val target = spec
                                confirmSpec = null
                                scope.launch { boostEngine.toggle(target, true) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirm_freeze_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BoostToggleRow(
    spec: BoostToggleSpec,
    isOn: Boolean,
    isBusy: Boolean,
    enabled: Boolean,
    resultText: String?,
    onToggle: (Boolean) -> Unit,
    onLabel: String = "ON",
    offLabel: String = "OFF",
) {
    val shape = RoundedCornerShape(2.dp)
    val btnBg = when {
        !enabled -> TunerColors.surface
        isOn -> TunerColors.accent
        else -> TunerColors.bg
    }
    val btnBorder = when {
        !enabled -> TunerColors.line.copy(alpha = 0.5f)
        isOn -> TunerColors.accent
        else -> TunerColors.line
    }
    val btnText = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.55f)
        isOn -> TunerColors.bg
        else -> TunerColors.textPrimary
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MonoText(
                        text = spec.label,
                        style = TunerType.value13,
                        color = if (isOn) TunerColors.accent else TunerColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    spec.ramHint?.let { hint ->
                        Box(
                            modifier = Modifier
                                .background(TunerColors.bg, RoundedCornerShape(2.dp))
                                .border(1.dp, TunerColors.accent.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            MonoText(
                                text = hint,
                                style = TunerType.monoSmall,
                                color = TunerColors.accent,
                                maxLines = 1,
                            )
                        }
                    }
                }
                MonoText(
                    text = spec.description,
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (spec.section == "DEBLOAT" && !spec.ffEffect.isNullOrBlank()) {
                    MonoText(
                        text = spec.ffEffect,
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary.copy(alpha = 0.72f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                spec.warning?.let { warn ->
                    MonoText(
                        text = "⚠ $warn",
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .heightIn(min = 48.dp)
                    .background(btnBg, shape)
                    .border(1.dp, btnBorder, shape)
                    .clickable(
                        enabled = enabled && !isBusy,
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(
                            color = if (isOn) TunerColors.bg.copy(alpha = 0.25f) else TunerColors.accent.copy(alpha = 0.2f),
                        ),
                        onClick = { onToggle(!isOn) },
                    )
                    .testTag("boost_toggle_${spec.id}")
                    .semantics {
                        contentDescription = "${spec.label} ${if (isOn) onLabel else offLabel}"
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.5.dp,
                        color = btnText,
                    )
                } else {
                    MonoText(
                        text = if (isOn) onLabel else offLabel,
                        style = TunerType.label11,
                        color = btnText,
                        maxLines = 1,
                    )
                }
            }
        }
        if (!resultText.isNullOrBlank()) {
            MonoText(
                text = resultText,
                style = TunerType.monoSmall,
                color = when {
                    resultText.startsWith("OK") -> TunerColors.accent
                    resultText.startsWith("FAILED") -> TunerColors.danger
                    else -> TunerColors.warn
                },
            )
        }
    }
}
