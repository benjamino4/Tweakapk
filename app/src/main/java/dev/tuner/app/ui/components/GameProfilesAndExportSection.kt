package dev.tuner.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.profile.FullProfileBundle
import dev.tuner.app.core.profile.GameProfile
import dev.tuner.app.core.profile.GameProfileStore
import dev.tuner.app.core.profile.ProfileExporter
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

/**
 * Full-bundle Game Profiles (AR Spray, Sniper Scope, Close Flick, Rush + custom)
 * and Full Profile JSON Export/Import section inside PRO -> PROFILES.
 */
@Composable
fun GameProfilesAndExportSection(
    store: GameProfileStore,
    exporter: ProfileExporter,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val profiles by store.profiles.collectAsStateWithLifecycle()
    val activeName by store.activeName.collectAsStateWithLifecycle()

    var selectedName by remember(profiles) { mutableStateOf(activeName ?: profiles.firstOrNull()?.name) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var exportTitle by remember { mutableStateOf("EXPORT JSON") }
    var showImportDialog by remember { mutableStateOf(false) }
    var importModeFull by remember { mutableStateOf(false) }
    var pendingFullBundle by remember { mutableStateOf<FullProfileBundle?>(null) }

    val selectedProfile: GameProfile? = profiles.firstOrNull { it.name == selectedName }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1) Game Profile Bundles Card
        LiquidGlassCard(modifier = Modifier.testTag("game_profiles_card")) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "GAME PROFILES",
                    trailing = {
                        MonoText(
                            text = "${profiles.size} BUNDLES",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    },
                )

                // Preset & custom chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    profiles.forEach { p ->
                        val active = p.name == selectedName
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.RadioButton) { selectedName = p.name },
                            contentAlignment = Alignment.Center,
                        ) {
                            LiquidGlassPill(
                                active = active,
                                tint = TunerColors.accent,
                                horizontalPadding = 12.dp,
                                verticalPadding = 8.dp,
                            ) {
                                MonoText(
                                    text = if (p.isBuiltIn) p.name else "★ ${p.name}",
                                    style = TunerType.monoSmall.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                    color = if (active) TunerColors.accent else TunerColors.textMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                selectedProfile?.let { p ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        MonoText(
                            text = p.name.uppercase() + if (p.isBuiltIn) " · PRESET" else " · CUSTOM",
                            style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                            color = if (p.name == activeName) TunerColors.accent else TunerColors.textPrimary,
                        )
                        MonoText(
                            text = "${p.settingsMap.size} settings · res=${p.resolutionPreset} · ${p.boostToggles.size} boost · ${p.debloatToggles.size} debloat",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                        p.dragTuneState?.let { d ->
                            MonoText(
                                text = "DRAG: ${d.points.size} pts · X ${"%.2f".format(d.xGain)} · Y ${"%.2f".format(d.yGain)} · smooth ${"%.2f".format(d.smoothness)}",
                                style = TunerType.monoSmall,
                                color = TunerColors.textPrimary,
                            )
                        }
                    }
                }

                // Action buttons row 1: [SAVE CURRENT] [LOAD] [DELETE]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassButton(
                        label = "SAVE CURRENT",
                        minHeight = 48.dp,
                        onClick = { showSaveDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("game_profile_save_button"),
                    )
                    LiquidGlassButton(
                        label = if (busy) "..." else "LOAD",
                        filledAccent = selectedProfile != null && !busy,
                        enabled = selectedProfile != null && !busy,
                        minHeight = 48.dp,
                        onClick = {
                            val target = selectedProfile ?: return@LiquidGlassButton
                            scope.launch {
                                busy = true
                                try {
                                    val report = store.load(target.name)
                                    statusText = report.summaryText()
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("game_profile_load_button"),
                    )
                    LiquidGlassButton(
                        label = "DELETE",
                        enabled = selectedProfile != null && !selectedProfile.isBuiltIn,
                        minHeight = 48.dp,
                        onClick = {
                            val target = selectedProfile ?: return@LiquidGlassButton
                            val ok = store.delete(target.name)
                            statusText = if (ok) "DELETED ${target.name}" else "Built-in presets cannot be deleted"
                            selectedName = store.profiles.value.firstOrNull()?.name
                        },
                        modifier = Modifier.testTag("game_profile_delete_button"),
                    )
                }

                // Action buttons row 2: [EXPORT] [IMPORT]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassButton(
                        label = "EXPORT",
                        minHeight = 48.dp,
                        onClick = {
                            exportTitle = "EXPORT GAME PROFILE(S)"
                            exportText = store.exportJson(selectedProfile?.name)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LiquidGlassButton(
                        label = "IMPORT",
                        minHeight = 48.dp,
                        onClick = {
                            importModeFull = false
                            showImportDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                statusText?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.contains("FAIL") || msg.contains("ERROR")) TunerColors.warn else TunerColors.accent,
                    )
                }
            }
        }

        // 2) Full Profile Bundle Export / Import Card
        LiquidGlassCard(modifier = Modifier.testTag("full_profile_export_card")) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "FULL PROFILE BUNDLE")
                MonoText(
                    text = "Bundles settings snapshot, SWIPE/DRAG curves, boost toggles, resolution preset, debloat list, and custom game profiles into one portable JSON.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LiquidGlassButton(
                        label = "EXPORT FULL PROFILE",
                        accent = true,
                        minHeight = 52.dp,
                        onClick = {
                            scope.launch {
                                val res = exporter.exportFullProfile()
                                exportTitle = "SAVED: ${res.filePath.substringAfterLast('/')}"
                                exportText = res.jsonText
                                statusText = "EXPORTED FULL -> ${res.filePath}"
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_full_profile_button"),
                    )
                    LiquidGlassButton(
                        label = "IMPORT FULL PROFILE",
                        minHeight = 52.dp,
                        onClick = {
                            importModeFull = true
                            showImportDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_full_profile_button"),
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showSaveDialog = false }) {
            LiquidGlassCard(
                borderColor = TunerColors.accent,
                contentPadding = 16.dp,
                glow = true,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "SAVE CURRENT BUNDLE")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(TunerColors.bg, RoundedCornerShape(10.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (name.isEmpty()) {
                            MonoText(text = "e.g. Tournament OneTap", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        }
                        BasicTextField(
                            value = name,
                            onValueChange = { name = it },
                            singleLine = true,
                            textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(
                            label = "CANCEL",
                            minHeight = 48.dp,
                            onClick = { showSaveDialog = false },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = "SAVE",
                            filledAccent = true,
                            minHeight = 48.dp,
                            onClick = {
                                val saved = store.saveCurrentAs(name)
                                selectedName = saved.name
                                statusText = "SAVED '${saved.name}'"
                                showSaveDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    exportText?.let { payload ->
        Dialog(onDismissRequest = { exportText = null }) {
            var copied by remember { mutableStateOf(false) }
            LiquidGlassCard(
                borderColor = TunerColors.accent,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = exportTitle)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(TunerColors.bg, RoundedCornerShape(10.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        MonoText(text = payload, style = TunerType.monoSmall, color = TunerColors.accent)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            label = if (copied) "COPIED" else "COPY",
                            minHeight = 48.dp,
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("TUNER Export", payload))
                                copied = true
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = "SHARE",
                            filledAccent = true,
                            minHeight = 48.dp,
                            onClick = {
                                val share = exporter.buildShareIntent(payload)
                                context.startActivity(Intent.createChooser(share, "Share TUNER Profile"))
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = "CLOSE",
                            minHeight = 48.dp,
                            onClick = { exportText = null },
                        )
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var raw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        Dialog(onDismissRequest = { showImportDialog = false }) {
            LiquidGlassCard(
                borderColor = TunerColors.accent,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = if (importModeFull) "IMPORT FULL BUNDLE" else "IMPORT GAME PROFILE")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(TunerColors.bg, RoundedCornerShape(10.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                    ) {
                        if (raw.isEmpty()) {
                            MonoText(
                                text = if (importModeFull) "Paste FullProfileBundle JSON..." else "Paste GameProfile JSON...",
                                style = TunerType.monoSmall,
                                color = TunerColors.textMuted,
                            )
                        }
                        BasicTextField(
                            value = raw,
                            onValueChange = { raw = it; err = null },
                            textStyle = TunerType.monoSmall.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    err?.let {
                        MonoText(text = it, style = TunerType.monoSmall, color = TunerColors.danger)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            label = "CANCEL",
                            minHeight = 48.dp,
                            onClick = { showImportDialog = false },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = if (importModeFull) "VALIDATE" else "IMPORT",
                            filledAccent = true,
                            enabled = raw.isNotBlank(),
                            minHeight = 48.dp,
                            onClick = {
                                if (importModeFull) {
                                    exporter.parseAndValidate(raw).fold(
                                        onSuccess = { bundle ->
                                            showImportDialog = false
                                            pendingFullBundle = bundle
                                        },
                                        onFailure = { e -> err = "INVALID: ${e.message}" },
                                    )
                                } else {
                                    store.importJson(raw).fold(
                                        onSuccess = { cnt ->
                                            statusText = "IMPORTED $cnt game profile(s)"
                                            showImportDialog = false
                                        },
                                        onFailure = { e -> err = "INVALID: ${e.message}" },
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    pendingFullBundle?.let { bundle ->
        Dialog(onDismissRequest = { pendingFullBundle = null }) {
            LiquidGlassCard(
                borderColor = TunerColors.accent,
                contentPadding = 16.dp,
                glow = true,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "CONFIRM FULL IMPORT")
                    MonoText(
                        text = bundle.previewSummary(),
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    MonoText(
                        text = "Applying will update settings, SWIPE/DRAG curves, boost toggles, resolution preset, debloat packages, and custom game profiles.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(
                            label = "CANCEL",
                            minHeight = 48.dp,
                            onClick = { pendingFullBundle = null },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(
                            label = "APPLY ALL",
                            filledAccent = true,
                            minHeight = 48.dp,
                            onClick = {
                                val target = bundle
                                pendingFullBundle = null
                                scope.launch {
                                    statusText = exporter.applyBundle(target)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirm_full_import_apply_button"),
                        )
                    }
                }
            }
        }
    }
}
