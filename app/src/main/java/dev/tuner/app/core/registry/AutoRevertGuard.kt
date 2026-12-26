package dev.tuner.app.core.registry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PendingAutoRevert(
    val descriptor: KeyDescriptor,
    val previousValue: String,
    val writtenValue: String,
    val secondsRemaining: Int,
)

/**
 * 15-second auto-revert safety guard for dangerous keys (wm size, wm density, ro.*, SELinux).
 * If the user does not confirm Keep before expiry, automatically restores the previous value.
 */
class AutoRevertGuard(
    private val scope: CoroutineScope,
    private val onRevert: suspend (KeyDescriptor, String) -> Unit,
    private val onStateChanged: (PendingAutoRevert?) -> Unit = {},
) {
    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 15
    }

    private val _pending = MutableStateFlow<PendingAutoRevert?>(null)
    val pending: StateFlow<PendingAutoRevert?> = _pending.asStateFlow()

    private var timerJob: Job? = null

    fun arm(
        descriptor: KeyDescriptor,
        previousValue: String,
        writtenValue: String,
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    ) {
        timerJob?.cancel()
        val initial = PendingAutoRevert(
            descriptor = descriptor,
            previousValue = previousValue,
            writtenValue = writtenValue,
            secondsRemaining = timeoutSeconds,
        )
        _pending.value = initial
        onStateChanged(initial)

        timerJob = scope.launch {
            var remaining = timeoutSeconds
            while (remaining > 0) {
                delay(1000L)
                remaining--
                val current = _pending.value ?: return@launch
                if (remaining > 0) {
                    val updated = current.copy(secondsRemaining = remaining)
                    _pending.value = updated
                    onStateChanged(updated)
                }
            }
            val expired = _pending.value
            _pending.value = null
            onStateChanged(null)
            if (expired != null) {
                onRevert(expired.descriptor, expired.previousValue)
            }
        }
    }

    fun keep() {
        timerJob?.cancel()
        timerJob = null
        _pending.value = null
        onStateChanged(null)
    }

    fun cancelAndRevert() {
        val current = _pending.value
        timerJob?.cancel()
        timerJob = null
        _pending.value = null
        onStateChanged(null)
        if (current != null) {
            scope.launch {
                onRevert(current.descriptor, current.previousValue)
            }
        }
    }
}
