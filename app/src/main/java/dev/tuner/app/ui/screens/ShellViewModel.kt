package dev.tuner.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.shell.CommandLibrary
import dev.tuner.app.core.shell.CommandSuggestion
import dev.tuner.app.core.shell.Safety
import dev.tuner.app.core.shell.SafetyVerdict
import dev.tuner.app.core.shell.ScriptRepository
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellScript
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.shell.StreamKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong

enum class TermLineKind {
    CMD,
    STDOUT,
    STDERR,
    SYSTEM,
}

data class TermLine(
    val id: Long,
    val kind: TermLineKind,
    val text: String,
)

data class ShellUiState(
    val lines: List<TermLine> = emptyList(),
    val input: String = "",
    val running: Boolean = false,
    val history: List<String> = emptyList(),
    val historyCursor: Int = -1,
    val suggestions: List<CommandSuggestion> = CommandLibrary.baseCommands.take(8),
    val pendingConfirm: SafetyVerdict.RequiresConfirm? = null,
    val showScriptsDialog: Boolean = false,
    val showExportDialog: Boolean = false,
    val lastExportPath: String? = null,
)

class ShellViewModel(
    private val shellRouter: ShellRouter,
    private val registryRepository: RegistryRepository,
    private val safety: Safety,
    private val scriptRepository: ScriptRepository,
    private val exportDir: File? = null,
) : ViewModel() {

    val currentTier: StateFlow<ShellTier> = shellRouter.currentTier
    val expertMode: StateFlow<Boolean> = safety.expertMode
    val scripts: StateFlow<List<ShellScript>> = scriptRepository.scripts

    private val lineIdGen = AtomicLong(1L)
    private var activeJob: Job? = null

    private val _uiState = MutableStateFlow(ShellUiState())
    val uiState: StateFlow<ShellUiState> = _uiState.asStateFlow()

    init {
        appendLine(
            TermLineKind.SYSTEM,
            "TUNER SHELL READY // TIER=${shellRouter.currentTier.value.name} // EXPERT=${safety.expertMode.value}",
        )
        refreshSuggestions("")
    }

    fun onInputChanged(next: String) {
        _uiState.update { it.copy(input = next, historyCursor = -1) }
        refreshSuggestions(next)
    }

    fun applySuggestion(suggestion: CommandSuggestion) {
        _uiState.update { it.copy(input = suggestion.insertText, historyCursor = -1) }
        refreshSuggestions(suggestion.insertText)
    }

    fun historyUp() {
        val state = _uiState.value
        if (state.history.isEmpty()) return
        val nextCursor = if (state.historyCursor == -1) {
            state.history.lastIndex
        } else {
            (state.historyCursor - 1).coerceAtLeast(0)
        }
        val cmd = state.history[nextCursor]
        _uiState.update { it.copy(input = cmd, historyCursor = nextCursor) }
        refreshSuggestions(cmd)
    }

    fun historyDown() {
        val state = _uiState.value
        if (state.history.isEmpty() || state.historyCursor == -1) return
        val nextCursor = state.historyCursor + 1
        if (nextCursor > state.history.lastIndex) {
            _uiState.update { it.copy(input = "", historyCursor = -1) }
            refreshSuggestions("")
        } else {
            val cmd = state.history[nextCursor]
            _uiState.update { it.copy(input = cmd, historyCursor = nextCursor) }
            refreshSuggestions(cmd)
        }
    }

    fun setExpertMode(enabled: Boolean) {
        safety.setExpertMode(enabled)
        appendLine(
            TermLineKind.SYSTEM,
            "SAFETY: EXPERT_MODE=${if (enabled) "ON (confirmations enabled)" else "OFF (strict blocklist)"}",
        )
    }

    fun submitInput() {
        val cmd = _uiState.value.input.trim()
        if (cmd.isEmpty()) return
        _uiState.update { state ->
            val updatedHistory = if (state.history.lastOrNull() == cmd) state.history else state.history + cmd
            state.copy(input = "", history = updatedHistory, historyCursor = -1)
        }
        refreshSuggestions("")
        executeWithSafety(cmd)
    }

    private fun executeWithSafety(cmd: String) {
        val tier = shellRouter.currentTier.value
        when (val verdict = safety.evaluate(cmd, tier)) {
            SafetyVerdict.Allowed -> launchCommand(cmd)
            is SafetyVerdict.RequiresConfirm -> {
                _uiState.update { it.copy(pendingConfirm = verdict) }
            }
            is SafetyVerdict.Blocked -> {
                appendLine(TermLineKind.STDERR, "[BLOCKED:${verdict.ruleId}] ${verdict.reason}")
                appendLine(TermLineKind.STDERR, "CMD: ${verdict.command}")
            }
        }
    }

    fun confirmPendingCommand() {
        val pending = _uiState.value.pendingConfirm ?: return
        _uiState.update { it.copy(pendingConfirm = null) }
        launchCommand(pending.command)
    }

    fun cancelPendingCommand() {
        val pending = _uiState.value.pendingConfirm ?: return
        _uiState.update { it.copy(pendingConfirm = null) }
        appendLine(TermLineKind.SYSTEM, "CANCELLED: ${pending.command}")
    }

    private fun launchCommand(cmd: String) {
        activeJob?.cancel()
        appendLine(TermLineKind.CMD, "$ $cmd")
        _uiState.update { it.copy(running = true) }

        activeJob = viewModelScope.launch {
            val result = shellRouter.execStreaming(cmd) { streamKind, line ->
                val kind = when (streamKind) {
                    StreamKind.STDOUT -> TermLineKind.STDOUT
                    StreamKind.STDERR -> TermLineKind.STDERR
                }
                appendLine(kind, line)
            }
            appendLine(
                TermLineKind.SYSTEM,
                "[exit=${result.exitCode} | ${result.durationMs}ms | adb: ${CommandLibrary.formatAdbCommand(cmd)}]",
            )
            _uiState.update { it.copy(running = false) }
        }
    }

    fun stopRunning() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update { it.copy(running = false) }
        appendLine(TermLineKind.SYSTEM, "[STOPPED BY USER]")
    }

    fun clearOutput() {
        _uiState.update { it.copy(lines = emptyList()) }
        appendLine(TermLineKind.SYSTEM, "TERMINAL CLEARED")
    }

    fun openScriptsDialog() {
        _uiState.update { it.copy(showScriptsDialog = true) }
    }

    fun closeScriptsDialog() {
        _uiState.update { it.copy(showScriptsDialog = false) }
    }

    fun saveScript(name: String, rawCommands: String, delayMs: Long) {
        val cmds = rawCommands.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (cmds.isEmpty()) return
        val script = scriptRepository.saveScript(name, cmds, delayMs)
        appendLine(TermLineKind.SYSTEM, "SCRIPT SAVED: ${script.name} (${script.commands.size} cmds, ${script.stepDelayMs}ms delay)")
    }

    fun saveHistoryAsScript(name: String, delayMs: Long) {
        val hist = _uiState.value.history
        if (hist.isEmpty()) return
        val script = scriptRepository.saveScript(name, hist, delayMs)
        appendLine(TermLineKind.SYSTEM, "SCRIPT SAVED FROM HISTORY: ${script.name} (${script.commands.size} cmds)")
    }

    fun deleteScript(id: String) {
        scriptRepository.deleteScript(id)
        appendLine(TermLineKind.SYSTEM, "SCRIPT DELETED")
    }

    fun runScript(script: ShellScript) {
        _uiState.update { it.copy(showScriptsDialog = false, running = true) }
        activeJob?.cancel()
        appendLine(TermLineKind.SYSTEM, "=== SCRIPT START: ${script.name} (${script.commands.size} steps) ===")

        activeJob = viewModelScope.launch {
            scriptRepository.runScript(
                script = script,
                execFn = { cmd ->
                    val tier = shellRouter.currentTier.value
                    when (val verdict = safety.evaluate(cmd, tier)) {
                        SafetyVerdict.Allowed -> {
                            appendLine(TermLineKind.CMD, "$ $cmd")
                            shellRouter.execStreaming(cmd) { streamKind, line ->
                                appendLine(
                                    if (streamKind == StreamKind.STDOUT) TermLineKind.STDOUT else TermLineKind.STDERR,
                                    line,
                                )
                            }
                        }
                        is SafetyVerdict.Blocked -> {
                            appendLine(TermLineKind.STDERR, "[BLOCKED:${verdict.ruleId}] ${verdict.reason}")
                            dev.tuner.app.core.shell.ShellResult("", verdict.reason, -2, 0L)
                        }
                        is SafetyVerdict.RequiresConfirm -> {
                            val msg = "SKIPPED_IN_SCRIPT: ${verdict.ruleId} requires manual confirmation."
                            appendLine(TermLineKind.STDERR, msg)
                            dev.tuner.app.core.shell.ShellResult("", msg, -2, 0L)
                        }
                    }
                },
                onStep = { log ->
                    appendLine(
                        TermLineKind.SYSTEM,
                        "[step ${log.stepIndex}/${log.totalSteps}] exit=${log.result.exitCode} ${log.result.durationMs}ms",
                    )
                },
            )
            appendLine(TermLineKind.SYSTEM, "=== SCRIPT DONE: ${script.name} ===")
            _uiState.update { it.copy(running = false) }
        }
    }

    fun openExportDialog() {
        _uiState.update { it.copy(showExportDialog = true, lastExportPath = null) }
    }

    fun closeExportDialog() {
        _uiState.update { it.copy(showExportDialog = false) }
    }

    fun buildFullLogText(): String {
        return _uiState.value.lines.joinToString("\n") { it.text }
    }

    fun exportLogToFile() {
        val dir = exportDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "tuner_shell_${System.currentTimeMillis()}.log")
            file.writeText(buildFullLogText())
            file.absolutePath
        }.onSuccess { path ->
            _uiState.update { it.copy(lastExportPath = path) }
            appendLine(TermLineKind.SYSTEM, "LOG EXPORTED -> $path")
        }.onFailure { err ->
            appendLine(TermLineKind.STDERR, "EXPORT ERROR: ${err.message}")
        }
    }

    private fun refreshSuggestions(input: String) {
        val knownKeys = registryRepository.keys.value.map { it.id }
        val services = registryRepository.cmdServices.value
        val next = CommandLibrary.suggest(
            input = input,
            knownKeys = knownKeys,
            enumeratedServices = services,
        )
        _uiState.update { it.copy(suggestions = next) }
    }

    private fun appendLine(kind: TermLineKind, text: String) {
        val next = TermLine(id = lineIdGen.getAndIncrement(), kind = kind, text = text)
        _uiState.update { state ->
            val trimmed = (state.lines + next).takeLast(1200)
            state.copy(lines = trimmed)
        }
    }
}
