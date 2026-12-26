package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.HookBridge
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.lock.AxisLockMode
import dev.tuner.app.core.lock.BandMode
import dev.tuner.app.core.lock.CalibrationOverlay
import dev.tuner.app.core.lock.EdgeBehavior
import dev.tuner.app.core.lock.EngageOn
import dev.tuner.app.core.lock.HeadLevelLock
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.lock.LOCK_HONEST_LIMITS
import dev.tuner.app.core.lock.LockCircle
import dev.tuner.app.core.lock.LockMode
import dev.tuner.app.core.lock.LockPoint
import dev.tuner.app.core.lock.TriggerType
import dev.tuner.app.core.lock.hasFingerprintMismatch
import dev.tuner.app.core.lock.toHeadLevelLock
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.service.TunerService
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.components.controls.Segmented
import dev.tuner.app.ui.components.controls.SquareToggle
import dev.tuner.app.ui.components.controls.Stepper
import dev.tuner.app.ui.overlay.LockCircleOverlay
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

@Composable
fun LocksScreen(
    onOpenCircleWizard: () -> Unit = {},
    onOpenSetupWizard: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val locks by AppGraph.lockRepository.locks.collectAsStateWithLifecycle()
    val headLocks by AppGraph.lockRepository.headLevelLocks.collectAsStateWithLifecycle()
    val circles by AppGraph.lockRepository.circles.collectAsStateWithLifecycle()
    val shaper by AppGraph.shaperParams.collectAsStateWithLifecycle()
    val executing by AppGraph.lockExecutor.isExecuting.collectAsStateWithLifecycle()
    val headLocked by AppGraph.headLevelExecutor.lockedActive.collectAsStateWithLifecycle()
    val execStatus by AppGraph.lockExecutor.lastStatus.collectAsStateWithLifecycle()
    val shellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val appPrefs by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
    val caps by AppGraph.capabilities.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var scatterPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var scatterWarning by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val hookStatus = remember(shellTier) {
        val raw = AppGraph.hookBridge.probe()
        if (shellTier != ShellTier.ROOT && raw !is HookStatus.Available) {
            HookStatus.Unavailable("${HookBridge.REASON_MISSING_MODULE} (ROOT required)")
        } else {
            raw
        }
    }

    val dm = context.resources.displayMetrics
    val screenW = dm.widthPixels.coerceAtLeast(1)
    val screenH = dm.heightPixels.coerceAtLeast(1)
    val dpi = dm.densityDpi.coerceAtLeast(1)
    val defaultStart = (screenW * 0.25f) to (screenH * 0.65f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_locks"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Always-visible verbatim compliance note
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.warn.copy(alpha = 0.5f),
            contentPadding = 8.dp,
            modifier = Modifier.testTag("locks_compliance_note"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }

        // Top actions bar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TunerButton(
                label = "NEW CIRCLE",
                onClick = {
                    if (!appPrefs.circleWizardDone) {
                        onOpenCircleWizard()
                    } else if (!OverlayCompat.canDraw(context)) {
                        OverlayCompat.requestPermission(context)
                        message = "GRANT_OVERLAY_PERMISSION_FIRST"
                    } else {
                        LockCircleOverlay.editingCircle = null
                        runCatching {
                            val i = Intent(context, LockCircleOverlay::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
                            else context.startService(i)
                        }
                    }
                },
                accent = true,
                modifier = Modifier.testTag("locks_new_circle_button"),
            )
            TunerButton(
                label = "NEW LOCK",
                onClick = {
                    if (!OverlayCompat.canDraw(context)) {
                        OverlayCompat.requestPermission(context)
                        message = "GRANT_OVERLAY_PERMISSION_FIRST"
                    } else {
                        runCatching {
                            val i = Intent(context, CalibrationOverlay::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i)
                            else context.startService(i)
                        }
                    }
                },
                modifier = Modifier.testTag("locks_new_button"),
            )
            TunerButton(
                label = "NEW Y-LOCK",
                onClick = {
                    AppGraph.lockRepository.saveHeadLevelLock(
                        HeadLevelLock(name = "HEAD_Y_${headLocks.size + 1}", headY = 0.42f, tolerance = 0.06f),
                    )
                    message = "CREATED HEAD-LEVEL Y-LOCK"
                },
            )
            TunerButton(
                label = "PANIC UP",
                onClick = {
                    AppGraph.lockExecutor.panicRelease()
                    AppGraph.headLevelExecutor.panicRelease()
                    message = "PANIC_UP_SENT"
                },
                modifier = Modifier.testTag("locks_panic_button"),
            )
            TunerButton(
                label = "WIZARD",
                onClick = onOpenSetupWizard,
            )
            TunerButton(
                label = "EXPORT",
                onClick = {
                    val bundleJson = AppGraph.lockRepository.exportJson()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("TUNER Locks", bundleJson))
                    message = "EXPORTED (${locks.size}pt/${headLocks.size}y/${circles.size}c)"
                },
            )
            TunerButton(
                label = "IMPORT",
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val raw = cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    AppGraph.lockRepository.importJson(raw)
                        .onSuccess { count -> message = "IMPORTED $count ITEM(S)" }
                        .onFailure { err -> message = "IMPORT_ERR: ${err.message}" }
                },
            )
        }

        // Capability / status strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusBadge(text = if (headLocked) "LOCKED" else "IDLE", on = headLocked, onColor = TunerColors.warn)
                StatusBadge(text = "OVL", on = caps.hasOverlay)
                StatusBadge(text = "HOOK", on = hookStatus.isAvailable)
            }
            (message ?: execStatus)?.let { msg ->
                MonoText(text = msg, style = TunerType.monoSmall, color = if (executing) TunerColors.warn else TunerColors.accent, maxLines = 1)
            }
        }

        // Repeat x3 scatter plot
        if (scatterPoints.isNotEmpty()) {
            Panel(backgroundColor = TunerColors.surface, borderColor = if (scatterWarning != null) TunerColors.warn else TunerColors.line, contentPadding = 10.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeader(title = "REPEAT x3 ENDPOINT SCATTER")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp)),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawLine(TunerColors.graphGrid, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f))
                            drawLine(TunerColors.graphGrid, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height))
                            scatterPoints.forEach { (px, py) ->
                                drawCircle(
                                    TunerColors.warn,
                                    radius = 4.dp.toPx(),
                                    center = Offset((px / screenW) * size.width, (py / screenH) * size.height),
                                )
                            }
                        }
                    }
                    scatterWarning?.let { MonoText(text = it, style = TunerType.monoSmall, color = TunerColors.warn) }
                }
            }
        }

        // Floating LockCircle section
        SectionHeader(title = "LOCK CIRCLES (${circles.size})")
        if (circles.isEmpty()) {
            Panel(contentPadding = 10.dp) {
                MonoText(text = "NO_CIRCLES: Tap NEW CIRCLE to run CircleWizard and place a floating combat zone.", style = TunerType.monoSmall, color = TunerColors.textMuted)
            }
        } else {
            circles.forEach { c ->
                val mismatch = hasFingerprintMismatch(c, screenW, screenH, dpi)
                Panel(borderColor = if (mismatch) TunerColors.warn else TunerColors.line, contentPadding = 10.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionHeader(
                            title = c.name,
                            trailing = {
                                MonoText(
                                    text = "Y=${"%.2f".format(c.centerY)} R=${"%.2f".format(c.radius)}",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.accent,
                                )
                            },
                        )
                        if (mismatch) {
                            MonoText(
                                text = "WARN: Saved for ${c.deviceFingerprint}, current is ${screenW}x${screenH}@${dpi}. Re-open overlay to confirm.",
                                style = TunerType.monoSmall,
                                color = TunerColors.warn,
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TunerButton(
                                label = "OVERLAY",
                                accent = true,
                                onClick = {
                                    if (!OverlayCompat.canDraw(context)) {
                                        OverlayCompat.requestPermission(context)
                                    } else {
                                        LockCircleOverlay.editingCircle = c
                                        runCatching { context.startService(Intent(context, LockCircleOverlay::class.java)) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TunerButton(
                                label = "TEST",
                                onClick = {
                                    scope.launch {
                                        val res = AppGraph.headLevelExecutor.execute(toHeadLevelLock(c, screenW, screenH), "SCRIPTED", screenW, screenH)
                                        message = res.note ?: "CIRCLE_TEST OK (${res.commandsSent})"
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TunerButton(
                                label = "x3",
                                onClick = {
                                    scope.launch {
                                        val rep = AppGraph.headLevelExecutor.repeatX3(toHeadLevelLock(c, screenW, screenH), screenW, screenH)
                                        scatterPoints = rep.endpointsPx
                                        scatterWarning = if (rep.outsideCircleWarning) "OUTSIDE_CIRCLE drift=${"%.1f".format(rep.maxDriftPx)}px" else null
                                    }
                                },
                            )
                            TunerButton(label = "DEL", onClick = { AppGraph.lockRepository.deleteCircle(c.id) })
                        }
                    }
                }
            }
        }

        // HeadLevelLock section
        SectionHeader(title = "HEAD-LEVEL Y-LOCKS (${headLocks.size})")
        if (headLocks.isEmpty()) {
            Panel(contentPadding = 10.dp) {
                MonoText(text = "NO_Y_LOCKS: Tap NEW Y-LOCK to add a horizontal band clamp or snap-back hold.", style = TunerType.monoSmall, color = TunerColors.textMuted)
            }
        } else {
            headLocks.forEach { hl ->
                HeadLevelCard(
                    lock = hl,
                    hookAvailable = hookStatus.isAvailable,
                    onUpdate = { AppGraph.lockRepository.saveHeadLevelLock(it) },
                    onTest = { tier ->
                        scope.launch {
                            val res = AppGraph.headLevelExecutor.execute(hl, tier = tier, screenW = screenW, screenH = screenH)
                            message = res.note ?: "${tier}_OK (${res.commandsSent})"
                        }
                    },
                    onDelete = { AppGraph.lockRepository.deleteHeadLevelLock(hl.id) },
                )
            }
        }

        // LockPoints section
        SectionHeader(title = "FIXED LOCK POINTS (${locks.size})")
        if (locks.isEmpty()) {
            Panel(contentPadding = 10.dp) {
                MonoText(text = "NO_LOCKS: Tap NEW LOCK to place a fixed endpoint with CalibrationOverlay.", style = TunerType.monoSmall, color = TunerColors.textMuted)
            }
        } else {
            locks.forEach { lock ->
                LockCard(
                    lock = lock,
                    hookAvailable = hookStatus.isAvailable,
                    onUpdate = { AppGraph.lockRepository.save(it) },
                    onTest = {
                        AppGraph.pendingLockExecution = Triple(lock, defaultStart, screenW to screenH)
                        runCatching {
                            val intent = Intent(context, TunerService::class.java).apply { action = TunerService.ACTION_EXEC_LOCK }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                            else context.startService(intent)
                        }
                    },
                    onRepeat3 = {
                        scope.launch {
                            scatterPoints = AppGraph.lockExecutor.repeatX3(lock, defaultStart, shaper, screenW, screenH)
                            scatterWarning = null
                            message = "REPEAT_X3 DONE (${scatterPoints.size} pts)"
                        }
                    },
                    onDelete = { AppGraph.lockRepository.delete(lock.id) },
                )
            }
        }

        // Honest limits block (always visible)
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
            modifier = Modifier.testTag("locks_honest_limits"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionHeader(title = "HONEST LIMITS")
                LOCK_HONEST_LIMITS.forEach { line ->
                    MonoText(text = "• $line", style = TunerType.monoSmall, color = TunerColors.textMuted)
                }
            }
        }
    }
}

@Composable
private fun HeadLevelCard(
    lock: HeadLevelLock,
    hookAvailable: Boolean,
    onUpdate: (HeadLevelLock) -> Unit,
    onTest: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Panel(borderColor = TunerColors.line, contentPadding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(
                title = lock.name,
                trailing = {
                    MonoText(
                        text = "Y=${"%.2f".format(lock.headY)} ±${"%.2f".format(lock.tolerance)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                    )
                },
            )
            MonoText(text = "HEAD Y", style = TunerType.monoSmall, color = TunerColors.textMuted)
            HairSlider(
                value = lock.headY,
                range = 0.05f..0.95f,
                defaultValue = 0.42f,
                onValueChange = { onUpdate(lock.copy(headY = it)) },
            )
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Segmented(
                    options = AxisLockMode.entries.map { it.label },
                    selected = lock.axisLock.label,
                    onSelect = { lbl -> AxisLockMode.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(axisLock = it)) } },
                )
                Segmented(
                    options = BandMode.entries.map { it.label },
                    selected = lock.bandMode.label,
                    onSelect = { lbl -> BandMode.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(bandMode = it)) } },
                )
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Segmented(
                    options = EdgeBehavior.entries.map { it.label },
                    selected = lock.edgeBehavior.label,
                    onSelect = { lbl -> EdgeBehavior.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(edgeBehavior = it)) } },
                )
                Segmented(
                    options = EngageOn.entries.map { it.label },
                    selected = lock.engageOn.label,
                    onSelect = { lbl -> EngageOn.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(engageOn = it)) } },
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MonoText(
                    text = if (hookAvailable) "TAP-THROUGH (HOOK)" else "TAP-THROUGH (NEEDS HOOK)",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                SquareToggle(
                    checked = lock.tapThrough && hookAvailable,
                    enabled = hookAvailable,
                    onCheckedChange = { onUpdate(lock.copy(tapThrough = it)) },
                    contentDescriptionText = "Tap-through",
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(text = "RETURN MS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Stepper(
                        valueText = "${lock.returnMs}ms",
                        onDecrement = { onUpdate(lock.copy(returnMs = (lock.returnMs - 20).coerceAtLeast(16))) },
                        onIncrement = { onUpdate(lock.copy(returnMs = (lock.returnMs + 20).coerceAtMost(800))) },
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(text = "HOLD MS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Stepper(
                        valueText = "${lock.holdMs}ms",
                        onDecrement = { onUpdate(lock.copy(holdMs = (lock.holdMs - 100).coerceAtLeast(0))) },
                        onIncrement = { onUpdate(lock.copy(holdMs = (lock.holdMs + 100).coerceAtMost(5000))) },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TunerButton(label = "SCRIPTED", accent = true, onClick = { onTest("SCRIPTED") }, modifier = Modifier.weight(1f))
                TunerButton(label = "HOOK", enabled = hookAvailable, onClick = { onTest("HOOK") }, modifier = Modifier.weight(1f))
                TunerButton(label = "DEL", onClick = onDelete)
            }
        }
    }
}

@Composable
private fun LockCard(
    lock: LockPoint,
    hookAvailable: Boolean,
    onUpdate: (LockPoint) -> Unit,
    onTest: () -> Unit,
    onRepeat3: () -> Unit,
    onDelete: () -> Unit,
) {
    Panel(borderColor = TunerColors.line, contentPadding = 10.dp, modifier = Modifier.testTag("lock_card_${lock.id}")) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(
                title = lock.name,
                trailing = {
                    MonoText(
                        text = if (lock.mode == LockMode.PERCENTAGE) "${"%.1f".format(lock.x * 100)}%, ${"%.1f".format(lock.y * 100)}%"
                        else "${"%.0f".format(lock.x)}, ${"%.0f".format(lock.y)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                    )
                },
            )
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Segmented(
                    options = LockMode.entries.map { it.label },
                    selected = lock.mode.label,
                    onSelect = { lbl -> LockMode.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(mode = it)) } },
                )
                Segmented(
                    options = GestureClass.entries.map { it.label },
                    selected = lock.gestureClass.label,
                    onSelect = { lbl -> GestureClass.entries.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(gestureClass = it)) } },
                )
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val allowedTriggers = if (hookAvailable) TriggerType.entries else TriggerType.entries.filter { it != TriggerType.HOOK }
                Segmented(
                    options = allowedTriggers.map { it.label },
                    selected = lock.trigger.label,
                    onSelect = { lbl -> allowedTriggers.firstOrNull { it.label == lbl }?.let { onUpdate(lock.copy(trigger = it)) } },
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(text = "HOLD MS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Stepper(
                        valueText = "${lock.holdMs}ms",
                        onDecrement = { onUpdate(lock.copy(holdMs = (lock.holdMs - 64).coerceAtLeast(0))) },
                        onIncrement = { onUpdate(lock.copy(holdMs = (lock.holdMs + 64).coerceAtMost(5000))) },
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(text = "REPEAT MS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Stepper(
                        valueText = "${lock.holdRepeatMs}ms",
                        onDecrement = { onUpdate(lock.copy(holdRepeatMs = (lock.holdRepeatMs - 8).coerceAtLeast(8))) },
                        onIncrement = { onUpdate(lock.copy(holdRepeatMs = (lock.holdRepeatMs + 8).coerceAtMost(250))) },
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MonoText(text = "APPROACH EASE-OUT (NO OVERSHOOT)", style = TunerType.monoSmall, color = TunerColors.textMuted)
                SquareToggle(checked = lock.approachEase, onCheckedChange = { onUpdate(lock.copy(approachEase = it)) }, contentDescriptionText = "Approach ease-out")
            }
            HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TunerButton(label = "TEST", onClick = onTest, accent = true, modifier = Modifier.weight(1f))
                TunerButton(label = "REPEAT x3", onClick = onRepeat3, modifier = Modifier.weight(1f))
                TunerButton(label = "DEL", onClick = onDelete)
            }
        }
    }
}
