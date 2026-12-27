package dev.tuner.app.core.profile

import android.content.Context
import dev.tuner.app.core.compat.TunerNotifications
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val values: Map<String, String>,
    val perGamePackage: String? = null,
    val updatedAt: Long = 0L,
)

@Serializable
data class ProfileStoreData(val profiles: List<Profile> = emptyList())

class AutoProfileEngine(
    private val context: Context,
    private val registry: RegistryRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    // Separate filename from ProfileRepository's profiles.json (which stores List<TunerProfile>).
    private val file: File get() = File(context.filesDir, "auto_profiles.json")

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _lastApplied = MutableStateFlow<String?>(null)
    val lastApplied: StateFlow<String?> = _lastApplied.asStateFlow()

    @Volatile
    private var autoApplyEnabled = false
    private var activeApplyJob: Job? = null
    private var previousSnapshot: Map<String, String> = emptyMap()

    fun load() {
        scope.launch {
            runCatching {
                if (file.exists()) {
                    val data = json.decodeFromString<ProfileStoreData>(file.readText())
                    _profiles.value = data.profiles
                }
            }
        }
    }

    fun setAutoApply(enabled: Boolean) {
        autoApplyEnabled = enabled
    }

    fun save(profile: Profile) {
        scope.launch {
            val cur = _profiles.value
            val next = if (cur.any { it.id == profile.id }) {
                cur.map { if (it.id == profile.id) profile else it }
            } else {
                cur + profile
            }
            _profiles.value = next
            persist(next)
        }
    }

    fun delete(id: String) {
        scope.launch {
            val next = _profiles.value.filterNot { it.id == id }
            _profiles.value = next
            persist(next)
        }
    }

    private fun persist(list: List<Profile>) {
        runCatching {
            file.writeText(json.encodeToString(ProfileStoreData(list)))
        }
    }

    suspend fun apply(profile: Profile): Boolean {
        activeApplyJob?.cancel()
        var ok = true
        val before = mutableMapOf<String, String?>()
        for ((keyId, value) in profile.values) {
            val desc = descriptorFor(keyId) ?: continue
            val prev = registry.read(desc) ?: desc.currentValue
            before[keyId] = prev
            when (registry.write(desc, value)) {
                is WriteResult.Success -> Unit
                is WriteResult.Failed,
                is WriteResult.Blocked,
                is WriteResult.ExportLogged,
                -> {
                    ok = false
                    break
                }
            }
        }
        if (!ok) {
            for ((keyId, prev) in before) {
                if (prev != null) {
                    descriptorFor(keyId)?.let { registry.write(it, prev, triggerAutoRevert = false) }
                }
            }
            return false
        }
        previousSnapshot = before.filterValues { it != null }.mapValues { it.value!! }
        _lastApplied.value = profile.id
        return true
    }

    suspend fun undoLast() {
        for ((keyId, prev) in previousSnapshot) {
            descriptorFor(keyId)?.let { registry.write(it, prev, triggerAutoRevert = false) }
        }
        previousSnapshot = emptyMap()
        _lastApplied.value = null
    }

    private fun descriptorFor(keyId: String): KeyDescriptor? {
        val existing = registry.keys.value.firstOrNull { it.id == keyId }
        if (existing != null) return existing
        val parts = keyId.split(".")
        if (parts.size < 3) return null
        val ns = parts.subList(0, 2).joinToString(".")
        val key = parts.drop(2).joinToString(".")
        return KeyDescriptor(
            id = keyId,
            namespace = ns,
            key = key,
            valueType = ValueType.STRING,
            currentValue = null,
            defaultValue = null,
            safeRange = null,
            tier = KeyTier.REAL,
            description = "",
            gameEffect = "",
            writable = true,
        )
    }

    fun onForegroundChanged(pkg: String) {
        if (!autoApplyEnabled) return
        scope.launch {
            val match = _profiles.value
                .filter { it.perGamePackage == pkg }
                .maxByOrNull { it.updatedAt }
                ?: return@launch
            if (_lastApplied.value == match.id) return@launch
            val ok = apply(match)
            if (ok) {
                TunerNotifications.postProfileApplied(context, match.name, pkg)
            }
        }
    }
}
