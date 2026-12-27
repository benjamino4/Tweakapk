package dev.tuner.app.ui.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.lock.LockMode
import dev.tuner.app.core.lock.LockPoint
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.Stepper
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.hypot

/**
 * Full-screen semi-transparent Compose calibration overlay for placing fixed LockPoints.
 * Includes draggable lock crosshair, draggable start marker, last injected drag ghost trail,
 * ±1px / ±0.5% nudge steppers, Test, Repeat x3 scatter plot, Save Lock, and Cancel.
 */
@Composable
fun CalibrationOverlayContent(
    screenW: Int,
    screenH: Int,
    onInteraction: () -> Unit,
    onSave: (LockPoint) -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shaper by AppGraph.shaperParams.collectAsStateWithLifecycle()
    val lastTrail by AppGraph.lockExecutor.lastTrail.collectAsStateWithLifecycle()

    var lockX by remember { mutableFloatStateOf(0.50f) }
    var lockY by remember { mutableFloatStateOf(0.42f) }
    var startX by remember { mutableFloatStateOf(0.25f) }
    var startY by remember { mutableFloatStateOf(0.65f) }
    var scatterPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var dragTarget by remember { mutableIntStateOf(0) } // 0=none, 1=start, 2=lock

    val safeW = screenW.coerceAtLeast(1).toFloat()
    val safeH = screenH.coerceAtLeast(1).toFloat()

    fun currentDraft(): LockPoint = LockPoint(
        name = "LOCK_${System.currentTimeMillis() % 1000}",
        mode = LockMode.PERCENTAGE,
        x = lockX.coerceIn(0f, 1f),
        y = lockY.coerceIn(0f, 1f),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TunerColors.bg.copy(alpha = 0.42f)),
    ) {
        // Full-screen touch surface for dragging start marker and lock crosshair
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(screenW, screenH) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            onInteraction()
                            val lx = lockX * size.width
                            val ly = lockY * size.height
                            val sx = startX * size.width
                            val sy = startY * size.height
                            val dLock = hypot(offset.x - lx, offset.y - ly)
                            val dStart = hypot(offset.x - sx, offset.y - sy)
                            dragTarget = if (dStart < 96f && dStart < dLock) 1 else 2
                        },
                        onDragEnd = { dragTarget = 0 },
                        onDragCancel = { dragTarget = 0 },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onInteraction()
                            val w = size.width.coerceAtLeast(1).toFloat()
                            val h = size.height.coerceAtLeast(1).toFloat()
                            if (dragTarget == 1) {
                                startX = (startX + dragAmount.x / w).coerceIn(0f, 1f)
                                startY = (startY + dragAmount.y / h).coerceIn(0f, 1f)
                            } else {
                                lockX = (lockX + dragAmount.x / w).coerceIn(0f, 1f)
                                lockY = (lockY + dragAmount.y / h).coerceIn(0f, 1f)
                            }
                        },
                    )
                },
        ) {
            val sx = startX * size.width
            val sy = startY * size.height
            val lx = lockX * size.width
            val ly = lockY * size.height

            // Connecting vector
            drawLine(
                color = TunerColors.line,
                start = Offset(sx, sy),
                end = Offset(lx, ly),
                strokeWidth = 1.dp.toPx(),
            )

            // Ghost trail of last executed drag path
            if (lastTrail.size >= 2) {
                val p = Path()
                lastTrail.forEachIndexed { idx, (tx, ty) ->
                    val px = (tx / safeW) * size.width
                    val py = (ty / safeH) * size.height
                    if (idx == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                drawPath(
                    path = p,
                    color = TunerColors.graphGhost,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // Start marker
            drawCircle(
                color = TunerColors.textPrimary,
                radius = 12.dp.toPx(),
                center = Offset(sx, sy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
            drawCircle(
                color = TunerColors.textPrimary,
                radius = 2.dp.toPx(),
                center = Offset(sx, sy),
            )

            // Lock crosshair
            val r = 18.dp.toPx()
            val arm = 28.dp.toPx()
            drawCircle(
                color = TunerColors.accent,
                radius = r,
                center = Offset(lx, ly),
                style = Stroke(width = 1.5.dp.toPx()),
            )
            drawLine(
                color = TunerColors.accent,
                start = Offset(lx - arm, ly),
                end = Offset(lx + arm, ly),
                strokeWidth = 1.5.dp.toPx(),
            )
            drawLine(
                color = TunerColors.accent,
                start = Offset(lx, ly - arm),
                end = Offset(lx, ly + arm),
                strokeWidth = 1.5.dp.toPx(),
            )

            // Endpoint scatter dots on canvas
            scatterPoints.forEach { (px, py) ->
                drawCircle(
                    color = TunerColors.warn,
                    radius = 3.dp.toPx(),
                    center = Offset((px / safeW) * size.width, (py / safeH) * size.height),
                )
            }
        }

        // Top coordinate badge
        val pxX = (lockX * safeW).toInt()
        val pxY = (lockY * safeH).toInt()
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
                .background(TunerColors.surface.copy(alpha = 0.92f), RoundedCornerShape(2.dp))
                .border(1.dp, TunerColors.accent.copy(alpha = 0.7f), RoundedCornerShape(2.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            MonoText(
                text = String.format(
                    Locale.US,
                    "LOCK %.1f%% %.1f%%  (%d,%dpx)",
                    lockX * 100f,
                    lockY * 100f,
                    pxX,
                    pxY,
                ),
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )
        }

        // Bottom control panel
        Panel(
            backgroundColor = TunerColors.surface.copy(alpha = 0.95f),
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "CALIBRATION // FIXED LOCK",
                    trailing = {
                        MonoText(
                            text = statusText ?: "120s IDLE",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    },
                )

                // Nudge steppers (±1px X / ±0.5% Y)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoText(text = "X ±1PX", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = "${pxX}px",
                            onDecrement = {
                                onInteraction()
                                lockX = (lockX - 1f / safeW).coerceIn(0f, 1f)
                            },
                            onIncrement = {
                                onInteraction()
                                lockX = (lockX + 1f / safeW).coerceIn(0f, 1f)
                            },
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        MonoText(text = "Y ±0.5%", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        Stepper(
                            valueText = String.format(Locale.US, "%.1f%%", lockY * 100f),
                            onDecrement = {
                                onInteraction()
                                lockY = (lockY - 0.005f).coerceIn(0f, 1f)
                            },
                            onIncrement = {
                                onInteraction()
                                lockY = (lockY + 0.005f).coerceIn(0f, 1f)
                            },
                        )
                    }
                }

                // Repeat x3 endpoint scatter mini-plot (~80dp)
                if (scatterPoints.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .background(TunerColors.bg, RoundedCornerShape(2.dp))
                                .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp)),
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                drawLine(TunerColors.graphGrid, Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1f)
                                drawLine(TunerColors.graphGrid, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1f)
                                val targetX = lockX * safeW
                                val targetY = lockY * safeH
                                val scalePx = with(density) { 1.dp.toPx() }
                                scatterPoints.forEach { (ex, ey) ->
                                    val dx = ((ex - targetX) * 0.5f * scalePx).coerceIn(-cx + 4f, cx - 4f)
                                    val dy = ((ey - targetY) * 0.5f * scalePx).coerceIn(-cy + 4f, cy - 4f)
                                    drawCircle(
                                        color = TunerColors.warn,
                                        radius = 3.dp.toPx(),
                                        center = Offset(cx + dx, cy + dy),
                                    )
                                }
                            }
                        }
                        MonoText(
                            text = "SCATTER (${scatterPoints.size} pts)\nCentered on target lock",
                            style = TunerType.monoSmall,
                            color = TunerColors.warn,
                        )
                    }
                }

                // Action buttons: Test, Repeat x3, Save Lock, Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = "TEST",
                        onClick = {
                            onInteraction()
                            val draft = currentDraft()
                            scope.launch {
                                val res = AppGraph.lockExecutor.execute(
                                    draft,
                                    (startX * safeW) to (startY * safeH),
                                    shaper,
                                    screenW,
                                    screenH,
                                )
                                scatterPoints = listOf(res.endpointPx)
                                statusText = if (res.succeeded) "TEST OK" else (res.error ?: "TEST ERR")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "x3",
                        onClick = {
                            onInteraction()
                            val draft = currentDraft()
                            scope.launch {
                                val pts = AppGraph.lockExecutor.repeatX3(
                                    draft,
                                    (startX * safeW) to (startY * safeH),
                                    shaper,
                                    screenW,
                                    screenH,
                                )
                                scatterPoints = pts
                                statusText = "x3 DONE (${pts.size})"
                            }
                        },
                        modifier = Modifier.weight(0.8f),
                    )
                    TunerButton(
                        label = "SAVE",
                        accent = true,
                        onClick = {
                            onInteraction()
                            onSave(currentDraft())
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "CANCEL",
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
