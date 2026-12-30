package dev.tuner.app.core.touch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class TouchPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val values: Map<String, String>,
    val isDefault: Boolean = false,
)

/**
 * Persisted store for customizable Touch Engine presets.
 * Ships with "TOUCH ENGINE FAST" pre-populated using exact spec defaults.
 */
class TouchPresetStore(
    private val json: Json,
    private val storageDir: File,
) {
    companion object {
        const val DEFAULT_PRESET_ID = "default_touch_engine_fast"

        fun defaultFastPreset(): TouchPreset = TouchPreset(
            id = DEFAULT_PRESET_ID,
            name = "TOUCH ENGINE FAST",
            values = linkedMapOf(
                "touch_slop" to "4",
                "touch_drag_acceleration" to "-1",
                "touch_stabilizer_enabled" to "0",
                "touch_prediction_enabled" to "0",
                "touch_jitter_filter" to "0",
                "touch_noise_filter" to "0",
                "pointer_speed" to "12",
            ),
            isDefault = true,
        )
    }

    private val file = File(storageDir, "touch_presets.json")
    private val _presets = MutableStateFlow(loadPresets())
    val presets: StateFlow<List<TouchPreset>> = _presets.asStateFlow()

    private fun loadPresets(): List<TouchPreset> {
        if (!file.exists()) return listOf(defaultFastPreset())
        return runCatching {
            val loaded = json.decodeFromString<List<TouchPreset>>(file.readText())
            if (loaded.isEmpty()) listOf(defaultFastPreset()) else loaded
        }.getOrDefault(listOf(defaultFastPreset()))
    }

    private fun persist(list: List<TouchPreset>) {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            file.writeText(json.encodeToString(kotlinx.serialization.serializer<List<TouchPreset>>(), list))
        }
    }

    fun savePreset(preset: TouchPreset) {
        val current = _presets.value.toMutableList()
        val idx = current.indexOfFirst { it.id == preset.id }
        if (idx >= 0) current[idx] = preset else current.add(preset)
        _presets.value = current
        persist(current)
    }

    fun saveNewNamed(name: String, values: Map<String, String>): TouchPreset {
        val cleanName = name.trim().ifBlank { "PRESET_${_presets.value.size + 1}" }
        val preset = TouchPreset(name = cleanName, values = LinkedHashMap(values), isDefault = false)
        savePreset(preset)
        return preset
    }

    fun updatePresetValue(presetId: String, key: String, value: String) {
        val current = _presets.value.map { p ->
            if (p.id == presetId) p.copy(values = p.values + (key to value)) else p
        }
        _presets.value = current
        persist(current)
    }

    fun removeKeyFromPreset(presetId: String, key: String) {
        val current = _presets.value.map { p ->
            if (p.id == presetId) p.copy(values = p.values - key) else p
        }
        _presets.value = current
        persist(current)
    }

    fun deletePreset(presetId: String) {
        val target = _presets.value.firstOrNull { it.id == presetId } ?: return
        if (target.isDefault) return
        val next = _presets.value.filterNot { it.id == presetId }
        _presets.value = next.ifEmpty { listOf(defaultFastPreset()) }
        persist(_presets.value)
    }
}
