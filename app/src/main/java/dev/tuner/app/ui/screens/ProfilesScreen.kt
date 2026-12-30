package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.profile.TunerProfile
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.GameProfilesAndExportSection
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

@Composable
fun ProfilesScreen(
    viewModel: ProfilesViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val activeId by viewModel.activeProfileId.collectAsStateWithLifecycle()
    val dirtyKeys by viewModel.dirtyKeys.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("screen_profiles"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(
            title = "PROFILES // JSON & GAME BINDING",
            trailing = {
                MonoText(
                    text = "${profiles.size} SAVED",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TunerButton(
                label = "SAVE DIRTY (${dirtyKeys.size})",
                onClick = viewModel::openSaveDialog,
                accent = dirtyKeys.isNotEmpty(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("profiles_save_button"),
            )
            TunerButton(label = "EXPORT", onClick = { viewModel.openExport(null) })
            TunerButton(label = "IMPORT", onClick = viewModel::openImport)
        }

        ui.statusMessage?.let { msg ->
            MonoText(
                text = msg,
                style = TunerType.monoSmall,
                color = TunerColors.accent,
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "game_profiles_bundle_section") {
                GameProfilesAndExportSection(
                    store = AppGraph.gameProfileStore,
                    exporter = AppGraph.profileExporter,
                )
            }
            item(key = "key_snapshots_header") {
                SectionHeader(
                    title = "KEY SNAPSHOTS",
                    trailing = {
                        MonoText(
                            text = "${profiles.size} SAVED",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    },
                )
            }
            if (profiles.isEmpty()) {
                item(key = "empty_key_snapshots") {
                    Panel(
                        backgroundColor = TunerColors.surface,
                        borderColor = TunerColors.line,
                        contentPadding = 16.dp,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MonoText(text = "NO_PROFILES", style = TunerType.label11, color = TunerColors.warn)
                            MonoText(
                                text = "Modify keys in SENSI or EXPLORER, then tap SAVE DIRTY to snapshot a reusable profile.",
                                style = TunerType.monoSmall,
                                color = TunerColors.textMuted,
                            )
                        }
                    }
                }
            } else {
                items(profiles, key = { it.id }) { profile ->
                    ProfileCard(
                        profile = profile,
                        isActive = profile.id == activeId,
                        onApply = { viewModel.applyProfile(profile) },
                        onBindGame = { viewModel.openBindPicker(profile.id) },
                        onMoveUp = { viewModel.moveUp(profile.id) },
                        onMoveDown = { viewModel.moveDown(profile.id) },
                        onExport = { viewModel.openExport(profile.id) },
                        onDelete = { viewModel.deleteProfile(profile.id) },
                    )
                }
            }
        }
    }

    if (ui.showSaveDialog) {
        SaveProfileDialog(
            dirtyCount = dirtyKeys.size,
            onSave = viewModel::saveDirtySetAsProfile,
            onDismiss = viewModel::closeSaveDialog,
        )
    }

    ui.bindingProfileId?.let { profileId ->
        val currentBinding = profiles.firstOrNull { it.id == profileId }?.perGamePackage
        BindGameDialog(
            apps = ui.installedApps,
            loading = ui.loadingApps,
            currentPackage = currentBinding,
            onSelect = { pkg -> viewModel.bindPackage(profileId, pkg) },
            onDismiss = viewModel::closeBindPicker,
        )
    }

    ui.exportJsonText?.let { exported ->
        Dialog(onDismissRequest = viewModel::closeExport) {
            Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 14.dp) {
                var copied by remember { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "EXPORT PROFILES JSON")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    ) {
                        MonoText(text = exported, style = TunerType.monoSmall, color = TunerColors.accent)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(
                            label = if (copied) "COPIED" else "COPY JSON",
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("TUNER profiles", exported))
                                copied = true
                            },
                            accent = true,
                            modifier = Modifier.weight(1f),
                        )
                        TunerButton(label = "CLOSE", onClick = viewModel::closeExport, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    if (ui.showImportDialog) {
        Dialog(onDismissRequest = viewModel::closeImport) {
            var input by remember { mutableStateOf("") }
            Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "IMPORT PROFILES JSON")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .padding(8.dp),
                    ) {
                        if (input.isEmpty()) {
                            MonoText(text = "Paste JSON array of profiles...", style = TunerType.monoSmall, color = TunerColors.textMuted)
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            textStyle = TunerType.monoSmall.copy(color = TunerColors.textPrimary),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(label = "CANCEL", onClick = viewModel::closeImport, modifier = Modifier.weight(1f))
                        TunerButton(
                            label = "IMPORT",
                            onClick = { viewModel.importJson(input) },
                            enabled = input.isNotBlank(),
                            accent = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: TunerProfile,
    isActive: Boolean,
    onApply: () -> Unit,
    onBindGame: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Panel(
        backgroundColor = TunerColors.surface,
        borderColor = if (isActive) TunerColors.accent else TunerColors.line,
        contentPadding = 10.dp,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = profile.name.uppercase(),
                    style = TunerType.value14,
                    color = if (isActive) TunerColors.accent else TunerColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(text = "${profile.values.size} KEYS", on = isActive)
            }
            MonoText(
                text = "BIND: ${profile.perGamePackage ?: "NONE"}",
                style = TunerType.monoSmall,
                color = if (profile.perGamePackage != null) TunerColors.textPrimary else TunerColors.textMuted,
            )
            HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TunerButton(label = "LOAD", onClick = onApply, accent = true, modifier = Modifier.weight(1f))
                TunerButton(label = "BIND", onClick = onBindGame)
                TunerButton(label = "▲", onClick = onMoveUp)
                TunerButton(label = "▼", onClick = onMoveDown)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TunerButton(label = "EXPORT", onClick = onExport, modifier = Modifier.weight(1f))
                TunerButton(label = "DELETE", onClick = onDelete, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SaveProfileDialog(
    dirtyCount: Int,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "SAVE PROFILE ($dirtyCount DIRTY KEYS)")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) {
                        MonoText(text = "PROFILE NAME (e.g. FPS_COMP)", style = TunerType.monoSmall, color = TunerColors.textMuted)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TunerButton(label = "CANCEL", onClick = onDismiss, modifier = Modifier.weight(1f))
                    TunerButton(
                        label = "SAVE",
                        onClick = { onSave(name) },
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun BindGameDialog(
    apps: List<InstalledAppItem>,
    loading: Boolean,
    currentPackage: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val filtered = remember(apps, filter) {
        if (filter.isBlank()) apps
        else apps.filter {
            it.label.contains(filter, ignoreCase = true) ||
                it.packageName.contains(filter, ignoreCase = true)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "BIND TO GAME PACKAGE")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (filter.isEmpty()) {
                        MonoText(text = "SEARCH PACKAGE OR LABEL...", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    }
                    BasicTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        singleLine = true,
                        textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                        cursorBrush = SolidColor(TunerColors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TunerButton(
                    label = "CLEAR BINDING",
                    onClick = { onSelect(null) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 280.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp)),
                ) {
                    if (loading) {
                        MonoText(
                            text = "ENUMERATING PACKAGES...",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else if (filtered.isEmpty()) {
                        MonoText(
                            text = "NO_PACKAGES",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        LazyColumn {
                            items(filtered, key = { it.packageName }) { app ->
                                val isSelected = app.packageName == currentPackage
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isSelected) TunerColors.surfaceRaised else TunerColors.bg)
                                        .clickable(role = Role.RadioButton) { onSelect(app.packageName) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    MonoText(
                                        text = app.label,
                                        style = TunerType.value13,
                                        color = if (isSelected) TunerColors.accent else TunerColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MonoText(
                                        text = app.packageName,
                                        style = TunerType.monoSmall,
                                        color = TunerColors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
                TunerButton(label = "CLOSE", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
