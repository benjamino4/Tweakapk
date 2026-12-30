package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.registry.AuditEntry
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AuditLogScreen(
    auditLog: AuditLogRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val entries by auditLog.entries.collectAsStateWithLifecycle()
    val shellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val isOnline = shellTier != ShellTier.EXPORT
    val ffPkg by AppGraph.boostEngine.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var copied by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("screen_audit_log"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(
            title = "AUDIT TIMELINE (${entries.size}/200)",
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassButton(
                label = "BACK",
                minHeight = 48.dp,
                onClick = onBack,
            )
            LiquidGlassButton(
                label = if (busy) "ROLLING..." else "ROLLBACK LAST 5",
                filledAccent = isOnline && entries.isNotEmpty() && !busy,
                enabled = isOnline && entries.isNotEmpty() && !busy,
                minHeight = 48.dp,
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val results = auditLog.rollbackLast(
                                count = 5,
                                registry = AppGraph.registryRepository,
                                router = AppGraph.shellRouter,
                                ffPackage = ffPkg.detectedFfPackage,
                            )
                            val ok = results.count { it.ok }
                            statusBanner = "ROLLBACK: $ok/${results.size} OK" +
                                (results.firstOrNull { !it.ok }?.let { " · ${it.message}" } ?: "")
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("audit_rollback_last5_button"),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassButton(
                label = if (copied) "COPIED" else "COPY LOG",
                minHeight = 48.dp,
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("TUNER audit log", auditLog.exportText()))
                    copied = true
                },
                modifier = Modifier.weight(1f),
            )
            LiquidGlassButton(
                label = "CLEAR",
                minHeight = 48.dp,
                onClick = {
                    auditLog.clear()
                    statusBanner = "LOG CLEARED"
                },
                modifier = Modifier.weight(1f),
            )
        }

        statusBanner?.let { msg ->
            MonoText(
                text = msg,
                style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold),
                color = if (msg.contains("FAILED") || msg.contains("0/")) TunerColors.warn else TunerColors.accent,
            )
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                LiquidGlassCard {
                    MonoText(
                        text = "NO_AUDIT_ENTRIES: Write, boost, curve, and launch operations are recorded here with rollback support.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries, key = { it.id }) { entry ->
                    AuditLogRow(
                        entry = entry,
                        isOnline = isOnline,
                        busy = busy,
                        onRevert = {
                            scope.launch {
                                busy = true
                                try {
                                    val res = auditLog.revertEntry(
                                        entryId = entry.id,
                                        registry = AppGraph.registryRepository,
                                        router = AppGraph.shellRouter,
                                        ffPackage = ffPkg.detectedFfPackage,
                                    )
                                    statusBanner = "${entry.keyId}: ${res.message}"
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AuditLogRow(
    entry: AuditEntry,
    isOnline: Boolean,
    busy: Boolean,
    onRevert: () -> Unit,
) {
    val ts = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(entry.timestampMs))
    }
    val statusColor = when (entry.result) {
        "OK" -> TunerColors.accent
        "EXPORT_LOGGED", "PARTIAL" -> TunerColors.warn
        else -> TunerColors.danger
    }
    val reversible = entry.category != "ROLLBACK" && (
        entry.keyId.startsWith("settings.") ||
            entry.keyId.startsWith("device_config.") ||
            entry.keyId.startsWith("wm.") ||
            entry.keyId.startsWith("boost.")
        )

    LiquidGlassCard(contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(text = ts, style = TunerType.monoSmall, color = TunerColors.textMuted)
                    LiquidGlassPill(
                        active = false,
                        tint = TunerColors.accent,
                        horizontalPadding = 6.dp,
                        verticalPadding = 2.dp,
                    ) {
                        MonoText(text = entry.category, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                    }
                }
                MonoText(text = entry.result, style = TunerType.monoSmall.copy(fontWeight = FontWeight.Bold), color = statusColor)
            }
            MonoText(text = entry.keyId, style = TunerType.value13, color = TunerColors.textPrimary)
            MonoText(
                text = "${entry.oldValue ?: "null"} → ${entry.newValue}",
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )
            entry.detail?.let { detail ->
                MonoText(text = detail, style = TunerType.monoSmall, color = TunerColors.textMuted)
            }
            if (reversible) {
                LiquidGlassButton(
                    label = "REVERT",
                    enabled = isOnline && !busy,
                    minHeight = 48.dp,
                    onClick = onRevert,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audit_revert_${entry.id}"),
                )
            }
        }
    }
}
