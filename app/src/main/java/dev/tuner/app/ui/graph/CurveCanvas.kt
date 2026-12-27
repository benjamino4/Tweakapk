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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.ui.theme.TunerColors
import kotlin.math.hypot

private sealed interface DragTarget {
    data class Point(val index: Int) : DragTarget
    data class Handle(val index: Int, val isOut: Boolean) : DragTarget
}

/**
 * Interactive full-bleed Compose Canvas curve editor:
 * - Drag control points & bezier handles
 * - Double-tap canvas to add a point; tap a point to select it
 * - Renders ghost curve (graphGhost), dashed target (accent), solid predicted/actual trace (warn / textPrimary)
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
    dragCurve: CurveModel? = null,
    height: Dp = 240.dp,
) {
    var dragTarget by remember { mutableStateOf<DragTarget?>(null) }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
    val ghostDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(TunerColors.bg, RoundedCornerShape(2.dp))
            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
            .testTag("curve_editor_canvas"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(curve, showHandles) {
                    val pad = 16.dp.toPx()
                    fun toNorm(offset: Offset): Pair<Float, Float> {
                        val w = (size.width - pad * 2f).coerceAtLeast(1f)
                        val h = (size.height - pad * 2f).coerceAtLeast(1f)
                        val nx = ((offset.x - pad) / w).coerceIn(0f, 1f)
                        val ny = (1f - (offset.y - pad) / h).coerceIn(0f, 1f)
                        return nx to ny
                    }

                    detectTapGestures(
                        onTap = { pos ->
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val sorted = curve.points.sortedBy { it.x }
                            val hit = sorted.indexOfFirst { p ->
                                val px = pad + p.x * w
                                val py = pad + (1f - p.y) * h
                                hypot(pos.x - px, pos.y - py) <= 28.dp.toPx()
                            }
                            onSelectPoint(if (hit >= 0) hit else null)
                        },
                        onDoubleTap = { pos ->
                            val (nx, ny) = toNorm(pos)
                            onAddPoint(nx, ny)
                        },
                    )
                }
                .pointerInput(curve, showHandles) {
                    val pad = 16.dp.toPx()
                    fun toNorm(offset: Offset): Pair<Float, Float> {
                        val w = (size.width - pad * 2f).coerceAtLeast(1f)
                        val h = (size.height - pad * 2f).coerceAtLeast(1f)
                        val nx = ((offset.x - pad) / w).coerceIn(0f, 1f)
                        val ny = (1f - (offset.y - pad) / h).coerceIn(0f, 1f)
                        return nx to ny
                    }

                    detectDragGestures(
                        onDragStart = { start ->
                            val w = (size.width - pad * 2f).coerceAtLeast(1f)
                            val h = (size.height - pad * 2f).coerceAtLeast(1f)
                            val sorted = curve.points.sortedBy { it.x }
                            val hitRadius = 26.dp.toPx()

                            var chosen: DragTarget? = null
                            if (showHandles) {
                                sorted.forEachIndexed { idx, p ->
                                    if (idx < sorted.lastIndex) {
                                        val hx = pad + p.hOutX * w
                                        val hy = pad + (1f - p.hOutY) * h
                                        if (hypot(start.x - hx, start.y - hy) <= hitRadius) {
                                            chosen = DragTarget.Handle(idx, isOut = true)
                                        }
                                    }
                                    if (idx > 0 && chosen == null) {
                                        val hx = pad + p.hInX * w
                                        val hy = pad + (1f - p.hInY) * h
                                        if (hypot(start.x - hx, start.y - hy) <= hitRadius) {
                                            chosen = DragTarget.Handle(idx, isOut = false)
                                        }
                                    }
                                }
                            }
                            if (chosen == null) {
                                val ptIdx = sorted.indexOfFirst { p ->
                                    val px = pad + p.x * w
                                    val py = pad + (1f - p.y) * h
                                    hypot(start.x - px, start.y - py) <= hitRadius
                                }
                                if (ptIdx >= 0) {
                                    chosen = DragTarget.Point(ptIdx)
                                    onSelectPoint(ptIdx)
                                }
                            }
                            dragTarget = chosen
                        },
                        onDragEnd = { dragTarget = null },
                        onDragCancel = { dragTarget = null },
                        onDrag = { change, _ ->
                            val target = dragTarget ?: return@detectDragGestures
                            change.consume()
                            val (nx, ny) = toNorm(change.position)
                            when (target) {
                                is DragTarget.Point -> onMovePoint(target.index, nx, ny)
                                is DragTarget.Handle -> onMoveHandle(target.index, target.isOut, nx, ny)
                            }
                        },
                    )
                },
        ) {
            val pad = 16.dp.toPx()
            val w = (size.width - pad * 2f).coerceAtLeast(1f)
            val h = (size.height - pad * 2f).coerceAtLeast(1f)
            fun toPx(nx: Float, ny: Float): Offset = Offset(pad + nx * w, pad + (1f - ny) * h)

            // Grid lines (4x4 instrument grid)
            val divs = 4
            for (i in 0..divs) {
                val fx = pad + w * i / divs
                val fy = pad + h * i / divs
                drawLine(TunerColors.graphGrid, Offset(fx, pad), Offset(fx, pad + h), strokeWidth = 1.dp.toPx())
                drawLine(TunerColors.graphGrid, Offset(pad, fy), Offset(pad + w, fy), strokeWidth = 1.dp.toPx())
            }

            // 1:1 linear diagonal reference
            drawLine(
                color = TunerColors.line.copy(alpha = 0.7f),
                start = toPx(0f, 0f),
                end = toPx(1f, 1f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = ghostDash,
            )

            // Ghost of previous curve
            if (ghostCurve != null) {
                val gp = Path()
                val n = 60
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

            // Solid predicted response curve from solver
            if (predictedSamples != null && predictedSamples.size >= 2) {
                val pp = Path()
                predictedSamples.forEachIndexed { idx, y ->
                    val x = idx.toFloat() / predictedSamples.lastIndex
                    val pt = toPx(x, y)
                    if (idx == 0) pp.moveTo(pt.x, pt.y) else pp.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = pp,
                    color = TunerColors.textPrimary.copy(alpha = 0.55f),
                    style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round),
                )
            }

            // Dashed DRAG curve (amber)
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
                    color = TunerColors.warn,
                    style = Stroke(width = 2.0.dp.toPx(), pathEffect = dashEffect, join = StrokeJoin.Round),
                )
            }

            // Solid actual telemetry / played trace overlay
            val activeTrace = if (playPath.size >= 2) playPath else actualTrace
            if (activeTrace.size >= 2) {
                val ap = Path()
                activeTrace.forEachIndexed { idx, (tx, ty) ->
                    val pt = toPx(tx, ty)
                    if (idx == 0) ap.moveTo(pt.x, pt.y) else ap.lineTo(pt.x, pt.y)
                }
                drawPath(
                    path = ap,
                    color = TunerColors.textPrimary,
                    style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round),
                )
            }

            // Solid SWIPE curve (primary accent)
            val targetPath = Path()
            val samples = 64
            for (i in 0..samples) {
                val x = i.toFloat() / samples
                val pt = toPx(x, curve.evaluate(x))
                if (i == 0) targetPath.moveTo(pt.x, pt.y) else targetPath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = targetPath,
                color = TunerColors.accent,
                style = Stroke(width = 2.4.dp.toPx(), join = StrokeJoin.Round),
            )

            // Bezier handles and control points
            val sorted = curve.points.sortedBy { it.x }
            sorted.forEachIndexed { idx, p ->
                val anchor = toPx(p.x, p.y)
                if (showHandles) {
                    if (idx < sorted.lastIndex) {
                        val hOut = toPx(p.hOutX, p.hOutY)
                        drawLine(TunerColors.accent.copy(alpha = 0.45f), anchor, hOut, strokeWidth = 1.dp.toPx())
                        drawCircle(
                            color = TunerColors.surfaceRaised,
                            radius = 4.dp.toPx(),
                            center = hOut,
                        )
                        drawCircle(
                            color = TunerColors.accent.copy(alpha = 0.85f),
                            radius = 4.dp.toPx(),
                            center = hOut,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                    if (idx > 0) {
                        val hIn = toPx(p.hInX, p.hInY)
                        drawLine(TunerColors.accent.copy(alpha = 0.45f), anchor, hIn, strokeWidth = 1.dp.toPx())
                        drawCircle(
                            color = TunerColors.surfaceRaised,
                            radius = 4.dp.toPx(),
                            center = hIn,
                        )
                        drawCircle(
                            color = TunerColors.accent.copy(alpha = 0.85f),
                            radius = 4.dp.toPx(),
                            center = hIn,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                }

                val selected = idx == selectedPointIndex
                val boxSize = if (selected) 10.dp.toPx() else 8.dp.toPx()
                val topLeft = Offset(anchor.x - boxSize / 2f, anchor.y - boxSize / 2f)
                drawRect(
                    color = if (selected) TunerColors.accent else TunerColors.bg,
                    topLeft = topLeft,
                    size = Size(boxSize, boxSize),
                )
                drawRect(
                    color = TunerColors.accent,
                    topLeft = topLeft,
                    size = Size(boxSize, boxSize),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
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
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(TunerColors.bg, RoundedCornerShape(2.dp))
            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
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
