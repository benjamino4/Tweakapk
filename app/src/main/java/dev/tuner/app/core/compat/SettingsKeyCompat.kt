package dev.tuner.app.core.compat

import dev.tuner.app.core.registry.KeyDescriptor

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
}
