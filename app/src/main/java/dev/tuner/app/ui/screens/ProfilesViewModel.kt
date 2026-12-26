package dev.tuner.app.ui.screens

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.profile.ProfileRepository
import dev.tuner.app.core.profile.TunerProfile
import dev.tuner.app.core.registry.RegistryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String,
)

data class ProfilesUiState(
    val statusMessage: String? = null,
    val showSaveDialog: Boolean = false,
    val exportJsonText: String? = null,
    val showImportDialog: Boolean = false,
    val bindingProfileId: String? = null,
    val installedApps: List<InstalledAppItem> = emptyList(),
    val loadingApps: Boolean = false,
)

class ProfilesViewModel(
    private val profileRepository: ProfileRepository,
    private val registryRepository: RegistryRepository,
    private val packageManager: PackageManager,
) : ViewModel() {

    val profiles: StateFlow<List<TunerProfile>> = profileRepository.profiles
    val activeProfileId: StateFlow<String?> = profileRepository.activeProfileId
    val dirtyKeys: StateFlow<Set<String>> = registryRepository.dirtyKeys

    private val _uiState = MutableStateFlow(ProfilesUiState())
    val uiState: StateFlow<ProfilesUiState> = _uiState.asStateFlow()

    fun openSaveDialog() {
        _uiState.update { it.copy(showSaveDialog = true) }
    }

    fun closeSaveDialog() {
        _uiState.update { it.copy(showSaveDialog = false) }
    }

    fun saveDirtySetAsProfile(name: String) {
        val profile = profileRepository.saveFromDirtySet(name, registryRepository)
        _uiState.update {
            it.copy(
                showSaveDialog = false,
                statusMessage = "SAVED '${profile.name}' (${profile.values.size} keys)",
            )
        }
    }

    fun applyProfile(profile: TunerProfile) {
        viewModelScope.launch {
            val summary = profileRepository.applyProfile(profile, registryRepository)
            _uiState.update {
                it.copy(
                    statusMessage = "APPLIED '${summary.profileName}': ${summary.succeeded}/${summary.totalKeys} OK (${summary.failed} failed, ${summary.skippedMissing} missing)",
                )
            }
        }
    }

    fun deleteProfile(id: String) {
        profileRepository.deleteProfile(id)
        _uiState.update { it.copy(statusMessage = "DELETED profile") }
    }

    fun moveUp(id: String) = profileRepository.moveUp(id)

    fun moveDown(id: String) = profileRepository.moveDown(id)

    fun openBindPicker(profileId: String) {
        _uiState.update { it.copy(bindingProfileId = profileId, loadingApps = true) }
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                runCatching {
                    packageManager.getInstalledApplications(0)
                        .filter { info ->
                            (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                                packageManager.getLaunchIntentForPackage(info.packageName) != null
                        }
                        .map { info ->
                            val label = runCatching {
                                packageManager.getApplicationLabel(info).toString()
                            }.getOrDefault(info.packageName)
                            InstalledAppItem(packageName = info.packageName, label = label)
                        }
                        .sortedBy { it.label.lowercase() }
                }.getOrDefault(emptyList())
            }
            _uiState.update { it.copy(installedApps = apps, loadingApps = false) }
        }
    }

    fun closeBindPicker() {
        _uiState.update { it.copy(bindingProfileId = null) }
    }

    fun bindPackage(profileId: String, packageName: String?) {
        profileRepository.bindGamePackage(profileId, packageName)
        _uiState.update {
            it.copy(
                bindingProfileId = null,
                statusMessage = if (packageName == null) "UNBOUND game package" else "BOUND -> $packageName",
            )
        }
    }

    fun openExport(profileId: String? = null) {
        _uiState.update { it.copy(exportJsonText = profileRepository.exportJson(profileId)) }
    }

    fun closeExport() {
        _uiState.update { it.copy(exportJsonText = null) }
    }

    fun openImport() {
        _uiState.update { it.copy(showImportDialog = true) }
    }

    fun closeImport() {
        _uiState.update { it.copy(showImportDialog = false) }
    }

    fun importJson(raw: String) {
        val res = profileRepository.importJson(raw)
        _uiState.update { state ->
            state.copy(
                showImportDialog = false,
                statusMessage = res.fold(
                    onSuccess = { count -> "IMPORTED $count profile(s)" },
                    onFailure = { err -> "IMPORT ERROR: ${err.message}" },
                ),
            )
        }
    }
}
