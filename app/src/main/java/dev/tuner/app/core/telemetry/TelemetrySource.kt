package dev.tuner.app.core.telemetry

import kotlinx.coroutines.flow.Flow

sealed interface SourceAvailability {
    data object Available : SourceAvailability
    data class NeedsRoot(val reason: String) : SourceAvailability
    data class Blocked(val reason: String) : SourceAvailability

    val isAvailable: Boolean
        get() = this is Available

    fun badgeLabel(): String = when (this) {
        Available -> "AVAILABLE"
        is NeedsRoot -> "NEEDS_ROOT"
        is Blocked -> "BLOCKED"
    }

    fun detailReason(): String? = when (this) {
        Available -> null
        is NeedsRoot -> reason
        is Blocked -> reason
    }
}

sealed interface Sample {
    val ts: Long

    data class TouchSample(
        val x: Float,
        val y: Float,
        val pressure: Float,
        val size: Float,
        override val ts: Long,
    ) : Sample

    data class VelocitySample(
        val vx: Float,
        val vy: Float,
        val speed: Float,
        override val ts: Long,
    ) : Sample

    data class FrameSample(
        val frameMs: Float,
        val fps: Float,
        val jank: Boolean = false,
        override val ts: Long,
    ) : Sample

    data class LatencySample(
        val ms: Float,
        override val ts: Long,
    ) : Sample

    data class CpuSample(
        val pct: Float,
        override val ts: Long,
    ) : Sample

    data class ThermalSample(
        val c: Float,
        override val ts: Long,
    ) : Sample

    data class BatterySample(
        val levelPct: Float,
        val tempC: Float,
        val voltageMv: Int,
        override val ts: Long,
    ) : Sample

    data class RefreshSample(
        val hz: Float,
        override val ts: Long,
    ) : Sample

    data class EventRateSample(
        val rate: Float,
        override val ts: Long,
    ) : Sample
}

interface TelemetrySource {
    val id: String
    suspend fun availability(): SourceAvailability
    fun samples(): Flow<Sample>
}

object TelemetrySourceIds {
    const val TOUCH = "touch"
    const val VELOCITY = "velocity"
    const val FRAME = "frame"
    const val LATENCY = "latency"
    const val CPU = "cpu"
    const val THERMAL = "thermal"
    const val BATTERY = "battery"
    const val REFRESH = "refresh"
    const val EVENT_RATE = "event_rate"
    const val SYSFS_TOUCH = "sysfs_touch"
}
