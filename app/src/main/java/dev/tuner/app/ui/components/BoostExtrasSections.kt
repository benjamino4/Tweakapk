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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.bench.BenchmarkEngine
import dev.tuner.app.core.boost.GameLaunchReport
import dev.tuner.app.core.boost.GameLauncher
import dev.tuner.app.core.profile.AutoProfileEngine
import dev.tuner.app.core.thermal.ThermalGuard
import dev.tuner.app.core.thermal.ThermalLevel
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

@Composable
fun GameModeLauncherCard(
    launcher: GameLauncher,
    ffPackage: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showConfirm by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<GameLaunchReport?>(null) }

    LiquidGlassCard(
        borderColor = if (isOnline) TunerColors.accent.copy(alpha = 0.8f) else TunerColors.warn.copy(alpha = 0.6f),
        glow = isOnline,
        modifier = modifier.testTag("game_mode_launcher_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "GAME MODE LAUNCHER",
                trailing = {
                    LiquidGlassPill(
                        active = isOnline,
                        tint = if (isOnline) TunerColors.accent else TunerColors.warn,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = if (isOnline) "READY" else "OFFLINE",
                            style = TunerType.monoSmall,
                            color = if (isOnline) TunerColors.accent else TunerColors.warn,
                        )
                    }
                },
            )
            MonoText(
                text = "What this does for Free Fire: boosts RAM & priority, applies your Auto Profile, and launches $ffPackage in one tap.",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
            LiquidGlassButton(
                label = if (launching) "LAUNCHING..." else "GAME MODE LAUNCHER",
                filledAccent = isOnline && !launching,
                enabled = !launching,
                minHeight = 56.dp,
                onClick = { showConfirm = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("game_mode_launcher_button"),
            )

            report?.let { r ->
                MonoText(
                    text = r.summary,
                    style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                    color = if (r.ok) TunerColors.accent else TunerColors.danger,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    r.steps.forEach { step ->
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

    if (showConfirm) {
        Dialog(onDismissRequest = { showConfirm = false }) {
            LiquidGlassCard(
                borderColor = if (isOnline) TunerColors.accent else TunerColors.warn,
                contentPadding = 16.dp,
                glow = true,
                modifier = Modifier.testTag("game_mode_confirm_dialog"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "LAUNCH GAME MODE?")
                    if (!isOnline) {
                        MonoText(
                            text = "BACKEND OFFLINE — start Shizuku before launching Game Mode. Game will not be launched.",
                            style = TunerType.monoSmall,
                            color = TunerColors.warn,
                        )
                    } else {
                        MonoText(
                            text = "1) Run 7-step Game Boost\n2) Apply Free Fire Auto Profile (if ON)\n3) Resolve launcher activity\n4) Launch $ffPackage via am start",
                            style = TunerType.monoSmall,
                            color = TunerColors.textPrimary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(
                            label = "CANCEL",
                            minHeight = 48.dp,
                            onClick = { showConfirm = false },
                            modifier = Modifier.weight(1f),
                        )
                        if (isOnline) {
                            LiquidGlassButton(
                                label = "BOOST & LAUNCH",
                                filledAccent = true,
                                minHeight = 48.dp,
                                onClick = {
                                    showConfirm = false
                                    scope.launch {
                                        launching = true
                                        try {
                                            report = launcher.launchGameMode(ffPackage)
                                        } finally {
                                            launching = false
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("game_mode_confirm_launch_button"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AutoProfileFreeFireCard(
    engine: AutoProfileEngine,
    ffPackage: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val cfg by engine.ffConfig.collectAsStateWithLifecycle()
    val applied by engine.ffAppliedActive.collectAsStateWithLifecycle()
    val statusMsg by engine.ffStatusMessage.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }

    val presets = remember {
        listOf(
            "stock_720" to "Stock",
            "res_600" to "600p",
            "res_540" to "540p",
            "res_480" to "480p",
        )
    }

    LiquidGlassCard(
        borderColor = if (cfg.enabled || applied) TunerColors.accent.copy(alpha = 0.65f) else TunerColors.line,
        glow = applied,
        modifier = modifier.testTag("auto_profile_ff_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "AUTO PROFILE (FREE FIRE)",
                trailing = {
                    LiquidGlassPill(
                        active = applied || cfg.enabled,
                        tint = if (applied) TunerColors.accent else if (cfg.enabled) TunerColors.accent else TunerColors.textMuted,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = if (applied) "ACTIVE" else if (cfg.enabled) "ARMED" else "OFF",
                            style = TunerType.monoSmall,
                            color = if (applied || cfg.enabled) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                },
            )
            MonoText(
                text = "• Game Priority (Keep Alive, Active Bucket, Ignore Doze)\n• Resolution preset + density\n• Anim scales 0.5x · Battery saver OFF · Touch Explore OFF\n• Auto-restores stock snapshot when Free Fire exits",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )

            // Resolution preset selector chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (id, label) ->
                    val sel = cfg.resolutionPresetId == id
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.RadioButton) { engine.setFfResolutionPreset(id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        LiquidGlassPill(
                            active = sel,
                            tint = TunerColors.accent,
                            horizontalPadding = 12.dp,
                            verticalPadding = 8.dp,
                        ) {
                            MonoText(
                                text = label,
                                style = TunerType.monoSmall,
                                color = if (sel) TunerColors.accent else TunerColors.textMuted,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiquidGlassButton(
                    label = if (cfg.enabled) "AUTO: ON" else "AUTO: OFF",
                    filledAccent = cfg.enabled,
                    accent = cfg.enabled,
                    minHeight = 52.dp,
                    onClick = { engine.setFfAutoProfileEnabled(!cfg.enabled) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_profile_ff_toggle"),
                )
                LiquidGlassButton(
                    label = if (busy) "..." else if (applied) "RESTORE STOCK" else "Apply now (test)",
                    enabled = isOnline && !busy,
                    minHeight = 52.dp,
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                if (applied) {
                                    engine.restoreFreeFireAutoProfile(ffPackage)
                                } else {
                                    engine.applyFreeFireAutoProfile(ffPackage, testMode = true)
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_profile_ff_test_button"),
                )
            }

            if (!isOnline) {
                MonoText(
                    text = "SHIZUKU OFFLINE — auto-profile will pause until connected.",
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                )
            }
            statusMsg?.let { msg ->
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = if (msg.startsWith("OK") || msg.startsWith("AUTO PROFILE ARMED")) TunerColors.accent
                    else if (msg.contains("OFFLINE") || msg.startsWith("FAIL")) TunerColors.warn
                    else TunerColors.textMuted,
                )
            }
        }
    }
}

@Composable
fun ThermalGuardCard(
    guard: ThermalGuard,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val snap by guard.state.collectAsStateWithLifecycle()

    val levelColor = when (snap.level) {
        ThermalLevel.HOT -> TunerColors.danger
        ThermalLevel.WARN -> TunerColors.warn
        ThermalLevel.NORMAL -> TunerColors.accent
        ThermalLevel.UNKNOWN -> TunerColors.textMuted
    }

    val thresholdPairs = remember {
        listOf(
            Triple("40/44°C", 40f, 44f),
            Triple("42/46°C", 42f, 46f),
            Triple("44/48°C", 44f, 48f),
        )
    }

    LiquidGlassCard(
        borderColor = if (snap.level == ThermalLevel.HOT || snap.level == ThermalLevel.WARN) {
            levelColor.copy(alpha = 0.72f)
        } else {
            TunerColors.line
        },
        modifier = modifier.testTag("thermal_guard_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "THERMAL GUARD",
                trailing = {
                    LiquidGlassPill(
                        active = snap.level != ThermalLevel.UNKNOWN,
                        tint = levelColor,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = "${snap.tempLabel} · ${snap.level.name}",
                            style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                            color = levelColor,
                        )
                    }
                },
            )
            MonoText(
                text = "What this does for Free Fire: watches phone heat (42/46°C) so your screen stays smooth instead of throttling. Auto cool-down turns off Fixed Perf Mode, Boost UI 0.5x, and resets DPI on HOT.",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )

            // Threshold preset chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                thresholdPairs.forEach { (label, w, h) ->
                    val sel = snap.warnThresholdC == w && snap.hotThresholdC == h
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.RadioButton) { guard.updateThresholds(w, h) },
                        contentAlignment = Alignment.Center,
                    ) {
                        LiquidGlassPill(
                            active = sel,
                            tint = TunerColors.accent,
                            horizontalPadding = 8.dp,
                            verticalPadding = 8.dp,
                        ) {
                            MonoText(
                                text = label,
                                style = TunerType.monoSmall,
                                color = if (sel) TunerColors.accent else TunerColors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiquidGlassButton(
                    label = if (snap.autoCooldownEnabled) "COOL-DOWN: ON" else "COOL-DOWN: OFF",
                    filledAccent = snap.autoCooldownEnabled,
                    accent = snap.autoCooldownEnabled,
                    minHeight = 52.dp,
                    onClick = { guard.setAutoCooldown(!snap.autoCooldownEnabled) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("thermal_cooldown_toggle"),
                )
                LiquidGlassButton(
                    label = if (snap.checking) "READING..." else "CHECK TEMP",
                    enabled = isOnline && !snap.checking,
                    minHeight = 52.dp,
                    onClick = { scope.launch { guard.refresh() } },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("thermal_refresh_button"),
                )
            }

            MonoText(
                text = snap.statusNote,
                style = TunerType.monoSmall,
                color = levelColor,
            )
            snap.lastCooldownAction?.let { cd ->
                MonoText(
                    text = cd,
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                )
            }
        }
    }
}

@Composable
fun BenchmarkCard(
    engine: BenchmarkEngine,
    ffPackage: String,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val state by engine.state.collectAsStateWithLifecycle()

    LiquidGlassCard(modifier = modifier.testTag("benchmark_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "BENCHMARK",
                trailing = {
                    LiquidGlassPill(
                        active = state.after != null,
                        tint = if (isOnline) TunerColors.accent else TunerColors.warn,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = if (state.running) "RUNNING" else if (!isOnline) "OFFLINE" else "10 EVTS",
                            style = TunerType.monoSmall,
                            color = if (isOnline) TunerColors.accent else TunerColors.warn,
                        )
                    }
                },
            )
            MonoText(
                text = "What this does for Free Fire: sends 10 real test touch events and checks frame timing before/after your tweaks.",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )

            LiquidGlassButton(
                label = if (state.running) "MEASURING..." else "RUN BENCHMARK",
                filledAccent = isOnline && !state.running,
                enabled = !state.running,
                minHeight = 52.dp,
                onClick = {
                    scope.launch {
                        engine.runBenchmark(ffPackage)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("benchmark_run_button"),
            )

            if (state.before != null || state.after != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TunerColors.bg.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    state.before?.let { b ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            MonoText(text = "BEFORE", style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold), color = TunerColors.textMuted)
                            MonoText(text = b.formatSummary(), style = TunerType.monoSmall, color = TunerColors.textPrimary)
                        }
                    }
                    state.after?.let { a ->
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            MonoText(text = "AFTER (${a.statusText})", style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold), color = TunerColors.accent)
                            MonoText(text = a.formatSummary(), style = TunerType.monoSmall, color = TunerColors.accent)
                        }
                    }
                }
            } else {
                state.statusMessage?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.contains("OFFLINE") || msg.startsWith("FAILED")) TunerColors.warn else TunerColors.accent,
                    )
                }
            }
        }
    }
}
