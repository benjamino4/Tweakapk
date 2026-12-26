package dev.tuner.app.core.shell

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    NEEDS_PERMISSION,
    PERMISSION_DENIED,
    GRANTED,
    UNSUPPORTED,
}

/**
 * Shizuku-backed shell executor using rikka.shizuku:api 13.1.5.
 * Never crashes when Shizuku is absent, stopped, or denied.
 */
class ShizukuBackend(
    private val context: Context,
    private val onStateChanged: () -> Unit = {},
) : ShellBackend {

    companion object {
        const val REQ_CODE_PERMISSION = 4107
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    }

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val listenersRegistered = AtomicBoolean(false)

    private val newProcessMethod: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_CODE_PERMISSION) {
            _status.value = if (grantResult == PackageManager.PERMISSION_GRANTED) {
                ShizukuStatus.GRANTED
            } else {
                ShizukuStatus.PERMISSION_DENIED
            }
            onStateChanged()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        onStateChanged()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _status.value = if (isPackageInstalled()) {
            ShizukuStatus.NOT_RUNNING
        } else {
            ShizukuStatus.NOT_INSTALLED
        }
        onStateChanged()
    }

    fun registerListeners() {
        if (listenersRegistered.compareAndSet(false, true)) {
            runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
            runCatching { Shizuku.addBinderReceivedListenerSticky(binderReceivedListener) }
            runCatching { Shizuku.addBinderDeadListener(binderDeadListener) }
        }
    }

    fun unregisterListeners() {
        if (listenersRegistered.compareAndSet(true, false)) {
            runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
            runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
            runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        }
    }

    fun refreshStatus(): ShizukuStatus {
        val next = runCatching {
            val binderAlive = Shizuku.pingBinder()
            if (!binderAlive) {
                return@runCatching if (isPackageInstalled()) {
                    ShizukuStatus.NOT_RUNNING
                } else {
                    ShizukuStatus.NOT_INSTALLED
                }
            }
            if (Shizuku.isPreV11()) {
                return@runCatching ShizukuStatus.UNSUPPORTED
            }
            when {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> {
                    ShizukuStatus.GRANTED
                }
                Shizuku.shouldShowRequestPermissionRationale() -> {
                    ShizukuStatus.PERMISSION_DENIED
                }
                else -> {
                    ShizukuStatus.NEEDS_PERMISSION
                }
            }
        }.getOrElse {
            if (isPackageInstalled()) ShizukuStatus.NOT_RUNNING else ShizukuStatus.NOT_INSTALLED
        }
        _status.value = next
        return next
    }

    fun requestPermission() {
        registerListeners()
        runCatching {
            if (!Shizuku.pingBinder()) {
                refreshStatus()
                onStateChanged()
                return
            }
            if (Shizuku.isPreV11()) {
                _status.value = ShizukuStatus.UNSUPPORTED
                onStateChanged()
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                _status.value = ShizukuStatus.GRANTED
                onStateChanged()
                return
            }
            Shizuku.requestPermission(REQ_CODE_PERMISSION)
        }.onFailure {
            refreshStatus()
            onStateChanged()
        }
    }

    override suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        val current = refreshStatus()
        current == ShizukuStatus.GRANTED
    }

    override suspend fun exec(cmd: String): ShellResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!isAvailable()) {
            return@withContext ShellResult(
                stdout = "",
                stderr = "SHIZUKU_UNAVAILABLE: ${_status.value.name}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        }

        val method = newProcessMethod ?: return@withContext ShellResult(
            stdout = "",
            stderr = "SHIZUKU_ERROR: newProcess API unavailable on this Shizuku version",
            exitCode = -1,
            durationMs = System.currentTimeMillis() - startMs,
        )

        var process: Process? = null
        try {
            process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                ?: return@withContext ShellResult(
                    stdout = "",
                    stderr = "SHIZUKU_ERROR: failed to spawn remote shell process",
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )

            val (stdout, stderr) = coroutineScope {
                val outJob = async {
                    process.inputStream.bufferedReader().use { it.readText() }
                }
                val errJob = async {
                    process.errorStream.bufferedReader().use { it.readText() }
                }
                outJob.await() to errJob.await()
            }
            val exitCode = process.waitFor()
            ShellResult(
                stdout = stdout.trimEnd('\n'),
                stderr = stderr.trimEnd('\n'),
                exitCode = exitCode,
                durationMs = System.currentTimeMillis() - startMs,
            )
        } catch (t: Throwable) {
            ShellResult(
                stdout = "",
                stderr = "SHIZUKU_ERROR: ${t.cause?.message ?: t.message ?: t::class.java.simpleName}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        } finally {
            runCatching { process?.destroy() }
        }
    }

    override suspend fun exec(cmd: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!isAvailable()) {
            return@withContext ShellResult(
                stdout = "",
                stderr = "SHIZUKU_UNAVAILABLE: ${_status.value.name}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        }
        val method = newProcessMethod ?: return@withContext ShellResult(
            stdout = "",
            stderr = "SHIZUKU_ERROR: newProcess API unavailable on this Shizuku version",
            exitCode = -1,
            durationMs = System.currentTimeMillis() - startMs,
        )
        var process: Process? = null
        try {
            process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                ?: return@withContext ShellResult(
                    stdout = "",
                    stderr = "SHIZUKU_ERROR: failed to spawn remote shell process",
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            val (stdout, stderr) = coroutineScope {
                val outJob = async { process.inputStream.bufferedReader().use { it.readText() } }
                val errJob = async { process.errorStream.bufferedReader().use { it.readText() } }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val finished = process.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (!finished) {
                        process.destroyForcibly()
                        outJob.cancel()
                        errJob.cancel()
                        return@coroutineScope "" to "TIMEOUT after ${timeoutMs}ms"
                    }
                }
                outJob.await() to errJob.await()
            }
            if (stderr == "TIMEOUT after ${timeoutMs}ms") {
                return@withContext ShellResult(
                    stdout = stdout,
                    stderr = stderr,
                    exitCode = -2,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            }
            ShellResult(
                stdout = stdout.trimEnd('\n'),
                stderr = stderr.trimEnd('\n'),
                exitCode = process.waitFor(),
                durationMs = System.currentTimeMillis() - startMs,
            )
        } catch (t: Throwable) {
            ShellResult(
                stdout = "",
                stderr = "SHIZUKU_EXEC_FAILED: ${t.cause?.message ?: t.message ?: t::class.java.simpleName}",
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
        } finally {
            runCatching { process?.destroy() }
        }
    }

    override fun stream(cmd: String): Flow<String> = callbackFlow {
        if (!isAvailable()) {
            trySend("SHIZUKU_UNAVAILABLE: ${_status.value.name}")
            close()
            return@callbackFlow
        }

        val method = newProcessMethod
        if (method == null) {
            trySend("SHIZUKU_ERROR: newProcess API unavailable")
            close()
            return@callbackFlow
        }

        var process: Process? = null
        val readerThread = Thread {
            try {
                process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                val proc = process
                if (proc == null) {
                    trySend("SHIZUKU_ERROR: failed to spawn remote process")
                    close()
                    return@Thread
                }
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val currentLine = line ?: break
                        if (isClosedForSend) break
                        trySend(currentLine)
                    }
                }
                runCatching { proc.waitFor() }
                close()
            } catch (t: Throwable) {
                trySend("SHIZUKU_ERROR: ${t.cause?.message ?: t.message ?: t::class.java.simpleName}")
                close()
            }
        }.apply {
            name = "tuner-shizuku-stream"
            isDaemon = true
            start()
        }

        awaitClose {
            runCatching { process?.destroy() }
            readerThread.interrupt()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun execStreaming(
        cmd: String,
        onLine: (StreamKind, String) -> Unit,
    ): ShellResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!isAvailable()) {
            val err = "SHIZUKU_UNAVAILABLE: ${_status.value.name}"
            onLine(StreamKind.STDERR, err)
            return@withContext ShellResult("", err, -1, System.currentTimeMillis() - startMs)
        }
        val method = newProcessMethod ?: run {
            val err = "SHIZUKU_ERROR: newProcess API unavailable"
            onLine(StreamKind.STDERR, err)
            return@withContext ShellResult("", err, -1, System.currentTimeMillis() - startMs)
        }
        var process: Process? = null
        try {
            process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                ?: run {
                    val err = "SHIZUKU_ERROR: failed to spawn remote shell process"
                    onLine(StreamKind.STDERR, err)
                    return@withContext ShellResult("", err, -1, System.currentTimeMillis() - startMs)
                }
            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            coroutineScope {
                val outJob = async {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val l = line ?: break
                            outBuf.append(l).append('\n')
                            onLine(StreamKind.STDOUT, l)
                        }
                    }
                }
                val errJob = async {
                    BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val l = line ?: break
                            errBuf.append(l).append('\n')
                            onLine(StreamKind.STDERR, l)
                        }
                    }
                }
                outJob.await()
                errJob.await()
            }
            val exitCode = process.waitFor()
            ShellResult(
                stdout = outBuf.toString().trimEnd('\n'),
                stderr = errBuf.toString().trimEnd('\n'),
                exitCode = exitCode,
                durationMs = System.currentTimeMillis() - startMs,
            )
        } catch (t: Throwable) {
            val err = "SHIZUKU_ERROR: ${t.cause?.message ?: t.message ?: t::class.java.simpleName}"
            onLine(StreamKind.STDERR, err)
            ShellResult("", err, -1, System.currentTimeMillis() - startMs)
        } finally {
            runCatching { process?.destroy() }
        }
    }

    override fun tier(): ShellTier = ShellTier.SHIZUKU

    private fun isPackageInstalled(): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }
}
