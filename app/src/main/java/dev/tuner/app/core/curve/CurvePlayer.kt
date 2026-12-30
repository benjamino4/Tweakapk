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
     * Applies splitXY independent curves, per-zone phase multipliers, deadzone, X/Y gains (0.10..10.00),
     * and output limit clamps (0.50..2.00). N derives from smoothness (6..48).
     */
    fun buildScript(
        state: GraphTuneState,
        start: Pair<Float, Float>,
        end: Pair<Float, Float>,
        totalDurationMs: Long = if (state.gesture == GestureClass.DRAG) 420L else 280L,
    ): List<MotionCommand> {
        val n = state.sampleCount()
        val totalMs = totalDurationMs.coerceIn(100L, 10_000L)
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
            1f / slope
        }
        val weightSum = weights.sum().coerceAtLeast(1e-4f)

        val commands = ArrayList<MotionCommand>(n + 2)
        commands += MotionCommand(MotionEventType.DOWN, sx, sy, delayMs = 0L)
        var lastX = sx
        var lastY = sy
        for (i in 1..n) {
            val t = i.toFloat() / n
            val (ox, oy) = CurveModel.evaluateSplit(t, state)
            val x = sx + dx * ox
            val y = sy + dy * oy
            lastX = x
            lastY = y
            val stepDelay = ((weights[i - 1] / weightSum) * totalMs).toLong().coerceAtLeast(4L)
            commands += MotionCommand(MotionEventType.MOVE, x, y, delayMs = stepDelay)
        }
        commands += MotionCommand(MotionEventType.UP, lastX, lastY, delayMs = 0L)
        return commands
    }

    fun buildCommands(curve: CurveModel, config: CurvePlayConfig): List<MotionCommand> {
        val n = config.sampleCount.coerceIn(6, 48)
        val totalMs = config.totalDurationMs.coerceIn(100L, 10_000L)
        val xGain = config.xGain.coerceIn(0.10f, 10.00f)
        val yGain = config.yGain.coerceIn(0.10f, 10.00f)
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
        val spanX = ((config.endX - config.startX) * config.xGain.coerceIn(0.10f, 10.00f))
            .let { if (abs(it) < 1f) 1f else it }
        var executed = 0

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
            val endX = config.startX + (config.endX - config.startX) * config.xGain.coerceIn(0.10f, 10.00f)
            val endY = config.startY + (config.endY - config.startY) * config.yGain.coerceIn(0.10f, 10.00f)
            runCatching { backend.exec(MotionCommand(MotionEventType.UP, endX, endY, 0L).toShellCommand()) }
            _lastStatus.value = "STOPPED ($executed/${commands.size})"
            onPlayFinished(false, "STOPPED")
            throw ce
        } finally {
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
