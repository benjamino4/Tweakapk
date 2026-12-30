package dev.tuner.app.core.boost

import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Per-step execution log entry produced by [BoostOrchestrator].
 */
data class BoostStepLog(
    val label: String,
    val cmd: String,
    val ok: Boolean,
    val stdout: String,
    val stderr: String,
) {
    val detail: String
        get() = if (ok) {
            "OK"
        } else {
            "FAILED: ${stderr.ifBlank { stdout.ifBlank { "command error" } }.take(60)}"
        }
}

/**
 * Orchestrates the exact 7-step GAME BOOST sequence and full RESTORE ALL reversal.
 */
class BoostOrchestrator(
    private val router: ShellRouter,
    private val registry: RegistryRepository,
) {
    companion object {
        fun gameBoostCommands(ffPkg: String): List<Pair<String, String>> = listOf(
            "Clear RAM" to "am kill-all",
            "Battery Saver Off" to "cmd battery saver false",
            "Fixed Perf Mode" to "cmd power set-fixed-performance-mode-enabled true",
            "Active Bucket" to "am set-standby-bucket $ffPkg active",
            "Ignore Doze" to "cmd deviceidle whitelist +$ffPkg",
            "Keep Alive" to "cmd appops set $ffPkg RUN_ANY_IN_BACKGROUND allow",
            "Touch Explore Off" to "settings put global touch_exploration_enabled 0",
        )

        fun fpsBoostPresetCommands(ffPkg: String): List<Pair<String, String>> = listOf(
            "Clear Background" to "am kill-all",
            "Battery Saver Off" to "cmd battery saver false",
            "Fixed Perf Mode" to "cmd power set-fixed-performance-mode-enabled true",
            "Active Bucket" to "am set-standby-bucket $ffPkg active",
            "Ignore Doze" to "cmd deviceidle whitelist +$ffPkg",
            "Keep Alive" to "cmd appops set $ffPkg RUN_ANY_IN_BACKGROUND allow",
            "Window Anim 0.5x" to "settings put global window_animation_scale 0.5",
            "Trans Anim 0.5x" to "settings put global transition_animation_scale 0.5",
            "Animator 0.5x" to "settings put global animator_duration_scale 0.5",
            "Touch Explore Off" to "settings put global touch_exploration_enabled 0",
        )

        fun restoreCommands(ffPkg: String): List<Pair<String, String>> = listOf(
            "Reset Keep Alive" to "cmd appops set $ffPkg RUN_ANY_IN_BACKGROUND default",
            "Bucket Working Set" to "am set-standby-bucket $ffPkg working_set",
            "Restore Doze" to "cmd deviceidle whitelist -$ffPkg",
            "Battery Saver Default" to "cmd battery saver true",
            "Fixed Perf Off" to "cmd power set-fixed-performance-mode-enabled false",
            "Window Anim 1.0x" to "settings put global window_animation_scale 1.0",
            "Trans Anim 1.0x" to "settings put global transition_animation_scale 1.0",
            "Animator 1.0x" to "settings put global animator_duration_scale 1.0",
            "Display DPI Reset" to "wm density reset",
        )
    }

    suspend fun runGameBoost(
        ffPkg: String,
        onStep: (BoostStepLog, List<BoostStepLog>) -> Unit = { _, _ -> },
    ): List<BoostStepLog> = withContext(Dispatchers.IO) {
        runSequence(gameBoostCommands(ffPkg), onStep)
    }

    suspend fun runFpsBoostPreset(
        ffPkg: String,
        onStep: (BoostStepLog, List<BoostStepLog>) -> Unit = { _, _ -> },
    ): List<BoostStepLog> = withContext(Dispatchers.IO) {
        runSequence(fpsBoostPresetCommands(ffPkg), onStep)
    }

    private suspend fun runSequence(
        commands: List<Pair<String, String>>,
        onStep: (BoostStepLog, List<BoostStepLog>) -> Unit,
    ): List<BoostStepLog> {
        val logs = mutableListOf<BoostStepLog>()
        for ((label, cmd) in commands) {
            val res = router.exec(cmd, 6_000L)
            val entry = BoostStepLog(
                label = label,
                cmd = cmd,
                ok = res.isSuccess,
                stdout = res.stdout,
                stderr = res.stderr.ifBlank { if (!res.isSuccess) "exit ${res.exitCode}" else "" },
            )
            logs += entry
            onStep(entry, logs.toList())
        }
        return logs
    }

    suspend fun restoreAll(
        ffPkg: String,
        frozenPkgs: Collection<String>,
        onStep: (BoostStepLog, List<BoostStepLog>) -> Unit = { _, _ -> },
    ): List<BoostStepLog> = withContext(Dispatchers.IO) {
        val logs = mutableListOf<BoostStepLog>()
        val targets = frozenPkgs
            .filterNot { DebloatCatalog.isProtected(it) }
            .distinct()

        for (pkg in targets) {
            val cmd = "pm enable $pkg"
            val res = router.exec(cmd, 4_000L)
            val entry = BoostStepLog(
                label = "Enable ${pkg.substringAfterLast('.')}",
                cmd = cmd,
                ok = res.isSuccess,
                stdout = res.stdout,
                stderr = res.stderr.ifBlank { if (!res.isSuccess) "exit ${res.exitCode}" else "" },
            )
            logs += entry
            onStep(entry, logs.toList())
        }

        for ((label, cmd) in restoreCommands(ffPkg)) {
            val res = router.exec(cmd, 4_000L)
            val entry = BoostStepLog(
                label = label,
                cmd = cmd,
                ok = res.isSuccess,
                stdout = res.stdout,
                stderr = res.stderr.ifBlank { if (!res.isSuccess) "exit ${res.exitCode}" else "" },
            )
            logs += entry
            onStep(entry, logs.toList())
        }

        val restored = registry.restoreAll()
        val stockOk = restored.values.all { it !is WriteResult.Failed }
        val stockEntry = BoostStepLog(
            label = "Restore Stock Keys",
            cmd = "registry.restoreAll()",
            ok = stockOk,
            stdout = "${restored.size} keys restored",
            stderr = if (stockOk) "" else "partial restore",
        )
        logs += stockEntry
        onStep(stockEntry, logs.toList())
        logs
    }
}
