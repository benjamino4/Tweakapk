package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.touch.TouchEngineDescriptor
import dev.tuner.app.core.touch.TouchEngineRepository
import dev.tuner.app.core.touch.TouchKeyType
import dev.tuner.app.core.touch.TouchPreset
import dev.tuner.app.core.touch.TouchPresetStore
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Quick pinned keys strip shown at the top of SENSI.
 */
@Composable
fun QuickPinnedKeysSection(
    repo: TouchEngineRepository,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val pinned = state.pinnedKeys
    if (pinned.isEmpty()) return

    val scope = rememberCoroutineScope()
    Panel(modifier = modifier.testTag("sensi_pinned_keys_panel")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = "QUICK PINNED KEYS",
                trailing = {
                    MonoText(
                        text = "${pinned.size} PINNED",
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                    )
                },
            )
            pinned.forEachIndexed { idx, desc ->
                val result = state.results[desc.id]
                val busy = desc.id in state.busyIds
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            MonoText(
                                text = desc.title.uppercase(),
                                style = TunerType.label11,
                                color = TunerColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            MonoText(
                                text = "${desc.key}: ${desc.value ?: "?"} (stk ${desc.stockValue ?: "?"})",
                                style = TunerType.monoSmall,
                                color = TunerColors.accent,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TunerButton(
                                label = if (busy) "..." else "RESET",
                                enabled = isOnline && desc.writable && !busy,
                                onClick = { scope.launch { repo.resetKey(desc) } },
                            )
                            TunerButton(
                                label = "UNPIN",
                                onClick = { repo.togglePin(desc.id) },
                            )
                        }
                    }
                    result?.let { msg ->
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
                }
                if (idx < pinned.lastIndex) {
                    HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                }
            }
        }
    }
}

/**
 * Part 4: TOUCH ENGINE (HIDDEN) customizable keys, presets, range editor, and collapsed unsupported list.
 */
@Composable
fun TouchEngineSection(
    repo: TouchEngineRepository,
    presetStore: TouchPresetStore,
    isOnline: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val presets by presetStore.presets.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var selectedPresetId by remember(presets) {
        mutableStateOf(presets.firstOrNull()?.id ?: TouchPresetStore.DEFAULT_PRESET_ID)
    }
    val activePreset = presets.firstOrNull { it.id == selectedPresetId } ?: presets.firstOrNull()

    var showUnsupported by remember { mutableStateOf(false) }
    var editingRangeFor by remember { mutableStateOf<TouchEngineDescriptor?>(null) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showEditPresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }
    val draftValues = remember { mutableStateMapOf<String, Float>() }

    Panel(modifier = modifier.testTag("touch_engine_section")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(
                title = "TOUCH ENGINE (HIDDEN)",
                trailing = {
                    if (state.probing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.5.dp,
                            color = TunerColors.accent,
                        )
                    } else {
                        MonoText(
                            text = "${state.presentKeys.size} LIVE · ${state.unsupportedKeys.size} N/A",
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                        )
                    }
                },
            )
            MonoText(
                text = "Probes settings list (system/secure/global) and device_config (input/view/game_overlay, Android 10+). Missing keys are never faked.",
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )

            // Probe & Preset selector row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TunerButton(
                    label = if (state.probing) "PROBING..." else "RE-PROBE",
                    enabled = isOnline && !state.probing,
                    onClick = { scope.launch { repo.probe() } },
                    modifier = Modifier.weight(1f).testTag("touch_engine_probe_button"),
                )
                TunerButton(
                    label = "SAVE PRESET",
                    onClick = { showSavePresetDialog = true },
                    modifier = Modifier.weight(1f).testTag("touch_engine_save_preset_button"),
                )
            }

            // Preset chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                presets.forEach { p ->
                    val selected = p.id == activePreset?.id
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .background(if (selected) TunerColors.accent else TunerColors.bg, shape)
                            .border(1.dp, if (selected) TunerColors.accent else TunerColors.line, shape)
                            .clickable(role = Role.Tab) { selectedPresetId = p.id }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = p.name,
                            style = TunerType.monoSmall,
                            color = if (selected) TunerColors.bg else TunerColors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Active preset actions
            activePreset?.let { preset ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TunerButton(
                            label = "APPLY PRESET",
                            accent = true,
                            enabled = isOnline,
                            onClick = { scope.launch { repo.applyPreset(preset) } },
                            modifier = Modifier.weight(1f).testTag("touch_preset_apply_button"),
                        )
                        TunerButton(
                            label = "RESET PRESET",
                            enabled = isOnline,
                            onClick = { scope.launch { repo.resetPreset(preset) } },
                            modifier = Modifier.weight(1f).testTag("touch_preset_reset_button"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TunerButton(
                            label = "EDIT KEYS (${preset.values.size})",
                            onClick = { showEditPresetDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                        if (!preset.isDefault) {
                            TunerButton(
                                label = "DELETE",
                                onClick = {
                                    presetStore.deletePreset(preset.id)
                                    selectedPresetId = presetStore.presets.value.firstOrNull()?.id
                                        ?: TouchPresetStore.DEFAULT_PRESET_ID
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            state.lastSummary?.let { summary ->
                MonoText(
                    text = summary,
                    style = TunerType.label11,
                    color = if (summary.startsWith("FAILED")) TunerColors.danger else TunerColors.accent,
                )
            }

            HairlineDivider(color = TunerColors.line)

            // Present key glass cards
            if (state.presentKeys.isEmpty()) {
                MonoText(
                    text = if (isOnline) "Tap RE-PROBE to scan device touch keys." else "SHIZUKU OFFLINE — tap banner to unlock.",
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                )
            } else {
                state.presentKeys.forEach { desc ->
                    val currentDraft = draftValues[desc.id] ?: desc.numericValue
                    val isBusy = desc.id in state.busyIds
                    val isPinned = desc.id in state.pinnedIds
                    val feedback = state.results[desc.id]
                        ?: if (!desc.writable) "READ_ONLY" else null

                    TouchEngineKeyCard(
                        desc = desc,
                        draftValue = currentDraft,
                        isOnline = isOnline,
                        isBusy = isBusy,
                        isPinned = isPinned,
                        feedback = feedback,
                        onDraftChange = { draftValues[desc.id] = it },
                        onApply = { target ->
                            scope.launch { repo.writeKey(desc, target) }
                        },
                        onReset = {
                            scope.launch { repo.resetKey(desc) }
                        },
                        onTogglePin = { repo.togglePin(desc.id) },
                        onEditRange = { editingRangeFor = desc },
                    )
                }
            }

            // Collapsed UNSUPPORTED ON THIS DEVICE section
            if (state.unsupportedKeys.isNotEmpty()) {
                TunerButton(
                    label = if (showUnsupported) {
                        "[ - HIDE UNSUPPORTED (${state.unsupportedKeys.size}) ]"
                    } else {
                        "[ + UNSUPPORTED ON THIS DEVICE (${state.unsupportedKeys.size}) ]"
                    },
                    onClick = { showUnsupported = !showUnsupported },
                    modifier = Modifier.fillMaxWidth().testTag("touch_unsupported_toggle"),
                )
                if (showUnsupported) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg, RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.unsupportedKeys.forEach { desc ->
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                MonoText(
                                    text = "${desc.title} (${desc.key})",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textMuted,
                                )
                                MonoText(
                                    text = desc.unsupportedReason ?: "Not exposed by firmware",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.warn.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingRangeFor?.let { desc ->
        RangeEditorDialog(
            desc = desc,
            onDismiss = { editingRangeFor = null },
            onSave = { min, max, step ->
                repo.setCustomRange(desc.id, min, max, step)
                editingRangeFor = null
            },
        )
    }

    if (showSavePresetDialog) {
        Dialog(onDismissRequest = { showSavePresetDialog = false }) {
            Panel(borderColor = TunerColors.accent, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "SAVE NEW PRESET")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .background(TunerColors.bg, RoundedCornerShape(12.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = newPresetName,
                            onValueChange = { newPresetName = it.take(28) },
                            singleLine = true,
                            textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    MonoText(
                        text = "Saves current values of all present & writable Touch Engine keys.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(label = "CANCEL", onClick = { showSavePresetDialog = false }, modifier = Modifier.weight(1f))
                        TunerButton(
                            label = "SAVE",
                            accent = true,
                            onClick = {
                                val map = LinkedHashMap<String, String>()
                                state.presentKeys.filter { it.writable }.forEach { d ->
                                    val raw = draftValues[d.id]
                                    val formatted = when {
                                        raw == null -> d.value ?: d.defaultValue
                                        d.type == TouchKeyType.FLOAT -> "%.2f".format(raw)
                                        else -> raw.roundToInt().toString()
                                    }
                                    map[d.key] = formatted
                                }
                                val saved = presetStore.saveNewNamed(newPresetName, map)
                                selectedPresetId = saved.id
                                newPresetName = ""
                                showSavePresetDialog = false
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (showEditPresetDialog && activePreset != null) {
        EditPresetKeysDialog(
            preset = activePreset,
            availableKeys = state.presentKeys.filter { it.writable },
            onUpdateValue = { k, v -> presetStore.updatePresetValue(activePreset.id, k, v) },
            onRemoveKey = { k -> presetStore.removeKeyFromPreset(activePreset.id, k) },
            onDismiss = { showEditPresetDialog = false },
        )
    }
}

@Composable
private fun TouchEngineKeyCard(
    desc: TouchEngineDescriptor,
    draftValue: Float,
    isOnline: Boolean,
    isBusy: Boolean,
    isPinned: Boolean,
    feedback: String?,
    onDraftChange: (Float) -> Unit,
    onApply: (String) -> Unit,
    onReset: () -> Unit,
    onTogglePin: () -> Unit,
    onEditRange: () -> Unit,
) {
    val editable = isOnline && desc.writable && !isBusy
    var localFloat by remember(desc.id, draftValue) { mutableFloatStateOf(draftValue) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(TunerColors.bg.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .border(1.dp, if (desc.writable) TunerColors.line else TunerColors.warn.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .padding(10.dp)
            .testTag("touch_key_${desc.key}"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    MonoText(
                        text = desc.title.uppercase(),
                        style = TunerType.value13,
                        color = if (desc.writable) TunerColors.textPrimary else TunerColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    MonoText(
                        text = "${desc.namespace}.${desc.key}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TierChip(tier = desc.tier)
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onTogglePin)
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = if (isPinned) "★" else "☆",
                            style = TunerType.value14,
                            color = if (isPinned) TunerColors.accent else TunerColors.textMuted,
                        )
                    }
                }
            }

            MonoText(
                text = desc.description,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
            desc.note?.let { n ->
                MonoText(text = n, style = TunerType.monoSmall, color = TunerColors.warn)
            }
            MonoText(
                text = "CURRENT: ${desc.value ?: "unset"} · STOCK: ${desc.stockValue ?: "?"}",
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )

            if (desc.isBool) {
                val isOn = (desc.value == "1" || desc.value.equals("true", true))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RectOptionButton(
                        label = "ON (1)",
                        active = isOn,
                        enabled = editable,
                        onClick = { onApply("1") },
                        modifier = Modifier.weight(1f),
                    )
                    RectOptionButton(
                        label = "OFF (0)",
                        active = !isOn,
                        enabled = editable,
                        onClick = { onApply("0") },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                val formatted = if (desc.type == TouchKeyType.FLOAT) {
                    "%.2f".format(localFloat)
                } else {
                    localFloat.roundToInt().toString()
                }
                HairSlider(
                    value = localFloat.coerceIn(desc.range.min, desc.range.max),
                    range = desc.range.min..desc.range.max,
                    defaultValue = desc.defaultValue.toFloatOrNull() ?: desc.range.min,
                    enabled = editable,
                    isInteger = desc.type == TouchKeyType.INT,
                    onValueChange = {
                        localFloat = it
                        onDraftChange(it)
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "SET: $formatted [${formatBound(desc.range.min)}..${formatBound(desc.range.max)}]",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "RANGE",
                        onClick = onEditRange,
                    )
                    TunerButton(
                        label = if (isBusy) "..." else "APPLY",
                        accent = true,
                        enabled = editable,
                        onClick = { onApply(formatted) },
                    )
                    TunerButton(
                        label = "RESET",
                        enabled = editable,
                        onClick = onReset,
                    )
                }
            }

            if (desc.isBool) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TunerButton(
                        label = "RESET",
                        enabled = editable,
                        onClick = onReset,
                    )
                }
            }

            feedback?.let { msg ->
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
        }
    }
}

private fun formatBound(v: Float): String =
    if (v == v.roundToInt().toFloat()) v.roundToInt().toString() else "%.2f".format(v)

@Composable
private fun RangeEditorDialog(
    desc: TouchEngineDescriptor,
    onDismiss: () -> Unit,
    onSave: (Float, Float, Float) -> Unit,
) {
    var minText by remember { mutableStateOf(formatBound(desc.range.min)) }
    var maxText by remember { mutableStateOf(formatBound(desc.range.max)) }
    var stepText by remember { mutableStateOf(formatBound(desc.range.step)) }

    Dialog(onDismissRequest = onDismiss) {
        Panel(borderColor = TunerColors.accent, contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "RANGE: ${desc.key.uppercase()}")
                LabeledMonoInput("MIN", minText) { minText = it }
                LabeledMonoInput("MAX", maxText) { maxText = it }
                LabeledMonoInput("STEP", stepText) { stepText = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TunerButton(label = "CANCEL", onClick = onDismiss, modifier = Modifier.weight(1f))
                    TunerButton(
                        label = "SAVE",
                        accent = true,
                        onClick = {
                            val min = minText.toFloatOrNull() ?: desc.range.min
                            val max = maxText.toFloatOrNull() ?: desc.range.max
                            val step = stepText.toFloatOrNull() ?: desc.range.step
                            onSave(min, max, step)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun EditPresetKeysDialog(
    preset: TouchPreset,
    availableKeys: List<TouchEngineDescriptor>,
    onUpdateValue: (String, String) -> Unit,
    onRemoveKey: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Panel(borderColor = TunerColors.accent, contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "EDIT ${preset.name}")
                preset.values.forEach { (key, value) ->
                    var editVal by remember(preset.id, key, value) { mutableStateOf(value) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(
                            text = key,
                            style = TunerType.monoSmall,
                            color = TunerColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.6f)
                                .heightIn(min = 48.dp)
                                .background(TunerColors.bg, RoundedCornerShape(12.dp))
                                .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = editVal,
                                onValueChange = {
                                    editVal = it.take(10)
                                    onUpdateValue(key, editVal)
                                },
                                singleLine = true,
                                textStyle = TunerType.monoSmall.copy(color = TunerColors.accent),
                                cursorBrush = SolidColor(TunerColors.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        TunerButton(label = "X", onClick = { onRemoveKey(key) })
                    }
                }
                val missingFromPreset = availableKeys.filter { it.key !in preset.values.keys }
                if (missingFromPreset.isNotEmpty()) {
                    HairlineDivider(color = TunerColors.line)
                    MonoText("ADD PRESENT KEY:", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        missingFromPreset.forEach { d ->
                            TunerButton(
                                label = "+ ${d.key}",
                                onClick = { onUpdateValue(d.key, d.value ?: d.defaultValue) },
                            )
                        }
                    }
                }
                TunerButton(label = "DONE", accent = true, onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun LabeledMonoInput(label: String, value: String, onValueChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(text = label, style = TunerType.monoSmall, color = TunerColors.textMuted, modifier = Modifier.weight(0.35f))
        Box(
            modifier = Modifier
                .weight(0.65f)
                .heightIn(min = 48.dp)
                .background(TunerColors.bg, RoundedCornerShape(12.dp))
                .border(1.dp, TunerColors.line, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(12)) },
                singleLine = true,
                textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                cursorBrush = SolidColor(TunerColors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
