package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.TunerSegmented
import dev.tuner.app.ui.components.TunerSlider
import dev.tuner.app.ui.components.TunerStepper
import dev.tuner.app.ui.components.TunerToggle
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun ExplorerScreen(
    viewModel: ExplorerViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val keys by viewModel.keys.collectAsStateWithLifecycle()
    val stock by viewModel.stockSnapshot.collectAsStateWithLifecycle()
    val dirty by viewModel.dirtyKeys.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val cmdServices by viewModel.cmdServices.collectAsStateWithLifecycle()
    val overlays by viewModel.overlays.collectAsStateWithLifecycle()
    val repoError by viewModel.repoError.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val countsByNs by remember(keys) {
        derivedStateOf { keys.groupingBy { it.namespace }.eachCount() }
    }

    val filteredKeys by remember(keys, ui.selectedNode, ui.searchQuery, favorites) {
        derivedStateOf {
            val base = when (val node = ui.selectedNode) {
                ExplorerNode.Quick -> keys.filter { it.id in favorites }
                is ExplorerNode.Namespace -> keys.filter { it.namespace == node.namespace }
                else -> emptyList()
            }
            if (ui.searchQuery.isBlank()) base else base.filter { fuzzyMatch(ui.searchQuery, it) }
        }
    }

    val filteredServices by remember(cmdServices, ui.searchQuery) {
        derivedStateOf {
            if (ui.searchQuery.isBlank()) cmdServices
            else cmdServices.filter { it.contains(ui.searchQuery.trim(), ignoreCase = true) }
        }
    }

    val filteredOverlays by remember(overlays, ui.searchQuery) {
        derivedStateOf {
            if (ui.searchQuery.isBlank()) overlays
            else overlays.filter { it.contains(ui.searchQuery.trim(), ignoreCase = true) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .testTag("screen_explorer"),
    ) {
        // Export Mode read-only banner
        if (ui.isExportMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.warn.copy(alpha = 0.12f))
                    .border(width = 1.dp, color = TunerColors.warn.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("explorer_export_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MonoText(
                    text = "EXPORT_MODE // READ-ONLY — connect Shizuku or Root to enumerate and write live keys.",
                    style = TunerType.monoSmall,
                    color = TunerColors.warn,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Toolbar: Search + Actions
        ExplorerToolbar(
            searchQuery = ui.searchQuery,
            onSearchChange = viewModel::updateSearch,
            loading = ui.loading,
            dirtyCount = dirty.size,
            onScan = viewModel::refresh,
            onExport = viewModel::openExportDialog,
            onImport = viewModel::openImportDialog,
            onRestoreAll = viewModel::restoreAllDirty,
        )

        HairlineDivider(color = TunerColors.line)

        // Status line if present
        ui.statusMessage?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MonoText(
                    text = msg,
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HairlineDivider(color = TunerColors.line)
        }

        // Main Split Pane (adaptive via BoxWithConstraints)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isWide = maxWidth >= 560.dp
            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NamespaceTreePane(
                        selectedNode = ui.selectedNode,
                        countsByNs = countsByNs,
                        quickCount = favorites.count { fav -> keys.any { it.id == fav } },
                        servicesCount = cmdServices.size,
                        overlaysCount = overlays.size,
                        deviceConfigExpanded = ui.deviceConfigExpanded,
                        onToggleDeviceConfig = viewModel::toggleDeviceConfigGroup,
                        onSelect = viewModel::selectNode,
                        modifier = Modifier
                            .width(196.dp)
                            .fillMaxHeight(),
                    )
                    HairlineDivider(vertical = true, color = TunerColors.line)
                    ExplorerDetailListPane(
                        selectedNode = ui.selectedNode,
                        keys = filteredKeys,
                        services = filteredServices,
                        overlays = filteredOverlays,
                        dirtyKeys = dirty,
                        favorites = favorites,
                        repoError = repoError,
                        isExportMode = ui.isExportMode,
                        showTreeToggle = false,
                        onToggleTree = {},
                        onToggleFavorite = viewModel::toggleFavorite,
                        onSelectKey = viewModel::openDetail,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (ui.treeVisibleOnCompact) {
                        NamespaceTreePane(
                            selectedNode = ui.selectedNode,
                            countsByNs = countsByNs,
                            quickCount = favorites.count { fav -> keys.any { it.id == fav } },
                            servicesCount = cmdServices.size,
                            overlaysCount = overlays.size,
                            deviceConfigExpanded = ui.deviceConfigExpanded,
                            onToggleDeviceConfig = viewModel::toggleDeviceConfigGroup,
                            onSelect = viewModel::selectNode,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp),
                        )
                        HairlineDivider(color = TunerColors.line)
                    }
                    ExplorerDetailListPane(
                        selectedNode = ui.selectedNode,
                        keys = filteredKeys,
                        services = filteredServices,
                        overlays = filteredOverlays,
                        dirtyKeys = dirty,
                        favorites = favorites,
                        repoError = repoError,
                        isExportMode = ui.isExportMode,
                        showTreeToggle = true,
                        onToggleTree = viewModel::toggleCompactTree,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onSelectKey = viewModel::openDetail,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }

    // Detail Sheet Dialog
    ui.selectedKey?.let { descriptor ->
        KeyDetailDialog(
            descriptor = descriptor,
            stockValue = stock[descriptor.id],
            isDirty = descriptor.id in dirty,
            isFavorite = descriptor.id in favorites,
            isExportMode = ui.isExportMode,
            onToggleFavorite = { viewModel.toggleFavorite(descriptor.id) },
            onApply = { newVal -> viewModel.requestWrite(descriptor, newVal) },
            onProbe = { viewModel.probeSelectedKey(descriptor) },
            onResetToStock = { viewModel.resetToStock(descriptor.id) },
            onCopyAdb = { cmd ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("TUNER adb cmd", cmd))
            },
            onDismiss = viewModel::closeDetail,
        )
    }

    // Dangerous key confirm dialog with 15s auto-revert notice
    ui.dangerousPending?.let { (descriptor, newVal) ->
        DangerousKeyConfirmDialog(
            descriptor = descriptor,
            newValue = newVal,
            onConfirm = viewModel::confirmDangerousWrite,
            onCancel = viewModel::cancelDangerousWrite,
        )
    }

    // Export JSON dialog
    ui.exportDialogJson?.let { exported ->
        JsonExportDialog(
            jsonText = exported,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("TUNER registry export", exported))
            },
            onDismiss = viewModel::dismissExportDialog,
        )
    }

    // Import JSON dialog
    if (ui.showImportDialog) {
        JsonImportDialog(
            onImport = viewModel::importJson,
            onDismiss = viewModel::dismissImportDialog,
        )
    }
}

@Composable
private fun ExplorerToolbar(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    loading: Boolean,
    dirtyCount: Int,
    onScan: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onRestoreAll: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TunerColors.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(TunerColors.bg, RoundedCornerShape(2.dp))
                .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "/",
                style = TunerType.value13,
                color = TunerColors.accent,
            )
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (searchQuery.isEmpty()) {
                    MonoText(
                        text = "FILTER KEY OR DESCRIPTION...",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    singleLine = true,
                    textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                    cursorBrush = SolidColor(TunerColors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("explorer_search_input"),
                )
            }
            if (searchQuery.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clickable(role = Role.Button, onClick = { onSearchChange("") }),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(text = "X", style = TunerType.monoSmall, color = TunerColors.textMuted)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TunerButton(
                label = if (loading) "SCANNING" else "SCAN",
                onClick = onScan,
                enabled = !loading,
                modifier = Modifier.testTag("explorer_scan_button"),
            )
            TunerButton(
                label = "EXPORT",
                onClick = onExport,
                modifier = Modifier.testTag("explorer_export_button"),
            )
            TunerButton(
                label = "IMPORT",
                onClick = onImport,
                modifier = Modifier.testTag("explorer_import_button"),
            )
            if (dirtyCount > 0) {
                TunerButton(
                    label = "RESTORE ($dirtyCount)",
                    onClick = onRestoreAll,
                    accent = true,
                    modifier = Modifier.testTag("explorer_restore_all_button"),
                )
            }
        }
    }
}

@Composable
private fun NamespaceTreePane(
    selectedNode: ExplorerNode,
    countsByNs: Map<String, Int>,
    quickCount: Int,
    servicesCount: Int,
    overlaysCount: Int,
    deviceConfigExpanded: Boolean,
    onToggleDeviceConfig: () -> Unit,
    onSelect: (ExplorerNode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(TunerColors.surface)
            .verticalScroll(rememberScrollState()),
    ) {
        TreeRow(
            label = "QUICK ★",
            count = quickCount,
            selected = selectedNode == ExplorerNode.Quick,
            onClick = { onSelect(ExplorerNode.Quick) },
        )
        HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))

        RegistryRepository.SETTINGS_NAMESPACES.forEach { ns ->
            val fullNs = "settings.$ns"
            TreeRow(
                label = "settings/$ns",
                count = countsByNs[fullNs] ?: 0,
                selected = selectedNode == ExplorerNode.Namespace(fullNs, "settings/$ns"),
                onClick = { onSelect(ExplorerNode.Namespace(fullNs, "settings/$ns")) },
            )
        }
        HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))

        // device_config collapsible parent
        val dcTotal = RegistryRepository.DEVICE_CONFIG_NAMESPACES.sumOf {
            countsByNs["device_config.$it"] ?: 0
        }
        TreeRow(
            label = "${if (deviceConfigExpanded) "▾" else "▸"} device_config",
            count = dcTotal,
            selected = false,
            onClick = onToggleDeviceConfig,
        )
        if (deviceConfigExpanded) {
            RegistryRepository.DEVICE_CONFIG_NAMESPACES.forEach { ns ->
                val fullNs = "device_config.$ns"
                TreeRow(
                    label = "  $ns",
                    count = countsByNs[fullNs] ?: 0,
                    selected = selectedNode == ExplorerNode.Namespace(fullNs, "device_config/$ns"),
                    onClick = { onSelect(ExplorerNode.Namespace(fullNs, "device_config/$ns")) },
                )
            }
        }
        HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))

        TreeRow(
            label = "props",
            count = countsByNs["prop"] ?: 0,
            selected = selectedNode == ExplorerNode.Namespace("prop", "props"),
            onClick = { onSelect(ExplorerNode.Namespace("prop", "props")) },
        )
        TreeRow(
            label = "sysfs (root)",
            count = 0,
            selected = selectedNode == ExplorerNode.SysfsRoot,
            onClick = { onSelect(ExplorerNode.SysfsRoot) },
        )
        TreeRow(
            label = "cmd services",
            count = servicesCount,
            selected = selectedNode == ExplorerNode.CmdServices,
            onClick = { onSelect(ExplorerNode.CmdServices) },
        )
        TreeRow(
            label = "overlays",
            count = overlaysCount,
            selected = selectedNode == ExplorerNode.Overlays,
            onClick = { onSelect(ExplorerNode.Overlays) },
        )
    }
}

@Composable
private fun TreeRow(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .background(if (selected) TunerColors.surfaceRaised else TunerColors.surface)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MonoText(
            text = label,
            style = TunerType.monoSmall,
            color = if (selected) TunerColors.accent else TunerColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MonoText(
            text = count.toString(),
            style = TunerType.monoSmall,
            color = TunerColors.textMuted,
        )
    }
}

@Composable
private fun ExplorerDetailListPane(
    selectedNode: ExplorerNode,
    keys: List<KeyDescriptor>,
    services: List<String>,
    overlays: List<String>,
    dirtyKeys: Set<String>,
    favorites: Set<String>,
    repoError: String?,
    isExportMode: Boolean,
    showTreeToggle: Boolean,
    onToggleTree: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSelectKey: (KeyDescriptor) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.background(TunerColors.bg)) {
        // Active node header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .background(TunerColors.surface)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (showTreeToggle) {
                MonoText(
                    text = "[TREE]",
                    style = TunerType.monoSmall,
                    color = TunerColors.accent,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onToggleTree)
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("explorer_tree_toggle"),
                )
                Spacer(Modifier.width(8.dp))
            }
            MonoText(
                text = selectedNode.label.uppercase(),
                style = TunerType.label11,
                color = TunerColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            MonoText(
                text = when (selectedNode) {
                    ExplorerNode.CmdServices -> "${services.size}"
                    ExplorerNode.Overlays -> "${overlays.size}"
                    ExplorerNode.SysfsRoot -> "0"
                    else -> "${keys.size}"
                },
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
        HairlineDivider(color = TunerColors.line)

        when (selectedNode) {
            ExplorerNode.SysfsRoot -> {
                EmptyReasonBlock(
                    title = "SOURCE_UNAVAILABLE: ROOT_SYSFS",
                    body = "Sysfs enumeration requires ROOT tier (wired in later phase).",
                )
            }

            ExplorerNode.CmdServices -> {
                if (services.isEmpty()) {
                    EmptyReasonBlock(
                        title = if (isExportMode) "SOURCE_UNAVAILABLE: EXPORT_MODE" else "NO_SERVICES",
                        body = repoError ?: "No services returned by `cmd -l`.",
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(services) { svc ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MonoText(
                                    text = svc,
                                    style = TunerType.value13,
                                    color = TunerColors.textPrimary,
                                )
                            }
                            HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                        }
                    }
                }
            }

            ExplorerNode.Overlays -> {
                if (overlays.isEmpty()) {
                    EmptyReasonBlock(
                        title = if (isExportMode) "SOURCE_UNAVAILABLE: EXPORT_MODE" else "NO_OVERLAYS",
                        body = repoError ?: "No overlays returned by `cmd overlay list`.",
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(overlays) { ov ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 38.dp)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MonoText(
                                    text = ov,
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textPrimary,
                                )
                            }
                            HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                        }
                    }
                }
            }

            else -> {
                if (keys.isEmpty()) {
                    EmptyReasonBlock(
                        title = when {
                            isExportMode -> "SOURCE_UNAVAILABLE: EXPORT_MODE"
                            selectedNode == ExplorerNode.Quick -> "NO_FAVORITES"
                            else -> "NO_KEYS"
                        },
                        body = when {
                            isExportMode -> "Live enumeration requires Shizuku or Root backend."
                            selectedNode == ExplorerNode.Quick -> "Star keys from any namespace to pin them here."
                            else -> repoError ?: "No matching keys in this namespace."
                        },
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(keys, key = { it.id }) { descriptor ->
                            KeyTableRow(
                                descriptor = descriptor,
                                isDirty = descriptor.id in dirtyKeys,
                                isFavorite = descriptor.id in favorites,
                                onToggleFavorite = { onToggleFavorite(descriptor.id) },
                                onClick = { onSelectKey(descriptor) },
                            )
                            HairlineDivider(color = TunerColors.line.copy(alpha = 0.65f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyTableRow(
    descriptor: KeyDescriptor,
    isDirty: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(end = 8.dp)
            .testTag("key_row_${descriptor.key}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Favorite star button with 48dp touch height
        Box(
            modifier = Modifier
                .width(38.dp)
                .fillMaxHeight()
                .clickable(role = Role.Checkbox, onClick = onToggleFavorite),
            contentAlignment = Alignment.Center,
        ) {
            MonoText(
                text = if (isFavorite) "★" else "☆",
                style = TunerType.value13,
                color = if (isFavorite) TunerColors.accent else TunerColors.textMuted,
            )
        }
        MonoText(
            text = descriptor.key,
            style = TunerType.value13,
            color = TunerColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.3f),
        )
        MonoText(
            text = descriptor.currentValue ?: "null",
            style = TunerType.monoSmall,
            color = if (isDirty) TunerColors.accent else TunerColors.textMuted,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.7f),
        )
        TierChip(tier = descriptor.tier)
        // Dirty dot
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(
                    if (isDirty) TunerColors.warn else TunerColors.bg,
                    RoundedCornerShape(1.dp),
                ),
        )
    }
}

@Composable
private fun EmptyReasonBlock(
    title: String,
    body: String,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MonoText(text = title, style = TunerType.label11, color = TunerColors.warn)
                MonoText(text = body, style = TunerType.monoSmall, color = TunerColors.textMuted)
            }
        }
    }
}

@Composable
private fun KeyDetailDialog(
    descriptor: KeyDescriptor,
    stockValue: String?,
    isDirty: Boolean,
    isFavorite: Boolean,
    isExportMode: Boolean,
    onToggleFavorite: () -> Unit,
    onApply: (String) -> Unit,
    onProbe: () -> Unit,
    onResetToStock: () -> Unit,
    onCopyAdb: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draftValue by remember(descriptor.id, descriptor.currentValue) {
        mutableStateOf(descriptor.currentValue ?: descriptor.defaultValue ?: "")
    }
    var copied by remember { mutableStateOf(false) }

    val canEdit = !isExportMode && descriptor.writable
    val adbCmd = descriptor.toAdbCommand(draftValue.ifBlank { descriptor.currentValue })

    Dialog(onDismissRequest = onDismiss) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            cornerRadius = 2.dp,
            contentPadding = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("key_detail_dialog"),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionHeader(
                    title = descriptor.namespace.uppercase(),
                    trailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TierChip(tier = descriptor.tier)
                            MonoText(
                                text = if (isFavorite) "★" else "☆",
                                style = TunerType.value14,
                                color = if (isFavorite) TunerColors.accent else TunerColors.textMuted,
                                modifier = Modifier
                                    .clickable(role = Role.Checkbox, onClick = onToggleFavorite)
                                    .padding(horizontal = 6.dp),
                            )
                        }
                    },
                )
                MonoText(
                    text = descriptor.key,
                    style = TunerType.value14,
                    color = TunerColors.textPrimary,
                )

                // Status / Stock / Default metadata
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MonoText(
                        text = "CUR: ${descriptor.currentValue ?: "null"}",
                        style = TunerType.monoSmall,
                        color = if (isDirty) TunerColors.accent else TunerColors.textPrimary,
                    )
                    MonoText(
                        text = "DEF: ${descriptor.defaultValue ?: "--"}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    MonoText(
                        text = "STK: ${stockValue ?: "--"}",
                        style = TunerType.monoSmall,
                        color = if (isDirty) TunerColors.warn else TunerColors.textMuted,
                    )
                }

                // Description panel
                Panel(
                    backgroundColor = TunerColors.bg,
                    borderColor = TunerColors.line,
                    contentPadding = 10.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MonoText(text = "DESCRIPTION", style = TunerType.label11, color = TunerColors.textMuted)
                        MonoText(text = descriptor.description, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                    }
                }

                // Game Effect card
                Panel(
                    backgroundColor = TunerColors.bg,
                    borderColor = TunerColors.accent.copy(alpha = 0.4f),
                    contentPadding = 10.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MonoText(text = "GAME EFFECT", style = TunerType.label11, color = TunerColors.accent)
                        MonoText(text = descriptor.gameEffect, style = TunerType.monoSmall, color = TunerColors.textPrimary)
                    }
                }

                // Unsupported reason / Export notice
                if (!canEdit) {
                    MonoText(
                        text = when {
                            isExportMode -> "READ_ONLY: EXPORT_MODE active."
                            descriptor.unsupportedReason != null -> descriptor.unsupportedReason
                            else -> "READ_ONLY: probe or elevate backend to write."
                        },
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                    )
                    if (!isExportMode && descriptor.namespace.startsWith("device_config.")) {
                        TunerButton(
                            label = "PROBE WRITE ACCESS",
                            onClick = onProbe,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // Dynamic custom control widget by valueType + safeRange
                ControlWidgetForDescriptor(
                    descriptor = descriptor,
                    draftValue = draftValue,
                    enabled = canEdit,
                    onDraftChange = { draftValue = it },
                )

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TunerButton(
                        label = "APPLY",
                        onClick = { onApply(draftValue) },
                        enabled = canEdit,
                        accent = canEdit,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detail_apply_button"),
                    )
                    TunerButton(
                        label = "RESET STOCK",
                        onClick = onResetToStock,
                        enabled = canEdit && stockValue != null,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detail_reset_stock_button"),
                    )
                }

                TunerButton(
                    label = if (copied) "COPIED ADB COMMAND" else "COPY ADB COMMAND",
                    onClick = {
                        onCopyAdb(adbCmd)
                        copied = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_copy_adb_button"),
                )

                TunerButton(
                    label = "CLOSE",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ControlWidgetForDescriptor(
    descriptor: KeyDescriptor,
    draftValue: String,
    enabled: Boolean,
    onDraftChange: (String) -> Unit,
) {
    when {
        descriptor.valueType == ValueType.BOOL -> {
            val isNumericBool = descriptor.currentValue == "0" || descriptor.currentValue == "1" ||
                descriptor.defaultValue == "0" || descriptor.defaultValue == "1"
            val checked = draftValue == "1" || draftValue.equals("true", ignoreCase = true)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = "VALUE: $draftValue",
                    style = TunerType.value13,
                    color = if (enabled) TunerColors.accent else TunerColors.textMuted,
                )
                TunerToggle(
                    checked = checked,
                    onCheckedChange = { next ->
                        onDraftChange(
                            if (isNumericBool) (if (next) "1" else "0") else next.toString(),
                        )
                    },
                    enabled = enabled,
                    contentDescriptionText = descriptor.key,
                )
            }
        }

        descriptor.valueType == ValueType.ENUM && descriptor.enumValues.isNotEmpty() -> {
            TunerSegmented(
                options = descriptor.enumValues,
                selected = draftValue,
                onSelect = onDraftChange,
                enabled = enabled,
            )
        }

        (descriptor.valueType == ValueType.INT || descriptor.valueType == ValueType.FLOAT) &&
            descriptor.safeRange != null -> {
            val isInt = descriptor.valueType == ValueType.INT
            val range = descriptor.safeRange
            val numeric = draftValue.toFloatOrNull() ?: descriptor.defaultValue?.toFloatOrNull() ?: range.start
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MonoText(
                    text = "VALUE: ${if (isInt) numeric.roundToInt().toString() else "%.2f".format(numeric)}",
                    style = TunerType.value13,
                    color = if (enabled) TunerColors.accent else TunerColors.textMuted,
                )
                TunerSlider(
                    value = numeric,
                    range = range,
                    defaultValue = descriptor.defaultValue?.toFloatOrNull(),
                    enabled = enabled,
                    isInteger = isInt,
                    onValueChange = { next ->
                        onDraftChange(if (isInt) next.roundToInt().toString() else "%.2f".format(next))
                    },
                )
            }
        }

        descriptor.valueType == ValueType.INT -> {
            val currentInt = draftValue.toIntOrNull() ?: 0
            TunerStepper(
                valueText = draftValue.ifBlank { "0" },
                onDecrement = { onDraftChange((currentInt - 1).toString()) },
                onIncrement = { onDraftChange((currentInt + 1).toString()) },
                enabled = enabled,
            )
        }

        else -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.bg, RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                    .padding(10.dp),
            ) {
                BasicTextField(
                    value = draftValue,
                    onValueChange = onDraftChange,
                    enabled = enabled,
                    textStyle = TunerType.value13.copy(
                        color = if (enabled) TunerColors.textPrimary else TunerColors.textMuted,
                    ),
                    cursorBrush = SolidColor(TunerColors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DangerousKeyConfirmDialog(
    descriptor: KeyDescriptor,
    newValue: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    var secondsLeft by remember { mutableIntStateOf(15) }
    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft--
        }
        onCancel()
    }

    Dialog(onDismissRequest = onCancel) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.danger,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(
                    title = "DANGEROUS KEY // AUTO-REVERT",
                    trailing = {
                        StatusBadge(text = "${secondsLeft}s", on = true, onColor = TunerColors.danger)
                    },
                )
                MonoText(
                    text = "${descriptor.id} -> $newValue",
                    style = TunerType.value13,
                    color = TunerColors.danger,
                )
                MonoText(
                    text = "This key can destabilize display layout or boot properties. Confirmation expires in ${secondsLeft}s.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = "CANCEL",
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "CONFIRM WRITE",
                        onClick = onConfirm,
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun JsonExportDialog(
    jsonText: String,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    var copied by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "EXPORT REGISTRY JSON")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                ) {
                    MonoText(text = jsonText, style = TunerType.monoSmall, color = TunerColors.accent)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TunerButton(
                        label = if (copied) "COPIED" else "COPY JSON",
                        onClick = {
                            onCopy()
                            copied = true
                        },
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(label = "CLOSE", onClick = onDismiss, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun JsonImportDialog(
    onImport: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "IMPORT REGISTRY JSON")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(8.dp),
                ) {
                    if (input.isEmpty()) {
                        MonoText(
                            text = "Paste exported JSON payload...",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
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
                    TunerButton(label = "CANCEL", onClick = onDismiss, modifier = Modifier.weight(1f))
                    TunerButton(
                        label = "IMPORT",
                        onClick = { onImport(input) },
                        enabled = input.isNotBlank(),
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
