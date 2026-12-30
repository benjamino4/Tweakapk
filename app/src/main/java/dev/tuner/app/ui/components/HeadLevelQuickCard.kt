package dev.tuner.app.ui.components

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.lock.BandMode
import dev.tuner.app.core.lock.LockCircle
import dev.tuner.app.core.lock.toHeadLevelLock
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.overlay.LockCircleOverlay
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

/**
 * Compact Head-Level / Recoil Lock quick card inside CURVE tab.
 * Player-placed head level (X free / Y locked). Uses existing LockCircleOverlay & HeadLevelExecutor.
 */
@Composable
fun HeadLevelQuickCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val circles by AppGraph.lockRepository.circles.collectAsStateWithLifecycle()
    val overlayRunning by LockCircleOverlay.runningFlow.collectAsStateWithLifecycle()
    val shellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val isOnline = shellTier != ShellTier.EXPORT

    val activeCircle = circles.firstOrNull() ?: LockCircle(
        name = "Head Level",
        centerX = 0.50f,
        centerY = 0.38f,
        radius = 0.08f,
        bandMode = BandMode.CLAMP,
    )
    var mode by remember(activeCircle.bandMode) { mutableStateOf(activeCircle.bandMode) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val dm = context.resources.displayMetrics
    val screenW = dm.widthPixels.coerceAtLeast(1)
    val screenH = dm.heightPixels.coerceAtLeast(1)

    LiquidGlassCard(
        borderColor = if (overlayRunning) TunerColors.accent.copy(alpha = 0.78f) else TunerColors.line,
        glow = overlayRunning,
        modifier = modifier.testTag("curve_head_level_card"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "HEAD-LEVEL / RECOIL LOCK",
                trailing = {
                    LiquidGlassPill(
                        active = overlayRunning,
                        tint = if (overlayRunning) TunerColors.accent else TunerColors.textMuted,
                        horizontalPadding = 8.dp,
                        verticalPadding = 3.dp,
                    ) {
                        MonoText(
                            text = if (overlayRunning) "OVERLAY ON" else mode.name,
                            style = TunerType.monoSmall,
                            color = if (overlayRunning) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                },
            )

            MonoText(
                text = "headY ${(activeCircle.centerY * 100).toInt()}% · radius ${(activeCircle.radius * 100).toInt()}% · X free / Y locked",
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )

            // Mode selector: CLAMP / SNAP / SNAP_HOLD
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BandMode.entries.forEach { m ->
                    val sel = mode == m
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .background(
                                if (sel) TunerColors.accent.copy(alpha = 0.16f) else TunerColors.bg.copy(alpha = 0.55f),
                                shape,
                            )
                            .border(
                                1.dp,
                                if (sel) TunerColors.accent else TunerColors.line,
                                shape,
                            )
                            .clickable(role = Role.RadioButton) {
                                mode = m
                                val updated = activeCircle.copy(bandMode = m)
                                AppGraph.lockRepository.saveCircle(updated)
                                AppGraph.railRepository.saveRail(toHeadLevelLock(updated, screenW, screenH))
                                statusText = "Mode set: ${m.name}"
                            }
                            .testTag("head_lock_mode_${m.name.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = m.name,
                            style = TunerType.monoSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            ),
                            color = if (sel) TunerColors.accent else TunerColors.textMuted,
                            maxLines = 1,
                        )
                    }
                }
            }

            val editModeOn by LockCircleOverlay.editModeFlow.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiquidGlassButton(
                    label = if (overlayRunning) "HIDE OVERLAY" else "SHOW OVERLAY",
                    filledAccent = !overlayRunning,
                    minHeight = 50.dp,
                    onClick = {
                        if (overlayRunning) {
                            val stop = Intent(context, LockCircleOverlay::class.java)
                                .setAction(LockCircleOverlay.ACTION_STOP)
                            runCatching { context.startService(stop) }
                            statusText = "Overlay closed (rail saved)"
                        } else if (!OverlayCompat.canDraw(context)) {
                            OverlayCompat.requestPermission(context)
                            statusText = "Grant overlay permission, then tap SHOW OVERLAY again."
                        } else {
                            LockCircleOverlay.editingCircle = activeCircle.copy(bandMode = mode)
                            runCatching {
                                val start = Intent(context, LockCircleOverlay::class.java).apply {
                                    action = LockCircleOverlay.ACTION_SET_EDIT_MODE
                                    putExtra(LockCircleOverlay.EXTRA_EDIT_MODE, false)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(start)
                                } else {
                                    context.startService(start)
                                }
                            }
                            statusText = "Pass-through ON. Tap EDIT handle or EDIT button to move."
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("head_lock_edit_overlay_button"),
                )
                LiquidGlassButton(
                    label = if (overlayRunning && editModeOn) "DONE EDIT" else "EDIT RAIL",
                    accent = true,
                    minHeight = 50.dp,
                    onClick = {
                        if (!OverlayCompat.canDraw(context)) {
                            OverlayCompat.requestPermission(context)
                            statusText = "Grant overlay permission first."
                        } else {
                            LockCircleOverlay.editingCircle = activeCircle.copy(bandMode = mode)
                            runCatching {
                                val nextEdit = if (overlayRunning) !editModeOn else true
                                val intent = Intent(context, LockCircleOverlay::class.java).apply {
                                    action = LockCircleOverlay.ACTION_SET_EDIT_MODE
                                    putExtra(LockCircleOverlay.EXTRA_EDIT_MODE, nextEdit)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(intent)
                                } else {
                                    context.startService(intent)
                                }
                            }
                            statusText = if (overlayRunning && editModeOn) "Pass-through restored." else "Edit mode ON — drag circle, resize, or tap LOCK."
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("head_lock_toggle_edit_button"),
                )
            }

            LiquidGlassButton(
                label = if (busy) "RUNNING..." else "TEST RAIL SCRIPT",
                enabled = isOnline && !busy,
                accent = true,
                minHeight = 48.dp,
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val rail = toHeadLevelLock(activeCircle.copy(bandMode = mode), screenW, screenH)
                            AppGraph.railRepository.saveRail(rail)
                            val res = AppGraph.railExecutor.execute(
                                rail = rail,
                                tier = "SCRIPTED",
                                screenW = screenW,
                                screenH = screenH,
                            )
                            statusText = if (res.succeeded) {
                                "OK: test ${mode.name} (${res.commandsSent} cmds)"
                            } else {
                                "FAILED: ${res.note ?: "shell error"}"
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("head_lock_test_button"),
            )

            statusText?.let { msg ->
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = when {
                        msg.startsWith("OK") -> TunerColors.accent
                        msg.startsWith("FAILED") -> TunerColors.danger
                        else -> TunerColors.warn
                    },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.warn.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .border(1.dp, TunerColors.warn.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                MonoText(
                    text = "Player-placed head level. Does not detect enemies. Non-root scripted gestures only.",
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = TunerColors.warn,
                )
            }
        }
    }
}
