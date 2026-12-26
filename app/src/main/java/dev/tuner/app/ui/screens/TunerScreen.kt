package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.registry.AuditEntry
import dev.tuner.app.core.telemetry.ImpactTimeline
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.SourceAvailability
import dev.tuner.app.core.telemetry.TelemetryCollector
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.Knob
import dev.tuner.app.ui.graph.OscilloscopeGraphPanel
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TunerScreen(
    viewModel: TunerViewModel,
    collector: TelemetryCollector,
    impactTimeline: ImpactTimeline,
    overlayRunning: Boolean,
    hapticsEnabled: Boolean = true,
    onOpenAuditLog: () -> Unit,
    onStartService: () -> Unit,
    onToggleOverlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.recentAuditEntries.collectAsStateWithLifecycle()
    val telemetryRunning by collector.running.collectAsStateWithLifecycle()
    val availability by collector.availability.collectAsStateWithLifecycle()
    val impactEvents by impactTimeline.events.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showVelocityStrip by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_tuner"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Inline danger toast on failure
        ui.inlineError?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.danger.copy(alpha = 0.14f), RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.danger, RoundedCornerShape(2.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("tuner_error_toast"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MonoText(
                    text = err,
                    style = TunerType.monoSmall,
                    color = TunerColors.danger,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                MonoText(
                    text = "[DISMISS]",
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = viewModel::dismissError)
                        .padding(6.dp),
                )
            }
        }

        // Top live oscilloscope strip wired to TelemetryCollector
        val stripSourceId = if (showVelocityStrip) TelemetrySourceIds.VELOCITY else TelemetrySourceIds.FRAME
        val stripBuffer = collector.buffers[stripSourceId]
        val stripAvailability = availability[stripSourceId] ?: SourceAvailability.Blocked(
            if (telemetryRunning) "PROBING_SOURCE" else "COLLECTOR_STOPPED",
        )
        if (stripBuffer != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OscilloscopeGraphPanel(
                    title = if (showVelocityStrip) "LIVE TOUCH VELOCITY" else "LIVE FRAME RATE",
                    unit = if (showVelocityStrip) " px/s" else " fps",
                    buffer = stripBuffer,
                    valueExtractor = { sample ->
                        if (showVelocityStrip) {
                            (sample as? Sample.VelocitySample)?.speed
                        } else {
                            (sample as? Sample.FrameSample)?.fps
                        }
                    },
                    availability = stripAvailability,
                    windowMs = 10_000L,
                    paused = !telemetryRunning,
                    showGhost = false,
                    ghostSamples = emptyList(),
                    events = impactEvents,
                    scrubEndTs = null,
                    onScrubEndTs = {},
                    height = 84.dp,
                    modifier = Modifier.testTag("tuner_live_strip"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = if (telemetryRunning) "STOP TEL" else "START TEL",
                        onClick = { if (telemetryRunning) collector.stop() else collector.start() },
                        accent = telemetryRunning,
                        modifier = Modifier.testTag("tuner_telemetry_toggle_button"),
                    )
                    TunerButton(
                        label = if (showVelocityStrip) "SHOW FPS" else "SHOW VEL",
                        onClick = { showVelocityStrip = !showVelocityStrip },
                        modifier = Modifier.testTag("tuner_strip_mode_button"),
                    )
                }
            }
        }

        // Action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TunerButton(
                label = if (ui.loading) "PROBING..." else "SCAN KEYS",
                onClick = viewModel::refresh,
                enabled = !ui.loading,
                modifier = Modifier.testTag("tuner_scan_button"),
            )
            TunerButton(
                label = if (overlayRunning) "OVL:ON" else "OVERLAY",
                onClick = onToggleOverlay,
                accent = overlayRunning,
                modifier = Modifier.testTag("tuner_overlay_toggle_button"),
            )
            TunerButton(
                label = "SERVICE",
                onClick = onStartService,
                modifier = Modifier.testTag("tuner_service_button"),
            )
            TunerButton(
                label = "LOG (${auditEntries.size})",
                onClick = onOpenAuditLog,
                modifier = Modifier.testTag("tuner_log_button"),
            )
        }

        // Knob Cluster
        SectionHeader(
            title = "INPUT KNOB CLUSTER",
            trailing = {
                MonoText(
                    text = "300ms DEBOUNCE",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            },
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val cols = if (maxWidth >= 540.dp) 3 else 2
            val chunked = ui.knobs.chunked(cols)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chunked.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { knob ->
                            KnobTile(
                                knob = knob,
                                hapticsEnabled = hapticsEnabled,
                                onDrag = { v -> viewModel.onKnobDrag(knob.spec.id, v) },
                                onRelease = { v -> viewModel.onKnobRelease(knob.spec.id, v) },
                                onTapExplainer = { viewModel.openExplainer(knob) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(cols - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Impact Timeline (real recent audit log entries)
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(
                    title = "IMPACT TIMELINE // RECENT WRITES",
                    trailing = {
                        MonoText(
                            text = "[ALL]",
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                            modifier = Modifier
                                .clickable(role = Role.Button, onClick = onOpenAuditLog)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    },
                )
                if (auditEntries.isEmpty()) {
                    MonoText(
                        text = "NO_EVENTS: Adjust a knob or key to record write impact.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                } else {
                    auditEntries.take(5).forEachIndexed { idx, entry ->
                        CompactAuditRow(entry = entry)
                        if (idx < 4 && idx < auditEntries.lastIndex) {
                            HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }

    ui.explainerDialogKnob?.let { knob ->
        KnobExplainerDialog(
            knob = knob,
            onResetStock = { viewModel.resetKnobToStock(knob.spec.id) },
            onCopyAdb = { cmd ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("TUNER adb cmd", cmd))
            },
            onDismiss = viewModel::closeExplainer,
        )
    }
}

@Composable
private fun KnobTile(
    knob: TunerKnobUi,
    hapticsEnabled: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (Float) -> Unit,
    onTapExplainer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val range = knob.descriptor?.safeRange ?: knob.explainer?.safeRange() ?: knob.spec.fallbackRange
    val effect = knob.descriptor?.gameEffect ?: knob.explainer?.gameEffect
        ?: "Android framework setting — no bundled explainer."

    Panel(
        backgroundColor = TunerColors.surface,
        borderColor = when {
            knob.isDirty -> TunerColors.warn.copy(alpha = 0.7f)
            !knob.enabled -> TunerColors.line.copy(alpha = 0.65f)
            else -> TunerColors.line
        },
        contentPadding = 10.dp,
        modifier = modifier.testTag("knob_card_${knob.spec.id}"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = knob.spec.shortLabel,
                    style = TunerType.label11,
                    color = if (knob.enabled) TunerColors.textPrimary else TunerColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TierChip(tier = knobTier(knob))
            }

            Knob(
                value = knob.draftValue,
                range = range,
                defaultValue = knob.spec.defaultValue,
                stockValue = knob.stockValue,
                isInteger = knob.spec.isInteger,
                enabled = knob.enabled,
                isDirty = knob.isDirty,
                label = knob.spec.shortLabel,
                unitSuffix = knob.spec.unitSuffix,
                hapticsEnabled = hapticsEnabled,
                onValueChange = onDrag,
                onValueChangeFinished = onRelease,
            )

            if (!knob.enabled && knob.disabledReason != null) {
                MonoText(
                    text = knob.disabledReason,
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

            MonoText(
                text = effect,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onTapExplainer)
                    .padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CompactAuditRow(entry: AuditEntry) {
    val timeStr = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestampMs))
    }
    val statusColor = when (entry.result) {
        "OK" -> TunerColors.accent
        "EXPORT_LOGGED" -> TunerColors.warn
        else -> TunerColors.danger
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(text = timeStr, style = TunerType.monoSmall, color = TunerColors.textMuted)
        MonoText(
            text = entry.keyId.substringAfterLast('.'),
            style = TunerType.monoSmall,
            color = TunerColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MonoText(
            text = "${entry.oldValue ?: "null"}->${entry.newValue}",
            style = TunerType.monoSmall,
            color = TunerColors.textMuted,
            maxLines = 1,
        )
        MonoText(text = entry.result, style = TunerType.monoSmall, color = statusColor)
    }
}

@Composable
private fun KnobExplainerDialog(
    knob: TunerKnobUi,
    onResetStock: () -> Unit,
    onCopyAdb: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var copied by remember { mutableStateOf(false) }
    val desc = knob.descriptor?.description ?: knob.explainer?.description
        ?: "Android framework setting — no bundled explainer."
    val effect = knob.descriptor?.gameEffect ?: knob.explainer?.gameEffect ?: "Unknown impact."
    val adbCmd = knob.descriptor?.toAdbCommand(knob.descriptor.currentValue)
        ?: "adb shell settings put ${knob.spec.id.substringAfter("settings.").replace('.', ' ')} <value>"

    Dialog(onDismissRequest = onDismiss) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = knob.spec.shortLabel,
                    trailing = { TierChip(tier = knobTier(knob)) },
                )
                MonoText(text = knob.spec.id, style = TunerType.monoSmall, color = TunerColors.textMuted)
                Panel(backgroundColor = TunerColors.bg, borderColor = TunerColors.line, contentPadding = 10.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MonoText(text = "DESCRIPTION", style = TunerType.label11, color = TunerColors.textMuted)
                        MonoText(text = desc, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                    }
                }
                Panel(backgroundColor = TunerColors.bg, borderColor = TunerColors.accent.copy(alpha = 0.45f), contentPadding = 10.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MonoText(text = "HOW IT AFFECTS THE GAME", style = TunerType.label11, color = TunerColors.accent)
                        MonoText(text = effect, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TunerButton(
                        label = "RESET STOCK",
                        onClick = onResetStock,
                        enabled = knob.stockValue != null && knob.enabled,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = if (copied) "COPIED" else "COPY ADB",
                        onClick = {
                            onCopyAdb(adbCmd)
                            copied = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                TunerButton(label = "CLOSE", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
