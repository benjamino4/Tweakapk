package dev.tuner.app.core.profile

import android.content.Context
import android.content.Intent
import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.boost.ResolutionManager
import dev.tuner.app.core.curve.GraphTuneBundle
import dev.tuner.app.core.curve.GraphTuneState
import dev.tuner.app.core.curve.GraphTuneStore
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class FullProfileBundle(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = 0L,
    val settingsSnapshot: Map<String, String> = emptyMap(),
    val swipeTuneState: GraphTuneState? = null,
    val dragTuneState: GraphTuneState? = null,
    val boostToggles: Map<String, Boolean> = emptyMap(),
    val resolutionPreset: String = "stock_720",
    val debloatList: List<String> = emptyList(),
    val gameProfiles: List<GameProfile> = emptyList(),
) {
    fun previewSummary(): String = buildString {
        append("Schema v$schemaVersion · ")
        append("${settingsSnapshot.size} settings · ")
        val curves = listOfNotNull(swipeTuneState?.let { "SWIPE" }, dragTuneState?.let { "DRAG" })
        append("curves: ${if (curves.isEmpty()) "none" else curves.joinToString("+")} · ")
        append("${boostToggles.size} boost · ")
        append("res=$resolutionPreset · ")
        append("${debloatList.size} debloat · ")
        append("${gameProfiles.size} game profiles")
    }
}

data class FullExportResult(
    val filePath: String,
    val jsonText: String,
)

/**
 * Exports and imports a single portable JSON bundle containing settings snapshot,
 * SWIPE/DRAG curves, boost toggles, resolution preset, debloat list, and game profiles.
 */
class ProfileExporter(
    private val context: Context,
    private val json: Json,
    private val registry: RegistryRepository,
    private val boostEngine: BoostEngine,
    private val resolutionManager: ResolutionManager,
    private val graphTuneStore: GraphTuneStore,
    private val gameProfileStore: GameProfileStore,
    private val auditLog: AuditLogRepository,
    private val shaperParamsProvider: () -> ShaperParams,
    private val onShaperParamsUpdated: (ShaperParams) -> Unit,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }

    suspend fun exportFullProfile(): FullExportResult = withContext(Dispatchers.IO) {
        val params = shaperParamsProvider()
        val boostState = boostEngine.state.value
        val boostOnly = boostState.toggleStates.filterKeys { !it.startsWith("debloat_") && !it.startsWith("freeze_") }
        val debloatActive = (BoostEngine.FREEZE_HEAVY_SPECS + BoostEngine.DEBLOAT_SPECS)
            .filter { boostState.toggleStates[it.id] == true }
            .mapNotNull { it.pkg }

        val settingsMap = registry.stockSnapshot.value.toMutableMap().apply {
            registry.keys.value.forEach { desc ->
                if (desc.id in registry.dirtyKeys.value && desc.currentValue != null) {
                    put(desc.id, desc.currentValue)
                }
            }
        }

        val bundle = FullProfileBundle(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAtMs = System.currentTimeMillis(),
            settingsSnapshot = settingsMap,
            swipeTuneState = params.swipeTuneState,
            dragTuneState = params.dragTuneState,
            boostToggles = boostOnly,
            resolutionPreset = resolutionManager.state.value.selectedPresetId,
            debloatList = debloatActive,
            gameProfiles = gameProfileStore.profiles.value.filterNot { it.isBuiltIn },
        )

        val encoded = json.encodeToString(FullProfileBundle.serializer(), bundle)
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val fileName = "tuner_full_profile_${System.currentTimeMillis()}.json"
        val outFile = File(dir, fileName)
        outFile.writeText(encoded)

        auditLog.append(
            keyId = "profile.export_full",
            oldValue = null,
            newValue = fileName,
            result = "OK",
            detail = bundle.previewSummary(),
            category = "PROFILE",
        )
        FullExportResult(filePath = outFile.absolutePath, jsonText = encoded)
    }

    suspend fun exportPresetToFile(profile: GameProfile): FullExportResult = withContext(Dispatchers.IO) {
        val safeName = profile.name
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "custom" }
        val encoded = json.encodeToString(GameProfile.serializer(), profile)
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val fileName = "tuner_preset_${safeName}.json"
        val outFile = File(dir, fileName)
        outFile.writeText(encoded)
        auditLog.append(
            keyId = "profile.export_preset",
            oldValue = null,
            newValue = fileName,
            result = "OK",
            detail = "preset=${profile.name}",
            category = "PROFILE",
        )
        FullExportResult(filePath = outFile.absolutePath, jsonText = encoded)
    }

    fun buildPresetShareIntent(presetName: String, jsonText: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "TUNER Preset: $presetName")
            putExtra(Intent.EXTRA_TEXT, jsonText)
        }
    }

    fun parseAndValidatePreset(rawJson: String): Result<GameProfile> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{") || trimmed.startsWith("[")) {
            "Expected a JSON object or array for preset import."
        }
        val parsed = if (trimmed.startsWith("[")) {
            val list = json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(GameProfile.serializer()),
                trimmed,
            )
            require(list.isNotEmpty()) { "Preset JSON array is empty." }
            list.first()
        } else {
            json.decodeFromString(GameProfile.serializer(), trimmed)
        }
        require(parsed.name.isNotBlank()) { "Preset is missing a name." }
        parsed.copy(isBuiltIn = false, updatedAtMs = System.currentTimeMillis())
    }

    fun buildShareIntent(jsonText: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "TUNER Full Profile Bundle")
            putExtra(Intent.EXTRA_TEXT, jsonText)
        }
    }

    fun parseAndValidate(rawJson: String): Result<FullProfileBundle> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{")) { "Expected a JSON object for full profile bundle." }
        val bundle = json.decodeFromString(FullProfileBundle.serializer(), trimmed)
        require(bundle.schemaVersion in 1..CURRENT_SCHEMA_VERSION) {
            "Unsupported schemaVersion: ${bundle.schemaVersion}"
        }
        bundle
    }

    suspend fun applyBundle(bundle: FullProfileBundle): String = withContext(Dispatchers.IO) {
        val parts = mutableListOf<String>()

        // 1) Settings snapshot
        if (bundle.settingsSnapshot.isNotEmpty()) {
            var ok = 0
            var fail = 0
            bundle.settingsSnapshot.forEach { (id, v) ->
                val desc = descriptorFor(id)
                if (desc != null) {
                    when (registry.write(desc, v, triggerAutoRevert = false)) {
                        is WriteResult.Success -> ok++
                        else -> fail++
                    }
                } else {
                    fail++
                }
            }
            parts += "settings:$ok/${ok + fail}"
        }

        // 2) Curves
        val cur = shaperParamsProvider()
        val s = bundle.swipeTuneState ?: cur.swipeTuneState
        val d = bundle.dragTuneState ?: cur.dragTuneState
        onShaperParamsUpdated(
            cur.copy(
                swipeCurve = s.toCurveModel(),
                dragCurve = d.toCurveModel(),
                swipeXGain = s.xGain,
                swipeYGain = s.yGain,
                dragXGain = d.xGain,
                dragYGain = d.yGain,
                swipeDeadzone = s.deadzone,
                dragDeadzone = d.deadzone,
                swipeLimit = s.limit,
                dragLimit = d.limit,
                swipeTuneState = s,
                dragTuneState = d,
            ),
        )
        runCatching {
            graphTuneStore.save(GraphTuneBundle(swipeState = s, dragState = d))
            parts += "curves:OK"
        }.onFailure {
            parts += "curves:FAILED"
        }

        // 3) Boost toggles
        if (bundle.boostToggles.isNotEmpty()) {
            val specs = BoostEngine.GAME_PRIORITY_SPECS + BoostEngine.PERF_SPECS
            var ok = 0
            var fail = 0
            bundle.boostToggles.forEach { (id, on) ->
                val spec = specs.firstOrNull { it.id == id } ?: return@forEach
                if (boostEngine.toggle(spec, on).startsWith("OK")) ok++ else fail++
            }
            parts += "boost:$ok/${ok + fail}"
        }

        // 4) Resolution preset
        if (bundle.resolutionPreset.isNotBlank()) {
            resolutionManager.selectPreset(bundle.resolutionPreset)
            val res = resolutionManager.applySelected(armAutoRevert = false)
            parts += if (res.startsWith("OK")) "res:OK" else "res:FAILED"
        }

        // 5) Debloat list
        if (bundle.debloatList.isNotEmpty()) {
            val allSpecs = BoostEngine.FREEZE_HEAVY_SPECS + BoostEngine.DEBLOAT_SPECS
            var ok = 0
            var fail = 0
            bundle.debloatList.forEach { pkg ->
                val spec = allSpecs.firstOrNull { it.pkg == pkg } ?: return@forEach
                if (boostEngine.toggle(spec, true).startsWith("OK")) ok++ else fail++
            }
            parts += "debloat:$ok/${ok + fail}"
        }

        // 6) Custom game profiles
        if (bundle.gameProfiles.isNotEmpty()) {
            val impRes = gameProfileStore.importJson(
                json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(GameProfile.serializer()),
                    bundle.gameProfiles,
                ),
            )
            parts += "profiles:${impRes.getOrDefault(0)}"
        }

        val summary = "IMPORTED · " + parts.joinToString(" · ")
        auditLog.append(
            keyId = "profile.import_full",
            oldValue = null,
            newValue = "v${bundle.schemaVersion}",
            result = "OK",
            detail = summary,
            category = "PROFILE",
        )
        summary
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
