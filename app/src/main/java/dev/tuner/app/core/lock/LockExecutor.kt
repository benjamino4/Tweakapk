package dev.tuner.app.core.lock

import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

data class LockExecutionResult(
    val succeeded: Boolean,
    val commandsSent: Int,
    val endpointPx: Pair<Float, Float>,
    val releasedByWatchdog: Boolean = false,
    val error: String? = null,
)

/**
 * Builds and executes fixed-endpoint shaped touch scripts via ShellRouter.
 * Guarantees:
 * - No overshoot past the lock endpoint
 * - Hold repeats stationary MOVE at lock coords every holdRepeatMs
 * - Watchdog force-releases UP after holdMs + 2000ms
 * - finally block always emits UP on error, cancellation, or panic release
 */
class LockExecutor(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val scope: CoroutineScope,
    private val onEvent: (lock: LockPoint, tag: String) -> Unit = { _, _ -> },
    private val router: ShellRouter? = null,
) {
    constructor(router: ShellRouter) : this(
        backendProvider = { router.activeBackend },
        tierProvider = { router.currentTier.value },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        router = router,
    )

    companion object {
        const val WATCHDOG_EXTRA_MS = 2000L
        fun watchdogTimeoutMs(holdMs: Int): Long = holdMs.coerceAtLeast(0).toLong() + WATCHDOG_EXTRA_MS
    }

    private val _isExecuting = MutableStateFlow(false)
    val isExecuting: StateFlow<Boolean> = _isExecuting.asStateFlow()

    private val _lastTrail = MutableStateFlow<List<Pair<Float, Float>>>(emptyList())
    val lastTrail: StateFlow<List<Pair<Float, Float>>> = _lastTrail.asStateFlow()

    private val _lastStatus = MutableStateFlow<String?>(null)
    val lastStatus: StateFlow<String?> = _lastStatus.asStateFlow()

    @Volatile
    private var activeEndPoint: Pair<Float, Float> = 0f to 0f
    private var activeJob: Job? = null
    private var watchdogJob: Job? = null
    private val upEmitted = AtomicBoolean(false)

    /**
     * Pure script builder — unit-testable with zero Android dependencies.
     */
    fun buildScript(
        lock: LockPoint,
        startPoint: Pair<Float, Float>,
        shaper: ShaperParams,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
    ): List<String> {
        val target = lock.resolvePixelCoords(startPoint, screenWidth, screenHeight)
        val cls = lock.gestureClass
        val n = shaper.sampleCountFor(cls).coerceIn(4, 120)
        val sx = startPoint.first
        val sy = startPoint.second
        val dx = target.first - sx
        val dy = target.second - sy
        val limitCap = shaper.limitFor(cls).coerceIn(0.1f, 1.0f)

        val cmds = ArrayList<String>(n + 2 + if (lock.holdMs > 0) lock.holdMs / lock.holdRepeatMs.coerceAtLeast(8) else 0)
        cmds += "input motionevent DOWN ${sx.roundToInt()} ${sy.roundToInt()}"

        var prevProgress = 0f
        for (i in 1..n) {
            val t = i.toFloat() / n
            val shaped = shaper.evaluateShaped(cls, t)
            val normalized = (shaped / limitCap.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
            val eased = shaper.evaluateTail(normalized, easeOutTail = lock.approachEase) * limitCap
            // Monotonic clamp strictly guarantees zero overshoot past target endpoint
            val clamped = eased.coerceIn(prevProgress, 1.0f)
            prevProgress = clamped
            val px = (sx + dx * clamped).coerceIn(minOf(sx, target.first), maxOf(sx, target.first))
            val py = (sy + dy * clamped).coerceIn(minOf(sy, target.second), maxOf(sy, target.second))
            cmds += "input motionevent MOVE ${px.roundToInt()} ${py.roundToInt()}"
        }

        val tx = target.first.roundToInt()
        val ty = target.second.roundToInt()
        if (lock.holdMs > 0) {
            val repeatMs = lock.holdRepeatMs.coerceAtLeast(8)
            val repeatCount = (lock.holdMs / repeatMs).coerceAtLeast(1)
            repeat(repeatCount) {
                cmds += "input motionevent MOVE $tx $ty"
            }
        }
        cmds += "input motionevent UP $tx $ty"
        return cmds
    }

    suspend fun execute(
        lock: LockPoint,
        startPoint: Pair<Float, Float>,
        shaper: ShaperParams,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
    ): LockExecutionResult = withContext(Dispatchers.IO) {
        val target = lock.resolvePixelCoords(startPoint, screenWidth, screenHeight)
        activeEndPoint = target

        if (tierProvider() == ShellTier.EXPORT) {
            val err = "EXPORT_MODE: connect Shizuku or Root to execute lock."
            _lastStatus.value = err
            return@withContext LockExecutionResult(
                succeeded = false,
                commandsSent = 0,
                endpointPx = target,
                error = err,
            )
        }

        val backend = backendProvider()
        val script = buildScript(lock, startPoint, shaper, screenWidth, screenHeight)
        val stepDelay = shaper.stepDelayFor(lock.gestureClass).toLong().coerceAtLeast(4L)
        val holdRepeatMs = lock.holdRepeatMs.toLong().coerceAtLeast(8L)
        val sampleCount = shaper.sampleCountFor(lock.gestureClass).coerceIn(4, 120)
        val trail = ArrayList<Pair<Float, Float>>(script.size)
        val watchdogFired = AtomicBoolean(false)

        upEmitted.set(false)
        _isExecuting.value = true
        _lastStatus.value = "EXECUTING ${lock.name}"
        onEvent(lock, "EXEC_START")

        watchdogJob?.cancel()
        watchdogJob = scope.launch(Dispatchers.IO) {
            delay(watchdogTimeoutMs(lock.holdMs))
            if (!upEmitted.get()) {
                watchdogFired.set(true)
                sendGuaranteedUp(backend, target)
                activeJob?.cancel()
            }
        }

        var sent = 0
        var errorMsg: String? = null
        try {
            for ((idx, cmd) in script.withIndex()) {
                val res = backend.exec(cmd)
                if (!res.isSuccess) {
                    errorMsg = res.stderr.ifBlank { "motionevent exit ${res.exitCode}" }
                    break
                }
                if (cmd.contains(" UP ")) upEmitted.set(true)
                parseCoords(cmd)?.let { trail += it }
                sent++
                val isHoldSection = idx > sampleCount && idx < script.lastIndex
                val isMoveSection = idx in 1..sampleCount
                if (isMoveSection) delay(stepDelay)
                else if (isHoldSection) delay(holdRepeatMs)
            }
        } catch (ce: CancellationException) {
            errorMsg = if (watchdogFired.get()) "WATCHDOG_RELEASE" else "CANCELLED"
            throw ce
        } finally {
            watchdogJob?.cancel()
            watchdogJob = null
            if (!upEmitted.get()) {
                sendGuaranteedUp(backend, target)
            }
            _lastTrail.value = trail.toList()
            _isExecuting.value = false
            _lastStatus.value = when {
                watchdogFired.get() -> "WATCHDOG_UP (${lock.name})"
                errorMsg != null -> "ERR: $errorMsg"
                else -> "OK: $sent cmds"
            }
            activeJob = null
            onEvent(lock, if (watchdogFired.get()) "WATCHDOG_UP" else "EXEC_END")
        }

        LockExecutionResult(
            succeeded = errorMsg == null,
            commandsSent = sent,
            endpointPx = target,
            releasedByWatchdog = watchdogFired.get(),
            error = errorMsg,
        )
    }

    suspend fun repeatX3(
        lock: LockPoint,
        startPoint: Pair<Float, Float>,
        shaper: ShaperParams,
        screenWidth: Int,
        screenHeight: Int,
    ): List<Pair<Float, Float>> {
        val points = mutableListOf<Pair<Float, Float>>()
        repeat(3) {
            val res = execute(lock, startPoint, shaper, screenWidth, screenHeight)
            points += res.endpointPx
            delay(180L)
        }
        return points
    }

    fun attachJob(job: Job) {
        activeJob?.cancel()
        activeJob = job
    }

    fun panicRelease() {
        watchdogJob?.cancel()
        activeJob?.cancel()
        val backend = backendProvider()
        val target = activeEndPoint
        scope.launch(Dispatchers.IO) {
            sendGuaranteedUp(backend, target)
            _isExecuting.value = false
            _lastStatus.value = "PANIC_UP_SENT"
        }
    }

    suspend fun executeScript(script: List<String>, holdMs: Int = 0) {
        try {
            for (cmd in script) {
                execCommand(cmd, timeoutMs = 3_000L)
            }
            if (holdMs > 0) delay(holdMs.toLong())
        } finally {
            // ALWAYS release, even on error or cancellation
            withContext(NonCancellable) {
                execCommand("input motionevent UP 0 0", timeoutMs = 2_000L)
            }
        }
    }

    suspend fun buildAndRunReturn(
        lock: HeadLevelLock,
        fromY: Float,
        x: Float,
        screenW: Int,
        screenH: Int,
    ) {
        val headPx = lock.headY * screenH
        val fromPx = fromY * screenH
        val xPx = x * screenW
        val script = SnapBack.buildReturnScript(
            fromY = fromPx,
            headY = headPx,
            returnMs = lock.returnMs,
            samples = lock.returnSamples,
            x = xPx,
        ) + if (lock.bandMode == BandMode.SNAP_HOLD && lock.edgeBehavior == EdgeBehavior.HOLD) {
            SnapBack.buildHoldScript(xPx, headPx, lock.holdMs, lock.holdRepeatMs)
        } else {
            emptyList()
        }
        executeScript(
            script = script,
            holdMs = if (lock.bandMode == BandMode.SNAP_HOLD) lock.holdMs + WATCHDOG_EXTRA_MS.toInt() else 0,
        )
    }

    private suspend fun execCommand(cmd: String, timeoutMs: Long) {
        if (router != null) {
            router.exec(cmd, timeoutMs = timeoutMs)
        } else {
            backendProvider().exec(cmd, timeoutMs = timeoutMs)
        }
    }

    private suspend fun sendGuaranteedUp(backend: ShellBackend, target: Pair<Float, Float>) {
        if (upEmitted.compareAndSet(false, true)) {
            runCatching {
                backend.exec("input motionevent UP ${target.first.roundToInt()} ${target.second.roundToInt()}")
            }
        }
    }

    private fun parseCoords(cmd: String): Pair<Float, Float>? {
        val parts = cmd.split(' ')
        if (parts.size < 5) return null
        val x = parts[3].toFloatOrNull() ?: return null
        val y = parts[4].toFloatOrNull() ?: return null
        return x to y
    }
}
