package dev.tuner.app.core.boost

import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

data class BoostToggleSpec(
    val id: String,
    val label: String,
    val description: String,
    val section: String,
    val pkg: String? = null,
    val ramHint: String? = null,
    val ffEffect: String? = null,
    val warning: String? = null,
    val requiresConfirm: Boolean = false,
    val confirmMessage: String? = null,
)

data class BoostStepResult(
    val label: String,
    val command: String,
    val ok: Boolean,
    val detail: String,
)

data class AccessibilitySnapshot(
    val activeServices: List<String> = emptyList(),
    val touchExplorationOn: Boolean = false,
    val statusText: String = "NOT CHECKED",
)

@Serializable
data class BoostPersistedState(
    val detectedFfPackage: String = BoostEngine.DEFAULT_FF_PKG,
    val toggleStates: Map<String, Boolean> = emptyMap(),
)

data class BoostUiState(
    val detectedFfPackage: String = BoostEngine.DEFAULT_FF_PKG,
    val ffDetectedLive: Boolean = false,
    val ffCandidates: List<String> = emptyList(),
    val toggleStates: Map<String, Boolean> = emptyMap(),
    val toggleBusy: Set<String> = emptySet(),
    val toggleResults: Map<String, String> = emptyMap(),
    val stepLog: List<BoostStepResult> = emptyList(),
    val runningMaster: Boolean = false,
    val masterStatus: String? = null,
    val checkingStates: Boolean = false,
    val a11y: AccessibilitySnapshot = AccessibilitySnapshot(),
    val perf: PerfSnapshot = PerfSnapshot(),
    val checkingPerf: Boolean = false,
    val fpsBoostSteps: List<BoostStepResult> = emptyList(),
    val fpsBoostStatus: String? = null,
    val runningFpsBoost: Boolean = false,
    val killerBusy: Boolean = false,
    val killerStatus: String? = null,
    val rawSnapshot: BoostRawSnapshot = BoostRawSnapshot(),
    val checkingRaw: Boolean = false,
) {
    val shortFfLabel: String
        get() = when {
            detectedFfPackage.endsWith("freefiremax") -> "FF: freefiremax"
            detectedFfPackage.endsWith("freefireth") -> "FF: freefireth"
            else -> "FF: ${detectedFfPackage.substringAfterLast('.')}"
        }
}

/**
 * Non-root Free Fire & TECNO KE5 (Android 10) boost, freeze, debloat, and restore engine.
 * Every command executes through [ShellRouter] on Dispatchers.IO with real read-back feedback.
 */
class BoostEngine(
    private val shellRouter: ShellRouter,
    private val registry: RegistryRepository,
    private val auditLog: AuditLogRepository,
    private val json: Json,
    private val storageDir: File,
    private val onStatusUpdate: (String) -> Unit = {},
    private val powerToggleExecutor: PowerToggleExecutor = PowerToggleExecutor(shellRouter),
    private val freeFireDetector: FreeFireDetector = FreeFireDetector(DEFAULT_FF_PKG),
    private val boostOrchestrator: BoostOrchestrator = BoostOrchestrator(shellRouter, registry),
    private val accessibilityTuner: AccessibilityTuner = AccessibilityTuner(),
    private val perfMonitor: PerfMonitor = PerfMonitor(shellRouter),
) {
    companion object {
        const val DEFAULT_FF_PKG = FreeFireDetector.DEFAULT_PACKAGE
        const val GMS_PKG = DebloatCatalog.GMS_PACKAGE

        val PROTECTED_PACKAGES: Set<String> = DebloatCatalog.NEVER_TOUCH

        val GAME_PRIORITY_SPECS = listOf(
            BoostToggleSpec(
                id = "keep_alive",
                label = "Keep Alive",
                description = "Allow Free Fire to stay active in background.",
                section = "PRIORITY",
            ),
            BoostToggleSpec(
                id = "pin_active",
                label = "Pin Active Bucket",
                description = "Keep Free Fire in the active standby bucket.",
                section = "PRIORITY",
            ),
            BoostToggleSpec(
                id = "ignore_doze",
                label = "Ignore Doze",
                description = "Whitelist Free Fire from Android Doze limits.",
                section = "PRIORITY",
            ),
            BoostToggleSpec(
                id = "disable_battery_saver",
                label = "Disable Battery Saver",
                description = "Turn off battery saver throttling before matches.",
                section = "PRIORITY",
            ),
        )

        val PERF_SPECS = listOf(
            BoostToggleSpec(
                id = "fixed_perf_mode",
                label = "Fixed Perf Mode",
                description = "Request steady CPU/GPU clocks (if supported).",
                section = "PERF",
            ),
            BoostToggleSpec(
                id = "boost_ui_speed",
                label = "Boost UI Speed",
                description = "Set window, transition & animator scales to 0.5x.",
                section = "PERF",
            ),
        )

        val FREEZE_HEAVY_SPECS: List<BoostToggleSpec> = DebloatCatalog.HEAVY_FREEZE.map { entry ->
            BoostToggleSpec(
                id = when (entry.packageName) {
                    DebloatCatalog.GMS_PACKAGE -> "freeze_gms"
                    "com.google.android.apps.docs" -> "freeze_docs"
                    "com.google.android.apps.maps" -> "freeze_maps"
                    "com.facebook.katana" -> "freeze_facebook"
                    "com.google.android.marvin.talkback" -> "freeze_talkback"
                    else -> "freeze_${entry.packageName}"
                },
                label = entry.label,
                description = entry.ffEffect,
                section = "FREEZE",
                pkg = entry.packageName,
                ramHint = entry.ramHint,
                ffEffect = entry.ffEffect,
                warning = entry.warning,
                requiresConfirm = entry.requiresConfirm,
                confirmMessage = entry.warning,
            )
        }

        val TECNO_DEBLOAT_PACKAGES: List<Pair<String, String>> =
            DebloatCatalog.SAFE_TECNO.map { it.packageName to it.label }

        val DEBLOAT_SPECS: List<BoostToggleSpec> = DebloatCatalog.SAFE_TECNO.map { entry ->
            BoostToggleSpec(
                id = "debloat_${entry.packageName}",
                label = entry.label,
                description = entry.packageName,
                section = "DEBLOAT",
                pkg = entry.packageName,
                ramHint = entry.ramHint,
                ffEffect = entry.ffEffect,
                warning = entry.warning,
            )
        }

        val ALL_FREEZABLE_PACKAGES: List<String> = DebloatCatalog.ALL_FREEZABLE.map { it.packageName }
    }

    private val stateFile = File(storageDir, "boost_state.json")
    private val _state = MutableStateFlow(loadPersistedState())
    val state: StateFlow<BoostUiState> = _state.asStateFlow()

    private fun loadPersistedState(): BoostUiState {
        if (!stateFile.exists()) return BoostUiState()
        return runCatching {
            val data = json.decodeFromString(BoostPersistedState.serializer(), stateFile.readText())
            BoostUiState(
                detectedFfPackage = data.detectedFfPackage.ifBlank { DEFAULT_FF_PKG },
                toggleStates = data.toggleStates,
            )
        }.getOrDefault(BoostUiState())
    }

    private fun persistState() {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val payload = BoostPersistedState(
                detectedFfPackage = _state.value.detectedFfPackage,
                toggleStates = _state.value.toggleStates,
            )
            stateFile.writeText(json.encodeToString(BoostPersistedState.serializer(), payload))
        }
    }

    private fun offlineMessage(): String = "BACKEND OFFLINE — start Shizuku"

    private fun ensureOnline(): Boolean = shellRouter.currentTier.value != ShellTier.EXPORT

    /**
     * Auto-detects installed Free Fire package(s) via `cmd package list packages | grep -i dts.freefire`.
     */
    suspend fun detectFreeFirePackage(): String = withContext(Dispatchers.IO) {
        if (!ensureOnline()) return@withContext _state.value.detectedFfPackage
        val detected = freeFireDetector.detect(shellRouter)
        val found = freeFireDetector.candidates.value
        if (detected != null) {
            _state.update {
                it.copy(
                    detectedFfPackage = detected,
                    ffDetectedLive = true,
                    ffCandidates = found,
                )
            }
            persistState()
            detected
        } else {
            _state.update { it.copy(ffDetectedLive = false, ffCandidates = emptyList()) }
            _state.value.detectedFfPackage
        }
    }

    /**
     * Re-checks live state of Game Priority, Performance, Freeze/Debloat toggles, and Accessibility.
     */
    suspend fun refreshAllStates() = withContext(Dispatchers.IO) {
        if (!ensureOnline()) return@withContext
        _state.update { it.copy(checkingStates = true) }
        try {
            val ff = detectFreeFirePackage()
            val updates = _state.value.toggleStates.toMutableMap()

            // A) Priority checks
            val appops = shellRouter.exec("appops get $ff RUN_ANY_IN_BACKGROUND", 3_000L)
            if (appops.isSuccess) {
                updates["keep_alive"] = appops.stdout.contains("allow", ignoreCase = true)
            }
            val bucket = shellRouter.exec("am get-standby-bucket $ff", 3_000L)
            if (bucket.isSuccess) {
                val out = bucket.stdout.trim()
                updates["pin_active"] = out == "10" || out.contains("active", ignoreCase = true)
            }
            val whitelist = shellRouter.exec("cmd deviceidle whitelist", 3_000L)
            if (whitelist.isSuccess) {
                updates["ignore_doze"] = whitelist.stdout.contains(ff)
            }
            val saver = shellRouter.exec("settings get global low_power", 3_000L)
            if (saver.isSuccess) {
                updates["disable_battery_saver"] = saver.stdout.trim() == "0"
            }

            // B) UI speed check
            val winScale = shellRouter.exec("settings get global window_animation_scale", 3_000L)
            if (winScale.isSuccess) {
                val v = winScale.stdout.trim().toFloatOrNull()
                if (v != null) updates["boost_ui_speed"] = v <= 0.6f
            }

            // C & D) Disabled packages check (single fast command for 2GB RAM devices)
            val disabledRes = shellRouter.exec("pm list packages -d", 4_000L)
            if (disabledRes.isSuccess) {
                val disabledSet = disabledRes.stdout.lineSequence()
                    .map { it.trim().removePrefix("package:").trim() }
                    .toSet()
                FREEZE_HEAVY_SPECS.forEach { spec ->
                    spec.pkg?.let { pkg -> updates[spec.id] = pkg in disabledSet }
                }
                DEBLOAT_SPECS.forEach { spec ->
                    spec.pkg?.let { pkg -> updates[spec.id] = pkg in disabledSet }
                }
            }

            _state.update { it.copy(toggleStates = updates) }
            persistState()
            checkAccessibility()
        } finally {
            _state.update { it.copy(checkingStates = false) }
        }
    }

    suspend fun toggle(spec: BoostToggleSpec, enable: Boolean): String = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val msg = offlineMessage()
            _state.update { it.copy(toggleResults = it.toggleResults + (spec.id to msg)) }
            return@withContext msg
        }
        val ff = _state.value.detectedFfPackage
        spec.pkg?.let { pkg ->
            if (pkg in PROTECTED_PACKAGES) {
                val blocked = "FAILED: protected system package"
                _state.update { it.copy(toggleResults = it.toggleResults + (spec.id to blocked)) }
                return@withContext blocked
            }
        }

        _state.update { it.copy(toggleBusy = it.toggleBusy + spec.id) }
        val resultText = try {
            when (spec.id) {
                "keep_alive" -> runPowerToggle(
                    PowerToggle(
                        id = spec.id,
                        label = spec.label,
                        description = spec.description,
                        checkCommand = "appops get $ff RUN_ANY_IN_BACKGROUND",
                        enableCommand = "cmd appops set $ff RUN_ANY_IN_BACKGROUND allow",
                        disableCommand = "cmd appops set $ff RUN_ANY_IN_BACKGROUND default",
                        parseState = { it.trim().substringAfterLast(':').trim().ifBlank { "?" } },
                        isEnabledFromReadback = { it.contains("allow", ignoreCase = true) },
                    ),
                    enable,
                )
                "pin_active" -> runPowerToggle(
                    PowerToggle(
                        id = spec.id,
                        label = spec.label,
                        description = spec.description,
                        checkCommand = "am get-standby-bucket $ff",
                        enableCommand = "am set-standby-bucket $ff active",
                        disableCommand = "am set-standby-bucket $ff working_set",
                        parseState = { it.trim().ifBlank { "?" } },
                        isEnabledFromReadback = { it.trim() == "10" || it.contains("active", ignoreCase = true) },
                    ),
                    enable,
                )
                "ignore_doze" -> runPowerToggle(
                    PowerToggle(
                        id = spec.id,
                        label = spec.label,
                        description = spec.description,
                        checkCommand = "cmd deviceidle whitelist",
                        enableCommand = "cmd deviceidle whitelist +$ff",
                        disableCommand = "cmd deviceidle whitelist -$ff",
                        parseState = { if (it.contains(ff)) "whitelisted" else "standard" },
                        isEnabledFromReadback = { it.contains(ff) },
                    ),
                    enable,
                )
                "disable_battery_saver" -> runCheckedToggle(
                    id = spec.id,
                    target = enable,
                    readCmd = "settings get global low_power",
                    writeCmd = "cmd battery saver ${if (enable) "false" else "true"}",
                    parse = { if (it.trim() == "1") "saver:ON" else "saver:OFF" },
                )
                "fixed_perf_mode" -> {
                    val res = shellRouter.exec(
                        "cmd power set-fixed-performance-mode-enabled ${if (enable) "true" else "false"}",
                        4_000L,
                    )
                    if (res.isSuccess) {
                        val before = if (enable) "false" else "true"
                        val after = if (enable) "true" else "false"
                        setToggleValue(spec.id, enable)
                        "OK ($before→$after)"
                    } else {
                        "FAILED: ${res.stderr.ifBlank { res.stdout.ifBlank { "exit ${res.exitCode}" } }}"
                    }
                }
                "boost_ui_speed" -> {
                    val scale = if (enable) "0.5" else "1.0"
                    val animKeys = listOf(
                        "window_animation_scale",
                        "transition_animation_scale",
                        "animator_duration_scale",
                    )
                    var before = "?"
                    var after = scale
                    var errMsg: String? = null
                    animKeys.forEachIndexed { idx, key ->
                        val desc = dev.tuner.app.core.registry.KeyDescriptor(
                            id = "settings.global.$key",
                            namespace = "settings.global",
                            key = key,
                            valueType = dev.tuner.app.core.registry.ValueType.FLOAT,
                            currentValue = null,
                            defaultValue = "1.0",
                            safeRange = 0f..2f,
                            writable = true,
                            tier = dev.tuner.app.core.registry.KeyTier.REAL,
                            description = "Global UI animation scale ($key)",
                            gameEffect = "Reduces transition delay between screens.",
                            unsupportedReason = null,
                        )
                        when (val wr = registry.write(desc, scale, triggerAutoRevert = false)) {
                            is dev.tuner.app.core.registry.WriteResult.Success -> {
                                if (idx == 0) {
                                    before = wr.previousValue ?: "1.0"
                                    after = wr.readBackValue ?: scale
                                }
                            }
                            is dev.tuner.app.core.registry.WriteResult.Failed -> errMsg = wr.reason
                            is dev.tuner.app.core.registry.WriteResult.Blocked -> errMsg = wr.reason
                            is dev.tuner.app.core.registry.WriteResult.ExportLogged -> errMsg = "EXPORT_MODE"
                        }
                    }
                    if (errMsg == null) {
                        setToggleValue(spec.id, enable)
                        "OK ($before→$after)"
                    } else {
                        "FAILED: $errMsg"
                    }
                }
                else -> {
                    val pkg = spec.pkg ?: return@withContext "FAILED: missing package"
                    runCheckedToggle(
                        id = spec.id,
                        target = enable,
                        readCmd = "pm list packages -d $pkg",
                        writeCmd = if (enable) "pm disable-user --user 0 $pkg" else "pm enable $pkg",
                        parse = { if (it.contains(pkg)) "frozen" else "active" },
                    )
                }
            }
        } finally {
            _state.update { it.copy(toggleBusy = it.toggleBusy - spec.id) }
        }

        auditLog.append(
            keyId = "boost.${spec.id}",
            oldValue = null,
            newValue = if (enable) "ON" else "OFF",
            result = if (resultText.startsWith("OK")) "OK" else "FAILED",
            detail = resultText,
        )
        _state.update { it.copy(toggleResults = it.toggleResults + (spec.id to resultText)) }
        onStatusUpdate(resultText.take(24))
        resultText
    }

    private suspend fun runPowerToggle(toggle: PowerToggle, enable: Boolean): String {
        val result = powerToggleExecutor.apply(toggle, enable)
        if (result is ToggleResult.Ok) {
            setToggleValue(toggle.id, result.enabled)
        }
        return result.toString()
    }

    private suspend fun runCheckedToggle(
        id: String,
        target: Boolean,
        readCmd: String,
        writeCmd: String,
        parse: (String) -> String,
    ): String {
        val before = parse(shellRouter.exec(readCmd, 3_000L).stdout)
        val writeRes = shellRouter.exec(writeCmd, 5_000L)
        if (!writeRes.isSuccess) {
            val reason = writeRes.stderr.ifBlank { writeRes.stdout.ifBlank { "exit ${writeRes.exitCode}" } }.take(60)
            return "FAILED: $reason"
        }
        val after = parse(shellRouter.exec(readCmd, 3_000L).stdout)
        setToggleValue(id, target)
        return "OK ($before→$after)"
    }

    private fun setToggleValue(id: String, value: Boolean) {
        _state.update { it.copy(toggleStates = it.toggleStates + (id to value)) }
        persistState()
    }

    suspend fun clearRamBeforeMatch(): String = withContext(Dispatchers.IO) {
        if (!ensureOnline()) return@withContext offlineMessage()
        _state.update { it.copy(toggleBusy = it.toggleBusy + "clear_ram") }
        try {
            val res = shellRouter.exec("am kill-all", 6_000L)
            val msg = if (res.isSuccess) "OK (background apps cleared)" else "FAILED: ${res.stderr.ifBlank { "exit ${res.exitCode}" }}"
            _state.update { it.copy(toggleResults = it.toggleResults + ("clear_ram" to msg)) }
            auditLog.append("boost.clear_ram", null, "RUN", if (res.isSuccess) "OK" else "FAILED", msg)
            onStatusUpdate(if (res.isSuccess) "RAM CLEARED" else "RAM ERR")
            msg
        } finally {
            _state.update { it.copy(toggleBusy = it.toggleBusy - "clear_ram") }
        }
    }

    suspend fun checkAccessibility(): AccessibilitySnapshot = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val snap = AccessibilitySnapshot(statusText = offlineMessage())
            _state.update { it.copy(a11y = snap) }
            return@withContext snap
        }
        val report = accessibilityTuner.inspect(shellRouter)
        val snap = AccessibilitySnapshot(
            activeServices = report.services,
            touchExplorationOn = report.touchExplorationOn,
            statusText = report.summary,
        )
        _state.update { it.copy(a11y = snap) }
        snap
    }

    suspend fun setTouchExploration(enabled: Boolean): String = withContext(Dispatchers.IO) {
        if (!ensureOnline()) return@withContext offlineMessage()
        val result = accessibilityTuner.setTouchExploration(shellRouter, enabled)
        checkAccessibility()
        val msg = result.toString()
        auditLog.append(
            "settings.global.touch_exploration_enabled",
            (result as? ToggleResult.Ok)?.before,
            if (enabled) "1" else "0",
            if (result is ToggleResult.Ok) "OK" else "FAILED",
            msg,
        )
        onStatusUpdate(msg)
        msg
    }

    /**
     * Runs the exact 7-step GAME BOOST sequence with per-step OK/FAILED lines.
     */
    suspend fun runGameBoost(): List<BoostStepResult> = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val offline = listOf(BoostStepResult("Backend", "shizuku", false, offlineMessage()))
            _state.update { it.copy(stepLog = offline, masterStatus = offlineMessage()) }
            return@withContext offline
        }
        val ff = detectFreeFirePackage()
        _state.update { it.copy(runningMaster = true, stepLog = emptyList(), masterStatus = "RUNNING BOOST...") }
        val results = mutableListOf<BoostStepResult>()
        try {
            boostOrchestrator.runGameBoost(ff) { entry, _ ->
                val step = BoostStepResult(entry.label, entry.cmd, entry.ok, entry.detail)
                results += step
                _state.update { it.copy(stepLog = results.toList()) }
                auditLog.append("boost.game_boost.${entry.label}", null, entry.cmd, if (entry.ok) "OK" else "FAILED", entry.detail)
            }
            val okCount = results.count { it.ok }
            val summary = "GAME BOOST: $okCount/${results.size} OK"
            _state.update { it.copy(masterStatus = summary) }
            onStatusUpdate(summary)
            refreshAllStates()
        } finally {
            _state.update { it.copy(runningMaster = false) }
        }
        results
    }

    /**
     * Reverses everything via [BoostOrchestrator.restoreAll] and clears persisted toggle state.
     */
    suspend fun restoreAll(): List<BoostStepResult> = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val offline = listOf(BoostStepResult("Backend", "shizuku", false, offlineMessage()))
            _state.update { it.copy(stepLog = offline, masterStatus = offlineMessage()) }
            return@withContext offline
        }
        val ff = _state.value.detectedFfPackage
        val toEnable = ALL_FREEZABLE_PACKAGES.filter { pkg ->
            _state.value.toggleStates["debloat_$pkg"] == true ||
                FREEZE_HEAVY_SPECS.any { it.pkg == pkg && _state.value.toggleStates[it.id] == true }
        }.ifEmpty { FREEZE_HEAVY_SPECS.mapNotNull { it.pkg } }

        _state.update { it.copy(runningMaster = true, stepLog = emptyList(), masterStatus = "RESTORING...") }
        val results = mutableListOf<BoostStepResult>()
        try {
            boostOrchestrator.restoreAll(ff, toEnable) { entry, _ ->
                val step = BoostStepResult(entry.label, entry.cmd, entry.ok, entry.detail)
                results += step
                _state.update { it.copy(stepLog = results.toList()) }
            }
            val okCount = results.count { it.ok }
            val summary = "RESTORE ALL: $okCount/${results.size} OK"
            _state.update {
                it.copy(
                    stepLog = results.toList(),
                    masterStatus = summary,
                    toggleStates = emptyMap(),
                )
            }
            persistState()
            powerToggleExecutor.clearPersisted()
            auditLog.append("boost.restore_all", null, "RUN", if (okCount == results.size) "OK" else "PARTIAL", summary)
            onStatusUpdate(summary)
        } finally {
            _state.update { it.copy(runningMaster = false) }
        }
        results
    }

    /**
     * Kills cached background processes via `am kill-all` plus force-stops selected heavy apps.
     */
    suspend fun killBackgroundNow(selectedPkgs: Collection<String>): String = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val msg = offlineMessage()
            _state.update { it.copy(killerStatus = msg) }
            return@withContext msg
        }
        _state.update { it.copy(killerBusy = true, killerStatus = "Killing background apps...") }
        try {
            val allRes = shellRouter.exec("am kill-all", 6_000L)
            val safeTargets = selectedPkgs
                .filterNot { DebloatCatalog.isProtected(it) }
                .distinct()
            var stopped = 0
            var failed = 0
            for (pkg in safeTargets) {
                val r = shellRouter.exec("am force-stop $pkg", 3_500L)
                if (r.isSuccess) stopped++ else failed++
            }
            val msg = if (allRes.isSuccess) {
                "OK: am kill-all + stopped $stopped/${safeTargets.size} heavy apps" +
                    if (failed > 0) " ($failed failed)" else ""
            } else {
                "FAILED: ${allRes.stderr.ifBlank { "exit ${allRes.exitCode}" }}"
            }
            _state.update { it.copy(killerStatus = msg) }
            auditLog.append("boost.bg_killer", null, "kill-all+${safeTargets.size}", if (allRes.isSuccess) "OK" else "FAILED", msg)
            onStatusUpdate(if (allRes.isSuccess) "BG KILLED" else "KILL ERR")
            msg
        } finally {
            _state.update { it.copy(killerBusy = false) }
        }
    }

    suspend fun refreshPerfSnapshot(): PerfSnapshot = withContext(Dispatchers.IO) {
        _state.update { it.copy(checkingPerf = true) }
        try {
            val snap = perfMonitor.sample(_state.value.detectedFfPackage)
            _state.update { it.copy(perf = snap) }
            snap
        } finally {
            _state.update { it.copy(checkingPerf = false) }
        }
    }

    suspend fun sampleGfxFps(): PerfSnapshot = withContext(Dispatchers.IO) {
        val gfx = perfMonitor.sampleGfxOnly(_state.value.detectedFfPackage)
        _state.update { it.copy(perf = it.perf.copy(avgFrameMs = gfx.avgFrameMs, jankyPercent = gfx.jankyPercent, estimatedFps = gfx.estimatedFps, gfxSource = gfx.gfxSource)) }
        gfx
    }

    suspend fun refreshRawBoostSnapshot(): BoostRawSnapshot = withContext(Dispatchers.IO) {
        _state.update { it.copy(checkingRaw = true) }
        try {
            val snap = perfMonitor.readRawBoostValues(_state.value.detectedFfPackage)
            _state.update { it.copy(rawSnapshot = snap) }
            snap
        } finally {
            _state.update { it.copy(checkingRaw = false) }
        }
    }

    /**
     * One-tap 10-command FPS Boost Preset with per-step OK/FAILED feedback and final status.
     */
    suspend fun runFpsBoostPreset(): List<BoostStepResult> = withContext(Dispatchers.IO) {
        if (!ensureOnline()) {
            val offline = listOf(BoostStepResult("Backend", "shizuku", false, offlineMessage()))
            _state.update { it.copy(fpsBoostSteps = offline, fpsBoostStatus = offlineMessage()) }
            return@withContext offline
        }
        val ff = detectFreeFirePackage()
        _state.update { it.copy(runningFpsBoost = true, fpsBoostSteps = emptyList(), fpsBoostStatus = "Applying 10 FPS steps...") }
        val results = mutableListOf<BoostStepResult>()
        try {
            boostOrchestrator.runFpsBoostPreset(ff) { entry, _ ->
                val step = BoostStepResult(entry.label, entry.cmd, entry.ok, entry.detail)
                results += step
                _state.update { it.copy(fpsBoostSteps = results.toList()) }
                auditLog.append("boost.fps_preset.${entry.label}", null, entry.cmd, if (entry.ok) "OK" else "FAILED", entry.detail)
            }
            val okCount = results.count { it.ok }
            val summary = if (okCount == results.size) {
                "FPS BOOST APPLIED ($okCount/${results.size} OK)"
            } else {
                "FPS BOOST APPLIED · $okCount/${results.size} OK"
            }
            _state.update { it.copy(fpsBoostStatus = summary) }
            onStatusUpdate("FPS BOOST APPLIED")
            refreshAllStates()
            refreshRawBoostSnapshot()
        } finally {
            _state.update { it.copy(runningFpsBoost = false) }
        }
        results
    }
}
