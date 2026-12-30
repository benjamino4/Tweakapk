package dev.tuner.app.core.curve

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Per-zone steepness multipliers for curve shaping:
 * - [start]: zone t in [0.0, 0.2)
 * - [mid]: zone t in [0.2, 0.8)
 * - [end]: zone t in [0.8, 1.0]
 * Each multiplier is clamped to 0.5..2.0 and bends strictly its own zone while preserving continuity.
 */
@Serializable
data class CurvePhase(
    val start: Float = 1.0f,
    val mid: Float = 1.0f,
    val end: Float = 1.0f,
) {
    fun clamped(): CurvePhase = CurvePhase(
        start = start.coerceIn(0.5f, 2.0f),
        mid = mid.coerceIn(0.5f, 2.0f),
        end = end.coerceIn(0.5f, 2.0f),
    )

    fun formatCompact(): String =
        "${"%.1f".format(start.coerceIn(0.5f, 2.0f))}/${"%.1f".format(mid.coerceIn(0.5f, 2.0f))}/${"%.1f".format(end.coerceIn(0.5f, 2.0f))}"
}

/**
 * Control point for a piecewise response curve in normalized [0..1] space.
 * Handles (hIn, hOut) are stored in normalized curve coordinates.
 */
@Serializable
data class CurvePoint(
    val x: Float,
    val y: Float,
    val hInX: Float = x,
    val hInY: Float = y,
    val hOutX: Float = x,
    val hOutY: Float = y,
) {
    fun clamped(lockX: Float? = null): CurvePoint {
        val cx = (lockX ?: x).coerceIn(0f, 1f)
        val cy = y.coerceIn(0f, 1f)
        return copy(
            x = cx,
            y = cy,
            hInX = hInX.coerceIn(0f, 1f),
            hInY = hInY.coerceIn(0f, 1f),
            hOutX = hOutX.coerceIn(0f, 1f),
            hOutY = hOutY.coerceIn(0f, 1f),
        )
    }
}

@Serializable
enum class CurvePreset(val label: String) {
    LINEAR("LIN"),
    EASE_IN("EIN"),
    EASE_OUT("EOUT"),
    S_CURVE("S-CV"),
    POWER("PWR"),
    JUMP("JMP"),
    NATURAL("NAT"),
    CUSTOM("CUST"),
}

/**
 * Piecewise monotone cubic Hermite response curve mapping normalized input speed [0..1] -> output speed [0..1].
 * Pure Kotlin, serializable, zero Android dependencies.
 */
@Serializable
data class CurveModel(
    val preset: CurvePreset = CurvePreset.LINEAR,
    val points: List<CurvePoint> = defaultPointsFor(CurvePreset.LINEAR),
    val tension: Float = 0.65f,
    val gamma: Float = 1.0f,
) {
    init {
        require(points.size >= 2) { "CurveModel requires at least 2 points" }
    }

    private fun sortedPoints(): List<CurvePoint> = points.sortedBy { it.x }

    /**
     * Evaluates the base curve at normalized input progress x in [0..1].
     * Uses Fritsch-Carlson monotone piecewise cubic Hermite interpolation through all control points
     * (blended with linear segments via [tension] smoothness), then applies [gamma] shaping.
     */
    fun evaluate(x: Float): Float {
        val cx = x.coerceIn(0f, 1f)
        val pts = sortedPoints()
        if (cx <= pts.first().x) return applyGamma(pts.first().y.coerceIn(0f, 1f))
        if (cx >= pts.last().x) return applyGamma(pts.last().y.coerceIn(0f, 1f))

        // Preserve legacy 2-point curved Bezier presets loaded from older saved profiles.
        if (pts.size == 2 && preset != CurvePreset.LINEAR && hasNonCollinearHandles(pts[0], pts[1])) {
            val p0 = pts[0]
            val p1 = pts[1]
            val t = solveBezierT(cx, p0.x, p0.hOutX, p1.hInX, p1.x, tension)
            val rawY = cubicBezier(
                t = t,
                p0 = p0.y,
                c1 = lerpTension(p0.y, p0.hOutY, tension),
                c2 = lerpTension(p1.y, p1.hInY, tension),
                p3 = p1.y,
            ).coerceIn(0f, 1f)
            return applyGamma(rawY)
        }

        val rawY = evaluateMonotoneHermite(cx, pts, tension).coerceIn(0f, 1f)
        return applyGamma(rawY)
    }

    /**
     * Evaluates the shaped response at input [t] with:
     * - [deadzone]: returns strictly 0f when t <= deadzone.endInclusive
     * - [phases]: per-zone steepness multipliers (START 0..0.2, MID 0.2..0.8, END 0.8..1.0)
     * - [gain]: multiplier before limit clamp (0.05..50.00)
     * - [limit]: output clamp after gain (0.10..10.00)
     */
    fun evaluate(
        t: Float,
        phases: CurvePhase,
        deadzone: ClosedFloatingPointRange<Float> = 0f..0f,
        gain: Float = 1.0f,
        limit: Float = 1.5f,
    ): Float {
        val ct = t.coerceIn(0f, 1f)
        val dzEnd = deadzone.endInclusive.coerceIn(0f, 0.50f)
        if (dzEnd > 0f && ct <= dzEnd) return 0f
        val remapped = if (dzEnd > 0f) {
            ((ct - dzEnd) / (1f - dzEnd).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        } else {
            ct
        }
        val phased = evaluateWithPhases(remapped, phases.clamped())
        val gained = phased * gain.coerceIn(0.05f, 50.00f)
        val lim = limit.coerceIn(0.10f, 10.00f)
        return gained.coerceIn(0f, lim)
    }

    /**
     * Evaluates phase-bent curve in normalized [0..1] space so changing START only bends [0..0.2],
     * MID only bends [0.2..0.8], and END only bends [0.8..1.0] while keeping zone boundaries continuous.
     */
    private fun evaluateWithPhases(u: Float, phases: CurvePhase): Float {
        val cu = u.coerceIn(0f, 1f)
        val (a, b, mul) = when {
            cu < 0.2f -> Triple(0f, 0.2f, phases.start)
            cu < 0.8f -> Triple(0.2f, 0.8f, phases.mid)
            else -> Triple(0.8f, 1.0f, phases.end)
        }
        val yA = evaluate(a)
        val yB = evaluate(b)
        val localT = ((cu - a) / (b - a).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        val exponent = (1f / mul.coerceIn(0.5f, 2.0f))
        val warped = if (abs(exponent - 1f) < 1e-3f) localT else localT.pow(exponent)
        return (yA + (yB - yA) * warped).coerceIn(0f, 1f)
    }

    /**
     * Estimates first derivative dy/dx at x using central finite differences.
     */
    fun derivative(x: Float): Float {
        val eps = 0.008f
        val x0 = (x - eps).coerceIn(0f, 1f)
        val x1 = (x + eps).coerceIn(0f, 1f)
        val dx = (x1 - x0).coerceAtLeast(1e-5f)
        return (evaluate(x1) - evaluate(x0)) / dx
    }

    /**
     * Estimates first derivative dy/dt of the fully shaped curve (with deadzone, phases, gain, limit).
     */
    fun derivative(
        t: Float,
        phases: CurvePhase,
        deadzone: ClosedFloatingPointRange<Float> = 0f..0f,
        gain: Float = 1.0f,
        limit: Float = 2.0f,
    ): Float {
        val eps = 0.01f
        val t0 = (t - eps).coerceIn(0f, 1f)
        val t1 = (t + eps).coerceIn(0f, 1f)
        val dt = (t1 - t0).coerceAtLeast(1e-5f)
        return (evaluate(t1, phases, deadzone, gain, limit) - evaluate(t0, phases, deadzone, gain, limit)) / dt
    }

    /**
     * Recommends a sensible sample count for scripted injection based on curve curvature.
     */
    fun toSampleCount(): Int {
        var totalCurvature = 0f
        val steps = 32
        var prevD = derivative(0f)
        for (i in 1..steps) {
            val d = derivative(i.toFloat() / steps)
            totalCurvature += abs(d - prevD)
            prevD = d
        }
        val base = 20 + (totalCurvature * 4f).roundToInt() + (points.size - 2).coerceAtLeast(0) * 4
        return base.coerceIn(16, 80)
    }

    fun toLookupTable(size: Int = 64): FloatArray {
        val n = size.coerceAtLeast(2)
        return FloatArray(n) { i -> evaluate(i.toFloat() / (n - 1)) }
    }

    fun withUpdatedPoint(index: Int, updated: CurvePoint): CurveModel {
        val sorted = sortedPoints()
        if (index !in sorted.indices) return this
        val isFirst = index == 0
        val isLast = index == sorted.lastIndex
        val lockX = when {
            isFirst -> 0f
            isLast -> 1f
            else -> null
        }
        val minX = if (isFirst) 0f else sorted[index - 1].x + 0.02f
        val maxX = if (isLast) 1f else sorted[index + 1].x - 0.02f
        val old = sorted[index]
        val movedX = lockX ?: updated.x.coerceIn(minX.coerceAtMost(maxX), maxX.coerceAtLeast(minX))
        val movedY = updated.y.coerceIn(0f, 1f)
        val dx = movedX - old.x
        val dy = movedY - old.y
        val next = sorted.toMutableList()
        next[index] = CurvePoint(
            x = movedX,
            y = movedY,
            hInX = (old.hInX + dx).coerceIn(0f, movedX),
            hInY = (old.hInY + dy).coerceIn(0f, 1f),
            hOutX = (old.hOutX + dx).coerceIn(movedX, 1f),
            hOutY = (old.hOutY + dy).coerceIn(0f, 1f),
        )
        return copy(preset = CurvePreset.CUSTOM, points = next)
    }

    fun withUpdatedHandle(index: Int, isOutHandle: Boolean, hx: Float, hy: Float): CurveModel {
        val sorted = sortedPoints()
        if (index !in sorted.indices) return this
        val p = sorted[index]
        val next = sorted.toMutableList()
        next[index] = if (isOutHandle) {
            p.copy(hOutX = hx.coerceIn(p.x, 1f), hOutY = hy.coerceIn(0f, 1f))
        } else {
            p.copy(hInX = hx.coerceIn(0f, p.x), hInY = hy.coerceIn(0f, 1f))
        }
        return copy(preset = CurvePreset.CUSTOM, points = next)
    }

    fun addPoint(x: Float, y: Float): CurveModel {
        val sorted = sortedPoints()
        if (sorted.size >= MAX_POINTS) return this
        val cx = x.coerceIn(0.04f, 0.96f)
        val cy = y.coerceIn(0f, 1f)
        if (sorted.any { abs(it.x - cx) < 0.04f }) return this
        val hSpan = 0.08f
        val pt = CurvePoint(
            x = cx,
            y = cy,
            hInX = (cx - hSpan).coerceIn(0f, cx),
            hInY = cy,
            hOutX = (cx + hSpan).coerceIn(cx, 1f),
            hOutY = cy,
        )
        return copy(preset = CurvePreset.CUSTOM, points = (sorted + pt).sortedBy { it.x })
    }

    fun removePoint(index: Int): CurveModel {
        val sorted = sortedPoints()
        if (sorted.size <= 2 || index <= 0 || index >= sorted.lastIndex) return this
        val next = sorted.toMutableList().apply { removeAt(index) }
        return copy(preset = CurvePreset.CUSTOM, points = next)
    }

    private fun applyGamma(y: Float): Float {
        val g = gamma.coerceIn(0.25f, 4.0f)
        return if (abs(g - 1f) < 1e-4f) {
            y.coerceIn(0f, 1f)
        } else {
            y.coerceIn(0f, 1f).pow(g).coerceIn(0f, 1f)
        }
    }

    companion object {
        const val MAX_POINTS = 6

        fun fromPoints(points: List<CurvePoint>, smoothness: Float = 0.65f, preset: CurvePreset = CurvePreset.CUSTOM): CurveModel {
            val safe = if (points.size >= 2) points.take(MAX_POINTS).sortedBy { it.x } else defaultPointsFor(CurvePreset.LINEAR)
            return CurveModel(
                preset = preset,
                points = safe,
                tension = smoothness.coerceIn(0f, 1f),
                gamma = 1.0f,
            )
        }

        /**
         * Evaluates horizontal (X) and vertical (Y) response independently for a [GraphTuneState].
         * Supports splitXY point sets, per-axis deadzone, phase multipliers, gains, and output limit clamp.
         */
        fun evaluateSplit(t: Float, state: GraphTuneState): Pair<Float, Float> {
            val xModel = fromPoints(state.effectiveXPoints(), state.smoothness)
            val yModel = fromPoints(state.effectiveYPoints(), state.smoothness)
            val outX = xModel.evaluate(
                t = t,
                phases = state.phases,
                deadzone = state.effectiveXDeadzone(),
                gain = state.xGain,
                limit = state.effectiveXLimit(),
            )
            val outY = yModel.evaluate(
                t = t,
                phases = state.phases,
                deadzone = state.effectiveYDeadzone(),
                gain = state.yGain,
                limit = state.effectiveYLimit(),
            )
            return outX to outY
        }

        fun evaluateNormalizedAxis(t: Float, state: GraphTuneState, isY: Boolean): Float {
            val model = fromPoints(if (isY) state.effectiveYPoints() else state.effectiveXPoints(), state.smoothness)
            return model.evaluate(
                t = t,
                phases = state.phases,
                deadzone = if (isY) state.effectiveYDeadzone() else state.effectiveXDeadzone(),
                gain = 1.0f,
                limit = if (isY) state.effectiveYLimit() else state.effectiveXLimit(),
            )
        }

        fun fromPreset(preset: CurvePreset): CurveModel = CurveModel(
            preset = preset,
            points = defaultPointsFor(preset),
            tension = when (preset) {
                CurvePreset.LINEAR -> 0f
                CurvePreset.NATURAL -> 0.70f
                CurvePreset.JUMP -> 0.50f
                CurvePreset.EASE_OUT -> 0.85f
                CurvePreset.S_CURVE -> 0.85f
                CurvePreset.EASE_IN -> 0.85f
                else -> 0.65f
            },
            gamma = when (preset) {
                CurvePreset.POWER -> 1.8f
                else -> 1.0f
            },
        )

        fun recoilHeavyPoints(): List<CurvePoint> = listOf(
            CurvePoint(0f, 0f, 0f, 0f, 0.08f, 0.05f),
            CurvePoint(0.22f, 0.18f, 0.14f, 0.10f, 0.36f, 0.42f),
            CurvePoint(0.55f, 0.76f, 0.42f, 0.62f, 0.74f, 0.90f),
            CurvePoint(1f, 1f, 0.84f, 0.96f, 1f, 1f),
        )

        fun defaultPointsFor(preset: CurvePreset): List<CurvePoint> = when (preset) {
            CurvePreset.LINEAR -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.25f, 0.25f),
                CurvePoint(1f, 1f, 0.75f, 0.75f, 1f, 1f),
            )
            CurvePreset.EASE_IN -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.14f, 0.03f),
                CurvePoint(0.36f, 0.12f, 0.24f, 0.07f, 0.48f, 0.18f),
                CurvePoint(0.72f, 0.44f, 0.60f, 0.31f, 0.84f, 0.64f),
                CurvePoint(1f, 1f, 0.88f, 0.78f, 1f, 1f),
            )
            CurvePreset.EASE_OUT -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.10f, 0.26f),
                CurvePoint(0.28f, 0.56f, 0.18f, 0.42f, 0.40f, 0.69f),
                CurvePoint(0.64f, 0.88f, 0.52f, 0.81f, 0.78f, 0.94f),
                CurvePoint(1f, 1f, 0.88f, 0.97f, 1f, 1f),
            )
            CurvePreset.S_CURVE -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.12f, 0.04f),
                CurvePoint(0.28f, 0.14f, 0.18f, 0.07f, 0.40f, 0.28f),
                CurvePoint(0.72f, 0.86f, 0.60f, 0.72f, 0.84f, 0.94f),
                CurvePoint(1f, 1f, 0.88f, 0.96f, 1f, 1f),
            )
            CurvePreset.POWER -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.18f, 0.18f),
                CurvePoint(0.50f, 0.50f, 0.35f, 0.35f, 0.65f, 0.65f),
                CurvePoint(1f, 1f, 0.82f, 0.82f, 1f, 1f),
            )
            CurvePreset.JUMP -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.14f, 0.04f),
                CurvePoint(0.35f, 0.12f, 0.22f, 0.08f, 0.44f, 0.38f),
                CurvePoint(0.60f, 0.88f, 0.50f, 0.72f, 0.74f, 0.93f),
                CurvePoint(1f, 1f, 0.86f, 0.97f, 1f, 1f),
            )
            CurvePreset.NATURAL -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.16f, 0.12f),
                CurvePoint(0.45f, 0.38f, 0.30f, 0.25f, 0.62f, 0.54f),
                CurvePoint(1f, 1f, 0.82f, 0.84f, 1f, 1f),
            )
            CurvePreset.CUSTOM -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.18f, 0.22f),
                CurvePoint(0.50f, 0.62f, 0.34f, 0.46f, 0.66f, 0.76f),
                CurvePoint(1f, 1f, 0.82f, 0.88f, 1f, 1f),
            )
        }

        private fun hasNonCollinearHandles(p0: CurvePoint, p1: CurvePoint): Boolean {
            val dx = (p1.x - p0.x).coerceAtLeast(1e-4f)
            val slope = (p1.y - p0.y) / dx
            val outExpectedY = p0.y + slope * (p0.hOutX - p0.x)
            val inExpectedY = p1.y + slope * (p1.hInX - p1.x)
            return abs(p0.hOutY - outExpectedY) > 0.04f || abs(p1.hInY - inExpectedY) > 0.04f
        }

        /**
         * Fritsch-Carlson monotone piecewise cubic Hermite interpolation through all sorted points.
         * Smoothness ([tension] in 0..1) blends smoothly between piecewise linear (0) and full
         * monotone cubic (1) while remaining pinned through every control point without overshoot.
         */
        private fun evaluateMonotoneHermite(
            x: Float,
            pts: List<CurvePoint>,
            tension: Float,
        ): Float {
            val n = pts.size
            if (n < 2) return pts.firstOrNull()?.y ?: x

            val segCount = n - 1
            val h = FloatArray(segCount)
            val delta = FloatArray(segCount)
            for (k in 0 until segCount) {
                val dx = (pts[k + 1].x - pts[k].x).coerceAtLeast(1e-5f)
                h[k] = dx
                delta[k] = (pts[k + 1].y - pts[k].y) / dx
            }

            val m = FloatArray(n)
            m[0] = delta[0]
            m[n - 1] = delta[segCount - 1]
            for (i in 1 until n - 1) {
                val d0 = delta[i - 1]
                val d1 = delta[i]
                if (d0 * d1 <= 0f) {
                    m[i] = 0f
                } else {
                    val w1 = 2f * h[i] + h[i - 1]
                    val w2 = h[i] + 2f * h[i - 1]
                    m[i] = (w1 + w2) / (w1 / d0 + w2 / d1)
                }
            }

            for (k in 0 until segCount) {
                val dk = delta[k]
                if (abs(dk) < 1e-6f) {
                    m[k] = 0f
                    m[k + 1] = 0f
                } else {
                    val alpha = m[k] / dk
                    val beta = m[k + 1] / dk
                    val sq = alpha * alpha + beta * beta
                    if (sq > 9f) {
                        val tau = 3f / sqrt(sq)
                        m[k] = tau * alpha * dk
                        m[k + 1] = tau * beta * dk
                    }
                }
            }

            val segIdx = pts.indices.firstOrNull { i ->
                i < segCount && x >= pts[i].x && x <= pts[i + 1].x
            } ?: (segCount - 1)

            val p0 = pts[segIdx]
            val p1 = pts[segIdx + 1]
            val hk = h[segIdx]
            val t = ((x - p0.x) / hk).coerceIn(0f, 1f)
            val t2 = t * t
            val t3 = t2 * t

            val h00 = 2f * t3 - 3f * t2 + 1f
            val h10 = t3 - 2f * t2 + t
            val h01 = -2f * t3 + 3f * t2
            val h11 = t3 - t2

            val hermiteY = h00 * p0.y + h10 * hk * m[segIdx] + h01 * p1.y + h11 * hk * m[segIdx + 1]
            val linearY = p0.y + (p1.y - p0.y) * t
            val smooth = tension.coerceIn(0f, 1f)
            return linearY + (hermiteY - linearY) * smooth
        }

        private fun lerpTension(anchor: Float, handle: Float, tension: Float): Float {
            val scale = (tension * 2f).coerceIn(0f, 1.8f)
            return (anchor + (handle - anchor) * scale).coerceIn(0f, 1f)
        }

        private fun cubicBezier(t: Float, p0: Float, c1: Float, c2: Float, p3: Float): Float {
            val u = 1f - t
            return u * u * u * p0 +
                3f * u * u * t * c1 +
                3f * u * t * t * c2 +
                t * t * t * p3
        }

        private fun solveBezierT(
            targetX: Float,
            p0x: Float,
            rawC1x: Float,
            rawC2x: Float,
            p3x: Float,
            tension: Float,
        ): Float {
            val c1x = lerpTension(p0x, rawC1x, tension).coerceIn(p0x, p3x)
            val c2x = lerpTension(p3x, rawC2x, tension).coerceIn(p0x, p3x)
            var lo = 0f
            var hi = 1f
            repeat(18) {
                val mid = (lo + hi) * 0.5f
                val x = cubicBezier(mid, p0x, c1x, c2x, p3x)
                if (x < targetX) lo = mid else hi = mid
            }
            return (lo + hi) * 0.5f
        }
    }
}
