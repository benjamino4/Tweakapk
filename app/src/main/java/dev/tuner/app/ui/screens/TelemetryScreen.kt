package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.telemetry.ImpactTimeline
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.SourceAvailability
import dev.tuner.app.core.telemetry.TelemetryCollector
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.graph.GraphPoint
import dev.tuner.app.ui.graph.ImpactTimelineStrip
import dev.tuner.app.ui.graph.OscilloscopeGraphPanel
import dev.tuner.app.ui.graph.TouchTrace2DPanel
import dev.tuner.app.ui.graph.exportTelemetryPng
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import java.io.File

@Composable
fun TelemetryScreen(
    collector: TelemetryCollector,
    impactTimeline: ImpactTimeline,
    modifier: Modifier = Modifier,
) {
    val running by collector.running.collectAsStateWithLifecycle()
    val pausedByScreenOff by collector.pausedByScreenOff.collectAsStateWithLifecycle()
    val batterySaver by collector.batterySaverActive.collectAsStateWithLifecycle()
    val availability by collector.availability.collectAsStateWithLifecycle()
    val ghostBuffers by collector.ghostBuffers.collectAsStateWithLifecycle()
    val events by impactTimeline.events.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var windowLabel by remember { mutableStateOf("10s") }
    val windowMs = when (windowLabel) {
        "30s" -> 30_000L
        "60s" -> 60_000L
        else -> 10_000L
    }
    var paused by remember { mutableStateOf(false) }
    var showGhost by remember { mutableStateOf(false) }
    var scrubEndTs by remember { mutableStateOf<Long?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(collector) {
        collector.probeAllAvailability()
    }

    val touchAvail = availability[TelemetrySourceIds.TOUCH] ?: SourceAvailability.Blocked("PROBING...")
    val frameAvail = availability[TelemetrySourceIds.FRAME] ?: SourceAvailability.Blocked("PROBING...")
    val latencyAvail = availability[TelemetrySourceIds.LATENCY] ?: SourceAvailability.Blocked("PROBING...")
    val cpuAvail = availability[TelemetrySourceIds.CPU] ?: SourceAvailability.Blocked("PROBING...")
    val thermalAvail = availability[TelemetrySourceIds.THERMAL] ?: SourceAvailability.Blocked("PROBING...")
    val batteryAvail = availability[TelemetrySourceIds.BATTERY] ?: SourceAvailability.Blocked("PROBING...")
    val refreshAvail = availability[TelemetrySourceIds.REFRESH] ?: SourceAvailability.Blocked("PROBING...")
    val rateAvail = availability[TelemetrySourceIds.EVENT_RATE] ?: SourceAvailability.Blocked("PROBING...")

    val exportDir = remember(context) {
        File(context.getExternalFilesDir("exports") ?: context.filesDir, "telemetry")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_telemetry"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Control Header
        Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 10.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "TELEMETRY // MULTI-GRAPH STACK",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (batterySaver) {
                                StatusBadge(text = "SAVER 2x", on = true, onColor = TunerColors.warn)
                            }
                            if (pausedByScreenOff) {
                                StatusBadge(text = "SCR_OFF", on = true, onColor = TunerColors.warn)
                            }
                            StatusBadge(text = if (running) "REC" else "IDLE", on = running)
                        }
                    },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = if (running) "STOP" else "START",
                        onClick = { if (running) collector.stop() else collector.start() },
                        accent = !running,
                        modifier = Modifier.testTag("telemetry_start_stop"),
                    )
                    TunerButton(
                        label = if (paused) "RESUME" else "PAUSE",
                        onClick = {
                            paused = !paused
                            if (!paused) scrubEndTs = null
                        },
                    )
                    TunerButton(
                        label = if (showGhost) "A/B ON" else "A/B GHOST",
                        onClick = {
                            if (!showGhost) collector.captureGhostBaseline(10_000L)
                            showGhost = !showGhost
                        },
                    )
                    TunerButton(
                        label = "LIVE",
                        onClick = {
                            scrubEndTs = null
                            paused = false
                        },
                    )
                    TunerButton(
                        label = "CSV",
                        onClick = {
                            val res = collector.saveCsvToFile(exportDir)
                            exportStatus = res.fold(
                                onSuccess = { "CSV -> ${it.name}" },
                                onFailure = { "CSV ERR: ${it.message}" },
                            )
                        },
                    )
                    TunerButton(
                        label = "PNG",
                        onClick = {
                            val pts = collector.buffers[TelemetrySourceIds.FRAME]?.snapshot().orEmpty()
                                .filterIsInstance<Sample.FrameSample>()
                                .map { GraphPoint(it.ts, it.fps) }
                            val res = exportTelemetryPng(exportDir, "FPS", pts)
                            exportStatus = res.fold(
                                onSuccess = { "PNG -> ${it.name}" },
                                onFailure = { "PNG ERR: ${it.message}" },
                            )
                        },
                    )
                }
                Segmented(
                    options = listOf("10s", "30s", "60s"),
                    selected = windowLabel,
                    onSelect = { windowLabel = it },
                )
                exportStatus?.let {
                    MonoText(text = it, style = TunerType.monoSmall, color = TunerColors.accent)
                }
            }
        }

        // Interactive Impact Timeline strip (tap marker -> jump graph to ts)
        ImpactTimelineStrip(
            events = events,
            onJumpToTs = { ts ->
                paused = true
                scrubEndTs = ts + (windowMs / 2L)
            },
        )

        // 1. Touch Trace (2D path)
        TouchTrace2DPanel(
            buffer = collector.buffers.getValue(TelemetrySourceIds.TOUCH),
            availability = touchAvail,
            windowMs = windowMs,
        )

        // 2. Touch X / Y vs t
        OscilloscopeGraphPanel(
            title = "TOUCH X / Y vs T",
            unit = "px",
            buffer = collector.buffers.getValue(TelemetrySourceIds.TOUCH),
            valueExtractor = { (it as? Sample.TouchSample)?.x },
            secondaryExtractor = { (it as? Sample.TouchSample)?.y },
            secondaryColor = TunerColors.warn,
            availability = touchAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.TOUCH].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
        )

        // 3. Velocity
        OscilloscopeGraphPanel(
            title = "TOUCH VELOCITY",
            unit = "px/s",
            buffer = collector.buffers.getValue(TelemetrySourceIds.VELOCITY),
            valueExtractor = { (it as? Sample.VelocitySample)?.speed },
            availability = touchAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.VELOCITY].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
        )

        // 4. FPS / Frame-time
        OscilloscopeGraphPanel(
            title = "FPS / FRAME-TIME",
            unit = "fps",
            buffer = collector.buffers.getValue(TelemetrySourceIds.FRAME),
            valueExtractor = { (it as? Sample.FrameSample)?.fps },
            secondaryExtractor = { (it as? Sample.FrameSample)?.frameMs },
            secondaryColor = TunerColors.warn,
            availability = frameAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.FRAME].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
            fixedMin = 0f,
        )

        // 5. Latency
        OscilloscopeGraphPanel(
            title = "INPUT LATENCY EST.",
            unit = "ms",
            buffer = collector.buffers.getValue(TelemetrySourceIds.LATENCY),
            valueExtractor = { (it as? Sample.LatencySample)?.ms },
            availability = latencyAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.LATENCY].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
            fixedMin = 0f,
        )

        // 6. CPU / Thermal strip
        OscilloscopeGraphPanel(
            title = "CPU %",
            unit = "%",
            buffer = collector.buffers.getValue(TelemetrySourceIds.CPU),
            valueExtractor = { (it as? Sample.CpuSample)?.pct },
            availability = cpuAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.CPU].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
            height = 104.dp,
            fixedMin = 0f,
            fixedMax = 100f,
        )
        OscilloscopeGraphPanel(
            title = "THERMAL",
            unit = "°C",
            buffer = collector.buffers.getValue(TelemetrySourceIds.THERMAL),
            valueExtractor = { (it as? Sample.ThermalSample)?.c },
            availability = thermalAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.THERMAL].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
            height = 104.dp,
        )

        // 7. Event rate
        OscilloscopeGraphPanel(
            title = "EVENT RATE",
            unit = "Hz",
            buffer = collector.buffers.getValue(TelemetrySourceIds.EVENT_RATE),
            valueExtractor = { (it as? Sample.EventRateSample)?.rate },
            availability = rateAvail,
            windowMs = windowMs,
            paused = paused,
            showGhost = showGhost,
            ghostSamples = ghostBuffers[TelemetrySourceIds.EVENT_RATE].orEmpty(),
            events = events,
            scrubEndTs = scrubEndTs,
            onScrubEndTs = { scrubEndTs = it },
            height = 104.dp,
            fixedMin = 0f,
        )

        // Battery & Refresh summary readout
        Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 10.dp) {
            val batt = collector.buffers[TelemetrySourceIds.BATTERY]?.latest as? Sample.BatterySample
            val hz = collector.buffers[TelemetrySourceIds.REFRESH]?.latest as? Sample.RefreshSample
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = if (batteryAvail is SourceAvailability.Available && batt != null) {
                        "BAT ${batt.levelPct.toInt()}% ${"%.1f".format(batt.tempC)}°C ${batt.voltageMv}mV"
                    } else {
                        "BAT: ${batteryAvail.badgeLabel()}"
                    },
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                )
                MonoText(
                    text = if (refreshAvail is SourceAvailability.Available && hz != null) {
                        "DISP ${"%.1f".format(hz.hz)}Hz"
                    } else {
                        "DISP: ${refreshAvail.badgeLabel()}"
                    },
                    style = TunerType.monoSmall,
                    color = TunerColors.accent,
                )
            }
        }
    }
}
