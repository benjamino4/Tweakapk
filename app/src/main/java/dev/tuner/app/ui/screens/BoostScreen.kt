package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateListOf
import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.boost.BoostToggleSpec
import dev.tuner.app.core.boost.DebloatCatalog
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.AutoProfileFreeFireCard
import dev.tuner.app.ui.components.BenchmarkCard
import dev.tuner.app.ui.components.BoostRawValuesCard
import dev.tuner.app.ui.components.GameModeLauncherCard
import dev.tuner.app.ui.components.HowItWorksCard
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.ThermalBanner
import dev.tuner.app.ui.components.ThermalGuardCard
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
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
    val thermalState by AppGraph.thermalGuard.state.collectAsStateWithLifecycle()
    val isOnline = shellTier != ShellTier.EXPORT

    var confirmSpec by remember { mutableStateOf<BoostToggleSpec?>(null) }
    val selectedKillerPkgs = remember {
        mutableStateListOf(
            "com.facebook.katana",
            "com.google.android.apps.maps",
            "com.google.android.apps.docs",
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp))
            .testTag("boost_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ThermalBanner(snapshot = thermalState)

        HowItWorksCard(
            title = "HOW BOOST WORKS",
            badge = "SAFE",
            bullets = listOf(
                "FPS Boost turns off battery saver, clears heavy background apps, and keeps Free Fire active.",
                "Thermal Guard watches temperature and automatically cools down heavy boosts if the phone gets hot.",
                "Restore All returns every boost setting back to stock.",
            ),
            testTag = "boost_how_it_works",
        )

        // Top big glass Game Mode Launcher
        GameModeLauncherCard(
            launcher = AppGraph.gameLauncher,
            ffPackage = state.detectedFfPackage,
            isOnline = isOnline,
        )

        // Master Free Fire detection + GAME BOOST / RESTORE ALL
        LiquidGlassCard(
            borderColor = if (state.ffDetectedLive) TunerColors.accent.copy(alpha = 0.72f) else TunerColors.line,
            glow = state.ffDetectedLive,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "MASTER BOOST",
                    trailing = {
                        LiquidGlassPill(
                            active = state.ffDetectedLive,
                            tint = if (state.ffDetectedLive) TunerColors.accent else TunerColors.textMuted,
                            horizontalPadding = 8.dp,
                            verticalPadding = 3.dp,
                        ) {
                            MonoText(
                                text = if (state.checkingStates) "SYNCING" else if (state.ffDetectedLive) "DETECTED" else "DEFAULT",
                                style = TunerType.monoSmall,
                                color = if (state.ffDetectedLive) TunerColors.accent else TunerColors.textMuted,
                            )
                        }
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(
                            text = state.shortFfLabel,
                            style = TunerType.value14.copy(fontWeight = FontWeight.Bold),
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
                    LiquidGlassButton(
                        label = "DETECT",
                        enabled = isOnline && !state.checkingStates,
                        minHeight = 52.dp,
                        onClick = { scope.launch { boostEngine.refreshAllStates() } },
                        modifier = Modifier.testTag("boost_detect_button"),
                    )
                }

                // 2-column Master Actions >= 52dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LiquidGlassButton(
                        label = if (state.runningMaster) "RUNNING..." else "GAME BOOST",
                        filledAccent = isOnline && !state.runningMaster,
                        enabled = isOnline && !state.runningMaster,
                        minHeight = 54.dp,
                        onClick = { scope.launch { boostEngine.runGameBoost() } },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("master_game_boost_button"),
                    )
                    LiquidGlassButton(
                        label = "RESTORE ALL",
                        enabled = isOnline && !state.runningMaster,
                        minHeight = 54.dp,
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
                            .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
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

        // Section A: Game Priority (2-column glass grid)
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "GAME PRIORITY")
                BoostToggleGrid(
                    specs = BoostEngine.GAME_PRIORITY_SPECS,
                    toggleStates = state.toggleStates,
                    toggleBusy = state.toggleBusy,
                    toggleResults = state.toggleResults,
                    isOnline = isOnline,
                    onLabel = "ON",
                    offLabel = "OFF",
                    onToggle = { spec, next -> scope.launch { boostEngine.toggle(spec, next) } },
                )
            }
        }

        // Section B: Performance (2-column glass grid + Clear RAM)
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "PERFORMANCE")
                BoostToggleGrid(
                    specs = BoostEngine.PERF_SPECS,
                    toggleStates = state.toggleStates,
                    toggleBusy = state.toggleBusy,
                    toggleResults = state.toggleResults,
                    isOnline = isOnline,
                    onLabel = "ON",
                    offLabel = "OFF",
                    onToggle = { spec, next -> scope.launch { boostEngine.toggle(spec, next) } },
                )
                LiquidGlassButton(
                    label = if ("clear_ram" in state.toggleBusy) "CLEARING RAM..." else "CLEAR RAM BEFORE MATCH",
                    accent = true,
                    enabled = isOnline && "clear_ram" !in state.toggleBusy,
                    minHeight = 52.dp,
                    onClick = { scope.launch { boostEngine.clearRamBeforeMatch() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_clear_ram_button"),
                )
                state.toggleResults["clear_ram"]?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                    )
                }
            }
        }

        // B) FPS Boost Preset (one-tap 10 commands)
        LiquidGlassCard(
            borderColor = if (state.fpsBoostStatus?.contains("APPLIED") == true) TunerColors.accent.copy(alpha = 0.72f) else TunerColors.line,
            glow = state.runningFpsBoost || state.fpsBoostStatus?.contains("APPLIED") == true,
            modifier = Modifier.testTag("boost_fps_preset_card"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "FPS BOOST PRESET (10 STEPS)",
                    trailing = {
                        LiquidGlassPill(
                            active = state.fpsBoostStatus?.contains("APPLIED") == true,
                            tint = if (state.fpsBoostStatus?.contains("APPLIED") == true) TunerColors.accent else TunerColors.textMuted,
                            horizontalPadding = 8.dp,
                            verticalPadding = 3.dp,
                        ) {
                            MonoText(
                                text = if (state.runningFpsBoost) "RUNNING" else "1-TAP",
                                style = TunerType.monoSmall,
                                color = if (state.runningFpsBoost || state.fpsBoostStatus?.contains("APPLIED") == true) TunerColors.accent else TunerColors.textMuted,
                            )
                        }
                    },
                )
                MonoText(
                    text = "What this does for Free Fire: clears background apps, disables battery saver, pins Free Fire active, lowers UI animation scales to 0.5x, and turns off touch exploration lag.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                LiquidGlassButton(
                    label = if (state.runningFpsBoost) "APPLYING 10 STEPS..." else "APPLY FPS BOOST PRESET",
                    filledAccent = isOnline && !state.runningFpsBoost,
                    enabled = isOnline && !state.runningFpsBoost,
                    minHeight = 52.dp,
                    onClick = { scope.launch { boostEngine.runFpsBoostPreset() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_fps_preset_button"),
                )
                state.fpsBoostStatus?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                        color = if (msg.contains("OFFLINE") || msg.contains("FAILED")) TunerColors.warn else TunerColors.accent,
                    )
                }
                if (state.fpsBoostSteps.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        state.fpsBoostSteps.forEach { step ->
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

        // B2) Background Killer (GMS, Drive, Maps, Facebook, TalkBack)
        LiquidGlassCard(modifier = Modifier.testTag("boost_bg_killer_card")) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "BACKGROUND KILLER")
                MonoText(
                    text = "What this does for Free Fire: stops heavy apps fighting for RAM on 2GB devices so matches stutter less.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                DebloatCatalog.HEAVY_FREEZE.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { entry ->
                            val selected = entry.packageName in selectedKillerPkgs
                            LiquidGlassButton(
                                label = "${if (selected) "✓ " else ""}${entry.label.take(12)}",
                                accent = selected,
                                filledAccent = false,
                                minHeight = 48.dp,
                                cornerRadius = 12.dp,
                                onClick = {
                                    if (selected) selectedKillerPkgs.remove(entry.packageName)
                                    else selectedKillerPkgs.add(entry.packageName)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
                LiquidGlassButton(
                    label = if (state.killerBusy) "KILLING..." else "Kill Background Now (${selectedKillerPkgs.size})",
                    filledAccent = isOnline && !state.killerBusy,
                    enabled = isOnline && !state.killerBusy,
                    minHeight = 52.dp,
                    onClick = { scope.launch { boostEngine.killBackgroundNow(selectedKillerPkgs.toList()) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_kill_bg_now_button"),
                )
                state.killerStatus?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.warn,
                    )
                }
            }
        }

        // C) CPU / GPU READOUT
        LiquidGlassCard(modifier = Modifier.testTag("boost_cpu_gpu_card")) {
            val perf = state.perf
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "CPU / GPU READOUT",
                    trailing = {
                        LiquidGlassPill(
                            active = perf.cpuPercent != null || perf.estimatedFps != null,
                            tint = if (perf.estimatedFps != null) TunerColors.accent else TunerColors.textMuted,
                            horizontalPadding = 8.dp,
                            verticalPadding = 3.dp,
                        ) {
                            MonoText(
                                text = if (state.checkingPerf) "READING" else perf.statusText,
                                style = TunerType.monoSmall,
                                color = if (perf.estimatedFps != null) TunerColors.accent else TunerColors.textMuted,
                            )
                        }
                    },
                )
                MonoText(
                    text = "What this does for Free Fire: reads real CPU % (/proc/stat or dumpsys cpuinfo) and frame time (dumpsys gfxinfo) to estimate FPS.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(TunerColors.bg.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        MonoText(text = "CPU LOAD", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        MonoText(
                            text = perf.cpuPercent?.let { "${"%.1f".format(it)}%" } ?: "--",
                            style = TunerType.value14.copy(fontWeight = FontWeight.Bold),
                            color = TunerColors.accent,
                        )
                        MonoText(text = perf.cpuSource, style = TunerType.monoSmall, color = TunerColors.textMuted)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(TunerColors.bg.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                    ) {
                        MonoText(text = "FF FRAME / FPS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        MonoText(
                            text = perf.estimatedFps?.let { "~${"%.0f".format(it)} FPS" } ?: "--",
                            style = TunerType.value14.copy(fontWeight = FontWeight.Bold),
                            color = TunerColors.accent,
                        )
                        MonoText(
                            text = perf.avgFrameMs?.let { "${"%.1f".format(it)} ms · jank ${"%.0f".format(perf.jankyPercent ?: 0f)}%" } ?: perf.gfxSource,
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                LiquidGlassButton(
                    label = if (state.checkingPerf) "READING..." else "REFRESH CPU / FPS",
                    accent = true,
                    enabled = isOnline && !state.checkingPerf,
                    minHeight = 48.dp,
                    onClick = { scope.launch { boostEngine.refreshPerfSnapshot() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("boost_refresh_perf_button"),
                )
            }
        }

        // Section C: Freeze Heavy Background Services (2-column glass grid)
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "FREEZE SERVICES")
                MonoText(
                    text = "Temporarily disables RAM-heavy background apps. RESTORE ALL re-enables everything.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                BoostToggleGrid(
                    specs = BoostEngine.FREEZE_HEAVY_SPECS,
                    toggleStates = state.toggleStates,
                    toggleBusy = state.toggleBusy,
                    toggleResults = state.toggleResults,
                    isOnline = isOnline,
                    onLabel = "FROZEN",
                    offLabel = "ACTIVE",
                    onToggle = { spec, next ->
                        if (next && spec.requiresConfirm) {
                            confirmSpec = spec
                        } else {
                            scope.launch { boostEngine.toggle(spec, next) }
                        }
                    },
                )
            }
        }

        // Section D: Safe TECNO/HiOS Debloat (2-column glass grid)
        LiquidGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val frozenCount = BoostEngine.DEBLOAT_SPECS.count { state.toggleStates[it.id] == true }
                SectionHeader(
                    title = "SAFE TECNO / HiOS DEBLOAT",
                    trailing = {
                        LiquidGlassPill(
                            active = frozenCount > 0,
                            tint = if (frozenCount > 0) TunerColors.accent else TunerColors.textMuted,
                            horizontalPadding = 8.dp,
                            verticalPadding = 3.dp,
                        ) {
                            MonoText(
                                text = "$frozenCount/${BoostEngine.DEBLOAT_SPECS.size} OFF",
                                style = TunerType.monoSmall,
                                color = if (frozenCount > 0) TunerColors.accent else TunerColors.textMuted,
                            )
                        }
                    },
                )
                MonoText(
                    text = "Protected system packages (batterylab, zahooc, SystemUI, Settings, launchers, providers) are never listed or disabled.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                BoostToggleGrid(
                    specs = BoostEngine.DEBLOAT_SPECS,
                    toggleStates = state.toggleStates,
                    toggleBusy = state.toggleBusy,
                    toggleResults = state.toggleResults,
                    isOnline = isOnline,
                    onLabel = "OFF",
                    offLabel = "ON",
                    onToggle = { spec, next -> scope.launch { boostEngine.toggle(spec, next) } },
                )
            }
        }

        // Auto Profile (Free Fire)
        AutoProfileFreeFireCard(
            engine = AppGraph.autoProfileEngine,
            ffPackage = state.detectedFfPackage,
            isOnline = isOnline,
        )

        // Thermal Guard
        ThermalGuardCard(
            guard = AppGraph.thermalGuard,
            isOnline = isOnline,
        )

        // Benchmark (10 shell events + FF gfxinfo)
        BenchmarkCard(
            engine = AppGraph.benchmarkEngine,
            ffPackage = state.detectedFfPackage,
            isOnline = isOnline,
        )

        // Section F: Resolution downscaler with 15s auto-revert and FF auto-apply
        ResolutionSection(
            manager = AppGraph.resolutionManager,
            isOnline = isOnline,
        )

        // PC-regedit-style Raw System Values
        BoostRawValuesCard(
            raw = state.rawSnapshot,
            checking = state.checkingRaw,
            isOnline = isOnline,
            onRefresh = { scope.launch { boostEngine.refreshRawBoostSnapshot() } },
        )

        // Verbatim compliance note
        LiquidGlassCard(modifier = Modifier.testTag("boost_compliance_panel")) {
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
            LiquidGlassCard(
                borderColor = TunerColors.warn,
                contentPadding = 16.dp,
                glow = true,
                glowColor = TunerColors.warn,
                modifier = Modifier.testTag("confirm_freeze_dialog"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(title = "FREEZE ${spec.label.uppercase()}?")
                    MonoText(
                        text = spec.confirmMessage ?: "Freeze ${spec.pkg} until you press RESTORE ALL?",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(
                            label = "CANCEL",
                            minHeight = 52.dp,
                            onClick = { confirmSpec = null },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = "FREEZE",
                            filledAccent = true,
                            minHeight = 52.dp,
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
private fun BoostToggleGrid(
    specs: List<BoostToggleSpec>,
    toggleStates: Map<String, Boolean>,
    toggleBusy: Set<String>,
    toggleResults: Map<String, String>,
    isOnline: Boolean,
    onLabel: String,
    offLabel: String,
    onToggle: (BoostToggleSpec, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        specs.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { spec ->
                    BoostToggleTile(
                        spec = spec,
                        isOn = toggleStates[spec.id] == true,
                        isBusy = spec.id in toggleBusy,
                        enabled = isOnline,
                        resultText = toggleResults[spec.id],
                        onLabel = onLabel,
                        offLabel = offLabel,
                        onToggle = { next -> onToggle(spec, next) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BoostToggleTile(
    spec: BoostToggleSpec,
    isOn: Boolean,
    isBusy: Boolean,
    enabled: Boolean,
    resultText: String?,
    onLabel: String,
    offLabel: String,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(
                if (isOn) TunerColors.accent.copy(alpha = 0.08f) else TunerColors.bg.copy(alpha = 0.45f),
                RoundedCornerShape(14.dp),
            )
            .border(
                1.dp,
                if (isOn) TunerColors.accent.copy(alpha = 0.55f) else TunerColors.line.copy(alpha = 0.65f),
                RoundedCornerShape(14.dp),
            )
            .padding(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = spec.label,
                    style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                    color = if (isOn) TunerColors.accent else TunerColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                spec.ramHint?.let { hint ->
                    MonoText(
                        text = hint,
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                        maxLines = 1,
                    )
                }
            }
            MonoText(
                text = spec.description,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            spec.warning?.let { warn ->
                MonoText(
                    text = "⚠ $warn",
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LiquidGlassButton(
                label = if (isBusy) "..." else if (isOn) onLabel else offLabel,
                filledAccent = isOn && enabled && !isBusy,
                accent = isOn,
                enabled = enabled && !isBusy,
                minHeight = 52.dp,
                cornerRadius = 12.dp,
                onClick = { onToggle(!isOn) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("boost_toggle_${spec.id}"),
            )
            if (!resultText.isNullOrBlank()) {
                MonoText(
                    text = resultText,
                    style = TunerType.monoSmall,
                    color = when {
                        resultText.startsWith("OK") -> TunerColors.accent
                        resultText.startsWith("FAILED") -> TunerColors.danger
                        else -> TunerColors.warn
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
