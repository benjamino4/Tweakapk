package dev.tuner.app.core.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ImpactSource {
    TWEAK,
    CURVE,
    PROFILE,
    SHELL,
}

data class ImpactEvent(
    val ts: Long,
    val keyId: String,
    val before: String?,
    val after: String,
    val source: ImpactSource,
)

/**
 * Shared timeline of tuning events rendered as vertical markers on telemetry graphs.
 */
class ImpactTimeline(private val capacity: Int = 150) {
    private val lock = Any()
    private val _events = MutableStateFlow<List<ImpactEvent>>(emptyList())
    val events: StateFlow<List<ImpactEvent>> = _events.asStateFlow()

    fun record(
        keyId: String,
        before: String?,
        after: String,
        source: ImpactSource,
        ts: Long = System.currentTimeMillis(),
    ) {
        val evt = ImpactEvent(ts = ts, keyId = keyId, before = before, after = after, source = source)
        synchronized(lock) {
            _events.value = (_events.value + evt).takeLast(capacity)
        }
    }

    fun eventsInWindow(startTs: Long, endTs: Long): List<ImpactEvent> {
        return _events.value.filter { it.ts in startTs..endTs }
    }

    fun clear() {
        synchronized(lock) { _events.value = emptyList() }
    }
}
