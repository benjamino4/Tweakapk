package dev.tuner.app.ui.curve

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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.ui.theme.TunerColors
import kotlin.math.abs
import kotlin.math.hypot

private sealed interface ShaperDrag {
    data class Point(val index: Int) : ShaperDrag
    data object LimitLine : ShaperDrag
    data object DeadzoneEdge : ShaperDrag
}

/**
 * Interactive 2D input shaper canvas:
 * - Solid accent: SWIPE curve
 * - Dashed warn (accent-2): DRAG curve
 * - Draggable horizontal limit line & vertical deadzone band edge
 * - Ghost curve & live actual trace overlay
 * - Tap/drag points, double-tap to reset point to linear, long-press to delete interior point
 */
@Composable
fun ShaperCanvas(
    params: ShaperParams,
    activeClass: GestureClass,
    ghostCurve: CurveModel?,
    actualTrace: List<Pair<Float, Float>>,
    onUpdateCurve: (GestureClass, CurveModel) -> Unit,
    onUpdateLimit: (GestureClass, Float) -> Unit,
    onUpdateDeadzoneEnd: (GestureClass, Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 230.dp,
) {
    var dragTarget by remember { mutableStateOf<ShaperDrag?>(null) }
    val dashDrag = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) }
    val dashLimit = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(TunerColors.bg, RoundedCornerShape(2.dp))
            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
            .testTag("shaper_canvas"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(params, activeClass) {
                    val pad = 16.dp.toPx()
                    fun toNorm(offset: Offset): Pair<Float, Float> {
                        val w = (size.width - pad * 2f).coerceAtLeast(1f)
                        val h = (size.height - pad * 2f).coerceAtLeast(1f)
                        val nx = ((offset.x - pad) / w).coerceIn(0f, 1f)
                        val ny = (1f - (offset.y - pad) / h).coerceIn(0f, 1f)
                        return nx to ny
                    }
                    detectTapGestures(
                        onDoubleTap = { pos ->
                            val (nx, ny) = toNorm(pos)
                            val curve = params.curveFor(activeClass)
                            val sorted = curve.points.sortedBy { it.x }
                            val hit = sorted.indexOfFirst { hypot(it.x - nx, it.y - ny) <= 0.10f }
                            if (hit >= 0) {
                                val resetPt = sorted[hit].copy(y = sorted[hit].x)
                                onUpdateCurve(activeClass, curve.withUpdatedPoint(hit, resetPt))
                            } else {
                                onUpdateCurve(activeClass, curve.addPoint(nx, ny))
                            }
                        },
                        onLongPress = { pos ->
                            val (nx, ny) = toNorm(pos)
                            val curve = params.curveFor(activeClass)
                            val sorted = curve.points.sortedBy { it.x }
                            val hit = sorted.indexOfFirst { hypot(it.x - nx, it.y - ny) <= 0.10f }
                            if (hit > 0 && hit < sorted.lastIndex) {
                                onUpdateCurve(activeClass, curve.removePoint(hit))
                            }
                        },
                    )
                }
                .pointerInput(params, activeClass) {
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
                            val curve = params.curveFor(activeClass)
                            val sorted = curve.points.sortedBy { it.x }
                            val hitR = 24.dp.toPx()
                            val ptIdx = sorted.indexOfFirst { p ->
                                hypot(start.x - (pad + p.x * w), start.y - (pad + (1f - p.y) * h)) <= hitR
                            }
                            val limY = pad + (1f - params.limitFor(activeClass).coerceIn(0.1f, 1f)) * h
                            val dzX = pad + params.deadzoneFor(activeClass).endInclusive.coerceIn(0f, 0.5f) * w
                            dragTarget = when {
                                ptIdx >= 0 -> ShaperDrag.Point(ptIdx)
                                abs(start.y - limY) <= 18.dp.toPx() -> ShaperDrag.LimitLine
                                abs(start.x - dzX) <= 18.dp.toPx() -> ShaperDrag.DeadzoneEdge
                                else -> null
                            }
                        },
                        onDragEnd = { dragTarget = null },
                        onDragCancel = { dragTarget = null },
                        onDrag = { change, _ ->
                            val tgt = dragTarget ?: return@detectDragGestures
                            change.consume()
                            val (nx, ny) = toNorm(change.position)
                            when (tgt) {
                                is ShaperDrag.Point -> {
                                    val curve = params.curveFor(activeClass)
                                    val sorted = curve.points.sortedBy { it.x }
                                    if (tgt.index in sorted.indices) {
                                        onUpdateCurve(
                                            activeClass,
                                            curve.withUpdatedPoint(tgt.index, sorted[tgt.index].copy(x = nx, y = ny)),
                                        )
                                    }
                                }
                                ShaperDrag.LimitLine -> onUpdateLimit(activeClass, ny.coerceIn(0.2f, 1.0f))
                                ShaperDrag.DeadzoneEdge -> onUpdateDeadzoneEnd(activeClass, nx.coerceIn(0.0f, 0.4f))
                            }
                        },
                    )
                },
        ) {
            val pad = 16.dp.toPx()
            val w = (size.width - pad * 2f).coerceAtLeast(1f)
            val h = (size.height - pad * 2f).coerceAtLeast(1f)
            fun toPx(nx: Float, ny: Float): Offset = Offset(pad + nx * w, pad + (1f - ny) * h)

            // Instrument grid
            for (i in 0..4) {
                val gx = pad + w * i / 4f
                val gy = pad + h * i / 4f
                drawLine(TunerColors.graphGrid, Offset(gx, pad), Offset(gx, pad + h), strokeWidth = 1.dp.toPx())
                drawLine(TunerColors.graphGrid, Offset(pad, gy), Offset(pad + w, gy), strokeWidth = 1.dp.toPx())
            }

            // Deadzone band
            val dzEnd = params.deadzoneFor(activeClass).endInclusive.coerceIn(0f, 0.5f)
            if (dzEnd > 0.001f) {
                drawRect(
                    color = TunerColors.warn.copy(alpha = 0.14f),
                    topLeft = Offset(pad, pad),
                    size = Size(dzEnd * w, h),
                )
                drawLine(
                    color = TunerColors.warn.copy(alpha = 0.8f),
                    start = Offset(pad + dzEnd * w, pad),
                    end = Offset(pad + dzEnd * w, pad + h),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // Horizontal limit line
            val lim = params.limitFor(activeClass).coerceIn(0.1f, 1f)
            val limY = pad + (1f - lim) * h
            drawLine(
                color = TunerColors.danger.copy(alpha = 0.8f),
                start = Offset(pad, limY),
                end = Offset(pad + w, limY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashLimit,
            )

            // Ghost previous curve
            if (ghostCurve != null) {
                val gp = Path()
                for (i in 0..48) {
                    val x = i / 48f
                    val pt = toPx(x, ghostCurve.evaluate(x))
                    if (i == 0) gp.moveTo(pt.x, pt.y) else gp.lineTo(pt.x, pt.y)
                }
                drawPath(gp, TunerColors.graphGhost, style = Stroke(width = 1.4.dp.toPx()))
            }

            // DRAG curve (dashed accent-2 / warn)
            val dragPath = Path()
            for (i in 0..48) {
                val x = i / 48f
                val pt = toPx(x, params.evaluateShaped(GestureClass.DRAG, x).coerceIn(0f, 1f))
                if (i == 0) dragPath.moveTo(pt.x, pt.y) else dragPath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = dragPath,
                color = TunerColors.warn,
                style = Stroke(width = 2.dp.toPx(), pathEffect = dashDrag, join = StrokeJoin.Round),
            )

            // SWIPE curve (solid accent)
            val swipePath = Path()
            for (i in 0..48) {
                val x = i / 48f
                val pt = toPx(x, params.evaluateShaped(GestureClass.SWIPE, x).coerceIn(0f, 1f))
                if (i == 0) swipePath.moveTo(pt.x, pt.y) else swipePath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = swipePath,
                color = TunerColors.accent,
                style = Stroke(width = 2.2.dp.toPx(), join = StrokeJoin.Round),
            )

            // Live actual trace overlay
            if (actualTrace.size >= 2) {
                val ap = Path()
                actualTrace.forEachIndexed { idx, (tx, ty) ->
                    val pt = toPx(tx, ty)
                    if (idx == 0) ap.moveTo(pt.x, pt.y) else ap.lineTo(pt.x, pt.y)
                }
                drawPath(ap, TunerColors.textPrimary, style = Stroke(width = 1.5.dp.toPx()))
            }

            // Active curve control points
            val activeCurve = params.curveFor(activeClass)
            val ptColor = if (activeClass == GestureClass.SWIPE) TunerColors.accent else TunerColors.warn
            activeCurve.points.sortedBy { it.x }.forEach { p ->
                val anchor = toPx(p.x, p.y)
                val s = 8.dp.toPx()
                val tl = Offset(anchor.x - s / 2f, anchor.y - s / 2f)
                drawRect(TunerColors.bg, tl, Size(s, s))
                drawRect(ptColor, tl, Size(s, s), style = Stroke(width = 1.5.dp.toPx()))
            }
        }
    }
}
