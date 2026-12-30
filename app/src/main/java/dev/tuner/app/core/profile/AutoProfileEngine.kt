package dev.tuner.app.core.profile

import android.content.Context
import dev.tuner.app.core.boost.ResolutionManager
import dev.tuner.app.core.compat.TunerNotifications
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

@Serializable
data class FreeFireAutoProfileConfig(
    val enabled: Boolean = false,
    val resolutionPresetId: String = "res_540",
    val applyGamePriority: Boolean = true,
    val applyAnimHalf: Boolean = true,
    val disableBatterySaver: Boolean = true,
    val disableTouchExploration: Boolean = true,
)

@Serializable
private data class FreeFireStockSnapshot(
    val targetPkg: String,
    val windowAnim: String = "1.0",
    val transitionAnim: String = "1.0",
    val animatorAnim: String = "1.0",
    val touchExploration: String = "0",
    val lowPower: String = "0",
)

class AutoProfileEngine(
    private val context: Context,
    private val registry: RegistryRepository,
    private val shellRouterProvider: () -> ShellRouter? = { null },
    private val resolutionManagerProvider: () -> ResolutionManager? = { null },
    private val auditLogProvider: () -> AuditLogRepository? = { null },
) {
    companion object {
        val FREE_FIRE_PACKAGES = setOf(
            "com.dts.freefireth",
            "com.dts.freefiremax",
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    // Separate filename from ProfileRepository's profiles.json (which stores List<TunerProfile>).
    private val file: File get() = File(context.filesDir, "auto_profiles.json")
    private val ffConfigFile: File get() = File(context.filesDir, "ff_auto_profile.json")
    private val ffSnapshotFile: File get() = File(context.filesDir, "ff_auto_snapshot.json")

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _lastApplied = MutableStateFlow<String?>(null)
    val lastApplied: StateFlow<String?> = _lastApplied.asStateFlow()

    private val _ffConfig = MutableStateFlow(loadFfConfig())
    val ffConfig: StateFlow<FreeFireAutoProfileConfig> = _ffConfig.asStateFlow()

    private val _ffAppliedActive = MutableStateFlow(false)
    val ffAppliedActive: StateFlow<Boolean> = _ffAppliedActive.asStateFlow()

    private val _ffStatusMessage = MutableStateFlow<String?>(null)
    val ffStatusMessage: StateFlow<String?> = _ffStatusMessage.asStateFlow()

    @Volatile
    private var autoApplyEnabled = false
    private var activeApplyJob: Job? = null
    private var previousSnapshot: Map<String, String> = emptyMap()
    private var lastAppliedFfPkg: String? = null

    fun load() {
        scope.launch {
            runCatching {
                if (file.exists()) {
                    val data = json.decodeFromString<ProfileStoreData>(file.readText())
                    _profiles.value = data.profiles
                }
            }
            _ffConfig.value = loadFfConfig()
        }
    }

    private fun loadFfConfig(): FreeFireAutoProfileConfig {
        return runCatching {
            if (ffConfigFile.exists()) {
                json.decodeFromString(FreeFireAutoProfileConfig.serializer(), ffConfigFile.readText())
            } else {
                FreeFireAutoProfileConfig()
            }
        }.getOrDefault(FreeFireAutoProfileConfig())
    }

    private fun persistFfConfig(cfg: FreeFireAutoProfileConfig) {
        runCatching {
            ffConfigFile.writeText(json.encodeToString(FreeFireAutoProfileConfig.serializer(), cfg))
        }
    }

    fun setFfAutoProfileEnabled(enabled: Boolean) {
        _ffConfig.update { it.copy(enabled = enabled) }
        persistFfConfig(_ffConfig.value)
        _ffStatusMessage.value = if (enabled) "AUTO PROFILE ARMED (Free Fire)" else "AUTO PROFILE OFF"
    }

    fun setFfResolutionPreset(presetId: String) {
        _ffConfig.update { it.copy(resolutionPresetId = presetId) }
        persistFfConfig(_ffConfig.value)
    }

    fun updateFfConfig(transform: (FreeFireAutoProfileConfig) -> FreeFireAutoProfileConfig) {
        val next = transform(_ffConfig.value)
        _ffConfig.value = next
        persistFfConfig(next)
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
        if (_ffAppliedActive.value) {
            restoreFreeFireAutoProfile(lastAppliedFfPkg ?: "com.dts.freefireth")
        }
    }

    /**
     * Applies the Free Fire Auto Profile bundle (Game Priority, resolution preset, 0.5x anim,
     * battery saver off, touch exploration off). Posts notification with Undo action.
     */
    suspend fun applyFreeFireAutoProfile(
        ffPkg: String,
        testMode: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        val router = shellRouterProvider()
        if (router == null || router.currentTier.value == ShellTier.EXPORT) {
            val msg = "BACKEND OFFLINE — start Shizuku"
            _ffStatusMessage.value = msg
            return@withContext msg
        }
        val cfg = _ffConfig.value
        val results = mutableListOf<String>()
        var okCount = 0
        var failCount = 0

        // Snapshot stock values before overriding
        val snap = FreeFireStockSnapshot(
            targetPkg = ffPkg,
            windowAnim = router.exec("settings get global window_animation_scale", 2_500L).stdout.trim().ifBlank { "1.0" },
            transitionAnim = router.exec("settings get global transition_animation_scale", 2_500L).stdout.trim().ifBlank { "1.0" },
            animatorAnim = router.exec("settings get global animator_duration_scale", 2_500L).stdout.trim().ifBlank { "1.0" },
            touchExploration = router.exec("settings get global touch_exploration_enabled", 2_500L).stdout.trim().ifBlank { "0" },
            lowPower = router.exec("settings get global low_power", 2_500L).stdout.trim().ifBlank { "0" },
        )
        runCatching {
            ffSnapshotFile.writeText(json.encodeToString(FreeFireStockSnapshot.serializer(), snap))
        }

        suspend fun runStep(label: String, cmd: String) {
            val r = router.exec(cmd, 4_000L)
            if (r.isSuccess) {
                okCount++
                results += "$label:OK"
            } else {
                failCount++
                results += "$label:FAIL"
            }
        }

        if (cfg.applyGamePriority) {
            runStep("KeepAlive", "cmd appops set $ffPkg RUN_ANY_IN_BACKGROUND allow")
            runStep("ActiveBucket", "am set-standby-bucket $ffPkg active")
            runStep("IgnoreDoze", "cmd deviceidle whitelist +$ffPkg")
        }
        if (cfg.disableBatterySaver) {
            runStep("SaverOff", "cmd battery saver false")
        }
        if (cfg.applyAnimHalf) {
            runStep("WinAnim", "settings put global window_animation_scale 0.5")
            runStep("TransAnim", "settings put global transition_animation_scale 0.5")
            runStep("AnimDur", "settings put global animator_duration_scale 0.5")
        }
        if (cfg.disableTouchExploration) {
            runStep("TouchExpl", "settings put global touch_exploration_enabled 0")
        }
        resolutionManagerProvider()?.let { resMgr ->
            resMgr.selectPreset(cfg.resolutionPresetId)
            val resOut = resMgr.applySelected(armAutoRevert = false)
            if (resOut.startsWith("OK")) {
                okCount++
                results += "Res:OK"
            } else {
                failCount++
                results += "Res:FAIL"
            }
        }

        lastAppliedFfPkg = ffPkg
        _ffAppliedActive.value = true
        val prefix = if (failCount == 0) "OK" else "PARTIAL"
        val msg = "$prefix ($okCount/${okCount + failCount}) · ${results.joinToString(" ")}" +
            if (testMode) " [TEST]" else ""
        _ffStatusMessage.value = msg

        auditLogProvider()?.append(
            keyId = "autoprofile.freefire.apply",
            oldValue = "stock",
            newValue = ffPkg,
            result = if (failCount == 0) "OK" else "PARTIAL",
            detail = msg,
            category = "BOOST",
        )

        runCatching {
            TunerNotifications.postProfileApplied(
                context = context,
                profileName = "Free Fire Auto",
                pkg = ffPkg,
                bodyOverride = "Auto profile applied for Free Fire",
            )
        }
        msg
    }

    /**
     * Restores stock snapshot after Free Fire exits or user taps Undo.
     */
    suspend fun restoreFreeFireAutoProfile(
        ffPkg: String = lastAppliedFfPkg ?: "com.dts.freefireth",
    ): String = withContext(Dispatchers.IO) {
        val router = shellRouterProvider()
        if (router == null || router.currentTier.value == ShellTier.EXPORT) {
            val msg = "BACKEND OFFLINE — start Shizuku"
            _ffStatusMessage.value = msg
            return@withContext msg
        }

        val snap = runCatching {
            if (ffSnapshotFile.exists()) {
                json.decodeFromString(FreeFireStockSnapshot.serializer(), ffSnapshotFile.readText())
            } else {
                FreeFireStockSnapshot(targetPkg = ffPkg)
            }
        }.getOrDefault(FreeFireStockSnapshot(targetPkg = ffPkg))

        val target = snap.targetPkg.ifBlank { ffPkg }
        var okCount = 0
        var failCount = 0

        suspend fun runStep(cmd: String) {
            if (router.exec(cmd, 4_000L).isSuccess) okCount++ else failCount++
        }

        runStep("cmd appops set $target RUN_ANY_IN_BACKGROUND default")
        runStep("am set-standby-bucket $target working_set")
        runStep("cmd deviceidle whitelist -$target")
        if (snap.lowPower == "1") {
            runStep("cmd battery saver true")
        }
        runStep("settings put global window_animation_scale ${snap.windowAnim.ifBlank { "1.0" }}")
        runStep("settings put global transition_animation_scale ${snap.transitionAnim.ifBlank { "1.0" }}")
        runStep("settings put global animator_duration_scale ${snap.animatorAnim.ifBlank { "1.0" }}")
        runStep("settings put global touch_exploration_enabled ${snap.touchExploration.ifBlank { "0" }}")
        resolutionManagerProvider()?.let { resMgr ->
            if (resMgr.restoreStock().startsWith("OK")) okCount++ else failCount++
        }

        _ffAppliedActive.value = false
        val msg = "OK (restored stock · $okCount/${okCount + failCount})"
        _ffStatusMessage.value = msg

        auditLogProvider()?.append(
            keyId = "autoprofile.freefire.restore",
            oldValue = target,
            newValue = "stock",
            result = if (failCount == 0) "OK" else "PARTIAL",
            detail = msg,
            category = "BOOST",
        )
        msg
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
        // 1) Free Fire dedicated Auto Profile bundle
        if (_ffConfig.value.enabled) {
            val isFf = pkg in FREE_FIRE_PACKAGES
            scope.launch {
                if (isFf && !_ffAppliedActive.value) {
                    applyFreeFireAutoProfile(pkg, testMode = false)
                } else if (!isFf && _ffAppliedActive.value) {
                    restoreFreeFireAutoProfile(lastAppliedFfPkg ?: "com.dts.freefireth")
                }
            }
        }

        // 2) Legacy per-game bound profiles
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
