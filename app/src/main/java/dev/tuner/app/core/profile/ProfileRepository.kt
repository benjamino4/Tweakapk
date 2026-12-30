package dev.tuner.app.core.profile

import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.WriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class AxisGainProfile(
    val swipeXGain: Float = 1.0f,
    val swipeYGain: Float = 1.0f,
    val dragXGain: Float = 1.0f,
    val dragYGain: Float = 1.0f,
    val swipeSmoothness: Float = 0.65f,
    val dragSmoothness: Float = 0.65f,
    val swipeCurve: dev.tuner.app.core.curve.CurveModel? = null,
    val dragCurve: dev.tuner.app.core.curve.CurveModel? = null,
    val swipeTuneState: dev.tuner.app.core.curve.GraphTuneState? = null,
    val dragTuneState: dev.tuner.app.core.curve.GraphTuneState? = null,
    val previousSwipePoints: List<dev.tuner.app.core.curve.CurvePoint>? = null,
    val previousDragPoints: List<dev.tuner.app.core.curve.CurvePoint>? = null,
)

@Serializable
data class TunerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val values: Map<String, String>,
    val perGamePackage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val axisGains: AxisGainProfile? = null,
)

data class ProfileApplySummary(
    val profileName: String,
    val totalKeys: Int,
    val succeeded: Int,
    val failed: Int,
    val skippedMissing: Int,
)

/**
 * Persisted JSON profile store supporting save/load, reorder, delete, export/import, and game bindings.
 */
class ProfileRepository(
    private val json: Json,
    private val storageDir: File? = null,
    private val onActiveProfileChanged: (String) -> Unit = {},
) {
    companion object {
        private const val FILE_NAME = "profiles.json"
    }

    private val lock = Any()

    private val _profiles = MutableStateFlow<List<TunerProfile>>(loadProfiles())
    val profiles: StateFlow<List<TunerProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    fun saveFromDirtySet(
        name: String,
        registry: RegistryRepository,
        perGamePackage: String? = null,
    ): TunerProfile {
        val dirty = registry.dirtyKeys.value
        val keyMap = registry.keys.value
            .filter { it.id in dirty && it.currentValue != null }
            .associate { it.id to (it.currentValue ?: "") }
        return saveProfile(name = name, values = keyMap, perGamePackage = perGamePackage)
    }

    fun saveProfile(
        name: String,
        values: Map<String, String>,
        perGamePackage: String? = null,
        axisGains: AxisGainProfile? = null,
    ): TunerProfile {
        val profile = TunerProfile(
            name = name.trim().ifEmpty { "PROFILE_${_profiles.value.size + 1}" },
            values = values,
            perGamePackage = perGamePackage?.takeIf { it.isNotBlank() },
            axisGains = axisGains,
        )
        synchronized(lock) {
            val next = _profiles.value + profile
            _profiles.value = next
            persist(next)
        }
        return profile
    }

    /**
     * Saves independent SWIPE / DRAG X/Y gain ratios to the active profile JSON
     * (or creates/updates a default "XY_CURVE" profile if none is active).
     */
    fun saveAxisGains(gains: AxisGainProfile): TunerProfile {
        synchronized(lock) {
            val activeId = _activeProfileId.value
            val existing = _profiles.value.firstOrNull { it.id == activeId }
                ?: _profiles.value.firstOrNull { it.name == "XY_CURVE" }
            if (existing != null) {
                val updated = existing.copy(axisGains = gains)
                val next = _profiles.value.map { if (it.id == existing.id) updated else it }
                _profiles.value = next
                persist(next)
                return updated
            }
            val created = TunerProfile(
                name = "XY_CURVE",
                values = emptyMap(),
                axisGains = gains,
            )
            val next = _profiles.value + created
            _profiles.value = next
            _activeProfileId.value = created.id
            onActiveProfileChanged(created.name)
            persist(next)
            return created
        }
    }

    fun loadLatestAxisGains(): AxisGainProfile {
        val activeId = _activeProfileId.value
        val active = _profiles.value.firstOrNull { it.id == activeId }?.axisGains
        if (active != null) return active
        return _profiles.value.lastOrNull { it.axisGains != null }?.axisGains ?: AxisGainProfile()
    }

    fun deleteProfile(id: String) {
        synchronized(lock) {
            val next = _profiles.value.filterNot { it.id == id }
            _profiles.value = next
            if (_activeProfileId.value == id) {
                _activeProfileId.value = null
                onActiveProfileChanged("NONE")
            }
            persist(next)
        }
    }

    fun bindGamePackage(id: String, packageName: String?) {
        val cleanPkg = packageName?.takeIf { it.isNotBlank() }
        synchronized(lock) {
            val next = _profiles.value.map { profile ->
                if (profile.id == id) profile.copy(perGamePackage = cleanPkg) else profile
            }
            _profiles.value = next
            persist(next)
        }
    }

    fun moveUp(id: String) {
        synchronized(lock) {
            val list = _profiles.value.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx > 0) {
                val item = list.removeAt(idx)
                list.add(idx - 1, item)
                _profiles.value = list
                persist(list)
            }
        }
    }

    fun moveDown(id: String) {
        synchronized(lock) {
            val list = _profiles.value.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx in 0 until list.lastIndex) {
                val item = list.removeAt(idx)
                list.add(idx + 1, item)
                _profiles.value = list
                persist(list)
            }
        }
    }

    suspend fun applyProfile(
        profile: TunerProfile,
        registry: RegistryRepository,
    ): ProfileApplySummary = withContext(Dispatchers.IO) {
        val allKeys = registry.keys.value.associateBy { it.id }
        var succeeded = 0
        var failed = 0
        var skipped = 0

        for ((keyId, value) in profile.values) {
            val descriptor = allKeys[keyId]
            if (descriptor == null) {
                skipped++
                continue
            }
            when (registry.write(descriptor, value)) {
                is WriteResult.Success -> succeeded++
                else -> failed++
            }
        }

        if (succeeded > 0 || profile.values.isEmpty()) {
            _activeProfileId.value = profile.id
            onActiveProfileChanged(profile.name.uppercase())
        }

        ProfileApplySummary(
            profileName = profile.name,
            totalKeys = profile.values.size,
            succeeded = succeeded,
            failed = failed,
            skippedMissing = skipped,
        )
    }

    fun findBoundProfile(packageName: String): TunerProfile? {
        return _profiles.value.firstOrNull { it.perGamePackage == packageName }
    }

    fun exportJson(profileId: String? = null): String {
        val target = if (profileId == null) {
            _profiles.value
        } else {
            _profiles.value.filter { it.id == profileId }
        }
        return json.encodeToString(kotlinx.serialization.serializer<List<TunerProfile>>(), target)
    }

    fun importJson(raw: String): Result<Int> = runCatching {
        val parsed = json.decodeFromString<List<TunerProfile>>(raw)
        synchronized(lock) {
            val existingIds = _profiles.value.map { it.id }.toSet()
            val normalized = parsed.map { p ->
                if (p.id in existingIds) p.copy(id = UUID.randomUUID().toString()) else p
            }
            val next = _profiles.value + normalized
            _profiles.value = next
            persist(next)
        }
        parsed.size
    }

    private fun loadProfiles(): List<TunerProfile> {
        val file = storageDir?.let { File(it, FILE_NAME) } ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<TunerProfile>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<TunerProfile>) {
        val dir = storageDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            File(dir, FILE_NAME).writeText(
                json.encodeToString(kotlinx.serialization.serializer<List<TunerProfile>>(), list),
            )
        }
    }
}
