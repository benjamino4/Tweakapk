package dev.tuner.app.core.shell

/**
 * Execution tier representing the active command backend.
 * Priority order: ROOT > SHIZUKU > EXPORT.
 */
enum class ShellTier {
    ROOT,
    SHIZUKU,
    EXPORT,
}

/**
 * Result of executing a single shell command.
 */
data class ShellResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
) {
    val isSuccess: Boolean
        get() = exitCode == 0
    val ok: Boolean
        get() = exitCode == 0
}
