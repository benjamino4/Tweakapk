package dev.tuner.app.ui.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePhase
import dev.tuner.app.core.curve.CurvePoint
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private sealed interface DragTarget {
    data class Point(val index: Int) : DragTarget
    data class Handle(val index: Int, val isOut: Boolean) : DragTarget
    data object Deadzone : DragTarget
    data object Limit : DragTarget
}

/**
 * Interactive Liquid-Glass Compose Canvas curve editor:
 * - Phase tint zones: START (0..0.2 green), MID (0.2..0.8 neutral), END (0.8..1.0 blue)
 * - Draggable vertical deadzone band (orange tint + handle)
 * - Draggable horizontal output limit line (0.5..2.0x red/orange + handle)
 * - A/B dashed ghost of previously registered points (with ACTIVE/PREVIOUS swap support)
 * - Up to 6 draggable monotone-interpolated control points (squares=endpoints, circles=interior)
 * - Double-tap adds point (max 6); long-press interior point removes it (min 2)
 * - >=32dp touch hit radius and live coordinate tooltip while dragging.
 */
@Composable
fun InteractiveCurveCanvas(
    curve: CurveModel,
    ghostCurve: CurveModel?,
    predictedSamples: FloatArray?,
    actualTrace: List<Pair<Float, Float>>,
    playPath: List<Pair<Float, Float>>,
    selectedPointIndex: Int?,
    showHandles: Boolean,
    onSelectPoint: (Int?) -> Unit,
    onMovePoint: (Int, Float, Float) -> Unit,
    onMoveHandle: (Int, Boolean, Float, Float) -> Unit,
    onAddPoint: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    onRemovePoint: ((Int) -> Unit)? = null,
    dragCurve: CurveModel? = null,
    isDragChannelActive: Boolean = false,
    isRegistered: Boolean = false,
    phases: CurvePhase = CurvePhase(),
    deadzoneEnd: Float = 0f,
    onDeadzoneChange: ((Float) -> Unit)? = null,
    limit: Float = 1.50f,
    onLimitChange: ((Float) -> Unit)? = null,
    gainPreview: Float = 1.0f,
    previousPoints: List<CurvePoint>? = null,
    abShowPrevious: Boolean = false,
    showPhaseZones: Boolean = true,
    lowRamMode: Boolean = false,
    accentOverride: Color? = null,
    axisLabel: String? = null,
    height: Dp = 296.dp,
) {
    var dragTarget by remember { mutableStateOf<DragTarget?>(null) }
    var liveTooltip by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
    val ghostDash = remember { PathEffect.dashPathEffect(floatArrayOf(7f, 6f), 0f) }
    val density = LocalDensity.current
    val shape = remember { RoundedCornerShape(14.dp) }

    val yMax = 2.0f // Unified output axis so limit (0.5..2.0x) and curve share physical coordinates.
    val currentCurve by rememberUpdatedState(curve)
    val currentShowHandles by rememberUpdatedState(showHandles)
    val currentDeadzone by rememberUpdatedState(deadzoneEnd.coerceIn(0f, 0.50f))
    val currentLimit by rememberUpdatedState(limit.coerceIn(0.10f, 10.00f))
    val currentOnSelectPoint by rememberUpdatedState(onSelectPoint)
    val currentOnMovePoint by rememberUpdatedState(onMovePoint)
    val currentOnMoveHandle by rememberUpdatedState(onMoveHandle)
    val currentOnAddPoint by rememberUpdatedState(onAddPoint)
    val currentOnRemovePoint by rememberUpdatedState(onRemovePoint)
    val currentOnDeadzoneChange by rememberUpdatedState(onDeadzoneChange)
    val currentOnLimitChange by rememberUpdatedState(onLimitChange)

    val activeColor = accentOverride ?: if (isDragChannelActive) TunerColors.warn else TunerColors.accent
    val activeStrokeEffect = if (accentOverride == null && isDragChannelActive) dashEffect else null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(
                color = if (lowRamMode) TunerColors.bg else Color.Transparent,
                shape = shape,
            )
            .then(
                if (lowRamMode) {
                    Modifier
                } else {
                    Modifier.background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                TunerColors.bg.copy(alpha = 0.94f),
                                Color(0xFF0A1015).copy(alpha = 0.95f),
                            ),
                        ),
                        shape = shape,
                    )
                },
            )
            .border(
                width = 1.dp,
                color = if (isRegistered) activeColor.copy(alpha = 0.80f) else TunerColors.line.copy(alpha = 0.85f),
                shape = shape,
            )
            .onSizeChanged { canvasSize = it }
            .testTag(if (axisLabel != null) "curve_editor_canvas_${axisLabel.lowercase()}" else "curve_editor_canvas"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    val pad = 18.dp.toPx()
                    val hitRadius = 36.dp.toPx()
                    fun toNormPoint(offset: Offset): Pair<Float, Float> {
                        val w = (size.width - pad * 2f).coerceAtLeast(1f)
                        val h = (size.height - pad * 2f).coerceAtLeast(1f)
                        val nx = ((offset.x - pad) / w).coerceIn(0f, 1f)
                        // Control points sit in [0..1] output space inside the 0..2.0 axis.
                        val ny = (((1f - (offset.y - pad) / h)) * yMax).coerceIn(0f, 1f)
                        return nx to ny
                    }

                    detectTapGestures(
                        onTap = { pos ->
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val sorted = currentCurve.points.sortedBy { it.x }
                            val hit = sorted.indexOfFirst { p ->
                                val px = pad + p.x * w
                                val py = pad + (1f - (p.y / yMax)) * h
                                hypot(pos.x - px, pos.y - py) <= hitRadius
                            }
                            currentOnSelectPoint(if (hit >= 0) hit else null)
                        },
                        onDoubleTap = { pos ->
                            val (nx, ny) = toNormPoint(pos)
                            currentOnAddPoint(nx, ny)
                        },
                        onLongPress = { pos ->
                            val remover = currentOnRemovePoint ?: return@detectTapGestures
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val sorted = currentCurve.points.sortedBy { it.x }
                            val hit = sorted.indexOfFirst { p ->
                                val px = pad + p.x * w
                                val py = pad + (1f - (p.y / yMax)) * h
                                hypot(pos.x - px, pos.y - py) <= hitRadius
                            }
                            if (hit > 0 && hit < sorted.lastIndex) {
                                remover(hit)
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    val pad = 18.dp.toPx()
                    val hitRadius = 36.dp.toPx()
                    fun toNormPoint(offset: Offset): Pair<Float, Float> {
                        val w = (size.width - pad * 2f).coerceAtLeast(1f)
                        val h = (size.height - pad * 2f).coerceAtLeast(1f)
                        val nx = ((offset.x - pad) / w).coerceIn(0f, 1f)
                        val ny = (((1f - (offset.y - pad) / h)) * yMax).coerceIn(0f, 1f)
                        return nx to ny
                    }

                    detectDragGestures(
                        onDragStart = { start ->
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val sorted = currentCurve.points.sortedBy { it.x }

                            // 1) Control points first (highest priority, >=32dp touch target)
                            var chosen: DragTarget? = null
                            var bestPtIdx = -1
                            var bestDist = hitRadius
                            sorted.forEachIndexed { idx, p ->
                                val px = pad + p.x * w
                                val py = pad + (1f - (p.y / yMax)) * h
                                val d = hypot(start.x - px, start.y - py)
                                if (d <= bestDist) {
                                    bestDist = d
                                    bestPtIdx = idx
                                }
                            }
                            if (bestPtIdx >= 0) {
                                chosen = DragTarget.Point(bestPtIdx)
                                currentOnSelectPoint(bestPtIdx)
                                val p = sorted[bestPtIdx]
                                val px = pad + p.x * w
                                val py = pad + (1f - (p.y / yMax)) * h
                                liveTooltip = "p${bestPtIdx + 1}(${"%.2f".format(p.x)}, ${"%.2f".format(p.y)})" to Offset(px, py)
                            }

                            // 2) Limit line handle (right edge / line hit band)
                            if (chosen == null && currentOnLimitChange != null) {
                                val limY = pad + (1f - (currentLimit / yMax)) * h
                                if (abs(start.y - limY) <= 24.dp.toPx()) {
                                    chosen = DragTarget.Limit
                                    liveTooltip = "LIM ${"%.2f".format(currentLimit)}x" to Offset(start.x, limY)
                                }
                            }

                            // 3) Deadzone vertical handle band
                            if (chosen == null && currentOnDeadzoneChange != null) {
                                val dzX = pad + currentDeadzone * w
                                if (abs(start.x - dzX) <= 24.dp.toPx() && start.x <= pad + w * 0.56f) {
                                    chosen = DragTarget.Deadzone
                                    liveTooltip = "DZ ${"%.2f".format(currentDeadzone)}" to Offset(dzX, start.y)
                                }
                            }

                            // 4) Bezier handles if visible
                            if (chosen == null && currentShowHandles) {
                                sorted.forEachIndexed { idx, p ->
                                    if (idx < sorted.lastIndex && chosen == null) {
                                        val hx = pad + p.hOutX * w
                                        val hy = pad + (1f - (p.hOutY / yMax)) * h
                                        if (hypot(start.x - hx, start.y - hy) <= hitRadius) {
                                            chosen = DragTarget.Handle(idx, isOut = true)
                                            liveTooltip = "h${idx + 1}(${"%.2f".format(p.hOutX)}, ${"%.2f".format(p.hOutY)})" to Offset(hx, hy)
                                        }
                                    }
                                    if (idx > 0 && chosen == null) {
                                        val hx = pad + p.hInX * w
                                        val hy = pad + (1f - (p.hInY / yMax)) * h
                                        if (hypot(start.x - hx, start.y - hy) <= hitRadius) {
                                            chosen = DragTarget.Handle(idx, isOut = false)
                                            liveTooltip = "h${idx + 1}(${"%.2f".format(p.hInX)}, ${"%.2f".format(p.hInY)})" to Offset(hx, hy)
                                        }
                                    }
                                }
                            }
                            dragTarget = chosen
                        },
                        onDragEnd = {
                            dragTarget = null
                            liveTooltip = null
                        },
                        onDragCancel = {
                            dragTarget = null
                            liveTooltip = null
                        },
                        onDrag = { change, _ ->
                            val target = dragTarget ?: return@detectDragGestures
                            change.consume()
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            when (target) {
                                is DragTarget.Point -> {
                                    val (nx, ny) = toNormPoint(change.position)
                                    currentOnMovePoint(target.index, nx, ny)
                                    val sorted = currentCurve.points.sortedBy { it.x }
                                    val clampedX = when (target.index) {
                                        0 -> 0f
                                        sorted.lastIndex -> 1f
                                        else -> {
                                            val minX = sorted.getOrNull(target.index - 1)?.x?.plus(0.02f) ?: 0f
                                            val maxX = sorted.getOrNull(target.index + 1)?.x?.minus(0.02f) ?: 1f
                                            nx.coerceIn(minX.coerceAtMost(maxX), maxX.coerceAtLeast(minX))
                                        }
                                    }
                                    val px = pad + clampedX * w
                                    val py = pad + (1f - (ny / yMax)) * h
                                    liveTooltip = "p${target.index + 1}(${"%.2f".format(clampedX)}, ${"%.2f".format(ny)})" to Offset(px, py)
                                }
                                is DragTarget.Handle -> {
                                    val (nx, ny) = toNormPoint(change.position)
                                    currentOnMoveHandle(target.index, target.isOut, nx, ny)
                                    val px = pad + nx * w
                                    val py = pad + (1f - (ny / yMax)) * h
                                    liveTooltip = "h${target.index + 1}(${"%.2f".format(nx)}, ${"%.2f".format(ny)})" to Offset(px, py)
                                }
                                is DragTarget.Deadzone -> {
                                    val dz = ((change.position.x - pad) / w).coerceIn(0f, 0.50f)
                                    val rounded = (dz * 100f).roundToInt() / 100f
                                    currentOnDeadzoneChange?.invoke(rounded)
                                    liveTooltip = "DZ ${"%.2f".format(rounded)}" to Offset(pad + rounded * w, change.position.y.coerceIn(pad, pad + h))
                                }
                                is DragTarget.Limit -> {
                                    val rawLim = (1f - (change.position.y - pad) / h) * yMax
                                    val lim = ((rawLim.coerceIn(0.10f, 10.00f)) * 20f).roundToInt() / 20f
                                    currentOnLimitChange?.invoke(lim)
                                    val limY = pad + (1f - (lim.coerceIn(0f, yMax) / yMax)) * h
                                    liveTooltip = "MAX ${"%.2f".format(lim)}x" to Offset(change.position.x.coerceIn(pad, pad + w), limY)
                                }
                            }
                        },
                    )
                },
        ) {
            val pad = 18.dp.toPx()
            val w = (size.width - pad * 2f).coerceAtLeast(1f)
            val h = (size.height - pad * 2f).coerceAtLeast(1f)
            fun toPx(nx: Float, outY: Float): Offset =
                Offset(pad + nx.coerceIn(0f, 1f) * w, pad + (1f - (outY.coerceIn(0f, yMax) / yMax)) * h)

            // 1. Phase tint zones: START 0..0.2 (green), MID 0.2..0.8 (neutral), END 0.8..1.0 (blue)
            if (showPhaseZones && !lowRamMode) {
                drawRect(
                    color = TunerColors.accent.copy(alpha = 0.065f),
                    topLeft = Offset(pad, pad),
                    size = Size(w * 0.2f, h),
                )
                drawRect(
                    color = Color.White.copy(alpha = 0.015f),
                    topLeft = Offset(pad + w * 0.2f, pad),
                    size = Size(w * 0.6f, h),
                )
                drawRect(
                    color = Color(0xFF4BA3FF).copy(alpha = 0.065f),
                    topLeft = Offset(pad + w * 0.8f, pad),
                    size = Size(w * 0.2f, h),
                )
            }

            // Subtle inner neon ambient glow when registered
            if (isRegistered && !lowRamMode) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            activeColor.copy(alpha = 0.14f),
                            activeColor.copy(alpha = 0.03f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.55f),
                        radius = size.maxDimension * 0.72f,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.55f),
                    radius = size.maxDimension * 0.72f,
                )
            }

            // 2. Instrument grid (4 vertical divisions, 4 horizontal 0.5x divisions)
            val divs = 4
            for (i in 0..divs) {
                val fx = pad + w * i / divs
                val fy = pad + h * i / divs
                drawLine(TunerColors.graphGrid, Offset(fx, pad), Offset(fx, pad + h), strokeWidth = 1.dp.toPx())
                drawLine(
                    color = if (i == 2) TunerColors.line.copy(alpha = 0.85f) else TunerColors.graphGrid,
                    start = Offset(pad, fy),
                    end = Offset(pad + w, fy),
                    strokeWidth = if (i == 2) 1.2.dp.toPx() else 1.dp.toPx(),
                )
            }

            // Zone divider hairlines at t = 0.2 and t = 0.8
            if (showPhaseZones) {
                drawLine(
                    color = TunerColors.accent.copy(alpha = 0.22f),
                    start = Offset(pad + w * 0.2f, pad),
                    end = Offset(pad + w * 0.2f, pad + h),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = ghostDash,
                )
                drawLine(
                    color = Color(0xFF4BA3FF).copy(alpha = 0.24f),
                    start = Offset(pad + w * 0.8f, pad),
                    end = Offset(pad + w * 0.8f, pad + h),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = ghostDash,
                )
            }

            // 1:1 linear diagonal reference inside [0..1]
            drawLine(
                color = TunerColors.line.copy(alpha = 0.65f),
                start = toPx(0f, 0f),
                end = toPx(1f, 1f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = ghostDash,
            )

            // 3. Draggable deadzone band (vertical orange band + handle)
            val dzEnd = deadzoneEnd.coerceIn(0f, 0.50f)
            if (dzEnd > 0.001f || onDeadzoneChange != null) {
                val dzW = dzEnd * w
                if (dzW > 0f) {
                    drawRect(
                        color = TunerColors.warn.copy(alpha = if (lowRamMode) 0.14f else 0.18f),
                        topLeft = Offset(pad, pad),
                        size = Size(dzW, h),
                    )
                }
                val dzLineX = pad + dzW
                drawLine(
                    color = TunerColors.warn.copy(alpha = 0.78f),
                    start = Offset(dzLineX, pad),
                    end = Offset(dzLineX, pad + h),
                    strokeWidth = 1.5.dp.toPx(),
                )
                if (onDeadzoneChange != null) {
                    drawCircle(color = TunerColors.surfaceSolid, radius = 6.5.dp.toPx(), center = Offset(dzLineX, pad + h * 0.88f))
                    drawCircle(color = TunerColors.warn, radius = 6.5.dp.toPx(), center = Offset(dzLineX, pad + h * 0.88f), style = Stroke(width = 1.8.dp.toPx()))
                }
            }

            // 4. Draggable horizontal limit line (0.10..10.00x subtle red/orange + handle; visually capped at top edge)
            val lim = limit.coerceIn(0.10f, 10.00f)
            val limColor = Color(0xFFFF6E40)
            val limY = pad + (1f - (lim.coerceIn(0f, yMax) / yMax)) * h
            drawLine(
                color = limColor.copy(alpha = 0.82f),
                start = Offset(pad, limY),
                end = Offset(pad + w, limY),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = dashEffect,
            )
            if (onLimitChange != null) {
                drawCircle(color = TunerColors.surfaceSolid, radius = 6.5.dp.toPx(), center = Offset(pad + w * 0.94f, limY))
                drawCircle(color = limColor, radius = 6.5.dp.toPx(), center = Offset(pad + w * 0.94f, limY), style = Stroke(width = 1.8.dp.toPx()))
            }

            // 5. A/B ghost of previous registered curve (dashed)
            val prevPts = previousPoints?.takeIf { it.size >= 2 }
            val prevModel = prevPts?.let { CurveModel.fromPoints(it, curve.tension) }
            if (prevModel != null && (!lowRamMode || abShowPrevious)) {
                val gp = Path()
                val n = 72
                for (i in 0..n) {
                    val x = i.toFloat() / n
                    val py = prevModel.evaluate(x, phases, 0f..dzEnd, gainPreview, lim)
                    val pt = toPx(x, py)
                    if (i == 0) gp.moveTo(pt.x, pt.y) else gp.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = gp,
                    color = if (abShowPrevious) TunerColors.accent else TunerColors.graphGhost.copy(alpha = 0.85f),
                    style = Stroke(
                        width = if (abShowPrevious) 2.4.dp.toPx() else 1.6.dp.toPx(),
                        pathEffect = if (abShowPrevious) null else ghostDash,
                        join = StrokeJoin.Round,
                    ),
                )
            } else if (ghostCurve != null && !lowRamMode) {
                val gp = Path()
                val n = 64
                for (i in 0..n) {
                    val x = i.toFloat() / n
                    val pt = toPx(x, ghostCurve.evaluate(x))
                    if (i == 0) gp.moveTo(pt.x, pt.y) else gp.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = gp,
                    color = TunerColors.graphGhost,
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Butt),
                )
            }

            // Secondary (inactive) channel curve reference
            if (dragCurve != null) {
                val dp = Path()
                val samples = 64
                for (i in 0..samples) {
                    val x = i.toFloat() / samples
                    val pt = toPx(x, dragCurve.evaluate(x))
                    if (i == 0) dp.moveTo(pt.x, pt.y) else dp.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = dp,
                    color = if (isDragChannelActive) TunerColors.accent.copy(alpha = 0.28f) else TunerColors.warn.copy(alpha = 0.42f),
                    style = Stroke(
                        width = 1.4.dp.toPx(),
                        pathEffect = if (isDragChannelActive) null else dashEffect,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // Actual telemetry trace overlay
            val activeTrace = if (playPath.size >= 2) playPath else actualTrace
            if (activeTrace.size >= 2) {
                val ap = Path()
                activeTrace.forEachIndexed { idx, (tx, ty) ->
                    val pt = toPx(tx, ty)
                    if (idx == 0) ap.moveTo(pt.x, pt.y) else ap.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = ap,
                    color = TunerColors.textPrimary.copy(alpha = 0.85f),
                    style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round),
                )
            }

            // Predicted solver trace (optional)
            if (predictedSamples != null && predictedSamples.size >= 2) {
                val pp = Path()
                predictedSamples.forEachIndexed { idx, y ->
                    val x = idx.toFloat() / predictedSamples.lastIndex
                    val pt = toPx(x, y)
                    if (idx == 0) pp.moveTo(pt.x, pt.y) else pp.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = pp,
                    color = TunerColors.textPrimary.copy(alpha = 0.4f),
                    style = Stroke(width = 1.2.dp.toPx(), join = StrokeJoin.Round),
                )
            }

            // 6. Active shaped curve (monotone + phases + deadzone + gain + limit clamp)
            val targetPath = Path()
            val samples = 100
            for (i in 0..samples) {
                val x = i.toFloat() / samples
                val outY = curve.evaluate(x, phases, 0f..dzEnd, gainPreview, lim)
                val pt = toPx(x, outY)
                if (i == 0) targetPath.moveTo(pt.x, pt.y) else targetPath.lineTo(pt.x, pt.y)
            }
            val currentAlpha = if (abShowPrevious && prevModel != null) 0.40f else 1.0f
            if (!lowRamMode && currentAlpha > 0.5f) {
                drawPath(
                    path = targetPath,
                    color = activeColor.copy(alpha = if (isRegistered) 0.34f else 0.18f),
                    style = Stroke(
                        width = if (isRegistered) 8.dp.toPx() else 5.5.dp.toPx(),
                        pathEffect = activeStrokeEffect,
                        join = StrokeJoin.Round,
                        cap = StrokeCap.Round,
                    ),
                )
            }
            drawPath(
                path = targetPath,
                color = activeColor.copy(alpha = currentAlpha),
                style = Stroke(
                    width = 2.6.dp.toPx(),
                    pathEffect = activeStrokeEffect,
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round,
                ),
            )

            // Subtle faint baseline curve through the control points (0..1) when gain != 1
            if (abs(gainPreview - 1.0f) > 0.05f) {
                val basePath = Path()
                for (i in 0..64) {
                    val x = i.toFloat() / 64
                    val pt = toPx(x, curve.evaluate(x))
                    if (i == 0) basePath.moveTo(pt.x, pt.y) else basePath.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = basePath,
                    color = activeColor.copy(alpha = 0.25f),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = ghostDash),
                )
            }

            // 7. Control points (squares for endpoints, circles for interior) & optional Bezier handles
            val sorted = curve.points.sortedBy { it.x }
            sorted.forEachIndexed { idx, p ->
                val anchor = toPx(p.x, p.y)
                if (showHandles) {
                    if (idx < sorted.lastIndex) {
                        val hOut = toPx(p.hOutX, p.hOutY)
                        drawLine(activeColor.copy(alpha = 0.35f), anchor, hOut, strokeWidth = 1.dp.toPx())
                        drawCircle(color = TunerColors.surfaceRaised, radius = 3.5.dp.toPx(), center = hOut)
                        drawCircle(color = activeColor.copy(alpha = 0.72f), radius = 3.5.dp.toPx(), center = hOut, style = Stroke(width = 1.dp.toPx()))
                    }
                    if (idx > 0) {
                        val hIn = toPx(p.hInX, p.hInY)
                        drawLine(activeColor.copy(alpha = 0.35f), anchor, hIn, strokeWidth = 1.dp.toPx())
                        drawCircle(color = TunerColors.surfaceRaised, radius = 3.5.dp.toPx(), center = hIn)
                        drawCircle(color = activeColor.copy(alpha = 0.72f), radius = 3.5.dp.toPx(), center = hIn, style = Stroke(width = 1.dp.toPx()))
                    }
                }

                val isEndpoint = idx == 0 || idx == sorted.lastIndex
                val isDraggingThis = (dragTarget as? DragTarget.Point)?.index == idx
                val selected = idx == selectedPointIndex || isDraggingThis
                val nodeColor = if (selected) TunerColors.accent else activeColor

                if (!lowRamMode) {
                    drawCircle(
                        color = nodeColor.copy(alpha = if (isDraggingThis) 0.30f else if (selected) 0.22f else 0.10f),
                        radius = if (isDraggingThis) 16.dp.toPx() else if (selected) 13.dp.toPx() else 10.dp.toPx(),
                        center = anchor,
                    )
                }

                if (isEndpoint) {
                    val boxSize = if (selected) 12.dp.toPx() else 10.dp.toPx()
                    val topLeft = Offset(anchor.x - boxSize / 2f, anchor.y - boxSize / 2f)
                    drawRect(
                        color = if (selected) TunerColors.accent else TunerColors.bg,
                        topLeft = topLeft,
                        size = Size(boxSize, boxSize),
                    )
                    drawRect(
                        color = nodeColor,
                        topLeft = topLeft,
                        size = Size(boxSize, boxSize),
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                } else {
                    val radius = if (selected) 6.5.dp.toPx() else 5.2.dp.toPx()
                    drawCircle(
                        color = if (selected) TunerColors.accent else TunerColors.bg,
                        radius = radius,
                        center = anchor,
                    )
                    drawCircle(
                        color = nodeColor,
                        radius = radius,
                        center = anchor,
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                }
            }
        }

        // Right-edge compact axis scale labels (2.0x / 1.0x / LIM)
        MonoText(
            text = "2.0x",
            style = TunerType.monoSmall.copy(fontSize = 9.sp),
            color = TunerColors.textMuted.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 6.dp),
        )
        MonoText(
            text = "1.0x",
            style = TunerType.monoSmall.copy(fontSize = 9.sp),
            color = TunerColors.textMuted.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp),
        )
        axisLabel?.let { lbl ->
            MonoText(
                text = lbl,
                style = TunerType.monoSmall.copy(fontSize = 10.sp),
                color = activeColor,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 6.dp, start = 8.dp),
            )
        }
        // Subtle phase zone captions at bottom
        if (showPhaseZones && axisLabel == null) {
            MonoText(
                text = "START",
                style = TunerType.monoSmall.copy(fontSize = 8.sp),
                color = TunerColors.accent.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 3.dp),
            )
            MonoText(
                text = "MID",
                style = TunerType.monoSmall.copy(fontSize = 8.sp),
                color = TunerColors.textMuted.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp),
            )
            MonoText(
                text = "END",
                style = TunerType.monoSmall.copy(fontSize = 8.sp),
                color = Color(0xFF4BA3FF).copy(alpha = 0.70f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 3.dp),
            )
        }

        // Tiny live coordinate tooltip while dragging
        val draggingTip = liveTooltip
        if (draggingTip != null && canvasSize.width > 0 && canvasSize.height > 0) {
            val (label, pos) = draggingTip
            val tipW = with(density) { 116.dp.toPx() }
            val tipH = with(density) { 26.dp.toPx() }
            val xOff = (pos.x - tipW / 2f).coerceIn(8f, (canvasSize.width - tipW - 8f).coerceAtLeast(8f))
            val yOff = if (pos.y > tipH + 28f) pos.y - tipH - 22f else pos.y + 24f
            Box(
                modifier = Modifier
                    .offset { IntOffset(xOff.roundToInt(), yOff.roundToInt()) }
                    .background(TunerColors.surfaceSolid.copy(alpha = 0.94f), RoundedCornerShape(10.dp))
                    .border(1.dp, activeColor.copy(alpha = 0.85f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                MonoText(
                    text = label,
                    style = TunerType.monoSmall,
                    color = activeColor,
                    maxLines = 1,
                )
            }
        } else if (axisLabel == null) {
            val sortedPts = curve.points.sortedBy { it.x }
            val selPt = selectedPointIndex?.let { sortedPts.getOrNull(it) }
            if (selPt != null && selectedPointIndex != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(TunerColors.surfaceSolid.copy(alpha = 0.90f), RoundedCornerShape(10.dp))
                        .border(1.dp, activeColor.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    MonoText(
                        text = "p${selectedPointIndex + 1}(${"%.2f".format(selPt.x)}, ${"%.2f".format(selPt.y)})",
                        style = TunerType.monoSmall,
                        color = activeColor,
                    )
                }
            }
        }
    }
}

/**
 * Compact test pad visualizing the scripted motionevent injection trajectory.
 */
@Composable
fun CurveTestPad(
    playPath: List<Pair<Float, Float>>,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val shape = remember { RoundedCornerShape(12.dp) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .background(TunerColors.bg.copy(alpha = 0.85f), shape)
            .border(1.dp, TunerColors.line.copy(alpha = 0.75f), shape)
            .testTag("curve_test_pad"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val midY = size.height / 2f
            val padX = 16.dp.toPx()
            val spanW = (size.width - padX * 2f).coerceAtLeast(1f)
            drawLine(TunerColors.graphGrid, Offset(padX, midY), Offset(padX + spanW, midY), strokeWidth = 1.dp.toPx())
            if (playPath.isNotEmpty()) {
                val lastU = playPath.last().second
                val dotX = padX + lastU * spanW
                drawLine(TunerColors.accent, Offset(padX, midY), Offset(dotX, midY), strokeWidth = 2.dp.toPx())
                drawCircle(TunerColors.accent, radius = 5.dp.toPx(), center = Offset(dotX, midY))
            }
            if (progress > 0f && progress < 1f) {
                drawRect(
                    color = TunerColors.accent.copy(alpha = 0.25f),
                    topLeft = Offset.Zero,
                    size = Size(size.width * progress, 2.dp.toPx()),
                )
            }
        }
    }
}
