package dev.tuner.app.core.profile

import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.boost.ResolutionManager
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePoint
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.GraphTuneBundle
import dev.tuner.app.core.curve.GraphTuneState
import dev.tuner.app.core.curve.GraphTuneStore
import dev.tuner.app.core.curve.IosNormalDpiPreset
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.lock.BandMode
import dev.tuner.app.core.lock.RailRepository
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class RailPresetSnapshot(
    val headY: Float = 0.42f,
    val tolerance: Float = 0.06f,
    val returnMs: Int = 120,
    val mode: BandMode = BandMode.CLAMP,
)

@Serializable
data class GameProfile(
    val name: String,
    val settingsMap: Map<String, String> = emptyMap(),
    val swipeTuneState: GraphTuneState? = null,
    val dragTuneState: GraphTuneState? = null,
    val boostToggles: Map<String, Boolean> = emptyMap(),
    val resolutionPreset: String = "stock_720",
    val debloatToggles: Map<String, Boolean> = emptyMap(),
    val iosScale: Int? = null,
    val railConfig: RailPresetSnapshot? = null,
    val keepDeviceDefaultDpi: Boolean = false,
    val isBuiltIn: Boolean = false,
    val updatedAtMs: Long = 0L,
)

data class GameProfileApplyReport(
    val profileName: String,
    val sectionResults: List<Pair<String, String>>,
    val allOk: Boolean,
) {
    fun summaryText(): String =
        "$profileName: " + sectionResults.joinToString(" · ") { "${it.first}:${it.second}" }
}

/**
 * Full-bundle Game Profiles store (settings + SWIPE/DRAG GraphTuneState + boost toggles +
 * resolution preset + debloat toggles). Ships 4 built-in Free Fire presets and persists user
 * bundles in `filesDir/profiles/game_profiles.json`.
 */
class GameProfileStore(
    private val json: Json,
    private val storageDir: File,
    private val registry: RegistryRepository,
    private val boostEngine: BoostEngine,
    private val resolutionManager: ResolutionManager,
    private val graphTuneStore: GraphTuneStore,
    private val auditLog: AuditLogRepository,
    private val shaperParamsProvider: () -> ShaperParams,
    private val onShaperParamsUpdated: (ShaperParams) -> Unit,
    private val railRepository: RailRepository? = null,
    private val iosScaleProvider: (() -> Int)? = null,
    private val onIosScaleLoaded: ((Int) -> Unit)? = null,
) {
    companion object {
        private const val FILE_NAME = "game_profiles.json"

        fun builtInPresets(): List<GameProfile> = listOf(
            GameProfile(
                name = "Balanced",
                isBuiltIn = true,
                keepDeviceDefaultDpi = true,
                iosScale = 50,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "2",
                    "settings.secure.touch_slop" to "8",
                ),
                swipeTuneState = GraphTuneState.defaultFor(GestureClass.SWIPE).copy(registered = true),
                dragTuneState = GraphTuneState.defaultFor(GestureClass.DRAG).copy(registered = true),
                boostToggles = mapOf("keep_alive" to true, "disable_battery_saver" to true),
                resolutionPreset = "stock_720",
            ),
            GameProfile(
                name = IosNormalDpiPreset.IOS_NORMAL_DPI_DRAG.displayName,
                isBuiltIn = true,
                keepDeviceDefaultDpi = true,
                iosScale = 75,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "4",
                    "settings.secure.touch_slop" to "6",
                ),
                swipeTuneState = GraphTuneState.defaultFor(GestureClass.SWIPE).copy(
                    xGain = 1.40f,
                    yGain = 1.65f,
                    smoothness = 0.72f,
                    deadzone = 0f..0.02f,
                    limit = 3.0f,
                    registered = true,
                ),
                dragTuneState = IosNormalDpiPreset.IOS_NORMAL_DPI_DRAG.buildTuneState().copy(registered = true),
                boostToggles = mapOf("keep_alive" to true, "pin_active" to true, "disable_battery_saver" to true),
                resolutionPreset = "stock_720",
            ),
            GameProfile(
                name = IosNormalDpiPreset.IOS_FLICK.displayName,
                isBuiltIn = true,
                keepDeviceDefaultDpi = true,
                iosScale = 85,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "6",
                    "settings.secure.touch_slop" to "4",
                ),
                swipeTuneState = IosNormalDpiPreset.IOS_FLICK.buildTuneState().copy(registered = true),
                dragTuneState = IosNormalDpiPreset.IOS_NORMAL_DPI_DRAG.buildTuneState().copy(
                    smoothness = 0.55f,
                    registered = true,
                ),
                boostToggles = mapOf("keep_alive" to true, "pin_active" to true, "boost_ui_speed" to true),
                resolutionPreset = "stock_720",
            ),
            GameProfile(
                name = "AR Spray",
                isBuiltIn = true,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "4",
                    "settings.secure.touch_slop" to "6",
                    "settings.secure.long_press_timeout" to "350",
                ),
                swipeTuneState = GraphTuneState(
                    gesture = GestureClass.SWIPE,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.35f, 0.34f),
                        CurvePoint(0.70f, 0.72f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.15f,
                    yGain = 1.35f,
                    smoothness = 0.65f,
                    deadzone = 0f..0.04f,
                    limit = 1.4f,
                    registered = true,
                ),
                dragTuneState = GraphTuneState(
                    gesture = GestureClass.DRAG,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.30f, 0.42f),
                        CurvePoint(0.65f, 0.76f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.25f,
                    yGain = 1.85f,
                    smoothness = 0.70f,
                    deadzone = 0f..0.03f,
                    limit = 1.6f,
                    registered = true,
                ),
                boostToggles = mapOf(
                    "keep_alive" to true,
                    "pin_active" to true,
                    "ignore_doze" to true,
                    "disable_battery_saver" to true,
                    "boost_ui_speed" to true,
                ),
                resolutionPreset = "res_600",
            ),
            GameProfile(
                name = "Sniper Scope",
                isBuiltIn = true,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "1",
                    "settings.secure.touch_slop" to "9",
                    "settings.secure.long_press_timeout" to "300",
                ),
                swipeTuneState = GraphTuneState(
                    gesture = GestureClass.SWIPE,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.30f, 0.18f),
                        CurvePoint(0.70f, 0.78f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 0.90f,
                    yGain = 0.95f,
                    smoothness = 0.80f,
                    deadzone = 0f..0.06f,
                    limit = 1.2f,
                    registered = true,
                ),
                dragTuneState = GraphTuneState(
                    gesture = GestureClass.DRAG,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.28f, 0.22f),
                        CurvePoint(0.72f, 0.82f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.00f,
                    yGain = 1.40f,
                    smoothness = 0.80f,
                    deadzone = 0f..0.05f,
                    limit = 1.3f,
                    registered = true,
                ),
                boostToggles = mapOf(
                    "keep_alive" to true,
                    "pin_active" to true,
                    "ignore_doze" to true,
                    "disable_battery_saver" to true,
                ),
                resolutionPreset = "stock_720",
            ),
            GameProfile(
                name = "Close Flick",
                isBuiltIn = true,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "7",
                    "settings.secure.touch_slop" to "4",
                    "settings.secure.long_press_timeout" to "250",
                ),
                swipeTuneState = GraphTuneState(
                    gesture = GestureClass.SWIPE,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.25f, 0.45f),
                        CurvePoint(0.60f, 0.82f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.65f,
                    yGain = 1.95f,
                    smoothness = 0.50f,
                    deadzone = 0f..0.02f,
                    limit = 1.9f,
                    registered = true,
                ),
                dragTuneState = GraphTuneState(
                    gesture = GestureClass.DRAG,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.22f, 0.48f),
                        CurvePoint(0.55f, 0.86f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.80f,
                    yGain = 2.60f,
                    smoothness = 0.45f,
                    deadzone = 0f..0.02f,
                    limit = 2.0f,
                    registered = true,
                ),
                boostToggles = mapOf(
                    "keep_alive" to true,
                    "pin_active" to true,
                    "ignore_doze" to true,
                    "disable_battery_saver" to true,
                    "fixed_perf_mode" to true,
                    "boost_ui_speed" to true,
                ),
                resolutionPreset = "res_540",
            ),
            GameProfile(
                name = "Rush",
                isBuiltIn = true,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "6",
                    "settings.secure.touch_slop" to "5",
                    "settings.secure.long_press_timeout" to "280",
                ),
                swipeTuneState = GraphTuneState(
                    gesture = GestureClass.SWIPE,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.30f, 0.36f),
                        CurvePoint(0.65f, 0.74f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.50f,
                    yGain = 1.60f,
                    smoothness = 0.55f,
                    deadzone = 0f..0.03f,
                    limit = 1.8f,
                    registered = true,
                ),
                dragTuneState = GraphTuneState(
                    gesture = GestureClass.DRAG,
                    points = listOf(
                        CurvePoint(0f, 0f),
                        CurvePoint(0.25f, 0.44f),
                        CurvePoint(0.60f, 0.82f),
                        CurvePoint(1f, 1f),
                    ),
                    xGain = 1.60f,
                    yGain = 2.30f,
                    smoothness = 0.50f,
                    deadzone = 0f..0.02f,
                    limit = 1.9f,
                    registered = true,
                ),
                boostToggles = mapOf(
                    "keep_alive" to true,
                    "pin_active" to true,
                    "ignore_doze" to true,
                    "disable_battery_saver" to true,
                    "boost_ui_speed" to true,
                ),
                resolutionPreset = "res_540",
            ),
            GameProfile(
                name = "Recoil Heavy",
                isBuiltIn = true,
                keepDeviceDefaultDpi = true,
                iosScale = 68,
                settingsMap = mapOf(
                    "settings.system.pointer_speed" to "3",
                    "settings.secure.touch_slop" to "5",
                ),
                swipeTuneState = GraphTuneState(
                    gesture = GestureClass.SWIPE,
                    points = CurveModel.recoilHeavyPoints(),
                    xGain = 1.00f,
                    yGain = 1.65f,
                    smoothness = 0.78f,
                    deadzone = 0f..0.03f,
                    limit = 2.4f,
                    registered = true,
                ),
                dragTuneState = GraphTuneState(
                    gesture = GestureClass.DRAG,
                    points = CurveModel.recoilHeavyPoints(),
                    xGain = 1.00f,
                    yGain = 2.35f,
                    smoothness = 0.82f,
                    deadzone = 0f..0.03f,
                    limit = 3.0f,
                    registered = true,
                ),
                boostToggles = mapOf(
                    "keep_alive" to true,
                    "pin_active" to true,
                    "ignore_doze" to true,
                    "disable_battery_saver" to true,
                ),
                resolutionPreset = "stock_720",
            ),
        )
    }

    private val file: File get() = File(storageDir, FILE_NAME)
    private val _profiles = MutableStateFlow(loadAll())
    val profiles: StateFlow<List<GameProfile>> = _profiles.asStateFlow()

    private val _activeName = MutableStateFlow<String?>(null)
    val activeName: StateFlow<String?> = _activeName.asStateFlow()

    private fun loadAll(): List<GameProfile> {
        val builtins = builtInPresets()
        if (!file.exists()) return builtins
        val custom = runCatching {
            json.decodeFromString(ListSerializer(GameProfile.serializer()), file.readText())
        }.getOrDefault(emptyList())
        val customNames = custom.map { it.name.lowercase() }.toSet()
        return builtins.filterNot { it.name.lowercase() in customNames } + custom
    }

    private fun persistCustom() {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val customOnly = _profiles.value.filterNot { it.isBuiltIn }
            file.writeText(json.encodeToString(ListSerializer(GameProfile.serializer()), customOnly))
        }
    }

    fun saveCurrentAs(name: String): GameProfile {
        val cleanName = name.trim().ifBlank { "Custom ${System.currentTimeMillis() % 1000}" }
        val keyMap = registry.keys.value
            .filter { it.id in registry.dirtyKeys.value && it.currentValue != null }
            .associate { it.id to it.currentValue!! }
        val params = shaperParamsProvider()
        val boostState = boostEngine.state.value
        val boostOnly = boostState.toggleStates.filterKeys { !it.startsWith("debloat_") && !it.startsWith("freeze_") }
        val debloatOnly = boostState.toggleStates.filterKeys { it.startsWith("debloat_") || it.startsWith("freeze_") }

        val railSnap = railRepository?.activeRail()?.let {
            RailPresetSnapshot(
                headY = it.headY,
                tolerance = it.tolerance,
                returnMs = it.returnMs,
                mode = it.bandMode,
            )
        }
        val profile = GameProfile(
            name = cleanName,
            settingsMap = keyMap,
            swipeTuneState = params.swipeTuneState,
            dragTuneState = params.dragTuneState,
            boostToggles = boostOnly,
            resolutionPreset = resolutionManager.state.value.selectedPresetId,
            debloatToggles = debloatOnly,
            iosScale = iosScaleProvider?.invoke(),
            railConfig = railSnap,
            keepDeviceDefaultDpi = resolutionManager.state.value.selectedPresetId == "stock_720",
            isBuiltIn = false,
            updatedAtMs = System.currentTimeMillis(),
        )
        val existing = _profiles.value
        val next = existing.filterNot { it.name.equals(cleanName, ignoreCase = true) } + profile
        _profiles.value = next
        _activeName.value = cleanName
        persistCustom()
        auditLog.append(
            keyId = "game_profile.save",
            oldValue = null,
            newValue = cleanName,
            result = "OK",
            detail = "${keyMap.size} keys · res=${profile.resolutionPreset}",
            category = "PROFILE",
        )
        return profile
    }

    suspend fun load(name: String): GameProfileApplyReport = withContext(Dispatchers.IO) {
        val profile = _profiles.value.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: return@withContext GameProfileApplyReport(
                profileName = name,
                sectionResults = listOf("Profile" to "FAILED (not found)"),
                allOk = false,
            )

        val results = mutableListOf<Pair<String, String>>()
        var allOk = true

        // 1) Settings map
        if (profile.settingsMap.isNotEmpty()) {
            var ok = 0
            var fail = 0
            profile.settingsMap.forEach { (keyId, value) ->
                val desc = descriptorFor(keyId)
                if (desc != null) {
                    when (registry.write(desc, value, triggerAutoRevert = false)) {
                        is WriteResult.Success -> ok++
                        else -> fail++
                    }
                } else {
                    fail++
                }
            }
            val okStr = if (fail == 0) "OK ($ok)" else "FAILED ($ok/$fail)"
            if (fail > 0) allOk = false
            results += "Settings" to okStr
        } else {
            results += "Settings" to "OK (0)"
        }

        // 2) SWIPE / DRAG GraphTuneState
        val curParams = shaperParamsProvider()
        val updatedSwipe = profile.swipeTuneState ?: curParams.swipeTuneState
        val updatedDrag = profile.dragTuneState ?: curParams.dragTuneState
        val newParams = curParams.copy(
            swipeCurve = updatedSwipe.toCurveModel(),
            dragCurve = updatedDrag.toCurveModel(),
            swipeXGain = updatedSwipe.xGain,
            swipeYGain = updatedSwipe.yGain,
            dragXGain = updatedDrag.xGain,
            dragYGain = updatedDrag.yGain,
            swipeDeadzone = updatedSwipe.deadzone,
            dragDeadzone = updatedDrag.deadzone,
            swipeLimit = updatedSwipe.limit,
            dragLimit = updatedDrag.limit,
            swipeTuneState = updatedSwipe,
            dragTuneState = updatedDrag,
        )
        onShaperParamsUpdated(newParams)
        runCatching {
            graphTuneStore.save(
                GraphTuneBundle(
                    swipeState = updatedSwipe,
                    dragState = updatedDrag,
                    previousSwipePoints = curParams.swipeTuneState.points,
                    previousDragPoints = curParams.dragTuneState.points,
                ),
            )
            results += "Curves" to "OK (SWIPE+DRAG)"
        }.onFailure {
            allOk = false
            results += "Curves" to "FAILED"
        }

        // 3) Boost toggles
        if (profile.boostToggles.isNotEmpty()) {
            val allSpecs = BoostEngine.GAME_PRIORITY_SPECS + BoostEngine.PERF_SPECS
            var ok = 0
            var fail = 0
            profile.boostToggles.forEach { (id, on) ->
                val spec = allSpecs.firstOrNull { it.id == id } ?: return@forEach
                val res = boostEngine.toggle(spec, on)
                if (res.startsWith("OK")) ok++ else fail++
            }
            if (fail > 0) allOk = false
            results += "Boost" to if (fail == 0) "OK ($ok)" else "FAILED ($ok/${ok + fail})"
        }

        // 4) Resolution preset (skipped for iOS / default-DPI presets so wm density stays untouched)
        if (profile.keepDeviceDefaultDpi) {
            results += "Resolution" to "OK (DPI default unchanged)"
        } else if (profile.resolutionPreset.isNotBlank()) {
            resolutionManager.selectPreset(profile.resolutionPreset)
            val resMsg = resolutionManager.applySelected(armAutoRevert = false)
            val resOk = resMsg.startsWith("OK")
            if (!resOk) allOk = false
            results += "Resolution" to if (resOk) "OK (${profile.resolutionPreset})" else "FAILED ($resMsg)"
        }

        // 4b) Sync iOS scale value when stored
        profile.iosScale?.let { scale ->
            onIosScaleLoaded?.invoke(scale.coerceIn(0, 100))
        }

        // 5) Debloat / freeze toggles
        if (profile.debloatToggles.isNotEmpty()) {
            val allDebloat = BoostEngine.FREEZE_HEAVY_SPECS + BoostEngine.DEBLOAT_SPECS
            var ok = 0
            var fail = 0
            profile.debloatToggles.forEach { (id, on) ->
                val spec = allDebloat.firstOrNull { it.id == id } ?: return@forEach
                val res = boostEngine.toggle(spec, on)
                if (res.startsWith("OK")) ok++ else fail++
            }
            if (fail > 0) allOk = false
            results += "Debloat" to if (fail == 0) "OK ($ok)" else "FAILED ($ok/${ok + fail})"
        }

        _activeName.value = profile.name
        val report = GameProfileApplyReport(
            profileName = profile.name,
            sectionResults = results,
            allOk = allOk,
        )
        auditLog.append(
            keyId = "game_profile.load",
            oldValue = null,
            newValue = profile.name,
            result = if (allOk) "OK" else "PARTIAL",
            detail = report.summaryText(),
            category = "PROFILE",
        )
        report
    }

    fun rename(oldName: String, newName: String): Boolean {
        val cleanNew = newName.trim()
        if (cleanNew.isBlank()) return false
        val target = _profiles.value.firstOrNull { it.name.equals(oldName, ignoreCase = true) } ?: return false
        if (target.isBuiltIn) return false
        if (_profiles.value.any { !it.name.equals(oldName, ignoreCase = true) && it.name.equals(cleanNew, ignoreCase = true) }) {
            return false
        }
        _profiles.value = _profiles.value.map { p ->
            if (p.name.equals(oldName, ignoreCase = true)) {
                p.copy(name = cleanNew, updatedAtMs = System.currentTimeMillis())
            } else {
                p
            }
        }
        if (_activeName.value.equals(oldName, ignoreCase = true)) {
            _activeName.value = cleanNew
        }
        persistCustom()
        auditLog.append(
            keyId = "game_profile.rename",
            oldValue = oldName,
            newValue = cleanNew,
            result = "OK",
            category = "PROFILE",
        )
        return true
    }

    fun delete(name: String): Boolean {
        val target = _profiles.value.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return false
        if (target.isBuiltIn) return false
        _profiles.value = _profiles.value.filterNot { it.name.equals(name, ignoreCase = true) }
        if (_activeName.value.equals(name, ignoreCase = true)) {
            _activeName.value = null
        }
        persistCustom()
        auditLog.append(
            keyId = "game_profile.delete",
            oldValue = name,
            newValue = "deleted",
            result = "OK",
            category = "PROFILE",
        )
        return true
    }

    fun exportJson(name: String? = null): String {
        val items = if (name != null) {
            _profiles.value.filter { it.name.equals(name, ignoreCase = true) }
        } else {
            _profiles.value
        }
        return json.encodeToString(ListSerializer(GameProfile.serializer()), items)
    }

    fun importJson(raw: String): Result<Int> = runCatching {
        val trimmed = raw.trim()
        val incoming = if (trimmed.startsWith("[")) {
            json.decodeFromString(ListSerializer(GameProfile.serializer()), trimmed)
        } else {
            listOf(json.decodeFromString(GameProfile.serializer(), trimmed))
        }
        val merged = _profiles.value.toMutableList()
        incoming.forEach { p ->
            val sanitized = p.copy(isBuiltIn = false, updatedAtMs = System.currentTimeMillis())
            merged.removeAll { it.name.equals(sanitized.name, ignoreCase = true) }
            merged += sanitized
        }
        _profiles.value = merged
        persistCustom()
        incoming.size
    }

    private fun descriptorFor(keyId: String): KeyDescriptor? {
        registry.keys.value.firstOrNull { it.id == keyId }?.let { return it }
        val parts = keyId.split(".")
        if (parts.size < 3) return null
        return KeyDescriptor(
            id = keyId,
            namespace = parts.subList(0, 2).joinToString("."),
            key = parts.drop(2).joinToString("."),
            valueType = ValueType.STRING,
            currentValue = null,
            defaultValue = null,
            safeRange = null,
            writable = true,
            tier = KeyTier.REAL,
            description = "",
            gameEffect = "",
            unsupportedReason = null,
        )
    }
}
