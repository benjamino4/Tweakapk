package dev.tuner.app.ui.graph

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.telemetry.ImpactEvent
import dev.tuner.app.core.telemetry.RingBuffer
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.SourceAvailability
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GraphPoint(val ts: Long, val value: Float)

/**
 * Custom Compose Canvas oscilloscope graph with:
 * - Scrolling time axis (10s/30s/60s window)
 * - graphGrid hairline grid + mono axis labels
 * - Primary accent trace + optional ghost A/B trace
 * - ImpactTimeline vertical markers
 * - Scrubbing support & withFrameNanos redraw loop (zero recomposition storms)
 */
@Composable
fun OscilloscopeGraphPanel(
    title: String,
    unit: String,
    buffer: RingBuffer<Sample>,
    valueExtractor: (Sample) -> Float?,
    availability: SourceAvailability,
    windowMs: Long,
    paused: Boolean,
    showGhost: Boolean,
    ghostSamples: List<Sample>,
    events: List<ImpactEvent>,
    scrubEndTs: Long?,
    onScrubEndTs: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 128.dp,
    secondaryExtractor: ((Sample) -> Float?)? = null,
    secondaryColor: Color = TunerColors.warn,
    fixedMin: Float? = null,
    fixedMax: Float? = null,
) {
    // Frame ticker kept strictly local to the Canvas draw block
    var frameClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(paused) {
        if (!paused) {
            while (true) {
                withFrameNanos {
                    frameClockMs = System.currentTimeMillis()
                }
            }
        }
    }

    val effectiveEndTs = scrubEndTs ?: if (paused) (buffer.latest?.ts ?: frameClockMs) else frameClockMs
    val startTs = effectiveEndTs - windowMs

    val latestVal = buffer.latest?.let(valueExtractor)
    val latestText = if (availability is SourceAvailability.Available && latestVal != null) {
        "${"%.1f".format(latestVal)}$unit"
    } else {
        "--"
    }

    Panel(
        backgroundColor = TunerColors.surface,
        borderColor = TunerColors.line,
        contentPadding = 10.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(
                title = title,
                trailing = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(
                            text = latestText,
                            style = TunerType.value13,
                            color = if (availability is SourceAvailability.Available) TunerColors.accent else TunerColors.textMuted,
                        )
                        StatusBadge(
                            text = availability.badgeLabel(),
                            on = availability is SourceAvailability.Available,
                            onColor = TunerColors.accent,
                        )
                    }
                },
            )

            if (availability !is SourceAvailability.Available) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "SOURCE_UNAVAILABLE: ${availability.detailReason() ?: availability.badgeLabel()}",
                        style = TunerType.monoSmall,
                        color = if (availability is SourceAvailability.NeedsRoot) TunerColors.danger else TunerColors.warn,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(height)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .pointerInput(windowMs, paused) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                val pxPerMs = size.width.toFloat() / windowMs.toFloat().coerceAtLeast(1f)
                                val deltaMs = -(dragAmount / pxPerMs).toLong()
                                val base = scrubEndTs ?: effectiveEndTs
                                onScrubEndTs(base + deltaMs)
                            }
                        },
                ) {
                    // Snapshot inside remember/draw reading volatile version & frameClockMs
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        @Suppress("UNUSED_EXPRESSION")
                        frameClockMs
                        @Suppress("UNUSED_EXPRESSION")
                        buffer.version

                        val w = size.width
                        val h = size.height
                        val padV = 10.dp.toPx()
                        val plotH = (h - padV * 2f).coerceAtLeast(1f)

                        // Grid lines
                        for (i in 1..4) {
                            val x = w * i / 5f
                            drawLine(TunerColors.graphGrid, Offset(x, 0f), Offset(x, h), 1.dp.toPx())
                        }
                        for (j in 1..3) {
                            val y = h * j / 4f
                            drawLine(TunerColors.graphGrid, Offset(0f, y), Offset(w, y), 1.dp.toPx())
                        }

                        val rawPrimary = buffer.window(startTs, effectiveEndTs)
                        val pts = buffer.downsample(rawPrimary, 160).mapNotNull { s ->
                            valueExtractor(s)?.let { GraphPoint(s.ts, it) }
                        }
                        val secPts = if (secondaryExtractor != null) {
                            buffer.downsample(rawPrimary, 160).mapNotNull { s ->
                                secondaryExtractor(s)?.let { GraphPoint(s.ts, it) }
                            }
                        } else {
                            emptyList()
                        }
                        val ghostPts = if (showGhost && ghostSamples.isNotEmpty()) {
                            ghostSamples.mapNotNull { s -> valueExtractor(s)?.let { GraphPoint(s.ts, it) } }
                        } else {
                            emptyList()
                        }

                        val allVals = (pts.map { it.value } + secPts.map { it.value } + ghostPts.map { it.value })
                        val vMin = fixedMin ?: (allVals.minOrNull() ?: 0f)
                        val vMax = fixedMax ?: ((allVals.maxOrNull() ?: 1f).let { if (it <= vMin) vMin + 1f else it })
                        val vSpan = (vMax - vMin).coerceAtLeast(0.001f)

                        fun mapY(v: Float): Float = padV + plotH * (1f - ((v - vMin) / vSpan).coerceIn(0f, 1f))
                        fun mapX(ts: Long): Float = ((ts - startTs).toFloat() / windowMs.toFloat()).coerceIn(0f, 1f) * w

                        // Ghost A/B trace aligned horizontally to the plot window
                        if (ghostPts.size >= 2) {
                            val gStart = ghostPts.first().ts
                            val gSpan = (ghostPts.last().ts - gStart).coerceAtLeast(1L).toFloat()
                            val gPath = Path()
                            ghostPts.forEachIndexed { idx, p ->
                                val x = ((p.ts - gStart) / gSpan) * w
                                val y = mapY(p.value)
                                if (idx == 0) gPath.moveTo(x, y) else gPath.lineTo(x, y)
                            }
                            drawPath(
                                path = gPath,
                                color = TunerColors.graphGhost,
                                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter),
                            )
                        }

                        // Secondary trace (optional, e.g., thermal or Y axis)
                        if (secPts.size >= 2) {
                            val sPath = Path()
                            secPts.forEachIndexed { idx, p ->
                                val x = mapX(p.ts)
                                val y = mapY(p.value)
                                if (idx == 0) sPath.moveTo(x, y) else sPath.lineTo(x, y)
                            }
                            drawPath(
                                path = sPath,
                                color = secondaryColor,
                                style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter),
                            )
                        }

                        // Primary accent trace
                        if (pts.size >= 2) {
                            val path = Path()
                            pts.forEachIndexed { idx, p ->
                                val x = mapX(p.ts)
                                val y = mapY(p.value)
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = TunerColors.accent,
                                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter),
                            )
                        }

                        // ImpactTimeline vertical markers
                        events.filter { it.ts in startTs..effectiveEndTs }.forEach { evt ->
                            val x = mapX(evt.ts)
                            drawLine(
                                color = TunerColors.warn.copy(alpha = 0.85f),
                                start = Offset(x, 0f),
                                end = Offset(x, h),
                                strokeWidth = 1.dp.toPx(),
                            )
                            drawCircle(
                                color = TunerColors.warn,
                                radius = 2.5.dp.toPx(),
                                center = Offset(x, 6.dp.toPx()),
                            )
                        }
                    }

                    // Crisp mono empty hint when awaiting live samples
                    if (buffer.size == 0) {
                        MonoText(
                            text = "AWAITING_SAMPLES...",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    // Time axis labels
                    MonoText(
                        text = "-${windowMs / 1000}s",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp),
                    )
                    MonoText(
                        text = if (scrubEndTs != null) "SCRUB" else if (paused) "PAUSED" else "LIVE",
                        style = TunerType.monoSmall,
                        color = if (scrubEndTs != null) TunerColors.warn else TunerColors.textMuted,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                    )
                }
            }
        }
    }
}

/**
 * 2D XY touch path trace Canvas plotting recent ABS_MT_POSITION_X/Y coordinates.
 */
@Composable
fun TouchTrace2DPanel(
    buffer: RingBuffer<Sample>,
    availability: SourceAvailability,
    windowMs: Long,
    modifier: Modifier = Modifier,
) {
    var frameClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { frameClockMs = System.currentTimeMillis() }
        }
    }

    Panel(
        backgroundColor = TunerColors.surface,
        borderColor = TunerColors.line,
        contentPadding = 10.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(
                title = "TOUCH TRACE // 2D XY PATH",
                trailing = {
                    StatusBadge(
                        text = availability.badgeLabel(),
                        on = availability is SourceAvailability.Available,
                    )
                },
            )
            if (availability !is SourceAvailability.Available) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "SOURCE_UNAVAILABLE: ${availability.detailReason() ?: availability.badgeLabel()}",
                        style = TunerType.monoSmall,
                        color = if (availability is SourceAvailability.NeedsRoot) TunerColors.danger else TunerColors.warn,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp)),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        @Suppress("UNUSED_EXPRESSION")
                        frameClockMs
                        @Suppress("UNUSED_EXPRESSION")
                        buffer.version

                        val w = size.width
                        val h = size.height
                        for (i in 1..4) {
                            drawLine(TunerColors.graphGrid, Offset(w * i / 5f, 0f), Offset(w * i / 5f, h), 1.dp.toPx())
                            drawLine(TunerColors.graphGrid, Offset(0f, h * i / 5f), Offset(w, h * i / 5f), 1.dp.toPx())
                        }
                        val pts = buffer.window(frameClockMs - windowMs, frameClockMs)
                            .filterIsInstance<Sample.TouchSample>()
                        if (pts.isEmpty()) return@Canvas
                        val maxX = pts.maxOf { it.x }.coerceAtLeast(1000f)
                        val maxY = pts.maxOf { it.y }.coerceAtLeast(1000f)
                        val path = Path()
                        pts.forEachIndexed { idx, p ->
                            val x = (p.x / maxX).coerceIn(0f, 1f) * w
                            val y = (p.y / maxY).coerceIn(0f, 1f) * h
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = TunerColors.accent,
                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Square),
                        )
                        pts.lastOrNull()?.let { last ->
                            val lx = (last.x / maxX).coerceIn(0f, 1f) * w
                            val ly = (last.y / maxY).coerceIn(0f, 1f) * h
                            drawCircle(TunerColors.warn, radius = 4.dp.toPx(), center = Offset(lx, ly))
                        }
                    }
                    if (buffer.size == 0) {
                        MonoText(
                            text = "AWAITING_TOUCH_EVENTS...",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive ImpactTimeline strip under telemetry graphs. Tap marker to jump graph to event timestamp.
 */
@Composable
fun ImpactTimelineStrip(
    events: List<ImpactEvent>,
    onJumpToTs: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Panel(
        backgroundColor = TunerColors.surface,
        borderColor = TunerColors.line,
        contentPadding = 8.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MonoText(
                text = "IMPACT MARKERS (${events.size}) — TAP TO JUMP",
                style = TunerType.label11,
                color = TunerColors.textMuted,
            )
            if (events.isEmpty()) {
                MonoText(
                    text = "NO_MARKERS: Apply a tweak, curve, or profile to place vertical markers.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    events.takeLast(12).reversed().forEach { evt ->
                        val tStr = remember(evt.ts) {
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(evt.ts))
                        }
                        Box(
                            modifier = Modifier
                                .background(TunerColors.bg, RoundedCornerShape(2.dp))
                                .border(1.dp, TunerColors.warn.copy(alpha = 0.65f), RoundedCornerShape(2.dp))
                                .clickable(role = Role.Button) { onJumpToTs(evt.ts) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Column {
                                MonoText(
                                    text = "${evt.source.name} $tStr",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.warn,
                                )
                                MonoText(
                                    text = "${evt.keyId.substringAfterLast('.')} -> ${evt.after}",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Renders a crisp PNG oscilloscope snapshot of the current telemetry buffers.
 */
fun exportTelemetryPng(
    exportDir: File,
    title: String,
    samples: List<GraphPoint>,
): Result<File> = runCatching {
    if (!exportDir.exists()) exportDir.mkdirs()
    val width = 1080
    val height = 420
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(TunerColors.bg.toArgb())

    val gridPaint = Paint().apply {
        color = TunerColors.graphGrid.toArgb()
        strokeWidth = 2f
    }
    for (i in 1..9) canvas.drawLine(width * i / 10f, 0f, width * i / 10f, height.toFloat(), gridPaint)
    for (j in 1..3) canvas.drawLine(0f, height * j / 4f, width.toFloat(), height * j / 4f, gridPaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TunerColors.textPrimary.toArgb()
        typeface = Typeface.MONOSPACE
        textSize = 24f
    }
    canvas.drawText("TUNER // $title (${samples.size} pts)", 24f, 36f, textPaint)

    if (samples.size >= 2) {
        val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TunerColors.accent.toArgb()
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        val t0 = samples.first().ts
        val tSpan = (samples.last().ts - t0).coerceAtLeast(1L).toFloat()
        val vMin = samples.minOf { it.value }
        val vMax = samples.maxOf { it.value }.let { if (it <= vMin) vMin + 1f else it }
        val vSpan = vMax - vMin
        val p = android.graphics.Path()
        samples.forEachIndexed { idx, pt ->
            val x = 24f + ((pt.ts - t0) / tSpan) * (width - 48f)
            val y = height - 32f - ((pt.value - vMin) / vSpan) * (height - 88f)
            if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        canvas.drawPath(p, tracePaint)
    }

    val outFile = File(exportDir, "tuner_graph_${System.currentTimeMillis()}.png")
    FileOutputStream(outFile).use { fos ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
    }
    bmp.recycle()
    outFile
}
