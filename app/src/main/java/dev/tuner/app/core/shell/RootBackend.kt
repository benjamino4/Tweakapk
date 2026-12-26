package dev.tuner.app.core.shell

import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

enum class RootStatus {
    UNCHECKED,
    AVAILABLE,
    DENIED,
    UNAVAILABLE,
}

/**
 * Optional root shell executor powered by com.github.topjohnwu.libsu:core 5.2.2.
 * All probing and I/O runs strictly on Dispatchers.IO.
 */
class RootBackend : ShellBackend {

    private val _status = MutableStateFlow(RootStatus.UNCHECKED)
    val status: StateFlow<RootStatus> = _status.asStateFlow()

    private val directExecutor = Executor { runnable -> runnable.run() }

    /**
     * Checks cached root status without triggering a blocking su prompt if already known.
     */
    fun cachedStatus(): RootStatus = _status.value

    suspend fun probeRoot(allowPrompt: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val granted = runCatching {
            val cached = Shell.isAppGrantedRoot()
            when {
                cached == true -> true
                cached == false -> false
                !allowPrompt -> {
                    // Check already-open shell without forcing an intrusive su dialog on launch
                    Shell.getCachedShell()?.isRoot == true
                }
                else -> Shell.getShell().isRoot
            }
        }.getOrDefault(false)

        _status.value = when {
            granted -> RootStatus.AVAILABLE
            Shell.isAppGrantedRoot() == false -> RootStatus.DENIED
            else -> RootStatus.UNAVAILABLE
        }
        granted
    }

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        val available = runCatching {
            if (Shell.isAppGrantedRoot() == true) {
                true
            } else {
                Shell.getCachedShell()?.isRoot == true
            }
        }.getOrDefault(false)

        _status.value = when {
            available -> RootStatus.AVAILABLE
            Shell.isAppGrantedRoot() == false -> RootStatus.DENIED
            else -> RootStatus.UNAVAILABLE
        }
        available
    }

    override suspend fun exec(cmd: String): ShellResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!probeRoot(allowPrompt = true)) {
            return@withContext ShellResult(
                stdout = "",
                stderr = "ROOT_UNAVAILABLE: ${_status.value.name}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        }

        runCatching {
            val out = ArrayList<String>()
            val err = ArrayList<String>()
            val result = Shell.cmd(cmd).to(out, err).exec()
            ShellResult(
                stdout = result.out.joinToString("\n"),
                stderr = result.err.joinToString("\n"),
                exitCode = result.code,
                durationMs = System.currentTimeMillis() - startMs,
            )
        }.getOrElse { t ->
            ShellResult(
                stdout = "",
                stderr = "ROOT_ERROR: ${t.message ?: t::class.java.simpleName}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        }
    }

    override suspend fun exec(cmd: String, timeoutMs: Long): ShellResult {
        val startMs = System.currentTimeMillis()
        return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            exec(cmd)
        } ?: ShellResult(
            stdout = "",
            stderr = "TIMEOUT after ${timeoutMs}ms",
            exitCode = -2,
            durationMs = System.currentTimeMillis() - startMs,
        )
    }

    override fun stream(cmd: String): Flow<String> = callbackFlow {
        if (!probeRoot(allowPrompt = true)) {
            trySend("ROOT_UNAVAILABLE: ${_status.value.name}")
            close()
            return@callbackFlow
        }

        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val callbackList = object : CallbackList<String>(directExecutor) {
            override fun onAddElement(e: String) {
                if (!cancelled.get() && !isClosedForSend) {
                    trySend(e)
                }
            }
        }
        val errList = ArrayList<String>()

        val future = runCatching {
            Shell.cmd(cmd).to(callbackList, errList).enqueue()
        }.getOrElse { t ->
            trySend("ROOT_ERROR: ${t.message ?: t::class.java.simpleName}")
            close()
            return@callbackFlow
        }

        val watcher = Thread {
            runCatching {
                future.get()
                if (!cancelled.get() && !isClosedForSend) {
                    errList.forEach { errLine -> trySend("ERR: $errLine") }
                }
            }.onFailure { t ->
                if (!cancelled.get() && !isClosedForSend) {
                    trySend("ROOT_ERROR: ${t.message ?: t::class.java.simpleName}")
                }
            }
            close()
        }.apply {
            name = "tuner-root-stream"
            isDaemon = true
            start()
        }

        awaitClose {
            cancelled.set(true)
            runCatching { future.cancel(true) }
            watcher.interrupt()
        }
    }.flowOn(Dispatchers.IO)

    override fun tier(): ShellTier = ShellTier.ROOT
}
