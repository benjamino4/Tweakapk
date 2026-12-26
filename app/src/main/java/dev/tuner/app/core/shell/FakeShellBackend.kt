package dev.tuner.app.core.shell

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Deterministic fake shell backend for unit tests and Compose previews.
 */
class FakeShellBackend(
    private val fakeTier: ShellTier = ShellTier.SHIZUKU,
    private val available: Boolean = true,
    private val cannedResponses: Map<String, ShellResult> = emptyMap(),
    private val defaultHandler: (String) -> ShellResult = { cmd ->
        ShellResult(
            stdout = "FAKE_OUT: $cmd",
            stderr = "",
            exitCode = 0,
            durationMs = 1L,
        )
    },
) : ShellBackend {

    val executedCommands: MutableList<String> = mutableListOf()

    override suspend fun isAvailable(): Boolean = available

    override suspend fun exec(cmd: String): ShellResult {
        executedCommands += cmd
        if (!available) {
            return ShellResult(
                stdout = "",
                stderr = "FAKE_UNAVAILABLE: ${fakeTier.name}",
                exitCode = -1,
                durationMs = 0L,
            )
        }
        return cannedResponses[cmd] ?: defaultHandler(cmd)
    }

    override fun stream(cmd: String): Flow<String> = flow {
        val result = exec(cmd)
        if (result.stdout.isNotEmpty()) {
            result.stdout.lines().forEach { emit(it) }
        } else if (result.stderr.isNotEmpty()) {
            result.stderr.lines().forEach { emit(it) }
        }
    }

    override fun tier(): ShellTier = fakeTier
}
