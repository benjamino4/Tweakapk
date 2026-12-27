package dev.tuner.app.ui.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.SourceAvailability
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.TunerSegmented
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import java.util.Locale

/**
 * Floating semi-transparent mini-graph overlay (~200x100dp) backed by TelemetryCollector.
 * Displays real buffer data for Velocity / FPS / Latency, or honest SOURCE_UNAVAILABLE state.
 */
@Composable
fun GraphOverlayContent(
    sourceId: String,
    onSelectSource: (String) -> Unit,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onResize: (dw: Float, dh: Float) -> Unit,
    onClose: () -> Unit,
) {
    val availabilityMap by AppGraph.telemetryCollector.availability.collectAsStateWithLifecycle()
    val availability = availabilityMap[sourceId]
        ?: SourceAvailability.Blocked("Collector offline")

    var frameClock by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sourceId) {
        while (true) {
            withFrameNanos { frameClock = it }
        }
    }

    val options = remember { listOf("VEL", "FPS", "LAT") }
    val selectedOption = when (sourceId) {
        TelemetrySourceIds.VELOCITY -> "VEL"
        TelemetrySourceIds.LATENCY -> "LAT"
        else -> "FPS"
    }

    val buf = AppGraph.telemetryCollector.buffers[sourceId]
    val values = remember(sourceId, frameClock) {
        buf?.snapshot()?.takeLast(60)?.mapNotNull { s ->
            when {
                sourceId == TelemetrySourceIds.FRAME && s is Sample.FrameSample -> s.fps
                sourceId == TelemetrySourceIds.VELOCITY && s is Sample.VelocitySample -> s.speed
                sourceId == TelemetrySourceIds.LATENCY && s is Sample.LatencySample -> s.ms
                else -> null
            }
        } ?: emptyList()
    }

    val unit = when (sourceId) {
        TelemetrySourceIds.VELOCITY -> "px/s"
        TelemetrySourceIds.LATENCY -> "ms"
        else -> "fps"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TunerColors.bg.copy(alpha = 0.88f), RoundedCornerShape(2.dp))
            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
            .padding(6.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Draggable header bar with live reading + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.x, dragAmount.y)
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val readout = if (availability is SourceAvailability.Available && values.isNotEmpty()) {
                    String.format(Locale.US, "%s %.0f%s", selectedOption, values.last(), unit)
                } else {
                    "$selectedOption --"
                }
                MonoText(
                    text = readout,
                    style = TunerType.monoSmall,
                    color = if (availability is SourceAvailability.Available) TunerColors.accent else TunerColors.textMuted,
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "[X]",
                        style = TunerType.monoSmall,
                        color = TunerColors.danger,
                    )
                }
            }

            // Segmented source selector
            TunerSegmented(
                options = options,
                selected = selectedOption,
                onSelect = { opt ->
                    val nextId = when (opt) {
                        "VEL" -> TelemetrySourceIds.VELOCITY
                        "LAT" -> TelemetrySourceIds.LATENCY
                        else -> TelemetrySourceIds.FRAME
                    }
                    onSelectSource(nextId)
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // Graph area or honest SOURCE_UNAVAILABLE panel
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(TunerColors.surface, RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (availability !is SourceAvailability.Available) {
                    MonoText(
                        text = "SOURCE_UNAVAILABLE: ${availability.detailReason() ?: availability.badgeLabel()}",
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                        maxLines = 2,
                        modifier = Modifier.padding(4.dp),
                    )
                } else if (values.size < 2) {
                    MonoText(
                        text = "WAITING...",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                } else {
                    Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
                        drawLine(
                            color = TunerColors.graphGrid,
                            start = Offset(0f, size.height / 2f),
                            end = Offset(size.width, size.height / 2f),
                            strokeWidth = 1f,
                        )
                        val min = values.minOrNull() ?: 0f
                        val max = (values.maxOrNull() ?: 1f).let { if (it <= min) min + 1f else it }
                        val span = max - min
                        val path = Path()
                        values.forEachIndexed { idx, v ->
                            val x = (idx.toFloat() / (values.size - 1)) * size.width
                            val y = size.height - ((v - min) / span) * size.height
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = TunerColors.accent,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                }
            }
        }

        // Bottom-right corner resize handle
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(20.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onResize(dragAmount.x, dragAmount.y)
                    }
                },
            contentAlignment = Alignment.BottomEnd,
        ) {
            MonoText(
                text = "◢",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
    }
}
