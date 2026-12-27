package dev.tuner.app.core.compat

import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.shell.ShellRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class KeyAvailability {
    PRESENT,
    NOT_PRESENT,
    READ_DENIED,
    WRITE_DENIED,
}

data class ProbedKey(
    val descriptor: KeyDescriptor,
    val availability: KeyAvailability,
    val reason: String? = null,
)

object SettingsKeyCompat {

    /**
     * Classifies key availability from its descriptor and optional runtime probe stderr/outcome.
     */
    fun probeKey(
        descriptor: KeyDescriptor,
        readError: String? = null,
    ): KeyAvailability {
        val err = (readError ?: descriptor.unsupportedReason).orEmpty().lowercase()
        return when {
            descriptor.currentValue == null && err.contains("securityexception") -> KeyAvailability.READ_DENIED
            descriptor.currentValue == null && err.contains("permission denied") -> KeyAvailability.READ_DENIED
            descriptor.currentValue == null && (err.contains("not found") || err.contains("missing")) -> KeyAvailability.NOT_PRESENT
            !descriptor.writable && (err.contains("denied") || err.contains("read-only") || err.contains("root")) -> KeyAvailability.WRITE_DENIED
            !descriptor.writable -> KeyAvailability.WRITE_DENIED
            descriptor.currentValue == null -> KeyAvailability.NOT_PRESENT
            else -> KeyAvailability.PRESENT
        }
    }

    fun wrapDescriptor(
        descriptor: KeyDescriptor,
        readError: String? = null,
    ): ProbedKey {
        val avail = probeKey(descriptor, readError)
        val reason = when (avail) {
            KeyAvailability.PRESENT -> null
            KeyAvailability.NOT_PRESENT -> "NOT_PRESENT"
            KeyAvailability.READ_DENIED -> "READ_DENIED"
            KeyAvailability.WRITE_DENIED -> descriptor.unsupportedReason ?: "WRITE_DENIED"
        }
        return ProbedKey(
            descriptor = descriptor.copy(
                writable = avail == KeyAvailability.PRESENT,
                unsupportedReason = reason ?: descriptor.unsupportedReason,
            ),
            availability = avail,
            reason = reason,
        )
    }

    suspend fun probe(
        d: KeyDescriptor,
        router: ShellRouter,
    ): KeyAvailability = withContext(Dispatchers.IO) {
        val cmd = d.toShellReadCommand() ?: return@withContext KeyAvailability.NOT_PRESENT
        val r = router.exec(cmd, 3_000L)
        if (!r.ok) {
            return@withContext if (
                r.stderr.contains("permission", ignoreCase = true) ||
                r.stderr.contains("denied", ignoreCase = true)
            ) {
                KeyAvailability.READ_DENIED
            } else {
                KeyAvailability.NOT_PRESENT
            }
        }
        val v = r.stdout.trim()
        if (v.isEmpty() || v == "null") KeyAvailability.NOT_PRESENT else KeyAvailability.PRESENT
    }

    suspend fun probeWritable(
        d: KeyDescriptor,
        router: ShellRouter,
    ): KeyAvailability = withContext(Dispatchers.IO) {
        if (!d.namespace.startsWith("settings.") && !d.namespace.startsWith("device_config.")) {
            return@withContext KeyAvailability.WRITE_DENIED
        }
        val avail = probe(d, router)
        if (avail != KeyAvailability.PRESENT) return@withContext avail
        val cur = d.currentValue ?: return@withContext KeyAvailability.WRITE_DENIED
        val writeCmd = d.toShellWriteCommand(cur) ?: return@withContext KeyAvailability.WRITE_DENIED
        val r = router.exec(writeCmd, 3_000L)
        if (r.ok && !r.stderr.contains("fail", ignoreCase = true)) {
            KeyAvailability.PRESENT
        } else {
            KeyAvailability.WRITE_DENIED
        }
    }
}
