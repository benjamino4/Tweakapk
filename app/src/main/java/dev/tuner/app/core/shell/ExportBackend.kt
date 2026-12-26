package dev.tuner.app.core.shell

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

data class ExportedCommand(
    val timestampMs: Long,
    val command: String,
)

/**
 * Fallback backend when neither ROOT nor SHIZUKU is available.
 * Never executes anything; logs every command for PC/ADB script export.
 */
class ExportBackend : ShellBackend {

    companion object {
        const val EXPORT_MESSAGE = "EXPORT_MODE: command logged, not executed"
    }

    private val _loggedCommands = MutableStateFlow<List<ExportedCommand>>(emptyList())
    val loggedCommands: StateFlow<List<ExportedCommand>> = _loggedCommands.asStateFlow()

    override suspend fun isAvailable(): Boolean = true

    override suspend fun exec(cmd: String): ShellResult {
        record(cmd)
        return ShellResult(
            stdout = "",
            stderr = EXPORT_MESSAGE,
            exitCode = -1,
            durationMs = 0L,
        )
    }

    override suspend fun exec(cmd: String, timeoutMs: Long): ShellResult = exec(cmd)

    override fun stream(cmd: String): Flow<String> = flow {
        record(cmd)
        emit(EXPORT_MESSAGE)
    }

    override fun tier(): ShellTier = ShellTier.EXPORT

    fun exportCommands(): List<String> = _loggedCommands.value.map { it.command }

    fun clearLog() {
        _loggedCommands.value = emptyList()
    }

    fun buildExportScript(): String {
        val entries = _loggedCommands.value
        return buildString {
            appendLine("#!/system/bin/sh")
            appendLine("# TUNER exported command script (${entries.size} commands)")
            entries.forEach { entry ->
                appendLine(entry.command)
            }
        }
    }

    private fun record(cmd: String) {
        val entry = ExportedCommand(
            timestampMs = System.currentTimeMillis(),
            command = cmd,
        )
        _loggedCommands.update { it + entry }
    }
}
