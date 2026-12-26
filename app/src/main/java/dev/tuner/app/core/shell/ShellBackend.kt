package dev.tuner.app.core.shell

import kotlinx.coroutines.flow.Flow

enum class StreamKind {
    STDOUT,
    STDERR,
}

/**
 * Unified shell execution contract across Shizuku, Root (libsu), and Export backends.
 */
interface ShellBackend {
    suspend fun isAvailable(): Boolean
    suspend fun exec(cmd: String): ShellResult
    suspend fun exec(cmd: String, timeoutMs: Long): ShellResult = exec(cmd)
    fun stream(cmd: String): Flow<String>
    fun tier(): ShellTier

    /**
     * Streams stdout/stderr lines while returning final ShellResult (exitCode + durationMs).
     * Default implementation delegates to exec() and emits completed lines.
     */
    suspend fun execStreaming(
        cmd: String,
        onLine: (StreamKind, String) -> Unit,
    ): ShellResult {
        val result = exec(cmd)
        if (result.stdout.isNotEmpty()) {
            result.stdout.lineSequence().forEach { onLine(StreamKind.STDOUT, it) }
        }
        if (result.stderr.isNotEmpty()) {
            result.stderr.lineSequence().forEach { onLine(StreamKind.STDERR, it) }
        }
        return result
    }
}
