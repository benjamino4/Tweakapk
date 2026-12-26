package dev.tuner.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.curve.BaselineCalibration
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurvePlayer
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.CurveSolver
import dev.tuner.app.core.curve.CurveSolverResult
import dev.tuner.app.core.curve.HookBridge
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.core.telemetry.ImpactTimeline
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.TelemetryCollector
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CurveUiState(
    val curve: CurveModel = CurveModel.fromPreset(CurvePreset.S_CURVE),
    val ghostCurve: CurveModel? = null,
    val selectedPointIndex: Int? = null,
    val showHandles: Boolean = true,
    val showTestPad: Boolean = false,
    val solverResult: CurveSolverResult? = null,
    val solving: Boolean = false,
    val applying: Boolean = false,
    val sampleCount: Int = 30,
    val durationMs: Long = 600L,
    val hookStatus: HookStatus = HookStatus.Unavailable(HookBridge.REASON_MISSING_MODULE),
    val liveHookActive: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val actualTrace: List<Pair<Float, Float>> = emptyList(),
)

class CurveViewModel(
    private val registry: RegistryRepository,
    private val shellRouter: ShellRouter,
    private val impactTimeline: ImpactTimeline,
    private val telemetryCollector: TelemetryCollector,
    private val curvePlayer: CurvePlayer,
    private val hookBridge: HookBridge,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CurveUiState())
    val uiState: StateFlow<CurveUiState> = _uiState.asStateFlow()

    val isPlaying: StateFlow<Boolean> = curvePlayer.isPlaying
    val playProgress: StateFlow<Float> = curvePlayer.progress
    val playPath: StateFlow<List<Pair<Float, Float>>> = curvePlayer.recordedPath

    init {
        refreshHookStatus()
        viewModelScope.launch {
            telemetryCollector.revision.collect {
                val trace = extractNormalizedVelocityTrace()
                if (trace.isNotEmpty()) {
                    _uiState.update { it.copy(actualTrace = trace) }
                }
            }
        }
    }

    fun selectPreset(preset: CurvePreset) {
        val current = _uiState.value.curve
        val next = CurveModel.fromPreset(preset)
        _uiState.update {
            it.copy(
                ghostCurve = current,
                curve = next,
                selectedPointIndex = null,
                sampleCount = next.toSampleCount(),
                statusMessage = "PRESET: ${preset.name}",
                errorMessage = null,
            )
        }
    }

    fun snapshotGhost() {
        _uiState.update { it.copy(ghostCurve = it.curve, statusMessage = "GHOST_CAPTURED") }
    }

    fun clearGhost() {
        _uiState.update { it.copy(ghostCurve = null) }
    }

    fun updateTension(value: Float) {
        _uiState.update { it.copy(curve = it.curve.copy(tension = value.coerceIn(0f, 1f))) }
    }

    fun updateGamma(value: Float) {
        _uiState.update { it.copy(curve = it.curve.copy(gamma = value.coerceIn(0.25f, 3.0f))) }
    }

    fun toggleHandles() {
        _uiState.update { it.copy(showHandles = !it.showHandles) }
    }

    fun toggleTestPad() {
        _uiState.update { it.copy(showTestPad = !it.showTestPad) }
    }

    fun selectPoint(index: Int?) {
        _uiState.update { it.copy(selectedPointIndex = index) }
    }

    fun movePoint(index: Int, x: Float, y: Float) {
        _uiState.update { st ->
            val sorted = st.curve.points.sortedBy { it.x }
            if (index !in sorted.indices) return@update st
            val updated = sorted[index].copy(x = x, y = y)
            st.copy(
                curve = st.curve.withUpdatedPoint(index, updated),
                selectedPointIndex = index,
            )
        }
    }

    fun moveHandle(index: Int, isOut: Boolean, hx: Float, hy: Float) {
        _uiState.update { st ->
            st.copy(curve = st.curve.withUpdatedHandle(index, isOut, hx, hy))
        }
    }

    fun addPoint(x: Float, y: Float) {
        _uiState.update { st ->
            st.copy(curve = st.curve.addPoint(x, y), statusMessage = "POINT_ADDED")
        }
    }

    fun removeSelectedPoint() {
        _uiState.update { st ->
            val idx = st.selectedPointIndex ?: return@update st
            val next = st.curve.removePoint(idx)
            st.copy(curve = next, selectedPointIndex = null, statusMessage = "POINT_REMOVED")
        }
    }

    fun stepSampleCount(delta: Int) {
        _uiState.update { it.copy(sampleCount = (it.sampleCount + delta).coerceIn(8, 90)) }
    }

    fun stepDurationMs(delta: Long) {
        _uiState.update { it.copy(durationMs = (it.durationMs + delta).coerceIn(150L, 4000L)) }
    }

    fun dismissMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun runSolver() {
        if (_uiState.value.solving) return
        _uiState.update { it.copy(solving = true, errorMessage = null, statusMessage = "SOLVING...") }
        viewModelScope.launch {
            val target = _uiState.value.curve
            val baseline = readBaselineCalibration()
            val result = withContext(Dispatchers.Default) {
                CurveSolver.solve(target = target, baseline = baseline)
            }
            _uiState.update {
                it.copy(
                    solving = false,
                    solverResult = result,
                    statusMessage = "SOLVED: FIDELITY ${result.fidelityScore}%",
                )
            }
        }
    }

    /**
     * Atomic multi-key apply for solver output with full rollback if any write fails.
     */
    fun applySolverResult() {
        val solverResult = _uiState.value.solverResult ?: return
        if (_uiState.value.applying) return
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update {
                it.copy(errorMessage = "EXPORT_MODE: connect Shizuku or Root to apply solved keys.")
            }
            return
        }

        _uiState.update { it.copy(applying = true, errorMessage = null, statusMessage = "APPLYING...") }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val combo = solverResult.bestCombo
                val psDesc = findOrBuildDescriptor(
                    id = CurveSolver.KEY_POINTER_SPEED,
                    ns = "settings.system",
                    key = "pointer_speed",
                    default = "0",
                )
                val slopDesc = findOrBuildDescriptor(
                    id = CurveSolver.KEY_TOUCH_SLOP,
                    ns = "settings.secure",
                    key = "touch_slop",
                    default = "8",
                )
                val prevPs = registry.read(psDesc) ?: psDesc.currentValue
                val prevSlop = registry.read(slopDesc) ?: slopDesc.currentValue
                val prevDensity = readWmDensity()

                val appliedSteps = mutableListOf<suspend () -> Unit>()

                // 1. pointer_speed
                val psWrite = registry.write(psDesc, combo.pointerSpeed.toString(), triggerAutoRevert = false)
                if (psWrite !is WriteResult.Success) {
                    val reason = writeFailureReason(psWrite)
                    return@withContext Result.failure<String>(IllegalStateException("pointer_speed: $reason"))
                }
                if (prevPs != null) {
                    appliedSteps += { registry.write(psDesc, prevPs, triggerAutoRevert = false) }
                }

                // 2. touch_slop
                val slopWrite = registry.write(slopDesc, combo.touchSlop.toString(), triggerAutoRevert = false)
                if (slopWrite !is WriteResult.Success) {
                    appliedSteps.asReversed().forEach { runCatching { it() } }
                    val reason = writeFailureReason(slopWrite)
                    return@withContext Result.failure<String>(IllegalStateException("touch_slop: $reason (rolled back)"))
                }
                if (prevSlop != null) {
                    appliedSteps += { registry.write(slopDesc, prevSlop, triggerAutoRevert = false) }
                }

                // 3. wm density
                val densityRes = shellRouter.activeBackend.exec("wm density ${combo.density}")
                if (!densityRes.isSuccess) {
                    appliedSteps.asReversed().forEach { runCatching { it() } }
                    val reason = densityRes.stderr.ifBlank { "exit ${densityRes.exitCode}" }
                    return@withContext Result.failure<String>(IllegalStateException("wm density: $reason (rolled back)"))
                }

                impactTimeline.record(
                    keyId = "curve.solver.apply",
                    before = "ps=${prevPs ?: "?"},slop=${prevSlop ?: "?"},dpi=${prevDensity ?: "?"}",
                    after = "ps=${combo.pointerSpeed},slop=${combo.touchSlop},dpi=${combo.density} (${solverResult.fidelityScore}%)",
                    source = ImpactSource.CURVE,
                )
                Result.success("APPLIED (${solverResult.fidelityScore}% fidelity)")
            }

            outcome.fold(
                onSuccess = { msg ->
                    _uiState.update { it.copy(applying = false, statusMessage = msg) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(applying = false, errorMessage = err.message ?: "APPLY_FAILED") }
                },
            )
        }
    }

    fun buildPlayConfig(): CurvePlayConfig = CurvePlayConfig(
        sampleCount = _uiState.value.sampleCount,
        totalDurationMs = _uiState.value.durationMs,
        startX = 160f,
        startY = 1100f,
        endX = 920f,
        endY = 1100f,
    )

    fun refreshHookStatus() {
        val status = hookBridge.probe()
        val hasRoot = shellRouter.currentTier.value == ShellTier.ROOT
        val effective = when {
            status is HookStatus.Available -> status
            !hasRoot -> HookStatus.Unavailable("${HookBridge.REASON_MISSING_MODULE} (ROOT required)")
            else -> status
        }
        _uiState.update { it.copy(hookStatus = effective) }
    }

    fun toggleLiveHook() {
        val st = _uiState.value
        if (!st.hookStatus.isAvailable) {
            _uiState.update { it.copy(errorMessage = (st.hookStatus as? HookStatus.Unavailable)?.reason ?: HookBridge.REASON_MISSING_MODULE) }
            return
        }
        val res = if (st.liveHookActive) hookBridge.clearCurve() else hookBridge.setCurve(st.curve)
        res.fold(
            onSuccess = { msg ->
                _uiState.update { it.copy(liveHookActive = !st.liveHookActive, statusMessage = msg, errorMessage = null) }
            },
            onFailure = { err ->
                _uiState.update { it.copy(errorMessage = err.message ?: "HOOK_ERROR") }
            },
        )
    }

    private suspend fun readBaselineCalibration(): BaselineCalibration {
        val keys = registry.keys.value
        val ps = keys.firstOrNull { it.id == CurveSolver.KEY_POINTER_SPEED }?.currentValue?.toIntOrNull() ?: 0
        val slop = keys.firstOrNull { it.id == CurveSolver.KEY_TOUCH_SLOP }?.currentValue?.toIntOrNull() ?: 8
        val dpi = readWmDensity() ?: 420
        return BaselineCalibration(pointerSpeed = ps, touchSlop = slop, density = dpi)
    }

    private suspend fun readWmDensity(): Int? {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) return null
        val res = shellRouter.activeBackend.exec("wm density")
        if (!res.isSuccess) return null
        val override = Regex("""Override density:\s*(\d+)""").find(res.stdout)?.groupValues?.get(1)?.toIntOrNull()
        val physical = Regex("""Physical density:\s*(\d+)""").find(res.stdout)?.groupValues?.get(1)?.toIntOrNull()
        return override ?: physical
    }

    private fun findOrBuildDescriptor(id: String, ns: String, key: String, default: String): KeyDescriptor {
        return registry.keys.value.firstOrNull { it.id == id } ?: KeyDescriptor(
            id = id,
            namespace = ns,
            key = key,
            valueType = ValueType.INT,
            currentValue = null,
            defaultValue = default,
            safeRange = null,
            tier = KeyTier.REAL,
            description = "Curve solver target key.",
            gameEffect = "Mapped by CurveSolver.",
            writable = true,
            unsupportedReason = null,
        )
    }

    private fun writeFailureReason(result: WriteResult): String = when (result) {
        is WriteResult.Failed -> result.reason
        is WriteResult.Blocked -> result.reason
        is WriteResult.ExportLogged -> "EXPORT_MODE"
        is WriteResult.Success -> "OK"
    }

    private fun extractNormalizedVelocityTrace(): List<Pair<Float, Float>> {
        val buf = telemetryCollector.buffers[TelemetrySourceIds.VELOCITY] ?: return emptyList()
        val samples = buf.snapshot().filterIsInstance<Sample.VelocitySample>().takeLast(40)
        if (samples.size < 2) return emptyList()
        val maxSpeed = (samples.maxOfOrNull { it.speed } ?: 1f).coerceAtLeast(1f)
        return samples.mapIndexed { idx, s ->
            (idx.toFloat() / samples.lastIndex) to (s.speed / maxSpeed).coerceIn(0f, 1f)
        }
    }
}
