package dev.tuner.app.core.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ShellRouterState(
    val currentTier: ShellTier = ShellTier.EXPORT,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val probing: Boolean = false,
) {
    val isUnlocked: Boolean
        get() = currentTier == ShellTier.SHIZUKU
}

/**
 * Selects active shell backend by strict priority: SHIZUKU > EXPORT.
 * Exposes live tier/status flows and re-probes on demand or app resume.
 */
class ShellRouter(
    private val shizukuBackend: ShellBackend,
    private val exportBackend: ShellBackend,
    private val scope: CoroutineScope,
    private val onStatusSynced: (
        tier: ShellTier,
        adbConnected: Boolean,
        lastCommandStatus: String?,
    ) -> Unit = { _, _, _ -> },
    private val onCommandLogged: (command: String, output: String) -> Unit = { _, _ -> },
) {
    private val probeMutex = Mutex()

    private val _currentTier = MutableStateFlow(ShellTier.EXPORT)
    val currentTier: StateFlow<ShellTier> = _currentTier.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _routerState = MutableStateFlow(ShellRouterState())
    val routerState: StateFlow<ShellRouterState> = _routerState.asStateFlow()

    private val _activeBackendRef = MutableStateFlow<ShellBackend>(exportBackend)

    val activeBackend: ShellBackend
        get() = _activeBackendRef.value

    val exportBackendTyped: ExportBackend?
        get() = exportBackend as? ExportBackend

    val shizukuBackendTyped: ShizukuBackend?
        get() = shizukuBackend as? ShizukuBackend

    fun bindLifecycle() {
        shizukuBackendTyped?.registerListeners()
        scope.launch(Dispatchers.IO) {
            reprobe()
        }
    }

    fun unbindLifecycle() {
        shizukuBackendTyped?.unregisterListeners()
    }

    fun requestShizukuPermission() {
        shizukuBackendTyped?.requestPermission()
    }

    suspend fun reprobe(): ShellTier = probeMutex.withLock {
        _routerState.value = _routerState.value.copy(probing = true)

        val shizukuAvailable = runCatching { shizukuBackend.isAvailable() }.getOrDefault(false)

        val chosen: ShellBackend = if (shizukuAvailable) shizukuBackend else exportBackend

        val tier = chosen.tier()
        _activeBackendRef.value = chosen
        _currentTier.value = tier
        _ready.value = tier != ShellTier.EXPORT

        val shizukuStatus = shizukuBackendTyped?.status?.value
            ?: if (shizukuAvailable) ShizukuStatus.GRANTED else ShizukuStatus.NOT_RUNNING

        _routerState.value = ShellRouterState(
            currentTier = tier,
            shizukuStatus = shizukuStatus,
            probing = false,
        )

        onStatusSynced(tier, shizukuAvailable, null)
        tier
    }

    suspend fun exec(cmd: String): ShellResult = withContext(Dispatchers.IO) {
        val result = activeBackend.exec(cmd)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "SHIZUKU_OFFLINE"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            label,
        )
        onCommandLogged(cmd, summarizeOutput(tier, result))
        result
    }

    suspend fun exec(cmd: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        val result = activeBackend.exec(cmd, timeoutMs)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "SHIZUKU_OFFLINE"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            label,
        )
        onCommandLogged(cmd, summarizeOutput(tier, result))
        result
    }

    suspend fun execStreaming(
        cmd: String,
        onLine: (StreamKind, String) -> Unit,
    ): ShellResult {
        val result = activeBackend.execStreaming(cmd, onLine)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "SHIZUKU_OFFLINE"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            label,
        )
        onCommandLogged(cmd, summarizeOutput(tier, result))
        return result
    }

    private fun summarizeOutput(tier: ShellTier, result: ShellResult): String {
        if (tier == ShellTier.EXPORT) return "SHIZUKU_OFFLINE"
        if (result.isSuccess) {
            val line = result.stdout.trim().lineSequence().firstOrNull()?.take(48).orEmpty()
            return if (line.isNotEmpty()) "OK · $line" else "OK (0) ${result.durationMs}ms"
        }
        val err = result.stderr.trim().lineSequence().firstOrNull()?.take(48).orEmpty()
        return if (err.isNotEmpty()) "FAILED: $err" else "FAILED (exit ${result.exitCode})"
    }

    fun stream(cmd: String): Flow<String> {
        return activeBackend.stream(cmd).flowOn(Dispatchers.IO)
    }
}
