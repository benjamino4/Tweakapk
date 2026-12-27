package dev.tuner.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.registry.AuditEntry
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.ExplainerEntry
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class KnobSlotSpec(
    val id: String,
    val shortLabel: String,
    val fallbackRange: ClosedFloatingPointRange<Float>,
    val defaultValue: Float,
    val isInteger: Boolean,
    val unitSuffix: String,
)

data class TunerKnobUi(
    val spec: KnobSlotSpec,
    val descriptor: KeyDescriptor?,
    val explainer: ExplainerEntry?,
    val draftValue: Float,
    val stockValue: Float?,
    val enabled: Boolean,
    val disabledReason: String?,
    val isDirty: Boolean,
)

data class TunerUiState(
    val knobs: List<TunerKnobUi> = emptyList(),
    val loading: Boolean = false,
    val isExportMode: Boolean = true,
    val inlineError: String? = null,
    val explainerDialogKnob: TunerKnobUi? = null,
)

class TunerViewModel(
    private val registry: RegistryRepository,
    private val shellRouter: ShellRouter,
    private val auditLog: AuditLogRepository,
    private val explainers: Map<String, ExplainerEntry>,
) : ViewModel() {

    companion object {
        val KNOB_SPECS = listOf(
            KnobSlotSpec(
                id = "settings.system.pointer_speed",
                shortLabel = "POINTER SPD",
                fallbackRange = -7f..7f,
                defaultValue = 0f,
                isInteger = true,
                unitSuffix = "",
            ),
            KnobSlotSpec(
                id = "settings.secure.touch_slop",
                shortLabel = "TOUCH SLOP",
                fallbackRange = 1f..64f,
                defaultValue = 8f,
                isInteger = true,
                unitSuffix = "px",
            ),
            KnobSlotSpec(
                id = "settings.secure.long_press_timeout",
                shortLabel = "LONG PRESS",
                fallbackRange = 100f..1500f,
                defaultValue = 400f,
                isInteger = true,
                unitSuffix = "ms",
            ),
            KnobSlotSpec(
                id = "settings.secure.tap_timeout",
                shortLabel = "TAP TIMEOUT",
                fallbackRange = 30f..400f,
                defaultValue = 100f,
                isInteger = true,
                unitSuffix = "ms",
            ),
            KnobSlotSpec(
                id = "settings.secure.multi_press_timeout",
                shortLabel = "MULTI PRESS",
                fallbackRange = 100f..800f,
                defaultValue = 300f,
                isInteger = true,
                unitSuffix = "ms",
            ),
            KnobSlotSpec(
                id = "settings.global.window_animation_scale",
                shortLabel = "WIN ANIM",
                fallbackRange = 0f..2f,
                defaultValue = 1.0f,
                isInteger = false,
                unitSuffix = "x",
            ),
        )
    }

    val recentAuditEntries: StateFlow<List<AuditEntry>> = auditLog.entries

    private val _uiState = MutableStateFlow(
        TunerUiState(
            isExportMode = shellRouter.currentTier.value == ShellTier.EXPORT,
        ),
    )
    val uiState: StateFlow<TunerUiState> = _uiState.asStateFlow()

    private val localDrafts = mutableMapOf<String, Float>()
    private val debounceJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            registry.keys.collect { rebuildKnobs() }
        }
        viewModelScope.launch {
            registry.dirtyKeys.collect { rebuildKnobs() }
        }
        viewModelScope.launch {
            registry.stockSnapshot.collect { rebuildKnobs() }
        }
        viewModelScope.launch {
            shellRouter.currentTier.collect { tier ->
                _uiState.update { it.copy(isExportMode = tier == ShellTier.EXPORT) }
                rebuildKnobs()
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            shellRouter.reprobe()
            registry.enumerate()
            _uiState.update { it.copy(loading = false) }
            rebuildKnobs()
        }
    }

    fun onKnobDrag(id: String, value: Float) {
        localDrafts[id] = value
        _uiState.update { state ->
            state.copy(
                knobs = state.knobs.map { knob ->
                    if (knob.spec.id == id) knob.copy(draftValue = value) else knob
                },
            )
        }
    }

    fun onKnobRelease(id: String, value: Float) {
        localDrafts[id] = value
        debounceJobs[id]?.cancel()
        debounceJobs[id] = viewModelScope.launch {
            delay(300L)
            val descriptor = registry.keys.value.firstOrNull { it.id == id }
            if (descriptor == null) {
                showError("UNSUPPORTED: $id not enumerated")
                return@launch
            }
            val formatted = formatKnobValue(id, value)
            when (val res = registry.write(descriptor, formatted)) {
                is WriteResult.Success -> {
                    localDrafts.remove(id)
                    _uiState.update { it.copy(inlineError = null) }
                }
                is WriteResult.Failed -> {
                    localDrafts.remove(id)
                    showError("${descriptor.key}: ${res.reason}")
                }
                is WriteResult.Blocked -> {
                    localDrafts.remove(id)
                    showError("BLOCKED ${descriptor.key}: ${res.reason}")
                }
                is WriteResult.ExportLogged -> {
                    showError("SHIZUKU_OFFLINE: connect Shizuku to apply.")
                }
            }
            rebuildKnobs()
        }
    }

    fun resetKnobToStock(id: String) {
        viewModelScope.launch {
            val res = registry.restoreOne(id)
            if (res is WriteResult.Failed) {
                showError("RESET FAILED: ${res.reason}")
            } else if (res is WriteResult.Blocked) {
                showError("RESET BLOCKED: ${res.reason}")
            } else {
                localDrafts.remove(id)
                _uiState.update { it.copy(explainerDialogKnob = null) }
            }
            rebuildKnobs()
        }
    }

    fun openExplainer(knob: TunerKnobUi) {
        _uiState.update { it.copy(explainerDialogKnob = knob) }
    }

    fun closeExplainer() {
        _uiState.update { it.copy(explainerDialogKnob = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(inlineError = null) }
    }

    private fun showError(msg: String) {
        _uiState.update { it.copy(inlineError = msg) }
    }

    private fun formatKnobValue(id: String, value: Float): String {
        val spec = KNOB_SPECS.firstOrNull { it.id == id }
        return if (spec?.isInteger == true) {
            value.roundToInt().toString()
        } else {
            "%.2f".format(value)
        }
    }

    private fun rebuildKnobs() {
        val allKeys = registry.keys.value.associateBy { it.id }
        val stock = registry.stockSnapshot.value
        val dirty = registry.dirtyKeys.value
        val isExport = shellRouter.currentTier.value == ShellTier.EXPORT

        val uiKnobs = KNOB_SPECS.map { spec ->
            val desc = allKeys[spec.id]
            val exp = explainers[spec.id]
            val range = desc?.safeRange ?: exp?.safeRange() ?: spec.fallbackRange
            val currentFloat = desc?.currentValue?.toFloatOrNull()
            val draft = (localDrafts[spec.id] ?: currentFloat ?: spec.defaultValue)
                .coerceIn(range.start, range.endInclusive)
            val stockFloat = stock[spec.id]?.toFloatOrNull()
            val enabled = !isExport && desc != null && desc.writable
            val reason = when {
                isExport -> "SHIZUKU_OFFLINE"
                desc == null -> "NOT_ENUMERATED"
                !desc.writable -> desc.unsupportedReason ?: "READ_ONLY"
                else -> null
            }
            TunerKnobUi(
                spec = spec,
                descriptor = desc,
                explainer = exp,
                draftValue = draft,
                stockValue = stockFloat,
                enabled = enabled,
                disabledReason = reason,
                isDirty = spec.id in dirty,
            )
        }
        _uiState.update { it.copy(knobs = uiKnobs, isExportMode = isExport) }
    }
}

fun knobTier(knob: TunerKnobUi): KeyTier {
    return knob.descriptor?.tier ?: knob.explainer?.tier ?: KeyTier.EXPERIMENTAL
}

fun knobValueType(knob: TunerKnobUi): ValueType {
    return knob.descriptor?.valueType ?: knob.explainer?.valueType ?: ValueType.INT
}
