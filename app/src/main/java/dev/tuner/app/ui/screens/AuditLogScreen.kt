package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.registry.AuditEntry
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AuditLogScreen(
    auditLog: AuditLogRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries by auditLog.entries.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .padding(12.dp)
            .testTag("screen_audit_log"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(
            title = "AUDIT LOG // RING BUFFER (${entries.size}/200)",
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TunerButton(label = "BACK", onClick = onBack)
            TunerButton(
                label = if (copied) "COPIED" else "COPY LOG",
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("TUNER audit log", auditLog.exportText()))
                    copied = true
                },
                modifier = Modifier.weight(1f),
            )
            TunerButton(
                label = "CLEAR",
                onClick = { auditLog.clear() },
            )
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 16.dp) {
                    MonoText(
                        text = "NO_AUDIT_ENTRIES: Write operations will be recorded here.",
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
            ) {
                items(entries) { entry ->
                    AuditLogRow(entry = entry)
                    HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun AuditLogRow(entry: AuditEntry) {
    val ts = remember(entry.timestampMs) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(entry.timestampMs))
    }
    val statusColor = when (entry.result) {
        "OK" -> TunerColors.accent
        "EXPORT_LOGGED" -> TunerColors.warn
        else -> TunerColors.danger
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(text = ts, style = TunerType.monoSmall, color = TunerColors.textMuted)
            MonoText(text = entry.result, style = TunerType.monoSmall, color = statusColor)
        }
        MonoText(text = entry.keyId, style = TunerType.value13, color = TunerColors.textPrimary)
        MonoText(
            text = "${entry.oldValue ?: "null"} -> ${entry.newValue}",
            style = TunerType.monoSmall,
            color = TunerColors.accent,
        )
        entry.detail?.let { detail ->
            MonoText(text = detail, style = TunerType.monoSmall, color = TunerColors.textMuted)
        }
    }
}
