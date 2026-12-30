package dev.tuner.app.core.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class AppSettings(
    val autoApplyProfiles: Boolean = true,
    val telemetryAutoPause: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val circleWizardDone: Boolean = false,
    val lowRamMode: Boolean = false,
    val autoHideOverlayOnScreenOff: Boolean = true,
    val simpleMode: Boolean = true,
    val iosSensiScale: Int = 65,
)

/**
 * Persisted app-wide preferences stored in internal app storage.
 */
class AppSettingsRepository(
    private val json: Json,
    private val storageDir: File? = null,
) {
    private val file: File? get() = storageDir?.let { File(it, "app_settings.json") }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        persist(next)
    }

    fun setAutoApplyProfiles(enabled: Boolean) = update { it.copy(autoApplyProfiles = enabled) }
    fun setTelemetryAutoPause(enabled: Boolean) = update { it.copy(telemetryAutoPause = enabled) }
    fun setNotificationsEnabled(enabled: Boolean) = update { it.copy(notificationsEnabled = enabled) }
    fun setHapticsEnabled(enabled: Boolean) = update { it.copy(hapticsEnabled = enabled) }
    fun setCircleWizardDone(done: Boolean) = update { it.copy(circleWizardDone = done) }
    fun setLowRamMode(enabled: Boolean) = update { it.copy(lowRamMode = enabled) }
    fun setAutoHideOverlayOnScreenOff(enabled: Boolean) = update { it.copy(autoHideOverlayOnScreenOff = enabled) }
    fun setSimpleMode(enabled: Boolean) = update { it.copy(simpleMode = enabled) }
    fun setIosSensiScale(scale: Int) = update { it.copy(iosSensiScale = scale.coerceIn(0, 100)) }

    private fun load(): AppSettings {
        val f = file ?: return AppSettings()
        if (!f.exists()) return AppSettings()
        return runCatching {
            json.decodeFromString(AppSettings.serializer(), f.readText())
        }.getOrDefault(AppSettings())
    }

    private fun persist(value: AppSettings) {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(AppSettings.serializer(), value))
        }
    }
}
