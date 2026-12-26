package dev.tuner.app.core.telemetry.sources

import android.os.SystemClock
import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.SourceAvailability
import dev.tuner.app.core.telemetry.TelemetryParsers
import dev.tuner.app.core.telemetry.TelemetrySource
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.core.telemetry.VelocityEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

private fun exportUnavailable(tier: ShellTier): SourceAvailability? {
    return if (tier == ShellTier.EXPORT) {
        SourceAvailability.Blocked("EXPORT_MODE: connect Shizuku or Root backend.")
    } else {
        null
    }
}

/**
 * Streams `getevent -lt` for raw multi-touch coordinates, pressure, touch major,
 * computes windowed velocity, and emits derived event rate timestamps.
 */
class GetEventSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val onEventTimestamp: (Long) -> Unit = {},
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.TOUCH

    override suspend fun availability(): SourceAvailability {
        val tier = tierProvider()
        exportUnavailable(tier)?.let { return it }
        val res = backendProvider().exec("getevent -lt -c 1")
        val combined = "${res.stdout}\n${res.stderr}".lowercase()
        return when {
            combined.contains("permission denied") || combined.contains("could not open") -> {
                SourceAvailability.NeedsRoot("getevent denied on /dev/input nodes (requires ROOT).")
            }
            !res.isSuccess && res.stdout.isBlank() -> {
                SourceAvailability.NeedsRoot("getevent probe failed (exit ${res.exitCode}).")
            }
            else -> SourceAvailability.Available
        }
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        val estimator = VelocityEstimator()
        var lastX = 0f
        var lastY = 0f
        var lastPressure = 0f
        var lastSize = 0f
        var dirty = false

        backendProvider().stream("getevent -lt").collect { line ->
            val parsed = TelemetryParsers.parseGetEventLine(line) ?: return@collect
            when (parsed.code) {
                "ABS_MT_POSITION_X" -> { lastX = parsed.value.toFloat(); dirty = true }
                "ABS_MT_POSITION_Y" -> { lastY = parsed.value.toFloat(); dirty = true }
                "ABS_MT_PRESSURE" -> { lastPressure = parsed.value.toFloat(); dirty = true }
                "ABS_MT_TOUCH_MAJOR" -> { lastSize = parsed.value.toFloat(); dirty = true }
                "SYN_REPORT" -> {
                    if (dirty) {
                        val ts = System.currentTimeMillis()
                        val touch = Sample.TouchSample(lastX, lastY, lastPressure, lastSize, ts)
                        onEventTimestamp(ts)
                        emit(touch)
                        emit(estimator.add(touch))
                        dirty = false
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Derives touch event rate (Hz) from timestamps produced by GetEventSource.
 */
class EventRateSource(
    private val availabilityProvider: suspend () -> SourceAvailability,
    private val recentTimestamps: () -> List<Long>,
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.EVENT_RATE

    override suspend fun availability(): SourceAvailability = availabilityProvider()

    override fun samples(): Flow<Sample> = flow {
        while (currentCoroutineContext().isActive) {
            val now = System.currentTimeMillis()
            val cutoff = now - 1000L
            val count = recentTimestamps().count { it >= cutoff }
            emit(Sample.EventRateSample(rate = count.toFloat(), ts = now))
            delay(500L)
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Polls `dumpsys gfxinfo <pkg> framestats` every 1s with SurfaceFlinger --latency fallback.
 */
class DumpsysFrameSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val foregroundPkgProvider: () -> String,
    private val pollIntervalMsProvider: () -> Long = { 1000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.FRAME

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        return SourceAvailability.Available
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        while (currentCoroutineContext().isActive) {
            val pkg = foregroundPkgProvider().takeIf { it.isNotBlank() && it != "--" }
            val now = System.currentTimeMillis()
            var frame: Sample.FrameSample? = null
            if (pkg != null) {
                val res = backendProvider().exec("dumpsys gfxinfo $pkg framestats")
                if (res.isSuccess) {
                    frame = TelemetryParsers.parseGfxInfoFrameStats(res.stdout, now)
                }
            }
            if (frame == null) {
                val sfRes = backendProvider().exec("dumpsys SurfaceFlinger --latency")
                if (sfRes.isSuccess) {
                    frame = TelemetryParsers.parseSurfaceFlingerLatency(sfRes.stdout, now)
                }
            }
            if (frame != null) {
                emit(frame)
            }
            delay(pollIntervalMsProvider())
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Estimates input-to-present latency from `dumpsys input` event timestamps.
 */
class DumpsysLatencySource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val pollIntervalMsProvider: () -> Long = { 1000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.LATENCY

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        return SourceAvailability.Available
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        while (currentCoroutineContext().isActive) {
            val res = backendProvider().exec("dumpsys input")
            if (res.isSuccess) {
                val ms = TelemetryParsers.parseInputLatencyHintMs(res.stdout, SystemClock.uptimeMillis())
                if (ms != null) {
                    emit(Sample.LatencySample(ms = ms, ts = System.currentTimeMillis()))
                }
            }
            delay(pollIntervalMsProvider())
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Computes aggregate CPU % from `/proc/stat` deltas via shell.
 */
class ProcStatSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val pollIntervalMsProvider: () -> Long = { 1000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.CPU

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        val res = backendProvider().exec("head -n 1 /proc/stat")
        return if (res.isSuccess && TelemetryParsers.parseProcStatLine(res.stdout) != null) {
            SourceAvailability.Available
        } else {
            SourceAvailability.Blocked("`/proc/stat` unreadable via current tier.")
        }
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        var prev = backendProvider().exec("head -n 1 /proc/stat").let {
            if (it.isSuccess) TelemetryParsers.parseProcStatLine(it.stdout) else null
        }
        while (currentCoroutineContext().isActive) {
            delay(pollIntervalMsProvider())
            val res = backendProvider().exec("head -n 1 /proc/stat")
            val curr = if (res.isSuccess) TelemetryParsers.parseProcStatLine(res.stdout) else null
            if (prev != null && curr != null) {
                val pct = TelemetryParsers.computeCpuPercent(prev, curr)
                if (pct != null) {
                    emit(Sample.CpuSample(pct = pct, ts = System.currentTimeMillis()))
                }
            }
            prev = curr
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Reads maximum reported temperature (°C) from `dumpsys thermalservice`.
 */
class ThermalSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val pollIntervalMsProvider: () -> Long = { 2000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.THERMAL

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        return SourceAvailability.Available
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        while (currentCoroutineContext().isActive) {
            val res = backendProvider().exec("dumpsys thermalservice")
            if (res.isSuccess) {
                TelemetryParsers.parseThermalTempC(res.stdout)?.let { temp ->
                    emit(Sample.ThermalSample(c = temp, ts = System.currentTimeMillis()))
                }
            }
            delay(pollIntervalMsProvider())
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Reads battery level, temperature, and voltage from `dumpsys battery`.
 */
class BatterySource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val pollIntervalMsProvider: () -> Long = { 3000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.BATTERY

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        return SourceAvailability.Available
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        while (currentCoroutineContext().isActive) {
            val res = backendProvider().exec("dumpsys battery")
            if (res.isSuccess) {
                TelemetryParsers.parseBattery(res.stdout)?.let { b ->
                    emit(Sample.BatterySample(b.levelPct, b.tempC, b.voltageMv, System.currentTimeMillis()))
                }
            }
            delay(pollIntervalMsProvider())
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Reads active display refresh rate (Hz) from `dumpsys display`.
 */
class RefreshRateSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val pollIntervalMsProvider: () -> Long = { 3000L },
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.REFRESH

    override suspend fun availability(): SourceAvailability {
        exportUnavailable(tierProvider())?.let { return it }
        return SourceAvailability.Available
    }

    override fun samples(): Flow<Sample> = flow {
        if (availability() !is SourceAvailability.Available) return@flow
        while (currentCoroutineContext().isActive) {
            val res = backendProvider().exec("dumpsys display")
            if (res.isSuccess) {
                TelemetryParsers.parseRefreshRateHz(res.stdout)?.let { hz ->
                    emit(Sample.RefreshSample(hz = hz, ts = System.currentTimeMillis()))
                }
            }
            delay(pollIntervalMsProvider())
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * Probes `/sys/class/touchscreen` nodes (ROOT tier on most modern devices).
 */
class SysfsTouchSource(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
) : TelemetrySource {
    override val id: String = TelemetrySourceIds.SYSFS_TOUCH

    override suspend fun availability(): SourceAvailability {
        val tier = tierProvider()
        exportUnavailable(tier)?.let { return it }
        if (tier != ShellTier.ROOT) {
            return SourceAvailability.NeedsRoot("/sys/class/touchscreen/* requires ROOT tier.")
        }
        val res = backendProvider().exec("ls /sys/class/touchscreen")
        return if (res.isSuccess && res.stdout.isNotBlank()) {
            SourceAvailability.Available
        } else {
            SourceAvailability.Blocked("No touchscreen sysfs nodes exposed by kernel.")
        }
    }

    override fun samples(): Flow<Sample> = flow<Sample> {
        // Sysfs node layouts vary per OEM; exposed honestly as availability check in Phase 6.
    }.flowOn(Dispatchers.IO)
}
