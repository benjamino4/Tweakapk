package dev.tuner.app.core.lock

import dev.tuner.app.core.shell.ShellBackend
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Uncaught exception safety net that attempts a best-effort synchronous UP release
 * before delegating to the previous crash handler.
 */
class LockCrashHandler(
    private val backendProvider: () -> ShellBackend,
    private val lastTargetProvider: () -> Pair<Int, Int>,
    private val delegate: Thread.UncaughtExceptionHandler? = Thread.getDefaultUncaughtExceptionHandler(),
) : Thread.UncaughtExceptionHandler {

    private val emitted = AtomicBoolean(false)

    override fun uncaughtException(t: Thread, e: Throwable) {
        emitEmergencyUp()
        delegate?.uncaughtException(t, e)
    }

    /**
     * Exposed directly for unit testing emergency UP behavior without throwing.
     */
    fun emitEmergencyUp(): Boolean {
        if (!emitted.compareAndSet(false, true)) return false
        return runCatching {
            val (x, y) = lastTargetProvider()
            runBlocking {
                backendProvider().exec("input motionevent UP $x $y")
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        fun install(
            backendProvider: () -> ShellBackend,
            lastTargetProvider: () -> Pair<Int, Int>,
        ): LockCrashHandler {
            val existing = Thread.getDefaultUncaughtExceptionHandler()
            val handler = LockCrashHandler(backendProvider, lastTargetProvider, existing)
            Thread.setDefaultUncaughtExceptionHandler(handler)
            return handler
        }
    }
}
