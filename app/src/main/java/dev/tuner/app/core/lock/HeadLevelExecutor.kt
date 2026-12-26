package dev.tuner.app.core.lock

import dev.tuner.app.core.curve.HookBridge
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

data class HeadLevelExecResult(
    val succeeded: Boolean,
    val commandsSent: Int,
    val endPointPx: Pair<Float, Float>,
    val tierUsed: String,
    val releasedByWatchdog: Boolean = false,
    val note: String? = null,
)

data class RepeatX3Report(
    val endpointsPx: List<Pair<Float, Float>>,
    val outsideCircleWarning: Boolean,
    val maxDriftPx: Float,
)

/**
 * Executes HeadLevelLock across REAL / SCRIPTED / HOOK tiers with safety guarantees:
 * - SCRIPTED: drag-down -> SnapBack return -> SnapBack hold (per bandMode) -> guaranteed UP in finally.
 * - HOOK: pushes config JSON to external LSPosed HookBridge (live clamp/tap-through).
 * - REAL: settings approximation fidelity note only.
 * - Watchdog force-releases UP after holdMs + 2000ms.
 */
class HeadLevelExecutor(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val hookBridge: HookBridge,
    private val json: Json,
    private val scope: CoroutineScope,
    private val onEvent: (lock: HeadLevelLock, tag: String, detail: String) -> Unit = { _, _, _ -> },
) {
    private val _isExecuting = MutableStateFlow(false)
    val isExecuting: StateFlow<Boolean> = _isExecuting.asStateFlow()

    private val _lastTrail = MutableStateFlow<List<Pair<Float, Float>>>(emptyList())
    val lastTrail: StateFlow<List<Pair<Float, Float>>> = _lastTrail.asStateFlow()

    private val _lastStatus = MutableStateFlow<String?>(null)
    val lastStatus: StateFlow<String?> = _lastStatus.asStateFlow()

    private val _lockedActive = MutableStateFlow(false)
    val lockedActive: StateFlow<Boolean> = _lockedActive.asStateFlow()

    @Volatile
    private var activeEndPx: Pair<Float, Float> = 0f to 0f
    private var activeJob: Job? = null
    private var watchdogJob: Job? = null
    private val upEmitted = AtomicBoolean(false)

    /**
     * Pure SCRIPTED sequence builder: drag down 2*radius from headY, return per bandMode,
     * hold per bandMode/edgeBehavior, and finish with UP unless caller handles release separately.
     */
    fun buildScriptedSequence(
        lock: HeadLevelLock,
        screenW: Int = 1080,
        screenH: Int = 2400,
        dragSamples: Int = 8,
        humanizeJitter: Boolean = false,
        random: Random? = null,
    ): List<String> {
        val cx = (lock.centerX.coerceIn(0f, 1f) * screenW)
        val headPx = (lock.headY.coerceIn(0f, 1f) * screenH)
        val radiusPx = (lock.tolerance.coerceIn(0.01f, 0.45f) * screenH)
        val dragEndY = (headPx + radiusPx * 2f).coerceAtMost(screenH.toFloat())

        val out = mutableListOf<String>()
        out += "input motionevent DOWN ${cx.roundToInt()} ${headPx.roundToInt()}"

        // Downward drag samples
        val steps = dragSamples.coerceAtLeast(2)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val rawNormY = (headPx + (dragEndY - headPx) * t) / screenH.coerceAtLeast(1)
            val shapedNormY = if (lock.bandMode == BandMode.CLAMP) {
                clampY(rawNormY, lock, fingerDown = true)
            } else {
                rawNormY.coerceIn(0f, 1f)
            }
            val py = (shapedNormY * screenH).roundToInt()
            out += "input motionevent MOVE ${cx.roundToInt()} $py"
        }

        // Return + Hold depending on bandMode
        when (lock.bandMode) {
            BandMode.CLAMP -> {
                if (lock.holdMs > 0) {
                    out += SnapBack.buildHoldScript(
                        x = cx,
                        headY = headPx,
                        holdMs = lock.holdMs,
                        holdRepeatMs = lock.holdRepeatMs,
                        jitterPx = if (humanizeJitter) 1 else 0,
                        random = random,
                    )
                }
            }
            BandMode.SNAP -> {
                out += SnapBack.buildReturnScript(
                    fromY = dragEndY,
                    headY = headPx,
                    returnMs = lock.returnMs,
                    samples = lock.returnSamples,
                    x = cx,
                )
            }
            BandMode.SNAP_HOLD -> {
                out += SnapBack.buildReturnScript(
                    fromY = dragEndY,
                    headY = headPx,
                    returnMs = lock.returnMs,
                    samples = lock.returnSamples,
                    x = cx,
                )
                out += SnapBack.buildHoldScript(
                    x = cx,
                    headY = headPx,
                    holdMs = lock.holdMs,
                    holdRepeatMs = lock.holdRepeatMs,
                    jitterPx = if (humanizeJitter) 1 else 0,
                    random = random,
                )
            }
        }

        // Always emit UP for scripted execution safety
        out += "input motionevent UP ${cx.roundToInt()} ${headPx.roundToInt()}"
        return out
    }

    suspend fun execute(
        lock: HeadLevelLock,
        tier: String = "SCRIPTED",
        screenW: Int = 1080,
        screenH: Int = 2400,
    ): HeadLevelExecResult = withContext(Dispatchers.IO) {
        val cx = lock.centerX.coerceIn(0f, 1f) * screenW
        val headPx = lock.headY.coerceIn(0f, 1f) * screenH
        val target = cx to headPx
        activeEndPx = target

        if (tier == "REAL") {
            val note = "REAL_APPROX: Live head-level clamping requires HOOK tier; adjust pointer_speed/touch_slop on Shaper screen."
            _lastStatus.value = note
            return@withContext HeadLevelExecResult(true, 0, target, "REAL", note = note)
        }

        if (tier == "HOOK") {
            val status = hookBridge.probe()
            if (status !is HookStatus.Available) {
                val msg = (status as? HookStatus.Unavailable)?.reason ?: HookBridge.REASON_MISSING_MODULE
                _lastStatus.value = msg
                return@withContext HeadLevelExecResult(false, 0, target, "HOOK", note = msg)
            }
            val payload = json.encodeToString(HeadLevelLock.serializer(), lock)
            val res = hookBridge.setHeadLevelConfig(payload)
            _lockedActive.value = res.isSuccess
            onEvent(lock, "HOOK_CFG", if (res.isSuccess) "ACTIVE" else "ERR")
            return@withContext HeadLevelExecResult(
                succeeded = res.isSuccess,
                commandsSent = if (res.isSuccess) 1 else 0,
                endPointPx = target,
                tierUsed = "HOOK",
                note = res.getOrElse { it.message },
            )
        }

        // SCRIPTED tier
        if (tierProvider() == ShellTier.EXPORT) {
            val err = "EXPORT_MODE: connect Shizuku or Root to run scripted test."
            _lastStatus.value = err
            return@withContext HeadLevelExecResult(false, 0, target, "SCRIPTED", note = err)
        }

        val backend = backendProvider()
        val script = buildScriptedSequence(lock, screenW, screenH, humanizeJitter = true, random = Random.Default)
        val trail = ArrayList<Pair<Float, Float>>(script.size)
        val watchdogFired = AtomicBoolean(false)

        upEmitted.set(false)
        _isExecuting.value = true
        _lockedActive.value = true
        _lastStatus.value = "HEADLOCK_${lock.bandMode.label}"
        onEvent(lock, "SNAP_TEST", lock.bandMode.label)

        watchdogJob?.cancel()
        watchdogJob = scope.launch(Dispatchers.IO) {
            delay(LockExecutor.watchdogTimeoutMs(lock.holdMs))
            if (!upEmitted.get()) {
                watchdogFired.set(true)
                sendGuaranteedUp(backend, target)
                activeJob?.cancel()
            }
        }

        var sent = 0
        var errNote: String? = null
        try {
            val returnDelay = SnapBack.returnStepDelayMs(lock.returnMs, lock.returnSamples)
            for ((idx, cmd) in script.withIndex()) {
                val res = backend.exec(cmd)
                if (!res.isSuccess) {
                    errNote = res.stderr.ifBlank { "exit ${res.exitCode}" }
                    break
                }
                if (cmd.contains(" UP ")) upEmitted.set(true)
                parseCoords(cmd)?.let { trail += it }
                sent++
                if (idx < script.lastIndex) {
                    val delayMs = if (idx > 8 + lock.returnSamples) {
                        SnapBack.humanizedHoldDelayMs(lock.holdRepeatMs)
                    } else {
                        returnDelay
                    }
                    delay(delayMs)
                }
            }
        } catch (ce: CancellationException) {
            errNote = if (watchdogFired.get()) "WATCHDOG_RELEASE" else "CANCELLED"
            throw ce
        } finally {
            watchdogJob?.cancel()
            watchdogJob = null
            if (!upEmitted.get()) {
                sendGuaranteedUp(backend, target)
            }
            _lastTrail.value = trail.toList()
            _isExecuting.value = false
            _lockedActive.value = false
            _lastStatus.value = when {
                watchdogFired.get() -> "WATCHDOG_UP"
                errNote != null -> "ERR: $errNote"
                else -> "OK: $sent cmds"
            }
            activeJob = null
            if (lock.bandMode != BandMode.CLAMP) {
                onEvent(lock, "SNAP_BACK", "done=$sent")
            }
            if (lock.holdMs > 0) {
                onEvent(lock, "HOLD_END", "${lock.holdMs}ms")
            }
        }

        HeadLevelExecResult(
            succeeded = errNote == null,
            commandsSent = sent,
            endPointPx = target,
            tierUsed = "SCRIPTED",
            releasedByWatchdog = watchdogFired.get(),
            note = errNote,
        )
    }

    suspend fun repeatX3(
        lock: HeadLevelLock,
        screenW: Int,
        screenH: Int,
    ): RepeatX3Report {
        val cx = lock.centerX.coerceIn(0f, 1f) * screenW
        val cy = lock.headY.coerceIn(0f, 1f) * screenH
        val radiusPx = lock.tolerance.coerceIn(0.01f, 0.45f) * minOf(screenW, screenH)
        val pts = mutableListOf<Pair<Float, Float>>()
        var maxDrift = 0f
        var outside = false
        repeat(3) {
            val res = execute(lock, tier = "SCRIPTED", screenW = screenW, screenH = screenH)
            val pt = res.endPointPx
            pts += pt
            val drift = hypot(pt.first - cx, pt.second - cy)
            if (drift > maxDrift) maxDrift = drift
            if (drift > radiusPx) outside = true
            delay(160L)
        }
        return RepeatX3Report(pts, outside, maxDrift)
    }

    fun attachJob(job: Job) {
        activeJob?.cancel()
        activeJob = job
    }

    fun panicRelease() {
        watchdogJob?.cancel()
        activeJob?.cancel()
        val backend = backendProvider()
        val target = activeEndPx
        scope.launch(Dispatchers.IO) {
            sendGuaranteedUp(backend, target)
            _isExecuting.value = false
            _lockedActive.value = false
            _lastStatus.value = "PANIC_UP_SENT"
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
