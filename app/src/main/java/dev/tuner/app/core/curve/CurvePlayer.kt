package dev.tuner.app.core.curve

import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

enum class MotionEventType {
    DOWN,
    MOVE,
    UP,
}

data class MotionCommand(
    val type: MotionEventType,
    val x: Float,
    val y: Float,
    val delayMs: Long,
) {
    fun toShellCommand(): String {
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        return "input motionevent ${type.name} $ix $iy"
    }
}

data class CurvePlayConfig(
    val sampleCount: Int = 30,
    val totalDurationMs: Long = 600L,
    val startX: Float = 160f,
    val startY: Float = 1100f,
    val endX: Float = 920f,
    val endY: Float = 1100f,
    val xGain: Float = 1.0f,
    val yGain: Float = 1.0f,
)

/**
 * Converts a CurveModel or GraphTuneState into timed `input motionevent` sequences and executes them via ShellRouter.
 * Step delays are weighted inversely by local curve derivative so steep zones accelerate naturally.
 */
class CurvePlayer(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val onPlayStarted: (CurveModel, CurvePlayConfig) -> Unit = { _, _ -> },
    private val onPlayFinished: (Boolean, String) -> Unit = { _, _ -> },
) {
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _recordedPath = MutableStateFlow<List<Pair<Float, Float>>>(emptyList())
    val recordedPath: StateFlow<List<Pair<Float, Float>>> = _recordedPath.asStateFlow()

    private val _lastStatus = MutableStateFlow<String?>(null)
    val lastStatus: StateFlow<String?> = _lastStatus.asStateFlow()

    private var activeJob: Job? = null

    /**
     * Builds exact DOWN -> N MOVE -> UP command sequence directly from a [GraphTuneState].
     * Applies splitXY independent curves, per-zone phase multipliers, deadzone, X/Y gains (0.05..50.00),
     * output limit clamps (0.10..10.00), and optional [DragPhysics] constraints (distance clamp,
     * end taper, max speed/brake, rail Y clamp, overshoot guard, and two-stage drag).
     * N derives from smoothness (6..60) or [physics.samples].
     */
    fun buildScript(
        state: GraphTuneState,
        start: Pair<Float, Float>,
        end: Pair<Float, Float>,
        totalDurationMs: Long = state.totalDurationMs(),
        physics: DragPhysics? = null,
    ): List<MotionCommand> {
        val p = physics?.clamped()
        val n = (p?.samples ?: state.sampleCount()).coerceIn(6, 60)
        val totalMs = (p?.durationMs ?: totalDurationMs).coerceIn(60L, 10_000L)
        val sx = start.first
        val sy = start.second
        val dx = end.first - sx
        val dy = end.second - sy
        val xModel = CurveModel.fromPoints(state.effectiveXPoints(), state.smoothness)
        val yModel = CurveModel.fromPoints(state.effectiveYPoints(), state.smoothness)

        val weights = FloatArray(n) { i ->
            val t = i.toFloat() / n.coerceAtLeast(1)
            val vx = abs(xModel.derivative(t, state.phases, state.effectiveXDeadzone(), 1.0f, state.effectiveXLimit()))
            val vy = abs(yModel.derivative(t, state.phases, state.effectiveYDeadzone(), 1.0f, state.effectiveYLimit()))
            val slope = ((vx + vy) * 0.5f).coerceIn(0.15f, 4.0f)
            val base = 1f / slope
            if (p != null && p.accelMs > 0L && i < 3) base * (1f + p.accelMs / 250f) else base
        }
        val weightSum = weights.sum().coerceAtLeast(1e-4f)

        val stage2Steps = if (p?.twoStageDrag == true) 4 else 0
        val commands = ArrayList<MotionCommand>(n + stage2Steps + 2)
        commands += MotionCommand(MotionEventType.DOWN, sx, sy, delayMs = 0L)
        var lastX = sx
        var lastY = sy
        for (i in 1..n) {
            val rawT = i.toFloat() / n
            val t = p?.shapeProgress(rawT) ?: rawT
            val (ox, oy) = CurveModel.evaluateSplit(t, state)
            val rawX = sx + dx * ox
            val rawY = sy + dy * oy
            val stepDelay = ((weights[i - 1] / weightSum) * totalMs).toLong().coerceAtLeast(4L)
            val (nx, ny) = if (p != null) {
                p.clampStep(
                    startX = sx,
                    startY = sy,
                    prevX = lastX,
                    prevY = lastY,
                    rawX = rawX,
                    rawY = rawY,
                    targetX = end.first,
                    targetY = end.second,
                    stepDelayMs = stepDelay,
                )
            } else {
                rawX to rawY
            }
            lastX = nx
            lastY = ny
            commands += MotionCommand(MotionEventType.MOVE, nx, ny, delayMs = stepDelay)
        }
        // Optional Stage 2: X micro-correct after vertical pull settles on rail
        if (p != null && p.twoStageDrag && abs(p.xMicroCorrectPx) > 0.5f) {
            val microBaseX = lastX
            val microTargetX = lastX + p.xMicroCorrectPx
            val microDelay = (totalMs * 0.14f / stage2Steps).toLong().coerceAtLeast(6L)
            for (j in 1..stage2Steps) {
                val u = j.toFloat() / stage2Steps
                val eased = 1f - (1f - u) * (1f - u)
                val mx = microBaseX + (microTargetX - microBaseX) * eased
                lastX = mx
                commands += MotionCommand(MotionEventType.MOVE, mx, lastY, delayMs = microDelay)
            }
        }
        commands += MotionCommand(MotionEventType.UP, lastX, lastY, delayMs = 0L)
        return commands
    }

    fun buildCommands(curve: CurveModel, config: CurvePlayConfig): List<MotionCommand> {
        val n = config.sampleCount.coerceIn(6, 60)
        val totalMs = config.totalDurationMs.coerceIn(100L, 10_000L)
        val xGain = config.xGain.coerceIn(0.05f, 50.00f)
        val yGain = config.yGain.coerceIn(0.05f, 50.00f)
        val dx = (config.endX - config.startX) * xGain
        val dy = (config.endY - config.startY) * yGain
        val finalEndX = config.startX + dx
        val finalEndY = config.startY + dy

        val weights = FloatArray(n) { i ->
            val t = i.toFloat() / n.coerceAtLeast(1)
            val slope = abs(curve.derivative(t)).coerceIn(0.15f, 4.0f)
            1f / slope
        }
        val weightSum = weights.sum().coerceAtLeast(1e-4f)

        val commands = ArrayList<MotionCommand>(n + 2)
        commands += MotionCommand(MotionEventType.DOWN, config.startX, config.startY, delayMs = 0L)
        for (i in 1..n) {
            val t = i.toFloat() / n
            val u = curve.evaluate(t)
            val x = config.startX + dx * u
            val y = config.startY + dy * u
            val stepDelay = ((weights[i - 1] / weightSum) * totalMs).toLong().coerceAtLeast(4L)
            commands += MotionCommand(MotionEventType.MOVE, x, y, delayMs = stepDelay)
        }
        commands += MotionCommand(MotionEventType.UP, finalEndX, finalEndY, delayMs = 0L)
        return commands
    }

    suspend fun playScript(
        commands: List<MotionCommand>,
        label: String = "SCRIPT",
    ): Result<Int> = withContext(Dispatchers.IO) {
        val tier = tierProvider()
        if (tier == ShellTier.EXPORT) {
            val msg = "BACKEND OFFLINE: connect Shizuku to inject motionevents."
            _lastStatus.value = msg
            onPlayFinished(false, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }
        if (commands.isEmpty()) return@withContext Result.success(0)

        val backend = backendProvider()
        _isPlaying.value = true
        _progress.value = 0f
        _lastStatus.value = "PLAYING $label (${commands.size} cmds)"
        var executed = 0
        var upSent = false
        val lastCmd = commands.last()

        try {
            commands.forEachIndexed { idx, cmd ->
                if (cmd.delayMs > 0L) delay(cmd.delayMs)
                val res = backend.exec(cmd.toShellCommand())
                if (!res.isSuccess) {
                    val err = res.stderr.ifBlank { "motionevent exit ${res.exitCode}" }
                    _lastStatus.value = "FAILED: $err"
                    onPlayFinished(false, err)
                    return@withContext Result.failure(RuntimeException(err))
                }
                if (cmd.type == MotionEventType.UP) upSent = true
                executed++
                _progress.value = (idx.toFloat() / commands.lastIndex.coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            val msg = "PLAYED $executed cmds ($label)"
            _lastStatus.value = msg
            onPlayFinished(true, msg)
            Result.success(executed)
        } catch (ce: CancellationException) {
            _lastStatus.value = "STOPPED ($executed/${commands.size})"
            onPlayFinished(false, "STOPPED")
            throw ce
        } finally {
            if (!upSent) {
                runCatching { backend.exec(MotionCommand(MotionEventType.UP, lastCmd.x, lastCmd.y, 0L).toShellCommand()) }
            }
            _isPlaying.value = false
            activeJob = null
        }
    }

    suspend fun play(curve: CurveModel, config: CurvePlayConfig): Result<Int> = withContext(Dispatchers.IO) {
        val tier = tierProvider()
        if (tier == ShellTier.EXPORT) {
            val msg = "EXPORT_MODE: connect Shizuku to inject motionevents."
            _lastStatus.value = msg
            onPlayFinished(false, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val commands = buildCommands(curve, config)
        val backend = backendProvider()
        _isPlaying.value = true
        _progress.value = 0f
        _recordedPath.value = emptyList()
        _lastStatus.value = "PLAYING (${commands.size} cmds)"
        onPlayStarted(curve, config)

        val path = ArrayList<Pair<Float, Float>>(commands.size)
        val spanX = ((config.endX - config.startX) * config.xGain.coerceIn(0.05f, 50.00f))
            .let { if (abs(it) < 1f) 1f else it }
        var executed = 0
        var upSent = false
        val endX = config.startX + (config.endX - config.startX) * config.xGain.coerceIn(0.05f, 50.00f)
        val endY = config.startY + (config.endY - config.startY) * config.yGain.coerceIn(0.05f, 50.00f)

        try {
            commands.forEachIndexed { idx, cmd ->
                if (cmd.delayMs > 0L) delay(cmd.delayMs)
                val res = backend.exec(cmd.toShellCommand())
                if (!res.isSuccess) {
                    val err = res.stderr.ifBlank { "motionevent exit ${res.exitCode}" }
                    _lastStatus.value = "FAILED: $err"
                    onPlayFinished(false, err)
                    return@withContext Result.failure(RuntimeException(err))
                }
                if (cmd.type == MotionEventType.UP) upSent = true
                executed++
                val normT = (idx.toFloat() / (commands.lastIndex.coerceAtLeast(1))).coerceIn(0f, 1f)
                val normU = ((cmd.x - config.startX) / spanX).coerceIn(0f, 1f)
                path += (normT to normU)
                _recordedPath.value = path.toList()
                _progress.value = normT
            }
            val msg = "PLAYED $executed cmds (${config.totalDurationMs}ms)"
            _lastStatus.value = msg
            onPlayFinished(true, msg)
            Result.success(executed)
        } catch (ce: CancellationException) {
            _lastStatus.value = "STOPPED ($executed/${commands.size})"
            onPlayFinished(false, "STOPPED")
            throw ce
        } finally {
            if (!upSent) {
                runCatching { backend.exec(MotionCommand(MotionEventType.UP, endX, endY, 0L).toShellCommand()) }
            }
            _isPlaying.value = false
            activeJob = null
        }
    }

    fun attachJob(job: Job) {
        activeJob?.cancel()
        activeJob = job
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        _isPlaying.value = false
    }
}
