package dev.tuner.app.core.touch

import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TouchEnginePersistedData(
    val stockSnapshot: Map<String, String> = emptyMap(),
    val customRanges: Map<String, TouchKeyRange> = emptyMap(),
    val pinnedIds: Set<String> = setOf(
        "settings.system.pointer_speed",
        "settings.secure.touch_slop",
    ),
)

data class TouchEngineUiState(
    val descriptors: List<TouchEngineDescriptor> = emptyList(),
    val pinnedIds: Set<String> = setOf(
        "settings.system.pointer_speed",
        "settings.secure.touch_slop",
    ),
    val customRanges: Map<String, TouchKeyRange> = emptyMap(),
    val stockSnapshot: Map<String, String> = emptyMap(),
    val results: Map<String, String> = emptyMap(),
    val busyIds: Set<String> = emptySet(),
    val pointerSpeedEffectiveMax: Int = 12,
    val probing: Boolean = false,
    val lastSummary: String? = null,
) {
    val presentKeys: List<TouchEngineDescriptor>
        get() = descriptors.filter { it.present }

    val unsupportedKeys: List<TouchEngineDescriptor>
        get() = descriptors.filter { !it.present }

    val pinnedKeys: List<TouchEngineDescriptor>
        get() = descriptors.filter { it.id in pinnedIds && it.present }
}

/**
 * Manages hidden/standard touch engine keys with real read -> write -> readback,
 * persisted stock snapshot, per-key custom slider ranges, and quick-pin stars.
 */
class TouchEngineRepository(
    private val router: ShellRouter,
    private val auditLog: AuditLogRepository,
    private val json: Json,
    private val storageDir: File,
) {
    private val stateFile = File(storageDir, "touch_engine_state.json")
    private val _state = MutableStateFlow(loadPersisted())
    val state: StateFlow<TouchEngineUiState> = _state.asStateFlow()

    private fun loadPersisted(): TouchEngineUiState {
        if (!stateFile.exists()) return TouchEngineUiState()
        return runCatching {
            val saved = json.decodeFromString(TouchEnginePersistedData.serializer(), stateFile.readText())
            TouchEngineUiState(
                stockSnapshot = saved.stockSnapshot,
                customRanges = saved.customRanges,
                pinnedIds = saved.pinnedIds,
            )
        }.getOrDefault(TouchEngineUiState())
    }

    private fun persist() {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val cur = _state.value
            val payload = TouchEnginePersistedData(
                stockSnapshot = cur.stockSnapshot,
                customRanges = cur.customRanges,
                pinnedIds = cur.pinnedIds,
            )
            stateFile.writeText(json.encodeToString(TouchEnginePersistedData.serializer(), payload))
        }
    }

    suspend fun probe() = withContext(Dispatchers.IO) {
        _state.update { it.copy(probing = true) }
        try {
            val current = _state.value
            val list = TouchEngineProbe.probeAll(
                router = router,
                customRanges = current.customRanges,
                stockSnapshot = current.stockSnapshot,
            )
            val newStock = current.stockSnapshot.toMutableMap()
            list.forEach { d ->
                if (d.present && d.value != null && d.id !in newStock) {
                    newStock[d.id] = d.value
                }
            }
            val effectiveMax = if (router.currentTier.value != ShellTier.EXPORT) {
                TouchEngineProbe.probePointerSpeedMax(router)
            } else {
                current.pointerSpeedEffectiveMax
            }
            val updatedList = list.map { d ->
                if (d.key == "pointer_speed" && d.id !in current.customRanges) {
                    d.copy(range = TouchKeyRange(-7f, effectiveMax.toFloat(), 1f))
                } else {
                    d
                }
            }
            _state.update {
                it.copy(
                    descriptors = updatedList,
                    stockSnapshot = newStock,
                    pointerSpeedEffectiveMax = effectiveMax,
                    probing = false,
                )
            }
            persist()
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    probing = false,
                    lastSummary = "FAILED: ${t.message ?: "probe error"}",
                )
            }
        }
    }

    /**
     * Reads before value, writes target value, reads back actual value, and logs OK(before→after)/FAILED.
     */
    suspend fun writeKey(descriptor: TouchEngineDescriptor, targetValue: String): String = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) {
            val msg = "SHIZUKU_OFFLINE"
            _state.update { it.copy(results = it.results + (descriptor.id to msg)) }
            return@withContext msg
        }
        if (!descriptor.present) {
            val msg = "UNSUPPORTED"
            _state.update { it.copy(results = it.results + (descriptor.id to msg)) }
            return@withContext msg
        }
        if (!descriptor.writable) {
            val msg = "READ_ONLY"
            _state.update { it.copy(results = it.results + (descriptor.id to msg)) }
            return@withContext msg
        }
        val readCmd = TouchEngineProbe.buildReadCommand(descriptor.namespace, descriptor.key)
            ?: return@withContext "UNSUPPORTED"
        val writeCmd = TouchEngineProbe.buildWriteCommand(descriptor.namespace, descriptor.key, targetValue)
            ?: return@withContext "UNSUPPORTED"

        _state.update { it.copy(busyIds = it.busyIds + descriptor.id) }
        val resultMsg = try {
            val beforeRes = router.exec(readCmd, 3_000L)
            val before = beforeRes.stdout.trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: "unset"

            // Capture stock snapshot on first write
            if (descriptor.id !in _state.value.stockSnapshot && before != "unset") {
                _state.update { it.copy(stockSnapshot = it.stockSnapshot + (descriptor.id to before)) }
                persist()
            }

            val writeRes = router.exec(writeCmd, 3_500L)
            if (!writeRes.isSuccess) {
                "FAILED: ${writeRes.stderr.ifBlank { "exit ${writeRes.exitCode}" }.take(60)}"
            } else {
                val afterRes = router.exec(readCmd, 3_000L)
                val after = afterRes.stdout.trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: targetValue
                _state.update { st ->
                    st.copy(
                        descriptors = st.descriptors.map { d ->
                            if (d.id == descriptor.id) d.copy(value = after) else d
                        },
                    )
                }
                "OK ($before→$after)"
            }
        } finally {
            _state.update { it.copy(busyIds = it.busyIds - descriptor.id) }
        }

        _state.update { it.copy(results = it.results + (descriptor.id to resultMsg)) }
        auditLog.append(
            keyId = descriptor.id,
            oldValue = descriptor.value,
            newValue = targetValue,
            result = if (resultMsg.startsWith("OK")) "OK" else "FAILED",
            detail = resultMsg,
        )
        resultMsg
    }

    suspend fun resetKey(descriptor: TouchEngineDescriptor): String {
        val stock = _state.value.stockSnapshot[descriptor.id] ?: descriptor.stockValue ?: descriptor.defaultValue
        return writeKey(descriptor, stock)
    }

    fun togglePin(id: String) {
        _state.update { st ->
            val next = if (id in st.pinnedIds) st.pinnedIds - id else st.pinnedIds + id
            st.copy(pinnedIds = next)
        }
        persist()
    }

    fun setCustomRange(id: String, min: Float, max: Float, step: Float) {
        val safeMin = min
        val safeMax = max.coerceAtLeast(safeMin + 0.01f)
        val safeStep = step.coerceAtLeast(0.01f)
        val range = TouchKeyRange(safeMin, safeMax, safeStep)
        _state.update { st ->
            st.copy(
                customRanges = st.customRanges + (id to range),
                descriptors = st.descriptors.map { d ->
                    if (d.id == id) d.copy(range = range) else d
                },
            )
        }
        persist()
    }

    suspend fun applyPreset(preset: TouchPreset): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var okCount = 0
        var skippedCount = 0
        val byKey = _state.value.descriptors.associateBy { it.key }
        preset.values.forEach { (key, value) ->
            val desc = byKey[key]
            if (desc == null || !desc.present || !desc.writable) {
                skippedCount++
                val reason = when {
                    desc == null || !desc.present -> "UNSUPPORTED"
                    else -> "READ_ONLY"
                }
                if (desc != null) {
                    _state.update { it.copy(results = it.results + (desc.id to reason)) }
                }
            } else {
                val res = writeKey(desc, value)
                if (res.startsWith("OK")) okCount++ else skippedCount++
            }
        }
        val summary = "Applied: $okCount OK · $skippedCount skipped"
        _state.update { it.copy(lastSummary = summary) }
        okCount to skippedCount
    }

    suspend fun resetPreset(preset: TouchPreset): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var okCount = 0
        var skippedCount = 0
        val byKey = _state.value.descriptors.associateBy { it.key }
        preset.values.keys.forEach { key ->
            val desc = byKey[key]
            if (desc == null || !desc.present || !desc.writable) {
                skippedCount++
            } else {
                val res = resetKey(desc)
                if (res.startsWith("OK")) okCount++ else skippedCount++
            }
        }
        val summary = "Reset: $okCount OK · $skippedCount skipped"
        _state.update { it.copy(lastSummary = summary) }
        okCount to skippedCount
    }
}
