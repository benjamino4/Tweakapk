package dev.tuner.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * v6 Preset Manager UI inside PRO -> PRESETS:
 * Lists all built-in (8) and user presets as Liquid Glass cards with
 * [LOAD] [EXPORT] [RENAME] [DELETE], plus [SAVE CURRENT AS...] and [IMPORT FILE]
 * using the zero-permission Android document picker (OpenDocument) or pasted JSON.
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

    var statusText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var renamingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var exportTitle by remember { mutableStateOf("EXPORT PRESET") }
    var exportPresetName by remember { mutableStateOf<String?>(null) }
    var exportFilePath by remember { mutableStateOf<String?>(null) }

    var showImportDialog by remember { mutableStateOf(false) }
    var importModeFull by remember { mutableStateOf(false) }
    var pendingFullBundle by remember { mutableStateOf<FullProfileBundle?>(null) }
    var pendingPreset by remember { mutableStateOf<GameProfile?>(null) }

    val openJsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (raw.isNullOrBlank()) {
                statusText = "FAILED: Could not read selected JSON file."
                return@launch
            }
            val asPreset = exporter.parseAndValidatePreset(raw)
            if (asPreset.isSuccess) {
                pendingPreset = asPreset.getOrNull()
                return@launch
            }
            val asBundle = exporter.parseAndValidate(raw)
            if (asBundle.isSuccess) {
                pendingFullBundle = asBundle.getOrNull()
                return@launch
            }
            statusText = "FAILED: Invalid preset JSON (${asPreset.exceptionOrNull()?.message ?: "unknown"})"
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HowItWorksCard(
            title = "HOW PRESETS & EXPORT WORK",
            badge = "SHARE",
            bullets = listOf(
                "Presets save settings, swipe/drag curves, iOS scale, boost toggles, and rail config together.",
                "iOS & Balanced presets keep Android DPI at default so your screen stays sharp.",
                "Export creates a portable tuner_preset_<name>.json file you can share or re-import anytime.",
            ),
            testTag = "presets_how_it_works",
        )

        // Top action bar: [SAVE CURRENT AS...] [IMPORT FILE]
        LiquidGlassCard(modifier = Modifier.testTag("game_profiles_card")) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "PRESET MANAGER",
                    trailing = {
                        MonoText(
                            text = "${profiles.size} PRESETS",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassButton(
                        label = "SAVE CURRENT AS...",
                        filledAccent = true,
                        minHeight = 48.dp,
                        onClick = { showSaveDialog = true },
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("game_profile_save_button"),
                    )
                    LiquidGlassButton(
                        label = "IMPORT FILE",
                        minHeight = 48.dp,
                        onClick = {
                            runCatching {
                                openJsonFileLauncher.launch(arrayOf("application/json", "text/plain"))
                            }.onFailure {
                                importModeFull = false
                                showImportDialog = true
                            }
                        },
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("preset_import_file_button"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidGlassButton(
                        label = "PASTE JSON",
                        minHeight = 48.dp,
                        onClick = {
                            importModeFull = false
                            showImportDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LiquidGlassButton(
                        label = "EXPORT ALL BUNDLE",
                        minHeight = 48.dp,
                        onClick = {
                            scope.launch {
                                val res = exporter.exportFullProfile()
                                exportPresetName = null
                                exportFilePath = res.filePath
                                exportTitle = "SAVED: ${res.filePath.substringAfterLast('/')}"
                                exportText = res.jsonText
                                statusText = "Exported to ${res.filePath}"
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_full_profile_button"),
                    )
                }

                statusText?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                (if (msg.contains("FAIL")) TunerColors.danger else TunerColors.accent).copy(alpha = 0.12f),
                                RoundedCornerShape(10.dp),
                            )
                            .border(
                                1.dp,
                                (if (msg.contains("FAIL")) TunerColors.danger else TunerColors.accent).copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        MonoText(
                            text = msg,
                            style = TunerType.monoSmall,
                            color = if (msg.contains("FAIL")) TunerColors.danger else TunerColors.accent,
                            modifier = Modifier.testTag("preset_manager_status"),
                        )
                    }
                }
            }
        }

        // Individual glass cards for every built-in and user preset
        profiles.forEach { preset ->
            val isActive = preset.name.equals(activeName, ignoreCase = true)
            val drag = preset.dragTuneState
            val summaryParts = buildList {
                if (drag != null) {
                    add("X ${"%.2f".format(drag.xGain)} / Y ${"%.2f".format(drag.yGain)}")
                    add("Smooth ${(drag.smoothness * 100).roundToInt()}%")
                }
                preset.iosScale?.let { add("Scale $it") }
                add(if (preset.keepDeviceDefaultDpi) "DPI default" else preset.resolutionPreset)
            }
            val safeTag = preset.name.lowercase().replace(Regex("[^a-z0-9]+"), "_")

            LiquidGlassCard(
                cornerRadius = 16.dp,
                contentPadding = 12.dp,
                borderColor = if (isActive) TunerColors.accent.copy(alpha = 0.85f) else TunerColors.line,
                glow = isActive,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preset_card_$safeTag"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            MonoText(
                                text = (if (preset.isBuiltIn) preset.name else "★ ${preset.name}"),
                                style = TunerType.label11.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                                color = if (isActive) TunerColors.accent else TunerColors.textPrimary,
                            )
                            MonoText(
                                text = summaryParts.joinToString(" · "),
                                style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                                color = TunerColors.textMuted,
                            )
                        }
                        LiquidGlassPill(
                            active = isActive,
                            tint = if (preset.keepDeviceDefaultDpi) TunerColors.accent else TunerColors.warn,
                            horizontalPadding = 8.dp,
                            verticalPadding = 3.dp,
                        ) {
                            MonoText(
                                text = if (isActive) "ACTIVE" else if (preset.isBuiltIn) "BUILT-IN" else "USER",
                                style = TunerType.monoSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = if (isActive) TunerColors.accent else TunerColors.textMuted,
                                maxLines = 1,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LiquidGlassButton(
                            label = if (busy) "..." else "LOAD",
                            filledAccent = isActive || preset.isBuiltIn,
                            enabled = !busy,
                            minHeight = 48.dp,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        val report = store.load(preset.name)
                                        statusText = report.summaryText()
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag("preset_load_$safeTag"),
                        )
                        LiquidGlassButton(
                            label = "EXPORT",
                            minHeight = 48.dp,
                            onClick = {
                                scope.launch {
                                    val res = exporter.exportPresetToFile(preset)
                                    exportPresetName = preset.name
                                    exportFilePath = res.filePath
                                    exportTitle = "EXPORTED ${res.filePath.substringAfterLast('/')}"
                                    exportText = res.jsonText
                                    statusText = "Exported to ${res.filePath}"
                                }
                            },
                            modifier = Modifier.testTag("preset_export_$safeTag"),
                        )
                        LiquidGlassButton(
                            label = "RENAME",
                            enabled = !preset.isBuiltIn,
                            minHeight = 48.dp,
                            onClick = { renamingProfile = preset },
                            modifier = Modifier.testTag("preset_rename_$safeTag"),
                        )
                        LiquidGlassButton(
                            label = "DELETE",
                            enabled = !preset.isBuiltIn,
                            minHeight = 48.dp,
                            onClick = {
                                val ok = store.delete(preset.name)
                                statusText = if (ok) "Deleted '${preset.name}'" else "Built-in presets cannot be deleted"
                            },
                            modifier = Modifier.testTag("preset_delete_$safeTag"),
                        )
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showSaveDialog = false }) {
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 16.dp, glow = true) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "SAVE CURRENT AS...")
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
                            MonoText(text = "e.g. My iOS Drag", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        }
                        BasicTextField(
                            value = name,
                            onValueChange = { name = it },
                            singleLine = true,
                            textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxWidth().testTag("preset_save_name_input"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(label = "CANCEL", minHeight = 48.dp, onClick = { showSaveDialog = false }, modifier = Modifier.weight(1f))
                        LiquidGlassButton(
                            label = "SAVE",
                            filledAccent = true,
                            minHeight = 48.dp,
                            onClick = {
                                val saved = store.saveCurrentAs(name)
                                statusText = "Saved preset '${saved.name}'"
                                showSaveDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    renamingProfile?.let { target ->
        var newName by remember(target.name) { mutableStateOf(target.name) }
        Dialog(onDismissRequest = { renamingProfile = null }) {
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "RENAME PRESET")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(TunerColors.bg, RoundedCornerShape(10.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            singleLine = true,
                            textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(label = "CANCEL", minHeight = 48.dp, onClick = { renamingProfile = null }, modifier = Modifier.weight(1f))
                        LiquidGlassButton(
                            label = "RENAME",
                            filledAccent = true,
                            enabled = newName.isNotBlank(),
                            minHeight = 48.dp,
                            onClick = {
                                val ok = store.rename(target.name, newName)
                                statusText = if (ok) "Renamed '${target.name}' → '${newName.trim()}'" else "FAILED: Name already exists or invalid"
                                renamingProfile = null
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
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = exportTitle)
                    exportFilePath?.let { path ->
                        MonoText(
                            text = "Exported to $path",
                            style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                            color = TunerColors.accent,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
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
                                val share = if (exportPresetName != null) {
                                    exporter.buildPresetShareIntent(exportPresetName!!, payload)
                                } else {
                                    exporter.buildShareIntent(payload)
                                }
                                context.startActivity(Intent.createChooser(share, "Share TUNER Preset"))
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LiquidGlassButton(label = "CLOSE", minHeight = 48.dp, onClick = { exportText = null })
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var raw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        Dialog(onDismissRequest = { showImportDialog = false }) {
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = if (importModeFull) "IMPORT FULL BUNDLE" else "IMPORT PRESET JSON")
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
                                text = "Paste tuner_preset_*.json or FullProfileBundle JSON...",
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
                        LiquidGlassButton(label = "CANCEL", minHeight = 48.dp, onClick = { showImportDialog = false }, modifier = Modifier.weight(1f))
                        LiquidGlassButton(
                            label = "VALIDATE",
                            filledAccent = true,
                            enabled = raw.isNotBlank(),
                            minHeight = 48.dp,
                            onClick = {
                                val presetTry = exporter.parseAndValidatePreset(raw)
                                if (presetTry.isSuccess) {
                                    showImportDialog = false
                                    pendingPreset = presetTry.getOrNull()
                                    return@LiquidGlassButton
                                }
                                val bundleTry = exporter.parseAndValidate(raw)
                                if (bundleTry.isSuccess) {
                                    showImportDialog = false
                                    pendingFullBundle = bundleTry.getOrNull()
                                    return@LiquidGlassButton
                                }
                                err = "INVALID: ${presetTry.exceptionOrNull()?.message ?: bundleTry.exceptionOrNull()?.message}"
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    pendingPreset?.let { incoming ->
        Dialog(onDismissRequest = { pendingPreset = null }) {
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 16.dp, glow = true) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "PREVIEW IMPORTED PRESET")
                    MonoText(
                        text = incoming.name,
                        style = TunerType.value13.copy(fontWeight = FontWeight.Bold),
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = "${incoming.settingsMap.size} settings · ${incoming.boostToggles.size} boost · ${if (incoming.keepDeviceDefaultDpi) "DPI default" else incoming.resolutionPreset}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    incoming.dragTuneState?.let { d ->
                        MonoText(
                            text = "DRAG: X ${"%.2f".format(d.xGain)} · Y ${"%.2f".format(d.yGain)} · Smooth ${(d.smoothness * 100).roundToInt()}%",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiquidGlassButton(label = "CANCEL", minHeight = 48.dp, onClick = { pendingPreset = null }, modifier = Modifier.weight(1f))
                        LiquidGlassButton(
                            label = "IMPORT & APPLY",
                            filledAccent = true,
                            minHeight = 48.dp,
                            onClick = {
                                val target = incoming
                                pendingPreset = null
                                scope.launch {
                                    val impRes = store.importJson(
                                        dev.tuner.app.di.AppGraph.json.encodeToString(GameProfile.serializer(), target),
                                    )
                                    if (impRes.isSuccess) {
                                        val report = store.load(target.name)
                                        statusText = "IMPORTED '${target.name}' · ${report.summaryText()}"
                                    } else {
                                        statusText = "FAILED: ${impRes.exceptionOrNull()?.message}"
                                    }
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
            LiquidGlassCard(borderColor = TunerColors.accent, contentPadding = 16.dp, glow = true) {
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
                        LiquidGlassButton(label = "CANCEL", minHeight = 48.dp, onClick = { pendingFullBundle = null }, modifier = Modifier.weight(1f))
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
