package dev.tuner.app.core.boost

import dev.tuner.app.core.shell.ShellRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AccessibilityReport(
    val count: Int,
    val services: List<String>,
    val touchExplorationOn: Boolean,
) {
    val summary: String
        get() = "$count active · touch_explore=${if (touchExplorationOn) "1" else "0"}"
}

/**
 * Safe non-root accessibility inspector and touch-exploration toggle.
 * Never blindly clears `enabled_accessibility_services`.
 */
class AccessibilityTuner {
    suspend fun activeServices(router: ShellRouter): List<String> = withContext(Dispatchers.IO) {
        val res = router.exec("settings get secure enabled_accessibility_services", 3_000L)
        if (!res.isSuccess) return@withContext emptyList()
        parseServices(res.stdout)
    }

    suspend fun inspect(router: ShellRouter): AccessibilityReport = withContext(Dispatchers.IO) {
        val services = activeServices(router)
        val exploreRes = router.exec("settings get global touch_exploration_enabled", 3_000L)
        val exploreOn = exploreRes.isSuccess && exploreRes.stdout.trim() == "1"
        AccessibilityReport(
            count = services.size,
            services = services,
            touchExplorationOn = exploreOn,
        )
    }

    suspend fun disableTouchExploration(router: ShellRouter): ToggleResult = withContext(Dispatchers.IO) {
        setTouchExploration(router, enabled = false)
    }

    suspend fun setTouchExploration(router: ShellRouter, enabled: Boolean): ToggleResult = withContext(Dispatchers.IO) {
        val before = router.exec("settings get global touch_exploration_enabled", 3_000L)
            .stdout.trim().ifBlank { "0" }
        val target = if (enabled) "1" else "0"
        val writeRes = router.exec("settings put global touch_exploration_enabled $target", 3_000L)
        if (!writeRes.isSuccess) {
            return@withContext ToggleResult.Failed(
                writeRes.stderr.ifBlank { writeRes.stdout.ifBlank { "exit ${writeRes.exitCode}" } },
            )
        }
        val after = router.exec("settings get global touch_exploration_enabled", 3_000L)
            .stdout.trim().ifBlank { target }
        ToggleResult.Ok(before = before, after = after, enabled = enabled)
    }

    internal fun parseServices(rawOutput: String): List<String> {
        val raw = rawOutput.trim()
        if (raw.isBlank() || raw.equals("null", ignoreCase = true)) return emptyList()
        return raw.split(':').map { it.trim() }.filter { it.isNotBlank() }
    }
}
