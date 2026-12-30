package dev.tuner.app.core.shell

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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
 *
 * Uses a dedicated helper thread calling Process.waitFor() + join(timeoutMs) instead of
 * Process.waitFor(timeout, unit) because ShizukuRemoteProcess.exitValue() throws
 * IllegalArgumentException("process hasn't exited") while still running.
 */
class ShizukuBackend(
    private val context: Context,
    private val onStateChanged: () -> Unit = {},
) : ShellBackend {

    companion object {
        const val REQ_CODE_PERMISSION = 4107
        const val DEFAULT_TIMEOUT_MS = 15_000L
        const val PROCESS_NULL_ERROR =
            "SHIZUKU_PROCESS_NULL: could not spawn shell on this device"
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

        /**
         * Safely drains stdout/stderr, waits for [process] via a helper thread calling
         * waitFor(), and enforces [timeoutMs] using Thread.join(timeoutMs).
         * Never calls exitValue() while the process is still running.
         */
        internal fun runProcessWithTimeout(
            process: Process?,
            timeoutMs: Long,
            startMs: Long = System.currentTimeMillis(),
        ): ShellResult {
            if (process == null) {
                return ShellResult(
                    stdout = "",
                    stderr = PROCESS_NULL_ERROR,
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            }

            // Close stdin immediately so commands never hang waiting for input.
            runCatching { process.outputStream.close() }

            val effectiveTimeoutMs = timeoutMs.coerceAtLeast(1L)
            val outRef = AtomicReference("")
            val errRef = AtomicReference("")
            val exited = AtomicBoolean(false)
            val exitCodeRef = AtomicInteger(Int.MIN_VALUE)
            val waitError = AtomicReference<Throwable?>(null)

            val outThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        outRef.set(reader.readText())
                    }
                }
            }.apply {
                name = "tuner-shizuku-stdout"
                isDaemon = true
                start()
            }

            val errThread = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                        errRef.set(reader.readText())
                    }
                }
            }.apply {
                name = "tuner-shizuku-stderr"
                isDaemon = true
                start()
            }

            val waitThread = Thread {
                try {
                    val code = process.waitFor()
                    exitCodeRef.set(code)
                    exited.set(true)
                } catch (t: Throwable) {
                    waitError.set(t)
                }
            }.apply {
                name = "tuner-shizuku-wait"
                isDaemon = true
                start()
            }

            try {
                waitThread.join(effectiveTimeoutMs)

                if (!exited.get() && waitError.get() == null) {
                    destroyForciblyCompat(process)
                    waitThread.interrupt()
                    outThread.interrupt()
                    errThread.interrupt()
                    return ShellResult(
                        stdout = "",
                        stderr = "TIMEOUT after ${effectiveTimeoutMs}ms",
                        exitCode = -2,
                        durationMs = System.currentTimeMillis() - startMs,
                    )
                }

                // Wait briefly for stream readers to finish draining buffered output.
                outThread.join(500L)
                errThread.join(500L)

                val thrown = waitError.get()
                if (thrown != null) {
                    return ShellResult(
                        stdout = outRef.get().trimEnd('\n'),
                        stderr = formatThrowable(thrown),
                        exitCode = -1,
                        durationMs = System.currentTimeMillis() - startMs,
                    )
                }

                val rawCode = exitCodeRef.get()
                val exitCode = if (rawCode != Int.MIN_VALUE) {
                    rawCode
                } else {
                    try {
                        process.exitValue()
                    } catch (_: IllegalArgumentException) {
                        -1
                    } catch (_: IllegalThreadStateException) {
                        -1
                    }
                }

                return ShellResult(
                    stdout = outRef.get().trimEnd('\n'),
                    stderr = errRef.get().trimEnd('\n'),
                    exitCode = exitCode,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            } catch (t: InterruptedException) {
                destroyForciblyCompat(process)
                waitThread.interrupt()
                outThread.interrupt()
                errThread.interrupt()
                Thread.currentThread().interrupt()
                return ShellResult(
                    stdout = "",
                    stderr = "SHIZUKU_INTERRUPTED: ${t.message ?: "cancelled"}",
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            } catch (t: Throwable) {
                destroyForciblyCompat(process)
                return ShellResult(
                    stdout = "",
                    stderr = formatThrowable(t),
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            } finally {
                runCatching { process.destroy() }
            }
        }

        private fun destroyForciblyCompat(process: Process) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    process.destroyForcibly()
                } else {
                    process.destroy()
                }
            }.onFailure {
                runCatching { process.destroy() }
            }
        }

        private fun formatThrowable(t: Throwable): String {
            val detail = t.cause?.message ?: t.message ?: t::class.java.simpleName
            return when (t) {
                is IllegalArgumentException -> "SHIZUKU_ERROR: $detail"
                else -> "SHIZUKU_ERROR: $detail"
            }
        }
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

    override suspend fun exec(cmd: String): ShellResult = exec(cmd, DEFAULT_TIMEOUT_MS)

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
        try {
            val process = method.invoke(null, arrayOf("sh", "-c", cmd), null, null) as? Process
                ?: return@withContext ShellResult(
                    stdout = "",
                    stderr = PROCESS_NULL_ERROR,
                    exitCode = -1,
                    durationMs = System.currentTimeMillis() - startMs,
                )
            runProcessWithTimeout(process = process, timeoutMs = timeoutMs, startMs = startMs)
        } catch (t: Throwable) {
            ShellResult(
                stdout = "",
                stderr = formatThrowable(t),
                exitCode = -1,
                durationMs = System.currentTimeMillis() - startMs,
            )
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
                    trySend(PROCESS_NULL_ERROR)
                    close()
                    return@Thread
                }
                runCatching { proc.outputStream.close() }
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
                trySend(formatThrowable(t))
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
                    onLine(StreamKind.STDERR, PROCESS_NULL_ERROR)
                    return@withContext ShellResult("", PROCESS_NULL_ERROR, -1, System.currentTimeMillis() - startMs)
                }
            runCatching { process.outputStream.close() }
            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            coroutineScope {
                val outJob = async {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val l = line ?: break
                            synchronized(outBuf) { outBuf.append(l).append('\n') }
                            onLine(StreamKind.STDOUT, l)
                        }
                    }
                }
                val errJob = async {
                    BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val l = line ?: break
                            synchronized(errBuf) { errBuf.append(l).append('\n') }
                            onLine(StreamKind.STDERR, l)
                        }
                    }
                }
                outJob.await()
                errJob.await()
            }
            val exited = AtomicBoolean(false)
            val exitCodeRef = AtomicInteger(Int.MIN_VALUE)
            val waitErr = AtomicReference<Throwable?>(null)
            val procRef = process
            val waitThread = Thread {
                try {
                    exitCodeRef.set(procRef.waitFor())
                    exited.set(true)
                } catch (t: Throwable) {
                    waitErr.set(t)
                }
            }.apply {
                name = "tuner-shizuku-execstream-wait"
                isDaemon = true
                start()
            }
            waitThread.join(DEFAULT_TIMEOUT_MS)
            val exitCode = when {
                exited.get() && exitCodeRef.get() != Int.MIN_VALUE -> exitCodeRef.get()
                waitErr.get() != null -> -1
                else -> {
                    destroyForciblyCompat(procRef)
                    waitThread.interrupt()
                    -2
                }
            }
            ShellResult(
                stdout = outBuf.toString().trimEnd('\n'),
                stderr = errBuf.toString().trimEnd('\n'),
                exitCode = exitCode,
                durationMs = System.currentTimeMillis() - startMs,
            )
        } catch (t: Throwable) {
            val err = formatThrowable(t)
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
