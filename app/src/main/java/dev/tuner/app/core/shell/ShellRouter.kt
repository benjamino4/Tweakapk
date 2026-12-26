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

data class ShellRouterState(
    val currentTier: ShellTier = ShellTier.EXPORT,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val rootStatus: RootStatus = RootStatus.UNCHECKED,
    val probing: Boolean = false,
) {
    val isUnlocked: Boolean
        get() = currentTier == ShellTier.ROOT || currentTier == ShellTier.SHIZUKU
}

/**
 * Selects active shell backend by strict priority: ROOT > SHIZUKU > EXPORT.
 * Exposes live tier/status flows and re-probes on demand or app resume.
 */
class ShellRouter(
    private val rootBackend: ShellBackend,
    private val shizukuBackend: ShellBackend,
    private val exportBackend: ShellBackend,
    private val scope: CoroutineScope,
    private val onStatusSynced: (
        tier: ShellTier,
        adbConnected: Boolean,
        rootAvailable: Boolean,
        lastCommandStatus: String?,
    ) -> Unit = { _, _, _, _ -> },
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

    val rootBackendTyped: RootBackend?
        get() = rootBackend as? RootBackend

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

    fun requestRootProbe() {
        scope.launch(Dispatchers.IO) {
            rootBackendTyped?.probeRoot(allowPrompt = true)
            reprobe()
        }
    }

    suspend fun reprobe(): ShellTier = probeMutex.withLock {
        _routerState.value = _routerState.value.copy(probing = true)

        val rootAvailable = runCatching { rootBackend.isAvailable() }.getOrDefault(false)
        val shizukuAvailable = runCatching { shizukuBackend.isAvailable() }.getOrDefault(false)

        val chosen: ShellBackend = when {
            rootAvailable -> rootBackend
            shizukuAvailable -> shizukuBackend
            else -> exportBackend
        }

        val tier = chosen.tier()
        _activeBackendRef.value = chosen
        _currentTier.value = tier
        _ready.value = tier != ShellTier.EXPORT

        val shizukuStatus = shizukuBackendTyped?.status?.value
            ?: if (shizukuAvailable) ShizukuStatus.GRANTED else ShizukuStatus.NOT_RUNNING
        val rootStatus = rootBackendTyped?.status?.value
            ?: if (rootAvailable) RootStatus.AVAILABLE else RootStatus.UNAVAILABLE

        _routerState.value = ShellRouterState(
            currentTier = tier,
            shizukuStatus = shizukuStatus,
            rootStatus = rootStatus,
            probing = false,
        )

        onStatusSynced(tier, shizukuAvailable, rootAvailable, null)
        tier
    }

    suspend fun exec(cmd: String): ShellResult {
        val result = activeBackend.exec(cmd)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "EXPORT(-1)"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            _routerState.value.rootStatus == RootStatus.AVAILABLE,
            label,
        )
        return result
    }

    suspend fun exec(cmd: String, timeoutMs: Long): ShellResult {
        val result = activeBackend.exec(cmd, timeoutMs)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "EXPORT(-1)"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            _routerState.value.rootStatus == RootStatus.AVAILABLE,
            label,
        )
        return result
    }

    suspend fun execStreaming(
        cmd: String,
        onLine: (StreamKind, String) -> Unit,
    ): ShellResult {
        val result = activeBackend.execStreaming(cmd, onLine)
        val tier = activeBackend.tier()
        val label = when {
            tier == ShellTier.EXPORT -> "EXPORT(-1)"
            result.isSuccess -> "OK(0) ${result.durationMs}ms"
            else -> "ERR(${result.exitCode}) ${result.durationMs}ms"
        }
        onStatusSynced(
            tier,
            _routerState.value.shizukuStatus == ShizukuStatus.GRANTED,
            _routerState.value.rootStatus == RootStatus.AVAILABLE,
            label,
        )
        return result
    }

    fun stream(cmd: String): Flow<String> {
        return activeBackend.stream(cmd).flowOn(Dispatchers.IO)
    }
}
