package dev.tuner.app.core.curve

import kotlin.math.pow
import kotlin.math.roundToInt

data class CandidateKeySpace(
    val pointerSpeedMin: Int = -7,
    val pointerSpeedMax: Int = 7,
    val touchSlopMin: Int = 2,
    val touchSlopMax: Int = 24,
    val touchSlopStep: Int = 2,
    val densityMin: Int = 320,
    val densityMax: Int = 560,
    val densityStep: Int = 20,
)

data class BaselineCalibration(
    val pointerSpeed: Int = 0,
    val touchSlop: Int = 8,
    val density: Int = 420,
)

data class KeyCombo(
    val pointerSpeed: Int,
    val touchSlop: Int,
    val density: Int,
)

data class KeyDelta(
    val keyId: String,
    val label: String,
    val currentValue: String,
    val targetValue: String,
    val deltaLabel: String,
)

data class CurveSolverResult(
    val bestCombo: KeyCombo,
    val mse: Float,
    val fidelityScore: Int, // 0..100
    val predictedCurve: FloatArray,
    val targetCurve: FloatArray,
    val deltas: List<KeyDelta>,
    val needsHook: Boolean,
    val recommendation: String?,
)

/**
 * Pure Kotlin empirical grid + coordinate-refinement solver matching framework keys
 * (pointer_speed, touch_slop, density) to a target response curve.
 */
object CurveSolver {
    const val KEY_POINTER_SPEED = "settings.system.pointer_speed"
    const val KEY_TOUCH_SLOP = "settings.secure.touch_slop"
    const val KEY_DENSITY = "cmd.wm.density"
    const val HOOK_FIDELITY_THRESHOLD = 70
    const val HOOK_RECOMMENDATION = "needs LSPosed hook for exact match"

    fun solve(
        target: CurveModel,
        keySpace: CandidateKeySpace = CandidateKeySpace(),
        baseline: BaselineCalibration = BaselineCalibration(),
        samples: Int = 33,
    ): CurveSolverResult {
        val n = samples.coerceAtLeast(9)
        val xs = FloatArray(n) { i -> i.toFloat() / (n - 1) }
        val targetVals = FloatArray(n) { i -> target.evaluate(xs[i]) }

        // Coarse grid search across pointer_speed, touch_slop, density
        val pStep = 2
        val sStep = (keySpace.touchSlopStep * 2).coerceAtLeast(2)
        val dStep = (keySpace.densityStep * 2).coerceAtLeast(20)

        var bestCombo = KeyCombo(
            pointerSpeed = baseline.pointerSpeed.coerceIn(keySpace.pointerSpeedMin, keySpace.pointerSpeedMax),
            touchSlop = baseline.touchSlop.coerceIn(keySpace.touchSlopMin, keySpace.touchSlopMax),
            density = baseline.density.coerceIn(keySpace.densityMin, keySpace.densityMax),
        )
        var bestMse = computeMse(xs, targetVals, bestCombo, baseline)

        var p = keySpace.pointerSpeedMin
        while (p <= keySpace.pointerSpeedMax) {
            var s = keySpace.touchSlopMin
            while (s <= keySpace.touchSlopMax) {
                var d = keySpace.densityMin
                while (d <= keySpace.densityMax) {
                    val combo = KeyCombo(p, s, d)
                    val mse = computeMse(xs, targetVals, combo, baseline)
                    if (mse < bestMse) {
                        bestMse = mse
                        bestCombo = combo
                    }
                    d += dStep
                }
                s += sStep
            }
            p += pStep
        }

        // Coordinate descent refinement at unit step
        repeat(3) {
            var improved = false
            for (np in (bestCombo.pointerSpeed - 2)..(bestCombo.pointerSpeed + 2)) {
                val cp = np.coerceIn(keySpace.pointerSpeedMin, keySpace.pointerSpeedMax)
                val cand = bestCombo.copy(pointerSpeed = cp)
                val mse = computeMse(xs, targetVals, cand, baseline)
                if (mse + 1e-7f < bestMse) {
                    bestMse = mse
                    bestCombo = cand
                    improved = true
                }
            }
            for (ns in (bestCombo.touchSlop - sStep)..(bestCombo.touchSlop + sStep) step keySpace.touchSlopStep.coerceAtLeast(1)) {
                val cs = ns.coerceIn(keySpace.touchSlopMin, keySpace.touchSlopMax)
                val cand = bestCombo.copy(touchSlop = cs)
                val mse = computeMse(xs, targetVals, cand, baseline)
                if (mse + 1e-7f < bestMse) {
                    bestMse = mse
                    bestCombo = cand
                    improved = true
                }
            }
            for (nd in (bestCombo.density - dStep)..(bestCombo.density + dStep) step keySpace.densityStep.coerceAtLeast(10)) {
                val cd = nd.coerceIn(keySpace.densityMin, keySpace.densityMax)
                val cand = bestCombo.copy(density = cd)
                val mse = computeMse(xs, targetVals, cand, baseline)
                if (mse + 1e-7f < bestMse) {
                    bestMse = mse
                    bestCombo = cand
                    improved = true
                }
            }
            if (!improved) return@repeat
        }

        val predicted = FloatArray(n) { i -> predictResponse(xs[i], bestCombo, baseline) }
        // Scale MSE into a human-meaningful 0..100 fidelity score (MSE ~0.05 => ~40, MSE ~0.0 => 100)
        val fidelity = (100f - (bestMse * 1100f)).roundToInt().coerceIn(0, 100)
        val needsHook = fidelity < HOOK_FIDELITY_THRESHOLD

        val deltas = listOf(
            KeyDelta(
                keyId = KEY_POINTER_SPEED,
                label = "pointer_speed",
                currentValue = baseline.pointerSpeed.toString(),
                targetValue = bestCombo.pointerSpeed.toString(),
                deltaLabel = signedDelta(bestCombo.pointerSpeed - baseline.pointerSpeed),
            ),
            KeyDelta(
                keyId = KEY_TOUCH_SLOP,
                label = "touch_slop",
                currentValue = baseline.touchSlop.toString(),
                targetValue = bestCombo.touchSlop.toString(),
                deltaLabel = signedDelta(bestCombo.touchSlop - baseline.touchSlop),
            ),
            KeyDelta(
                keyId = KEY_DENSITY,
                label = "wm_density",
                currentValue = baseline.density.toString(),
                targetValue = bestCombo.density.toString(),
                deltaLabel = signedDelta(bestCombo.density - baseline.density),
            ),
        )

        return CurveSolverResult(
            bestCombo = bestCombo,
            mse = bestMse,
            fidelityScore = fidelity,
            predictedCurve = predicted,
            targetCurve = targetVals,
            deltas = deltas,
            needsHook = needsHook,
            recommendation = if (needsHook) HOOK_RECOMMENDATION else null,
        )
    }

    /**
     * Empirical framework response model:
     * - pointer_speed scales overall gain exponentially (Android VelocityTracker-like feel)
     * - touch_slop shifts the deadzone threshold near low speed (higher slop = flatter start)
     * - density changes effective pixel-to-dp slope and curvature exponent
     */
    fun predictResponse(x: Float, combo: KeyCombo, baseline: BaselineCalibration): Float {
        val cx = x.coerceIn(0f, 1f)
        val deadzone = ((combo.touchSlop - 4f) / 140f).coerceIn(0f, 0.16f)
        if (cx <= deadzone) return 0f
        val activeX = ((cx - deadzone) / (1f - deadzone).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        val gain = 1f + (combo.pointerSpeed / 7f) * 0.42f
        val densityRatio = (baseline.density.coerceAtLeast(160).toFloat() / combo.density.coerceAtLeast(160).toFloat())
        val exponent = (1.0f + (combo.touchSlop - baseline.touchSlop) * 0.032f - (combo.pointerSpeed * 0.035f))
            .coerceIn(0.45f, 2.4f)
        return (activeX.pow(exponent) * gain * densityRatio).coerceIn(0f, 1f)
    }

    private fun computeMse(
        xs: FloatArray,
        target: FloatArray,
        combo: KeyCombo,
        baseline: BaselineCalibration,
    ): Float {
        var sumSq = 0f
        for (i in xs.indices) {
            val diff = predictResponse(xs[i], combo, baseline) - target[i]
            sumSq += diff * diff
        }
        return sumSq / xs.size
    }

    private fun signedDelta(delta: Int): String = when {
        delta > 0 -> "+$delta"
        else -> delta.toString()
    }
}
