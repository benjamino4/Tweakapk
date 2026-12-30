package dev.tuner.app.core.boost

import dev.tuner.app.core.profile.AutoProfileEngine
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class GameLaunchReport(
    val ok: Boolean,
    val summary: String,
    val steps: List<BoostStepLog>,
)

/**
 * One-tap Game Mode Launcher:
 * 1) Runs the existing 7-step [BoostOrchestrator.runGameBoost]
 * 2) Resolves the Free Fire launcher activity via `cmd package resolve-activity --brief <pkg>`
 * 3) Starts the game via `am start -n <pkg>/<activity>`
 * 4) Optionally applies the Free Fire Auto Profile when enabled.
 */
class GameLauncher(
    private val shellRouter: ShellRouter,
    private val boostOrchestrator: BoostOrchestrator,
    private val freeFireDetector: FreeFireDetector,
    private val autoProfileEngine: AutoProfileEngine,
    private val auditLog: AuditLogRepository,
) {
    suspend fun launchGameMode(
        ffPkgOverride: String? = null,
    ): GameLaunchReport = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            val offlineStep = BoostStepLog(
                label = "Backend",
                cmd = "shizuku",
                ok = false,
                stdout = "",
                stderr = "BACKEND OFFLINE — start Shizuku",
            )
            return@withContext GameLaunchReport(
                ok = false,
                summary = "BACKEND OFFLINE — start Shizuku",
                steps = listOf(offlineStep),
            )
        }

        val ffPkg = ffPkgOverride
            ?: freeFireDetector.detect(shellRouter)
            ?: freeFireDetector.detectedPackage.value
            ?: FreeFireDetector.DEFAULT_PACKAGE

        val allSteps = mutableListOf<BoostStepLog>()

        // 1) Run existing Game Boost sequence
        val boostLogs = boostOrchestrator.runGameBoost(ffPkg)
        allSteps += boostLogs

        // 2) Optional AutoProfile if enabled
        if (autoProfileEngine.ffConfig.value.enabled) {
            val autoRes = autoProfileEngine.applyFreeFireAutoProfile(ffPkg, testMode = false)
            allSteps += BoostStepLog(
                label = "Auto Profile",
                cmd = "applyFreeFireAutoProfile($ffPkg)",
                ok = autoRes.startsWith("OK"),
                stdout = autoRes,
                stderr = if (autoRes.startsWith("OK")) "" else autoRes,
            )
        }

        // 3) Resolve launcher activity
        val resolveCmd = "cmd package resolve-activity --brief $ffPkg"
        val resolveRes = shellRouter.exec(resolveCmd, 4_000L)
        val component = resolveRes.stdout
            .lineSequence()
            .map { it.trim() }
            .filter { it.contains('/') && !it.startsWith("priority=") }
            .lastOrNull()

        if (!resolveRes.isSuccess || component.isNullOrBlank()) {
            val reason = resolveRes.stderr.ifBlank { resolveRes.stdout.ifBlank { "activity not found" } }.take(60)
            allSteps += BoostStepLog(
                label = "Resolve Activity",
                cmd = resolveCmd,
                ok = false,
                stdout = resolveRes.stdout,
                stderr = reason,
            )
            val summary = "LAUNCH FAILED: $ffPkg ($reason)"
            auditLog.append(
                keyId = "launch.game_mode",
                oldValue = ffPkg,
                newValue = "FAILED",
                result = "FAILED",
                detail = summary,
                category = "LAUNCH",
            )
            return@withContext GameLaunchReport(ok = false, summary = summary, steps = allSteps)
        }

        allSteps += BoostStepLog(
            label = "Resolve Activity",
            cmd = resolveCmd,
            ok = true,
            stdout = component,
            stderr = "",
        )

        // 4) Launch Free Fire
        val startCmd = "am start -n $component"
        val startRes = shellRouter.exec(startCmd, 5_000L)
        val startOk = startRes.isSuccess && !startRes.stdout.contains("Error:", ignoreCase = true)
        allSteps += BoostStepLog(
            label = "Launch Game",
            cmd = startCmd,
            ok = startOk,
            stdout = startRes.stdout,
            stderr = startRes.stderr.ifBlank { if (!startOk) startRes.stdout.take(60).ifBlank { "exit ${startRes.exitCode}" } else "" },
        )

        val okCount = allSteps.count { it.ok }
        val summary = if (startOk) {
            "LAUNCHED $ffPkg · $okCount/${allSteps.size} steps OK"
        } else {
            "BOOST $okCount/${allSteps.size} · LAUNCH FAILED"
        }

        auditLog.append(
            keyId = "launch.game_mode",
            oldValue = ffPkg,
            newValue = component,
            result = if (startOk) "OK" else "FAILED",
            detail = summary,
            category = "LAUNCH",
        )

        GameLaunchReport(ok = startOk, summary = summary, steps = allSteps)
    }
}
