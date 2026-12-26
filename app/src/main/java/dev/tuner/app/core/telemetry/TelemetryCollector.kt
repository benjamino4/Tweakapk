package dev.tuner.app.core.telemetry

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.telemetry.sources.BatterySource
import dev.tuner.app.core.telemetry.sources.DumpsysFrameSource
import dev.tuner.app.core.telemetry.sources.DumpsysLatencySource
import dev.tuner.app.core.telemetry.sources.EventRateSource
import dev.tuner.app.core.telemetry.sources.GetEventSource
import dev.tuner.app.core.telemetry.sources.ProcStatSource
import dev.tuner.app.core.telemetry.sources.RefreshRateSource
import dev.tuner.app.core.telemetry.sources.SysfsTouchSource
import dev.tuner.app.core.telemetry.sources.ThermalSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Orchestrates live telemetry sources into fixed-capacity ring buffers.
 * Auto-pauses on ACTION_SCREEN_OFF and scales poll interval in battery saver mode.
 */
class TelemetryCollector(
    private val context: Context,
    private val scope: CoroutineScope,
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val foregroundPkgProvider: () -> String,
    private val onActiveChanged: (Boolean) -> Unit = {},
    private val autoPauseEnabledProvider: () -> Boolean = { true },
) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val touchTimestamps = CopyOnWriteArrayList<Long>()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _pausedByScreenOff = MutableStateFlow(false)
    val pausedByScreenOff: StateFlow<Boolean> = _pausedByScreenOff.asStateFlow()

    private val _batterySaverActive = MutableStateFlow(powerManager?.isPowerSaveMode == true)
    val batterySaverActive: StateFlow<Boolean> = _batterySaverActive.asStateFlow()

    private val _availability = MutableStateFlow<Map<String, SourceAvailability>>(emptyMap())
    val availability: StateFlow<Map<String, SourceAvailability>> = _availability.asStateFlow()

    private val _ghostBuffers = MutableStateFlow<Map<String, List<Sample>>>(emptyMap())
    val ghostBuffers: StateFlow<Map<String, List<Sample>>> = _ghostBuffers.asStateFlow()

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    val buffers: Map<String, RingBuffer<Sample>> = mapOf(
        TelemetrySourceIds.TOUCH to RingBuffer(1200),
        TelemetrySourceIds.VELOCITY to RingBuffer(1200),
        TelemetrySourceIds.FRAME to RingBuffer(360),
        TelemetrySourceIds.LATENCY to RingBuffer(360),
        TelemetrySourceIds.CPU to RingBuffer(360),
        TelemetrySourceIds.THERMAL to RingBuffer(240),
        TelemetrySourceIds.BATTERY to RingBuffer(240),
        TelemetrySourceIds.REFRESH to RingBuffer(240),
        TelemetrySourceIds.EVENT_RATE to RingBuffer(360),
        TelemetrySourceIds.SYSFS_TOUCH to RingBuffer(64),
    )

    private fun pollInterval(baseMs: Long): Long {
        return if (_batterySaverActive.value) baseMs * 2L else baseMs
    }

    private val getEventSource = GetEventSource(
        backendProvider = backendProvider,
        tierProvider = tierProvider,
        onEventTimestamp = { ts ->
            touchTimestamps.add(ts)
            val cutoff = ts - 2000L
            touchTimestamps.removeAll { it < cutoff }
        },
    )

    private val sources: List<TelemetrySource> = listOf(
        getEventSource,
        EventRateSource(
            availabilityProvider = { getEventSource.availability() },
            recentTimestamps = { touchTimestamps.toList() },
        ),
        DumpsysFrameSource(backendProvider, tierProvider, foregroundPkgProvider) { pollInterval(1000L) },
        DumpsysLatencySource(backendProvider, tierProvider) { pollInterval(1000L) },
        ProcStatSource(backendProvider, tierProvider) { pollInterval(1000L) },
        ThermalSource(backendProvider, tierProvider) { pollInterval(2000L) },
        BatterySource(backendProvider, tierProvider) { pollInterval(3000L) },
        RefreshRateSource(backendProvider, tierProvider) { pollInterval(3000L) },
        SysfsTouchSource(backendProvider, tierProvider),
    )

    private val jobs = mutableListOf<Job>()
    private var receiverRegistered = false
    private var desiredRunning = false

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (_running.value && autoPauseEnabledProvider()) {
                        _pausedByScreenOff.value = true
                        stopJobsOnly()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (_pausedByScreenOff.value && desiredRunning) {
                        _pausedByScreenOff.value = false
                        startJobsOnly()
                    }
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    _batterySaverActive.value = powerManager?.isPowerSaveMode == true
                }
            }
        }
    }

    fun probeAllAvailability() {
        scope.launch(Dispatchers.IO) {
            val map = LinkedHashMap<String, SourceAvailability>()
            for (src in sources) {
                map[src.id] = runCatching { src.availability() }
                    .getOrElse { SourceAvailability.Blocked(it.message ?: "PROBE_ERROR") }
            }
            _availability.value = map
        }
    }

    fun start() {
        desiredRunning = true
        _pausedByScreenOff.value = false
        registerReceiverIfNeeded()
        startJobsOnly()
    }

    fun stop() {
        desiredRunning = false
        _pausedByScreenOff.value = false
        stopJobsOnly()
        unregisterReceiverIfNeeded()
    }

    fun captureGhostBaseline(windowMs: Long = 10_000L) {
        val now = System.currentTimeMillis()
        val startTs = now - windowMs
        val captured = LinkedHashMap<String, List<Sample>>()
        buffers.forEach { (id, buf) ->
            captured[id] = buf.window(startTs, now)
        }
        _ghostBuffers.value = captured
    }

    fun clearAll() {
        buffers.values.forEach { it.clear() }
        _revision.value++
    }

    fun exportCsv(sourceId: String? = null): String {
        val sb = StringBuilder()
        sb.appendLine("source,timestamp_ms,v1,v2,v3")
        val targetIds = if (sourceId != null) listOf(sourceId) else buffers.keys.toList()
        for (id in targetIds) {
            val buf = buffers[id] ?: continue
            buf.snapshot().forEach { s ->
                when (s) {
                    is Sample.TouchSample -> sb.appendLine("$id,${s.ts},${s.x},${s.y},${s.pressure}")
                    is Sample.VelocitySample -> sb.appendLine("$id,${s.ts},${s.speed},${s.vx},${s.vy}")
                    is Sample.FrameSample -> sb.appendLine("$id,${s.ts},${s.fps},${s.frameMs},${s.jank}")
                    is Sample.LatencySample -> sb.appendLine("$id,${s.ts},${s.ms},,")
                    is Sample.CpuSample -> sb.appendLine("$id,${s.ts},${s.pct},,")
                    is Sample.ThermalSample -> sb.appendLine("$id,${s.ts},${s.c},,")
                    is Sample.BatterySample -> sb.appendLine("$id,${s.ts},${s.levelPct},${s.tempC},${s.voltageMv}")
                    is Sample.RefreshSample -> sb.appendLine("$id,${s.ts},${s.hz},,")
                    is Sample.EventRateSample -> sb.appendLine("$id,${s.ts},${s.rate},,")
                }
            }
        }
        return sb.toString()
    }

    fun saveCsvToFile(exportDir: File, sourceId: String? = null): Result<File> = runCatching {
        if (!exportDir.exists()) exportDir.mkdirs()
        val label = sourceId ?: "all"
        val file = File(exportDir, "tuner_telemetry_${label}_${System.currentTimeMillis()}.csv")
        file.writeText(exportCsv(sourceId))
        file
    }

    private fun startJobsOnly() {
        stopJobsOnly()
        _running.value = true
        onActiveChanged(true)
        val availMap = LinkedHashMap<String, SourceAvailability>()

        sources.forEach { src ->
            val job = scope.launch(Dispatchers.IO) {
                val avail = runCatching { src.availability() }
                    .getOrElse { SourceAvailability.Blocked(it.message ?: "PROBE_ERROR") }
                synchronized(availMap) {
                    availMap[src.id] = avail
                    _availability.value = availMap.toMap()
                }
                if (avail !is SourceAvailability.Available) return@launch
                runCatching {
                    src.samples().collect { sample ->
                        when (sample) {
                            is Sample.TouchSample -> buffers[TelemetrySourceIds.TOUCH]?.add(sample)
                            is Sample.VelocitySample -> buffers[TelemetrySourceIds.VELOCITY]?.add(sample)
                            is Sample.FrameSample -> buffers[TelemetrySourceIds.FRAME]?.add(sample)
                            is Sample.LatencySample -> buffers[TelemetrySourceIds.LATENCY]?.add(sample)
                            is Sample.CpuSample -> buffers[TelemetrySourceIds.CPU]?.add(sample)
                            is Sample.ThermalSample -> buffers[TelemetrySourceIds.THERMAL]?.add(sample)
                            is Sample.BatterySample -> buffers[TelemetrySourceIds.BATTERY]?.add(sample)
                            is Sample.RefreshSample -> buffers[TelemetrySourceIds.REFRESH]?.add(sample)
                            is Sample.EventRateSample -> buffers[TelemetrySourceIds.EVENT_RATE]?.add(sample)
                        }
                        _revision.value++
                    }
                }
            }
            jobs += job
        }
    }

    private fun stopJobsOnly() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        _running.value = false
        onActiveChanged(false)
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            context.registerReceiver(systemReceiver, filter)
            receiverRegistered = true
        }
    }

    private fun unregisterReceiverIfNeeded() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(systemReceiver) }
        receiverRegistered = false
    }
}
