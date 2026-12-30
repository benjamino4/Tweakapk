package dev.tuner.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePhase
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurvePlayer
import dev.tuner.app.core.curve.CurvePoint
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.CurveRepository
import dev.tuner.app.core.curve.DragPhysics
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.GraphTuneBundle
import dev.tuner.app.core.curve.GraphTuneState
import dev.tuner.app.core.curve.GraphTuneStore
import dev.tuner.app.core.curve.IosNormalDpiPreset
import dev.tuner.app.core.curve.MotionEventType
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.profile.AxisGainProfile
import dev.tuner.app.core.profile.ProfileRepository
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.AutoRevertGuard
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.core.telemetry.ImpactTimeline
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.TelemetryCollector
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.core.registry.RegistryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class CurveQuickPreset(val label: String, val subtitle: String) {
    LINEAR("Linear", "1:1 steady"),
    EASE_OUT("Ease-Out", "fast start"),
    S_CURVE("S-Curve", "balanced"),
    RECOIL_HEAVY("Recoil-Heavy", "strong pull"),
}

data class CurveUiState(
    val swipeState: GraphTuneState = GraphTuneState.defaultFor(GestureClass.SWIPE),
    val dragState: GraphTuneState = GraphTuneState.defaultFor(GestureClass.DRAG),
    val activeChannel: String = "SWIPE",
    val activePresetTag: CurveQuickPreset? = CurveQuickPreset.S_CURVE,
    val activeIosPreset: IosNormalDpiPreset? = null,
    val previousSwipePoints: List<CurvePoint>? = null,
    val previousDragPoints: List<CurvePoint>? = null,
    val abShowPrevious: Boolean = false,
    val isBackendOnline: Boolean = false,
    val selectedPointIndex: Int? = null,
    val selectedXPointIndex: Int? = null,
    val selectedYPointIndex: Int? = null,
    val showHandles: Boolean = true,
    val showTestPad: Boolean = false,
    val durationMs: Long = 350L,
    val testingSwipe: Boolean = false,
    val testSwipeResult: String? = null,
    val testingFreeLook: Boolean = false,
    val freeLookResult: String? = null,
    val currentDpi: Int? = null,
    val dpiBusy: Boolean = false,
    val dpiStatusMessage: String? = null,
    val registerStatusMessage: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val actualTrace: List<Pair<Float, Float>> = emptyList(),
    val swipePhysics: DragPhysics = DragPhysics(distancePx = 320f, durationMs = 120L, samples = 24),
    val dragPhysics: DragPhysics = DragPhysics(distancePx = 240f, durationMs = 220L, samples = 30),
) {
    val activeGesture: GestureClass
        get() = if (activeChannel == "DRAG") GestureClass.DRAG else GestureClass.SWIPE

    val activeState: GraphTuneState
        get() = if (activeChannel == "DRAG") dragState else swipeState

    val activePhysics: DragPhysics
        get() = if (activeChannel == "DRAG") dragPhysics else swipePhysics

    val activeCurve: CurveModel
        get() = activeState.toCurveModel()

    val secondaryCurve: CurveModel
        get() = if (activeChannel == "DRAG") swipeState.toCurveModel() else dragState.toCurveModel()

    val activePreviousPoints: List<CurvePoint>?
        get() = if (activeChannel == "DRAG") previousDragPoints else previousSwipePoints

    val isActiveRegistered: Boolean
        get() = activeState.registered

    val activeXGain: Float get() = activeState.xGain
    val activeYGain: Float get() = activeState.yGain
    val activeYxRatio: Float get() = activeState.yxRatio
    val sampleCount: Int get() = activeState.sampleCount()

    val activeBadgeText: String
        get() = if (activeState.registered) {
            "REGISTERED"
        } else {
            "CUSTOM (unregistered)"
        }
}

class CurveViewModel(
    private val registry: RegistryRepository,
    private val shellRouter: ShellRouter,
    private val impactTimeline: ImpactTimeline,
    private val telemetryCollector: TelemetryCollector,
    private val curvePlayer: CurvePlayer,
    private val profileRepository: ProfileRepository? = null,
    private val graphTuneStore: GraphTuneStore? = null,
    private val auditLogRepository: AuditLogRepository? = null,
    private val shaperParamsProvider: (() -> ShaperParams)? = null,
    private val onShaperParamsChanged: ((ShaperParams) -> Unit)? = null,
    private val autoRevertGuard: AutoRevertGuard? = null,
    private val onTerminalLog: ((command: String, output: String) -> Unit)? = null,
    private val curveRepository: CurveRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<CurveUiState> = _uiState.asStateFlow()

    val isPlaying: StateFlow<Boolean> = curvePlayer.isPlaying
    val playProgress: StateFlow<Float> = curvePlayer.progress
    val playPath: StateFlow<List<Pair<Float, Float>>> = curvePlayer.recordedPath

    private fun buildInitialState(): CurveUiState {
        val saved = profileRepository?.loadLatestAxisGains() ?: AxisGainProfile()
        val swipeInit = saved.swipeTuneState ?: GraphTuneState(
            gesture = GestureClass.SWIPE,
            points = saved.swipeCurve?.points ?: CurveModel.defaultPointsFor(CurvePreset.S_CURVE),
            xGain = saved.swipeXGain.coerceIn(0.05f, 50.00f),
            yGain = saved.swipeYGain.coerceIn(0.05f, 50.00f),
            smoothness = saved.swipeSmoothness.coerceIn(0f, 1f),
            registered = saved.swipeCurve != null,
        )
        val dragInit = saved.dragTuneState ?: GraphTuneState(
            gesture = GestureClass.DRAG,
            points = saved.dragCurve?.points ?: CurveModel.defaultPointsFor(CurvePreset.EASE_OUT),
            xGain = saved.dragXGain.coerceIn(0.05f, 50.00f),
            yGain = saved.dragYGain.coerceIn(0.05f, 50.00f),
            smoothness = saved.dragSmoothness.coerceIn(0f, 1f),
            registered = saved.dragCurve != null,
        )
        return CurveUiState(
            swipeState = swipeInit,
            dragState = dragInit,
            activePresetTag = if (swipeInit.registered) null else CurveQuickPreset.S_CURVE,
            previousSwipePoints = saved.previousSwipePoints,
            previousDragPoints = saved.previousDragPoints,
            registerStatusMessage = if (swipeInit.registered) swipeInit.formatRegisteredStatus() else null,
            isBackendOnline = shellRouter.currentTier.value != ShellTier.EXPORT,
            swipePhysics = curveRepository?.physicsFor(GestureClass.SWIPE) ?: DragPhysics(distancePx = 320f, durationMs = 120L, samples = 24),
            dragPhysics = curveRepository?.physicsFor(GestureClass.DRAG) ?: DragPhysics(distancePx = 240f, durationMs = 220L, samples = 30),
        )
    }

    init {
        syncShaperParams(_uiState.value)
        // Hydrate from DataStore if saved states exist across restarts.
        graphTuneStore?.let { store ->
            viewModelScope.launch {
                val bundle = runCatching { store.load() }.getOrNull() ?: return@launch
                if (bundle.swipeState != null || bundle.dragState != null) {
                    _uiState.update { st ->
                        val nextSwipe = bundle.swipeState ?: st.swipeState
                        val nextDrag = bundle.dragState ?: st.dragState
                        val updated = st.copy(
                            swipeState = nextSwipe,
                            dragState = nextDrag,
                            previousSwipePoints = bundle.previousSwipePoints ?: st.previousSwipePoints,
                            previousDragPoints = bundle.previousDragPoints ?: st.previousDragPoints,
                            activePresetTag = if (nextSwipe.registered) null else st.activePresetTag,
                            registerStatusMessage = if (st.activeGesture == GestureClass.DRAG) {
                                if (nextDrag.registered) nextDrag.formatRegisteredStatus() else st.registerStatusMessage
                            } else {
                                if (nextSwipe.registered) nextSwipe.formatRegisteredStatus() else st.registerStatusMessage
                            },
                        )
                        syncShaperParams(updated)
                        updated
                    }
                }
            }
        }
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
        _uiState.update { st ->
            val targetCh = if (channel == "DRAG") "DRAG" else "SWIPE"
            val nextState = if (targetCh == "DRAG") st.dragState else st.swipeState
            st.copy(
                activeChannel = targetCh,
                selectedPointIndex = null,
                selectedXPointIndex = null,
                selectedYPointIndex = null,
                abShowPrevious = false,
                registerStatusMessage = if (nextState.registered) nextState.formatRegisteredStatus() else null,
            )
        }
    }

    fun updateDragPhysics(value: DragPhysics) {
        val clamped = value.clamped()
        _uiState.update { st ->
            if (st.activeGesture == GestureClass.DRAG) {
                st.copy(dragPhysics = clamped)
            } else {
                st.copy(swipePhysics = clamped)
            }
        }
        curveRepository?.savePhysics(_uiState.value.activeGesture, clamped)
    }

    fun resetDragPhysics() {
        val gesture = _uiState.value.activeGesture
        val defaults = if (gesture == GestureClass.DRAG) {
            DragPhysics(distancePx = 240f, durationMs = 220L, samples = 30)
        } else {
            DragPhysics(distancePx = 320f, durationMs = 120L, samples = 24)
        }
        updateDragPhysics(defaults)
    }

    private fun updateActiveState(
        st: CurveUiState,
        transform: (GraphTuneState) -> GraphTuneState,
    ): CurveUiState {
        val next = if (st.activeChannel == "DRAG") {
            st.copy(dragState = transform(st.dragState))
        } else {
            st.copy(swipeState = transform(st.swipeState))
        }
        syncShaperParams(next)
        return next
    }

    fun selectQuickPreset(preset: CurveQuickPreset) {
        val (pts, smooth) = when (preset) {
            CurveQuickPreset.LINEAR -> CurveModel.defaultPointsFor(CurvePreset.LINEAR) to 0.0f
            CurveQuickPreset.EASE_OUT -> CurveModel.defaultPointsFor(CurvePreset.EASE_OUT) to 0.85f
            CurveQuickPreset.S_CURVE -> CurveModel.defaultPointsFor(CurvePreset.S_CURVE) to 0.85f
            CurveQuickPreset.RECOIL_HEAVY -> CurveModel.recoilHeavyPoints() to 0.80f
        }
        _uiState.update { st ->
            updateActiveState(
                st.copy(
                    activePresetTag = preset,
                    activeIosPreset = null,
                    selectedPointIndex = null,
                    abShowPrevious = false,
                    registerStatusMessage = null,
                    statusMessage = "${preset.label} loaded · CUSTOM (unregistered)",
                    errorMessage = null,
                ),
            ) { s ->
                s.copy(
                    points = pts,
                    smoothness = smooth,
                    xPoints = if (s.splitXY) pts else s.xPoints,
                    yPoints = if (s.splitXY) pts else s.yPoints,
                    registered = false,
                )
            }
        }
    }

    /**
     * Applies an iOS Normal DPI preset strictly in normalized curve/physics coordinates.
     * Does NOT invoke `wm density` or alter Android display DPI in any way.
     */
    fun applyIosPreset(preset: IosNormalDpiPreset) {
        val targetGesture = preset.targetGesture
        val targetChannel = if (targetGesture == GestureClass.DRAG) "DRAG" else "SWIPE"
        val tuneState = preset.buildTuneState()
        val physics = preset.buildDragPhysics()
        _uiState.update { st ->
            val updated = st.copy(
                activeChannel = targetChannel,
                activePresetTag = null,
                activeIosPreset = preset,
                selectedPointIndex = null,
                selectedXPointIndex = null,
                selectedYPointIndex = null,
                abShowPrevious = false,
                swipeState = if (targetGesture == GestureClass.SWIPE) tuneState else st.swipeState,
                dragState = if (targetGesture == GestureClass.DRAG) tuneState else st.dragState,
                swipePhysics = if (targetGesture == GestureClass.SWIPE) physics else st.swipePhysics,
                dragPhysics = if (targetGesture == GestureClass.DRAG) physics else st.dragPhysics,
                registerStatusMessage = null,
                statusMessage = "${preset.displayName} loaded · DPI unchanged (device default) · Tap REGISTER CURVE or TEST ${targetGesture.label}",
                errorMessage = null,
            )
            syncShaperParams(updated)
            updated
        }
        curveRepository?.savePhysics(targetGesture, physics)
        val cmdSummary = "ios preset ${preset.displayName.lowercase().replace(' ', '_')} x${"%.2f".format(tuneState.xGain)} y${"%.2f".format(tuneState.yGain)} ${physics.samples}evt dpi=default"
        onTerminalLog?.invoke(cmdSummary, "OK (NO DPI CHANGE)")
    }

    /**
     * Maps the beginner-friendly iOS Sensi Scale (0..100) directly onto the active gesture curve
     * without modifying Android display DPI.
     */
    fun applyIosSensiScale(scale: Int) {
        val m = dev.tuner.app.core.curve.IosSensiScaleMapper.map(scale)
        _uiState.update { st ->
            updateActiveState(
                st.copy(
                    activeIosPreset = null,
                    registerStatusMessage = null,
                    statusMessage = "Scale ${m.scale}: X ${"%.2f".format(m.xGain)} · Y ${"%.2f".format(m.yGain)} · ${m.samples} samples (DPI default)",
                ),
            ) { s ->
                s.copy(
                    xGain = m.xGain,
                    yGain = m.yGain,
                    smoothness = m.smoothness,
                    deadzone = 0f..m.deadzoneEnd,
                    limit = m.maxPull,
                    registered = false,
                )
            }
        }
    }

    fun toggleHandles() {
        _uiState.update { it.copy(showHandles = !it.showHandles) }
    }

    fun toggleAB() {
        _uiState.update { st ->
            if (st.activePreviousPoints.isNullOrEmpty()) {
                st.copy(statusMessage = "No previous registered curve yet — register once to compare A/B.")
            } else {
                st.copy(abShowPrevious = !st.abShowPrevious)
            }
        }
    }

    fun toggleSplitXY() {
        _uiState.update { st ->
            updateActiveState(
                st.copy(selectedXPointIndex = null, selectedYPointIndex = null, registerStatusMessage = null),
            ) { s ->
                if (!s.splitXY) {
                    s.copy(
                        splitXY = true,
                        xPoints = s.xPoints ?: s.points,
                        yPoints = s.yPoints ?: s.points,
                        xLimit = s.xLimit ?: s.limit,
                        yLimit = s.yLimit ?: s.limit,
                        xDeadzone = s.xDeadzone ?: s.deadzone,
                        yDeadzone = s.yDeadzone ?: s.deadzone,
                        registered = false,
                    )
                } else {
                    s.copy(splitXY = false, registered = false)
                }
            }
        }
    }

    fun selectPoint(index: Int?, axis: String? = null) {
        _uiState.update {
            when (axis) {
                "X" -> it.copy(selectedXPointIndex = index)
                "Y" -> it.copy(selectedYPointIndex = index)
                else -> it.copy(selectedPointIndex = index)
            }
        }
    }

    fun movePoint(index: Int, x: Float, y: Float, axis: String? = null) {
        _uiState.update { st ->
            val currentPts = when (axis) {
                "X" -> st.activeState.effectiveXPoints()
                "Y" -> st.activeState.effectiveYPoints()
                else -> st.activeState.points
            }
            val model = CurveModel.fromPoints(currentPts, st.activeState.smoothness)
            val sorted = currentPts.sortedBy { it.x }
            if (index !in sorted.indices) return@update st
            val updatedPts = model.withUpdatedPoint(index, sorted[index].copy(x = x, y = y)).points
            updateActiveState(
                st.copy(
                    activePresetTag = null,
                    registerStatusMessage = null,
                    selectedPointIndex = if (axis == null) index else st.selectedPointIndex,
                    selectedXPointIndex = if (axis == "X") index else st.selectedXPointIndex,
                    selectedYPointIndex = if (axis == "Y") index else st.selectedYPointIndex,
                ),
            ) { s ->
                when (axis) {
                    "X" -> s.copy(xPoints = updatedPts, registered = false)
                    "Y" -> s.copy(yPoints = updatedPts, registered = false)
                    else -> s.copy(points = updatedPts, registered = false)
                }
            }
        }
    }

    fun moveHandle(index: Int, isOut: Boolean, hx: Float, hy: Float, axis: String? = null) {
        _uiState.update { st ->
            val currentPts = when (axis) {
                "X" -> st.activeState.effectiveXPoints()
                "Y" -> st.activeState.effectiveYPoints()
                else -> st.activeState.points
            }
            val updatedPts = CurveModel.fromPoints(currentPts, st.activeState.smoothness)
                .withUpdatedHandle(index, isOut, hx, hy)
                .points
            updateActiveState(st.copy(activePresetTag = null, registerStatusMessage = null)) { s ->
                when (axis) {
                    "X" -> s.copy(xPoints = updatedPts, registered = false)
                    "Y" -> s.copy(yPoints = updatedPts, registered = false)
                    else -> s.copy(points = updatedPts, registered = false)
                }
            }
        }
    }

    fun addPoint(x: Float, y: Float, axis: String? = null) {
        _uiState.update { st ->
            val currentPts = when (axis) {
                "X" -> st.activeState.effectiveXPoints()
                "Y" -> st.activeState.effectiveYPoints()
                else -> st.activeState.points
            }
            if (currentPts.size >= CurveModel.MAX_POINTS) {
                return@update st.copy(statusMessage = "MAX 6 POINTS")
            }
            val updatedPts = CurveModel.fromPoints(currentPts, st.activeState.smoothness).addPoint(x, y).points
            if (updatedPts.size == currentPts.size) return@update st
            updateActiveState(
                st.copy(
                    activePresetTag = null,
                    registerStatusMessage = null,
                    statusMessage = "POINT ADDED · CUSTOM (unregistered)",
                ),
            ) { s ->
                when (axis) {
                    "X" -> s.copy(xPoints = updatedPts, registered = false)
                    "Y" -> s.copy(yPoints = updatedPts, registered = false)
                    else -> s.copy(points = updatedPts, registered = false)
                }
            }
        }
    }

    fun removePointAt(index: Int, axis: String? = null) {
        _uiState.update { st ->
            val currentPts = when (axis) {
                "X" -> st.activeState.effectiveXPoints()
                "Y" -> st.activeState.effectiveYPoints()
                else -> st.activeState.points
            }
            val updatedPts = CurveModel.fromPoints(currentPts, st.activeState.smoothness).removePoint(index).points
            if (updatedPts.size == currentPts.size) return@update st
            updateActiveState(
                st.copy(
                    activePresetTag = null,
                    registerStatusMessage = null,
                    selectedPointIndex = if (axis == null) null else st.selectedPointIndex,
                    selectedXPointIndex = if (axis == "X") null else st.selectedXPointIndex,
                    selectedYPointIndex = if (axis == "Y") null else st.selectedYPointIndex,
                    statusMessage = "POINT REMOVED · CUSTOM (unregistered)",
                ),
            ) { s ->
                when (axis) {
                    "X" -> s.copy(xPoints = updatedPts, registered = false)
                    "Y" -> s.copy(yPoints = updatedPts, registered = false)
                    else -> s.copy(points = updatedPts, registered = false)
                }
            }
        }
    }

    fun removeSelectedPoint() {
        val idx = _uiState.value.selectedPointIndex ?: return
        removePointAt(idx)
    }

    fun updatePhaseStart(value: Float) {
        val v = ((value.coerceIn(0.50f, 2.00f) * 20f).roundToInt()) / 20f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(phases = s.phases.copy(start = v), registered = false)
            }
        }
    }

    fun updatePhaseMid(value: Float) {
        val v = ((value.coerceIn(0.50f, 2.00f) * 20f).roundToInt()) / 20f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(phases = s.phases.copy(mid = v), registered = false)
            }
        }
    }

    fun updatePhaseEnd(value: Float) {
        val v = ((value.coerceIn(0.50f, 2.00f) * 20f).roundToInt()) / 20f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(phases = s.phases.copy(end = v), registered = false)
            }
        }
    }

    fun updateXGain(value: Float) {
        val clamped = ((value.coerceIn(0.05f, 50.00f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(xGain = clamped, registered = false)
            }
        }
    }

    fun updateYGain(value: Float) {
        val clamped = ((value.coerceIn(0.05f, 50.00f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(yGain = clamped, registered = false)
            }
        }
    }

    fun updateSmoothness(value: Float) {
        val clamped = ((value.coerceIn(0f, 1f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                s.copy(smoothness = clamped, registered = false)
            }
        }
    }

    fun updateDeadzoneEnd(value: Float, axis: String? = null) {
        val clamped = ((value.coerceIn(0f, 0.50f) * 100f).roundToInt()) / 100f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                when (axis) {
                    "X" -> s.copy(xDeadzone = 0f..clamped, registered = false)
                    "Y" -> s.copy(yDeadzone = 0f..clamped, registered = false)
                    else -> s.copy(deadzone = 0f..clamped, registered = false)
                }
            }
        }
    }

    fun updateLimit(value: Float, axis: String? = null) {
        val clamped = ((value.coerceIn(0.10f, 10.00f) * 20f).roundToInt()) / 20f
        _uiState.update { st ->
            updateActiveState(st.copy(registerStatusMessage = null)) { s ->
                when (axis) {
                    "X" -> s.copy(xLimit = clamped, registered = false)
                    "Y" -> s.copy(yLimit = clamped, registered = false)
                    else -> s.copy(limit = clamped, registered = false)
                }
            }
        }
    }

    fun applyRawValues(
        xGain: Float,
        yGain: Float,
        limit: Float,
        deadzonePct: Float,
        samples: Int,
        stepDelayMs: Int,
    ) {
        val cx = ((xGain.coerceIn(0.05f, 50.00f) * 100f).roundToInt()) / 100f
        val cy = ((yGain.coerceIn(0.05f, 50.00f) * 100f).roundToInt()) / 100f
        val clim = ((limit.coerceIn(0.10f, 10.00f) * 100f).roundToInt()) / 100f
        val cdz = ((deadzonePct.coerceIn(0f, 50f) / 100f) * 100f).roundToInt() / 100f
        val smoothFromSamples = ((samples.coerceIn(6, 48) - 6) / 42f).coerceIn(0f, 1f)
        val cd = stepDelayMs.coerceIn(1, 100)
        _uiState.update { st ->
            updateActiveState(
                st.copy(
                    statusMessage = "RAW applied: X ${"%.2f".format(cx)} · Y ${"%.2f".format(cy)} · Max ${"%.2f".format(clim)}x · $samples evt · ${cd}ms",
                    registerStatusMessage = null,
                ),
            ) { s ->
                s.copy(
                    xGain = cx,
                    yGain = cy,
                    limit = clim,
                    deadzone = 0f..cdz,
                    smoothness = smoothFromSamples,
                    stepDelayMs = cd,
                    registered = false,
                )
            }
        }
    }

    fun applyXyPreset(xGain: Float, yGain: Float, label: String) {
        val cx = xGain.coerceIn(0.05f, 50.00f)
        val cy = yGain.coerceIn(0.05f, 50.00f)
        _uiState.update { st ->
            updateActiveState(st.copy(statusMessage = "X/Y preset: $label (tap REGISTER CURVE)", registerStatusMessage = null)) { s ->
                s.copy(xGain = cx, yGain = cy, registered = false)
            }
        }
    }

    /**
     * Persists active GraphTuneState (including splitXY, phases, deadzone, limit) to active
     * profile JSON and DataStore, rotates A/B ghost points, appends audit + terminal log entries.
     */
    fun registerCurve() {
        val st = _uiState.value
        val ch = st.activeGesture
        val current = st.activeState
        val prevPts = if (ch == GestureClass.DRAG) {
            if (st.dragState.registered) st.dragState.points else st.previousDragPoints
        } else {
            if (st.swipeState.registered) st.swipeState.points else st.previousSwipePoints
        }
        val registeredState = current.copy(registered = true)
        val nextState = if (ch == GestureClass.DRAG) {
            st.copy(
                dragState = registeredState,
                previousDragPoints = prevPts ?: current.points,
                abShowPrevious = false,
                registerStatusMessage = registeredState.formatRegisteredStatus(),
                statusMessage = null,
                errorMessage = null,
            )
        } else {
            st.copy(
                swipeState = registeredState,
                previousSwipePoints = prevPts ?: current.points,
                abShowPrevious = false,
                registerStatusMessage = registeredState.formatRegisteredStatus(),
                statusMessage = null,
                errorMessage = null,
            )
        }

        _uiState.value = nextState
        syncShaperParams(nextState)
        persistAxisGains(nextState)
        graphTuneStore?.let { store ->
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    store.save(
                        GraphTuneBundle(
                            swipeState = nextState.swipeState,
                            dragState = nextState.dragState,
                            previousSwipePoints = nextState.previousSwipePoints,
                            previousDragPoints = nextState.previousDragPoints,
                        ),
                    )
                }
            }
        }

        auditLogRepository?.append(
            keyId = "curve.register.${ch.name.lowercase()}",
            oldValue = prevPts?.let { "pts=${it.size}" },
            newValue = registeredState.formatAuditDetail(),
            result = "OK",
            detail = "ts=${System.currentTimeMillis()}",
        )
        impactTimeline.record(
            keyId = "curve.register.${ch.name.lowercase()}",
            before = prevPts?.let { "${it.size}pts" },
            after = "${registeredState.points.size}pts X=${"%.2f".format(registeredState.xGain)} Y=${"%.2f".format(registeredState.yGain)}",
            source = ImpactSource.CURVE,
        )

        val cmdLine = "register ${ch.name.lowercase()} curve ${registeredState.points.size}pts x${"%.2f".format(registeredState.xGain)} y${"%.2f".format(registeredState.yGain)}"
        onTerminalLog?.invoke(cmdLine, "OK")
    }

    private fun persistAxisGains(st: CurveUiState) {
        profileRepository?.saveAxisGains(
            AxisGainProfile(
                swipeXGain = st.swipeState.xGain,
                swipeYGain = st.swipeState.yGain,
                dragXGain = st.dragState.xGain,
                dragYGain = st.dragState.yGain,
                swipeSmoothness = st.swipeState.smoothness,
                dragSmoothness = st.dragState.smoothness,
                swipeCurve = st.swipeState.toCurveModel(),
                dragCurve = st.dragState.toCurveModel(),
                swipeTuneState = st.swipeState,
                dragTuneState = st.dragState,
                previousSwipePoints = st.previousSwipePoints,
                previousDragPoints = st.previousDragPoints,
            ),
        )
    }

    private fun syncShaperParams(st: CurveUiState) {
        val current = shaperParamsProvider?.invoke() ?: return
        onShaperParamsChanged?.invoke(
            current.copy(
                swipeCurve = st.swipeState.toCurveModel(),
                dragCurve = st.dragState.toCurveModel(),
                swipeDeadzone = st.swipeState.deadzone,
                dragDeadzone = st.dragState.deadzone,
                swipeLimit = st.swipeState.limit,
                dragLimit = st.dragState.limit,
                swipeXGain = st.swipeState.xGain,
                swipeYGain = st.swipeState.yGain,
                dragXGain = st.dragState.xGain,
                dragYGain = st.dragState.yGain,
                swipeSampleCount = st.swipeState.sampleCount(),
                dragSampleCount = st.dragState.sampleCount(),
                smoothness = st.activeState.smoothness,
                swipeTuneState = st.swipeState,
                dragTuneState = st.dragState,
                previousRegisteredSwipePoints = st.previousSwipePoints,
                previousRegisteredDragPoints = st.previousDragPoints,
            ),
        )
    }

    fun buildPlayConfig(): CurvePlayConfig {
        val st = _uiState.value.activeState
        return CurvePlayConfig(
            sampleCount = st.sampleCount(),
            totalDurationMs = _uiState.value.durationMs,
            startX = 360f,
            startY = 1000f,
            endX = 620f,
            endY = 740f,
            xGain = st.xGain,
            yGain = st.yGain,
        )
    }

    fun testSwipe() = runGestureTest(GestureClass.SWIPE)

    fun testDrag() = runGestureTest(GestureClass.DRAG)

    private fun runGestureTest(gesture: GestureClass) {
        if (_uiState.value.testingSwipe) return
        val st = _uiState.value
        val targetState = if (gesture == GestureClass.DRAG) st.dragState else st.swipeState
        val ch = gesture.label
        val xStr = "%.2f".format(targetState.xGain)
        val yStr = "%.2f".format(targetState.yGain)
        val dzStr = "%.2f".format(targetState.deadzone.endInclusive)
        val limStr = "%.2f".format(targetState.limit)
        val pts = targetState.points.size
        val unregNote = if (!targetState.registered) " · using unregistered shape" else ""

        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            auditLogRepository?.append(
                keyId = "curve.test.${ch.lowercase()}",
                oldValue = null,
                newValue = targetState.formatAuditDetail(),
                result = "OFFLINE",
                detail = "ts=${System.currentTimeMillis()}",
            )
            onTerminalLog?.invoke("test ${ch.lowercase()} curve ${pts}pts x$xStr y$yStr", "BACKEND OFFLINE")
            _uiState.update {
                it.copy(testSwipeResult = "TEST: BACKEND OFFLINE (saved locally)")
            }
            return
        }

        val start = 360f to (if (gesture == GestureClass.DRAG) 1100f else 1000f)
        val end = (if (gesture == GestureClass.DRAG) 460f else 620f) to (if (gesture == GestureClass.DRAG) 740f else 820f)
        val physics = if (gesture == GestureClass.DRAG) st.dragPhysics else st.swipePhysics
        val commands = curvePlayer.buildScript(targetState, start, end, physics = physics)
        val activeIos = st.activeIosPreset?.takeIf { it.targetGesture == gesture }
        val brakeNote = if (physics.brakeZonePx > 0f) " · Brake ${physics.brakeZonePx.roundToInt()}px" else ""
        val presetNote = activeIos?.let { " · ${it.displayName} (DPI default)" } ?: ""
        _uiState.update { it.copy(testingSwipe = true, testSwipeResult = "Sending $ch (${commands.size} events)...") }
        viewModelScope.launch {
            var sent = 0
            var allOk = true
            var upSent = false
            var firstError: String? = null
            val lastCmd = commands.lastOrNull()
            try {
                withContext(Dispatchers.IO) {
                    commands.forEach { cmd ->
                        val res = shellRouter.exec(cmd.toShellCommand(), 2_000L)
                        if (res.isSuccess) {
                            sent++
                            if (cmd.type == MotionEventType.UP) upSent = true
                        } else {
                            allOk = false
                            if (firstError == null) {
                                firstError = res.stderr.ifBlank { "exit ${res.exitCode}" }.take(60)
                            }
                        }
                    }
                    if (!upSent && lastCmd != null) {
                        val upFallback = "input motionevent UP ${lastCmd.x.roundToInt()} ${lastCmd.y.roundToInt()}"
                        runCatching { shellRouter.exec(upFallback, 2_000L) }
                    }
                }
            } finally {
                val status = if (allOk && sent == commands.size && sent > 0) "OK" else "FAILED"
                val shellLabel = if (status == "OK") "OK" else "FAILED${firstError?.let { " ($it)" } ?: ""}"
                val ratioStr = "%.2f".format(targetState.yxRatio)
                val resultText = "TEST $ch: $sent/${commands.size} events · $pts pts · X $xStr · Y $yStr (Y/X $ratioStr) · ${physics.velocityProfile.label}$brakeNote · Deadzone ${(targetState.deadzone.endInclusive * 100).roundToInt()}% · Max Pull ${limStr}x$presetNote · Shell: $shellLabel$unregNote"
                auditLogRepository?.append(
                    keyId = "curve.test.${ch.lowercase()}",
                    oldValue = null,
                    newValue = "${targetState.formatAuditDetail()} events=$sent/${commands.size} profile=${physics.velocityProfile.name}",
                    result = status,
                    detail = "ts=${System.currentTimeMillis()}",
                )
                onTerminalLog?.invoke("test ${ch.lowercase()} ${sent}/${commands.size}evt x$xStr y$yStr", shellLabel)
                _uiState.update {
                    it.copy(
                        testingSwipe = false,
                        testSwipeResult = resultText,
                    )
                }
            }
        }
    }

    fun freeLookTest() {
        if (_uiState.value.testingFreeLook) return
        val st = _uiState.value.activeState
        val xStr = "%.2f".format(st.xGain)
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _uiState.update {
                it.copy(freeLookResult = "Free Look: BACKEND OFFLINE (saved locally)")
            }
            return
        }
        val lookState = st.copy(yGain = 1.0f)
        val commands = curvePlayer.buildScript(lookState, 320f to 900f, 760f to 900f, totalDurationMs = 280L)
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
                _uiState.update { it.copy(dpiBusy = false, currentDpi = liveAfter, dpiStatusMessage = msg) }
            } catch (e: Exception) {
                _uiState.update { it.copy(dpiBusy = false, dpiStatusMessage = "FAILED: ${e.message ?: "error"}") }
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

    fun dismissMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private suspend fun readWmDensity(): Int? {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) return null
        val res = shellRouter.activeBackend.exec("wm density")
        if (!res.isSuccess) return null
        val override = Regex("""Override density:\s*(\d+)""").find(res.stdout)?.groupValues?.get(1)?.toIntOrNull()
        val physical = Regex("""Physical density:\s*(\d+)""").find(res.stdout)?.groupValues?.get(1)?.toIntOrNull()
        return override ?: physical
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
