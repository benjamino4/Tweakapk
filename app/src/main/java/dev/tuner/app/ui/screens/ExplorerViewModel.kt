package dev.tuner.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ExplorerNode {
    val id: String
    val label: String

    data object Quick : ExplorerNode {
        override val id = "quick"
        override val label = "QUICK ★"
    }

    data class Namespace(val namespace: String, override val label: String) : ExplorerNode {
        override val id = "ns:$namespace"
    }

    data object SysfsRoot : ExplorerNode {
        override val id = "sysfs"
        override val label = "sysfs (disabled)"
    }

    data object CmdServices : ExplorerNode {
        override val id = "cmd_services"
        override val label = "cmd services"
    }

    data object Overlays : ExplorerNode {
        override val id = "overlays"
        override val label = "overlays"
    }
}

data class ExplorerUiState(
    val loading: Boolean = false,
    val selectedNode: ExplorerNode = ExplorerNode.Namespace("settings.secure", "settings/secure"),
    val searchQuery: String = "",
    val selectedKey: KeyDescriptor? = null,
    val statusMessage: String? = null,
    val isExportMode: Boolean = true,
    val deviceConfigExpanded: Boolean = true,
    val treeVisibleOnCompact: Boolean = false,
    val exportDialogJson: String? = null,
    val showImportDialog: Boolean = false,
    val dangerousPending: Pair<KeyDescriptor, String>? = null,
)

class ExplorerViewModel(
    private val repository: RegistryRepository,
    private val shellRouter: ShellRouter,
) : ViewModel() {

    val keys: StateFlow<List<KeyDescriptor>> = repository.keys
    val stockSnapshot: StateFlow<Map<String, String>> = repository.stockSnapshot
    val dirtyKeys: StateFlow<Set<String>> = repository.dirtyKeys
    val favorites: StateFlow<Set<String>> = repository.favorites
    val cmdServices: StateFlow<List<String>> = repository.cmdServices
    val overlays: StateFlow<List<String>> = repository.overlays
    val repoError: StateFlow<String?> = repository.lastError
    val currentTier: StateFlow<ShellTier> = shellRouter.currentTier

    private val _uiState = MutableStateFlow(
        ExplorerUiState(isExportMode = shellRouter.currentTier.value == ShellTier.EXPORT),
    )
    val uiState: StateFlow<ExplorerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            shellRouter.currentTier.collect { tier ->
                _uiState.update { it.copy(isExportMode = tier == ShellTier.EXPORT) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, statusMessage = null) }
            shellRouter.reprobe()
            val enumerated = repository.enumerate()
            val tier = shellRouter.currentTier.value
            val msg = if (tier == ShellTier.EXPORT) {
                "SHIZUKU OFFLINE — tap to unlock live enumeration."
            } else {
                "ENUMERATED ${enumerated.size} keys via ${tier.name}"
            }
            _uiState.update { state ->
                val refreshedSelection = state.selectedKey?.let { sel ->
                    enumerated.firstOrNull { it.id == sel.id }
                }
                state.copy(
                    loading = false,
                    isExportMode = tier == ShellTier.EXPORT,
                    selectedKey = refreshedSelection,
                    statusMessage = msg,
                )
            }
        }
    }

    fun selectNode(node: ExplorerNode) {
        _uiState.update { it.copy(selectedNode = node, treeVisibleOnCompact = false) }
    }

    fun toggleDeviceConfigGroup() {
        _uiState.update { it.copy(deviceConfigExpanded = !it.deviceConfigExpanded) }
    }

    fun toggleCompactTree() {
        _uiState.update { it.copy(treeVisibleOnCompact = !it.treeVisibleOnCompact) }
    }

    fun updateSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun openDetail(descriptor: KeyDescriptor) {
        _uiState.update { it.copy(selectedKey = descriptor) }
    }

    fun closeDetail() {
        _uiState.update { it.copy(selectedKey = null, dangerousPending = null) }
    }

    fun toggleFavorite(id: String) {
        repository.toggleFavorite(id)
    }

    fun requestWrite(descriptor: KeyDescriptor, value: String) {
        if (descriptor.isDangerous) {
            _uiState.update { it.copy(dangerousPending = descriptor to value) }
        } else {
            commitWrite(descriptor, value)
        }
    }

    fun cancelDangerousWrite() {
        _uiState.update { it.copy(dangerousPending = null) }
    }

    fun confirmDangerousWrite() {
        val pending = _uiState.value.dangerousPending ?: return
        _uiState.update { it.copy(dangerousPending = null) }
        commitWrite(pending.first, pending.second)
    }

    private fun commitWrite(descriptor: KeyDescriptor, value: String) {
        viewModelScope.launch {
            val result = repository.write(descriptor, value)
            val msg = when (result) {
                is WriteResult.Success -> "WROTE ${descriptor.key}=${result.readBackValue ?: result.writtenValue}"
                is WriteResult.Failed -> {
                    if (result.rolledBack) {
                        "FAILED (ROLLED BACK to ${result.restoredValue}): ${result.reason}"
                    } else {
                        "FAILED: ${result.reason}"
                    }
                }
                is WriteResult.Blocked -> "BLOCKED: ${result.reason}"
                is WriteResult.ExportLogged -> "SHIZUKU_OFFLINE: connect Shizuku to write."
            }
            _uiState.update { state ->
                val updated = repository.keys.value.firstOrNull { it.id == descriptor.id }
                state.copy(selectedKey = updated ?: state.selectedKey, statusMessage = msg)
            }
        }
    }

    fun probeSelectedKey(descriptor: KeyDescriptor) {
        viewModelScope.launch {
            val ok = repository.probeWritable(descriptor)
            _uiState.update { state ->
                val updated = repository.keys.value.firstOrNull { it.id == descriptor.id }
                state.copy(
                    selectedKey = updated ?: state.selectedKey,
                    statusMessage = if (ok) "PROBE OK: ${descriptor.key} writable" else "PROBE DENIED: ${descriptor.key}",
                )
            }
        }
    }

    fun resetToStock(id: String) {
        viewModelScope.launch {
            val result = repository.restoreOne(id)
            val msg = when (result) {
                is WriteResult.Success -> "RESTORED $id -> ${result.readBackValue ?: result.writtenValue}"
                is WriteResult.Failed -> "RESTORE FAILED: ${result.reason}"
                is WriteResult.Blocked -> "RESTORE BLOCKED: ${result.reason}"
                is WriteResult.ExportLogged -> "SHIZUKU_OFFLINE: connect Shizuku to restore."
            }
            _uiState.update { state ->
                val updated = repository.keys.value.firstOrNull { it.id == id }
                state.copy(selectedKey = updated ?: state.selectedKey, statusMessage = msg)
            }
        }
    }

    fun restoreAllDirty() {
        viewModelScope.launch {
            val results = repository.restoreAll()
            val ok = results.values.count { it is WriteResult.Success }
            _uiState.update { it.copy(statusMessage = "RESTORED $ok / ${results.size} dirty keys") }
        }
    }

    fun openExportDialog() {
        _uiState.update { it.copy(exportDialogJson = repository.exportRegistryJson()) }
    }

    fun dismissExportDialog() {
        _uiState.update { it.copy(exportDialogJson = null) }
    }

    fun openImportDialog() {
        _uiState.update { it.copy(showImportDialog = true) }
    }

    fun dismissImportDialog() {
        _uiState.update { it.copy(showImportDialog = false) }
    }

    fun importJson(raw: String) {
        viewModelScope.launch {
            val res = repository.importRegistryJson(raw)
            _uiState.update { state ->
                state.copy(
                    showImportDialog = false,
                    statusMessage = res.fold(
                        onSuccess = { payload ->
                            "IMPORTED ${payload.stockSnapshot.size} stock / ${payload.favorites.size} favorites"
                        },
                        onFailure = { err -> "IMPORT ERROR: ${err.message}" },
                    ),
                )
            }
        }
    }
}

/**
 * Simple case-insensitive fuzzy token + subsequence match across key, id, and description.
 */
fun fuzzyMatch(query: String, key: KeyDescriptor): Boolean {
    if (query.isBlank()) return true
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val haystack = "${key.id} ${key.key} ${key.description} ${key.gameEffect}".lowercase()
    return tokens.all { token ->
        haystack.contains(token) || isSubsequence(token, key.key.lowercase())
    }
}

private fun isSubsequence(needle: String, haystack: String): Boolean {
    var i = 0
    for (ch in haystack) {
        if (i < needle.length && ch == needle[i]) i++
    }
    return i == needle.length
}
