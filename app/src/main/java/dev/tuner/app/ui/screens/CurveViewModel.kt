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
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.profile.AxisGainProfile
import dev.tuner.app.core.profile.ProfileRepository
import dev.tuner.app.core.registry.AutoRevertGuard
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
import kotlin.math.roundToInt

data class CurveUiState(
    val curve: CurveModel = CurveModel.fromPreset(CurvePreset.S_CURVE),
    val dragCurve: CurveModel = CurveModel.fromPreset(CurvePreset.EASE_OUT),
    val activeChannel: String = "SWIPE",
    val swipeXGain: Float = 1.0f,
    val swipeYGain: Float = 1.0f,
    val dragXGain: Float = 1.0f,
    val dragYGain: Float = 1.0f,
    val isBackendOnline: Boolean = false,
    val ghostCurve: CurveModel? = null,
    val selectedPointIndex: Int? = null,
    val showHandles: Boolean = true,
    val showTestPad: Boolean = false,
    val solverResult: CurveSolverResult? = null,
    val solving: Boolean = false,
    val applying: Boolean = false,
    val sampleCount: Int = 16,
    val durationMs: Long = 350L,
    val testingSwipe: Boolean = false,
    val testSwipeResult: String? = null,
    val testingFreeLook: Boolean = false,
    val freeLookResult: String? = null,
    val currentDpi: Int? = null,
    val dpiBusy: Boolean = false,
    val dpiStatusMessage: String? = null,
    val xyStatusMessage: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val actualTrace: List<Pair<Float, Float>> = emptyList(),
) {
    val activeXGain: Float
        get() = if (activeChannel == "DRAG") dragXGain else swipeXGain

    val activeYGain: Float
        get() = if (activeChannel == "DRAG") dragYGain else swipeYGain

    val activeYxRatio: Float
        get() = activeYGain / activeXGain.coerceAtLeast(0.01f)
}

class CurveViewModel(
    private val registry: RegistryRepository,
    private val shellRouter: ShellRouter,
    private val impactTimeline: ImpactTimeline,
    private val telemetryCollector: TelemetryCollector,
    private val curvePlayer: CurvePlayer,
    private val profileRepository: ProfileRepository? = null,
    private val shaperParamsProvider: (() -> ShaperParams)? = null,
    private val onShaperParamsChanged: ((ShaperParams) -> Unit)? = null,
    private val autoRevertGuard: AutoRevertGuard? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        run {
            val saved = profileRepository?.loadLatestAxisGains() ?: AxisGainProfile()
            CurveUiState(
                swipeXGain = saved.swipeXGain.coerceIn(0.10f, 1.50f),
                swipeYGain = saved.swipeYGain.coerceIn(0.10f, 1.50f),
                dragXGain = saved.dragXGain.coerceIn(0.10f, 1.50f),
                dragYGain = saved.dragYGain.coerceIn(0.10f, 1.50f),
                isBackendOnline = shellRouter.currentTier.value != ShellTier.EXPORT,
            )
        },
    )
    val uiState: StateFlow<CurveUiState> = _uiState.asStateFlow()

    val isPlaying: StateFlow<Boolean> = curvePlayer.isPlaying
    val playProgress: StateFlow<Float> = curvePlayer.progress
    val playPath: StateFlow<List<Pair<Float, Float>>> = curvePlayer.recordedPath

    init {
        syncShaperParams(_uiState.value)
        viewModelScope.launch {
            shellRouter.currentTier.collect { tier ->
                _uiState.update { it.copy(isBackendOnline = tier != ShellTier.EXPORT) }
            }
        }
        viewModelScope.launch {
            telemetryCollector.revision.collect {
                val trace = extractNormalizedVelocityTrace()
                if (trace.isNotEmpty()) {
                    _uiState.update { it.copy(actualTrace = trace) }
                }
            }
        }
    }

    fun selectChannel(channel: String) {
        _uiState.update {
            it.copy(
                activeChannel = if (channel == "DRAG") "DRAG" else "SWIPE",
                selectedPointIndex = null,
                xyStatusMessage = null,
            )
        }
    }

    private fun activeCurve(state: CurveUiState): CurveModel =
        if (state.activeChannel == "DRAG") state.dragCurve else state.curve

    private fun updateActiveCurve(state: CurveUiState, next: CurveModel): CurveUiState =
        if (state.activeChannel == "DRAG") state.copy(dragCurve = next) else state.copy(curve = next)

    fun selectPreset(preset: CurvePreset) {
        _uiState.update { st ->
            val current = activeCurve(st)
            val next = CurveModel.fromPreset(preset)
            updateActiveCurve(
                st.copy(
                    ghostCurve = current,
                    selectedPointIndex = null,
                    statusMessage = "PRESET: ${preset.label}",
                    errorMessage = null,
                ),
                next,
            )
        }
    }

    fun snapshotGhost() {
        _uiState.update { it.copy(ghostCurve = activeCurve(it), statusMessage = "SAVED PREVIOUS") }
    }

    fun clearGhost() {
        _uiState.update { it.copy(ghostCurve = null) }
    }

    fun updateResponseShape(value: Float) {
        _uiState.update { st ->
            updateActiveCurve(st, activeCurve(st).copy(gamma = value.coerceIn(0.25f, 3.0f)))
        }
    }

    fun updateSmoothness(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        val samples = 6 + (clamped * 18f).roundToInt()
        _uiState.update { st ->
            updateActiveCurve(
                st.copy(sampleCount = samples),
                activeCurve(st).copy(tension = clamped),
            ).also(::syncShaperParams)
        }
    }

    fun updateXGain(value: Float) {
        val clamped = ((value.coerceIn(0.10f, 1.50f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            val next = if (st.activeChannel == "DRAG") {
                st.copy(dragXGain = clamped, xyStatusMessage = null)
            } else {
                st.copy(swipeXGain = clamped, xyStatusMessage = null)
            }
            syncShaperParams(next)
            next
        }
    }

    fun updateYGain(value: Float) {
        val clamped = ((value.coerceIn(0.10f, 1.50f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            val next = if (st.activeChannel == "DRAG") {
                st.copy(dragYGain = clamped, xyStatusMessage = null)
            } else {
                st.copy(swipeYGain = clamped, xyStatusMessage = null)
            }
            syncShaperParams(next)
            next
        }
    }

    fun applyXyPreset(xGain: Float, yGain: Float, label: String) {
        val cx = xGain.coerceIn(0.10f, 1.50f)
        val cy = yGain.coerceIn(0.10f, 1.50f)
        _uiState.update { st ->
            val next = if (st.activeChannel == "DRAG") {
                st.copy(dragXGain = cx, dragYGain = cy, xyStatusMessage = "PRESET: $label")
            } else {
                st.copy(swipeXGain = cx, swipeYGain = cy, xyStatusMessage = "PRESET: $label")
            }
            syncShaperParams(next)
            persistAxisGains(next)
            next
        }
    }

    fun saveXyToProfile() {
        val st = _uiState.value
        val saved = persistAxisGains(st)
        _uiState.update {
            it.copy(
                xyStatusMessage = if (saved != null) {
                    "SAVED TO PROFILE (${saved.name})"
                } else {
                    "UPDATED IN SESSION"
                },
            )
        }
    }

    private fun persistAxisGains(st: CurveUiState) = profileRepository?.saveAxisGains(
        AxisGainProfile(
            swipeXGain = st.swipeXGain,
            swipeYGain = st.swipeYGain,
            dragXGain = st.dragXGain,
            dragYGain = st.dragYGain,
        ),
    )

    private fun syncShaperParams(st: CurveUiState) {
        val current = shaperParamsProvider?.invoke() ?: return
        onShaperParamsChanged?.invoke(
            current.copy(
                swipeCurve = st.curve,
                dragCurve = st.dragCurve,
                swipeXGain = st.swipeXGain,
                swipeYGain = st.swipeYGain,
                dragXGain = st.dragXGain,
                dragYGain = st.dragYGain,
                swipeSampleCount = st.sampleCount.coerceIn(6, 40),
                dragSampleCount = st.sampleCount.coerceIn(6, 40),
                smoothness = activeCurve(st).tension.coerceIn(0f, 1f),
            ),
        )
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
            val c = activeCurve(st)
            val sorted = c.points.sortedBy { it.x }
            if (index !in sorted.indices) return@update st
            val updated = sorted[index].copy(x = x, y = y)
            updateActiveCurve(st.copy(selectedPointIndex = index), c.withUpdatedPoint(index, updated))
        }
    }

    fun moveHandle(index: Int, isOut: Boolean, hx: Float, hy: Float) {
        _uiState.update { st ->
            val c = activeCurve(st)
            updateActiveCurve(st, c.withUpdatedHandle(index, isOut, hx, hy))
        }
    }

    fun addPoint(x: Float, y: Float) {
        _uiState.update { st ->
            val c = activeCurve(st)
            if (c.points.size >= 4) {
                st.copy(statusMessage = "MAX 4 POINTS")
            } else {
                updateActiveCurve(st.copy(statusMessage = "POINT ADDED"), c.addPoint(x, y))
            }
        }
    }

    fun removeSelectedPoint() {
        _uiState.update { st ->
            val idx = st.selectedPointIndex ?: return@update st
            val c = activeCurve(st)
            updateActiveCurve(st.copy(selectedPointIndex = null, statusMessage = "POINT REMOVED"), c.removePoint(idx))
        }
    }

    fun stepSampleCount(delta: Int) {
        _uiState.update { it.copy(sampleCount = (it.sampleCount + delta).coerceIn(6, 40)) }
    }

    fun stepDurationMs(delta: Long) {
        _uiState.update { it.copy(durationMs = (it.durationMs + delta).coerceIn(150L, 2000L)) }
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
                it.copy(errorMessage = "BACKEND OFFLINE — start Shizuku")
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

                val psWrite = registry.write(psDesc, combo.pointerSpeed.toString(), triggerAutoRevert = false)
                if (psWrite !is WriteResult.Success) {
                    val reason = writeFailureReason(psWrite)
                    return@withContext Result.failure<String>(IllegalStateException("pointer_speed: $reason"))
                }
                if (prevPs != null) {
                    appliedSteps += { registry.write(psDesc, prevPs, triggerAutoRevert = false) }
                }

                val slopWrite = registry.write(slopDesc, combo.touchSlop.toString(), triggerAutoRevert = false)
                if (slopWrite !is WriteResult.Success) {
                    appliedSteps.asReversed().forEach { runCatching { it() } }
                    val reason = writeFailureReason(slopWrite)
                    return@withContext Result.failure<String>(IllegalStateException("touch_slop: $reason (rolled back)"))
                }
                if (prevSlop != null) {
                    appliedSteps += { registry.write(slopDesc, prevSlop, triggerAutoRevert = false) }
                }

                val densityRes = shellRouter.exec("wm density ${combo.density}", 4_000L)
                if (!densityRes.isSuccess) {
                    appliedSteps.asReversed().forEach { runCatching { it() } }
                    val reason = densityRes.stderr.ifBlank { "exit ${densityRes.exitCode}" }
                    return@withContext Result.failure<String>(IllegalStateException("wm density: $reason (rolled back)"))
                }
                val dpiDesc = KeyDescriptor(
                    id = "wm.density",
                    namespace = "wm",
                    key = "density",
                    valueType = ValueType.INT,
                    currentValue = combo.density.toString(),
                    defaultValue = "320",
                    safeRange = 180f..640f,
                    writable = true,
                    tier = KeyTier.REAL,
                    description = "Display density (DPI)",
                    gameEffect = "Scales touch micro-aim precision.",
                    unsupportedReason = null,
                )
                autoRevertGuard?.arm(
                    descriptor = dpiDesc,
                    previousValue = prevDensity?.toString() ?: "reset",
                    writtenValue = combo.density.toString(),
                    timeoutSeconds = 15,
                )

                impactTimeline.record(
                    keyId = "curve.solver.apply",
                    before = "ps=${prevPs ?: "?"},slop=${prevSlop ?: "?"},dpi=${prevDensity ?: "?"}",
                    after = "ps=${combo.pointerSpeed},slop=${combo.touchSlop},dpi=${combo.density} (${solverResult.fidelityScore}%)",
                    source = ImpactSource.CURVE,
                )
                Result.success("APPLIED (${solverResult.fidelityScore}% fidelity · 15s DPI guard)")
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

    fun buildPlayConfig(): CurvePlayConfig {
        val st = _uiState.value
        return CurvePlayConfig(
            sampleCount = st.sampleCount,
            totalDurationMs = st.durationMs,
            startX = 360f,
            startY = 1000f,
            endX = 620f,
            endY = 740f,
            xGain = st.activeXGain,
            yGain = st.activeYGain,
        )
    }

    fun testSwipe() {
        if (_uiState.value.testingSwipe) return
        val state = _uiState.value
        val xGain = state.activeXGain
        val yGain = state.activeYGain
        val xStr = "%.2f".format(xGain)
        val yStr = "%.2f".format(yGain)
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update {
                it.copy(
                    testSwipeResult = "Events sent: 0 | X gain $xStr | Y gain $yStr | Shell: FAILED",
                )
            }
            return
        }
        val commands = curvePlayer.buildCommands(activeCurve(state), buildPlayConfig())
        _uiState.update { it.copy(testingSwipe = true, testSwipeResult = "Sending swipe...") }
        viewModelScope.launch {
            var sent = 0
            var allOk = true
            try {
                withContext(Dispatchers.IO) {
                    commands.forEach { cmd ->
                        val res = shellRouter.exec(cmd.toShellCommand(), 2_000L)
                        if (res.isSuccess) sent++ else allOk = false
                    }
                }
            } finally {
                val status = if (allOk && sent > 0) "OK" else "FAILED"
                _uiState.update {
                    it.copy(
                        testingSwipe = false,
                        testSwipeResult = "Events sent: $sent | X gain $xStr | Y gain $yStr | Shell: $status",
                    )
                }
            }
        }
    }

    /**
     * Sends a scripted horizontal-only Free Look swipe (no vertical recoil / no fire tap).
     */
    fun freeLookTest() {
        if (_uiState.value.testingFreeLook) return
        val xGain = _uiState.value.activeXGain
        val xStr = "%.2f".format(xGain)
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update {
                it.copy(freeLookResult = "Free Look: 0 events | X gain $xStr | Shell: FAILED")
            }
            return
        }
        val config = CurvePlayConfig(
            sampleCount = _uiState.value.sampleCount,
            totalDurationMs = 280L,
            startX = 320f,
            startY = 900f,
            endX = 760f,
            endY = 900f,
            xGain = xGain,
            yGain = 1.0f,
        )
        val commands = curvePlayer.buildCommands(activeCurve(_uiState.value), config)
        _uiState.update { it.copy(testingFreeLook = true, freeLookResult = "Sending free look...") }
        viewModelScope.launch {
            var sent = 0
            var allOk = true
            try {
                withContext(Dispatchers.IO) {
                    commands.forEach { cmd ->
                        val res = shellRouter.exec(cmd.toShellCommand(), 2_000L)
                        if (res.isSuccess) sent++ else allOk = false
                    }
                }
            } finally {
                val status = if (allOk && sent > 0) "OK" else "FAILED"
                _uiState.update {
                    it.copy(
                        testingFreeLook = false,
                        freeLookResult = "Free Look: $sent events | X gain $xStr | Shell: $status",
                    )
                }
            }
        }
    }

    /**
     * Applies a DPI preset via `wm density <dpi>` and arms a 15-second auto-revert safety guard.
     */
    fun applyDpiPreset(targetDpi: Int) {
        val clamped = targetDpi.coerceIn(180, 640)
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update { it.copy(dpiStatusMessage = "BACKEND OFFLINE — start Shizuku") }
            return
        }
        if (_uiState.value.dpiBusy) return
        _uiState.update { it.copy(dpiBusy = true, dpiStatusMessage = "Applying DPI $clamped...") }
        viewModelScope.launch {
            try {
                val (msg, liveAfter) = withContext(Dispatchers.IO) {
                    val beforeDpi = readWmDensity()
                    val beforeLabel = beforeDpi?.toString() ?: "stock"
                    val writeRes = shellRouter.exec("wm density $clamped", 4_000L)
                    if (!writeRes.isSuccess) {
                        val err = writeRes.stderr.ifBlank { "exit ${writeRes.exitCode}" }.take(60)
                        return@withContext "FAILED: $err" to beforeDpi
                    }
                    val afterDpi = readWmDensity() ?: clamped
                    val dpiDesc = KeyDescriptor(
                        id = "wm.density",
                        namespace = "wm",
                        key = "density",
                        valueType = ValueType.INT,
                        currentValue = afterDpi.toString(),
                        defaultValue = "320",
                        safeRange = 180f..640f,
                        writable = true,
                        tier = KeyTier.REAL,
                        description = "Display density (DPI)",
                        gameEffect = "Scales touch micro-aim precision.",
                        unsupportedReason = null,
                    )
                    autoRevertGuard?.arm(
                        descriptor = dpiDesc,
                        previousValue = if (beforeLabel == "stock") "reset" else beforeLabel,
                        writtenValue = clamped.toString(),
                        timeoutSeconds = 15,
                    )
                    "OK ($beforeLabel→$afterDpi) · 15s auto-revert" to afterDpi
                }
                _uiState.update {
                    it.copy(
                        dpiBusy = false,
                        currentDpi = liveAfter,
                        dpiStatusMessage = msg,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        dpiBusy = false,
                        dpiStatusMessage = "FAILED: ${e.message ?: "error"}",
                    )
                }
            }
        }
    }

    fun resetDpi() {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update { it.copy(dpiStatusMessage = "BACKEND OFFLINE — start Shizuku") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(dpiBusy = true) }
            val msg = withContext(Dispatchers.IO) {
                val res = shellRouter.exec("wm density reset", 4_000L)
                if (res.isSuccess) "OK (reset to physical)" else "FAILED: ${res.stderr.take(50)}"
            }
            val live = withContext(Dispatchers.IO) { readWmDensity() }
            _uiState.update { it.copy(dpiBusy = false, currentDpi = live, dpiStatusMessage = msg) }
        }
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
        is WriteResult.ExportLogged -> "SHIZUKU_OFFLINE"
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
