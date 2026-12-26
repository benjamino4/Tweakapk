package dev.tuner.app.core.curve

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Control point for a piecewise cubic Bezier response curve in normalized [0..1] space.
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
 * Piecewise cubic Bezier response curve mapping normalized input speed [0..1] -> output speed [0..1].
 * Pure Kotlin, serializable, zero Android dependencies.
 */
@Serializable
data class CurveModel(
    val preset: CurvePreset = CurvePreset.LINEAR,
    val points: List<CurvePoint> = defaultPointsFor(CurvePreset.LINEAR),
    val tension: Float = 0.35f,
    val gamma: Float = 1.0f,
) {
    init {
        require(points.size >= 2) { "CurveModel requires at least 2 points" }
    }

    private fun sortedPoints(): List<CurvePoint> = points.sortedBy { it.x }

    /**
     * Evaluates the curve at normalized input speed x in [0..1].
     * Uses monotone bisection on each cubic Bezier segment's X(t), then applies gamma shaping.
     */
    fun evaluate(x: Float): Float {
        val cx = x.coerceIn(0f, 1f)
        val pts = sortedPoints()
        if (cx <= pts.first().x) return applyGamma(pts.first().y.coerceIn(0f, 1f))
        if (cx >= pts.last().x) return applyGamma(pts.last().y.coerceIn(0f, 1f))

        val segIdx = pts.indices.firstOrNull { i ->
            i < pts.lastIndex && cx >= pts[i].x && cx <= pts[i + 1].x
        } ?: (pts.lastIndex - 1)

        val p0 = pts[segIdx]
        val p1 = pts[segIdx + 1]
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

    /**
     * Estimates first derivative dy/dx at x using central finite differences.
     */
    fun derivative(x: Float): Float {
        val eps = 0.005f
        val x0 = (x - eps).coerceIn(0f, 1f)
        val x1 = (x + eps).coerceIn(0f, 1f)
        val dx = (x1 - x0).coerceAtLeast(1e-5f)
        return (evaluate(x1) - evaluate(x0)) / dx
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
        if (index !in points.indices) return this
        val sorted = sortedPoints()
        val isFirst = index == 0
        val isLast = index == sorted.lastIndex
        val lockX = when {
            isFirst -> 0f
            isLast -> 1f
            else -> null
        }
        val minX = if (isFirst) 0f else sorted[index - 1].x + 0.02f
        val maxX = if (isLast) 1f else sorted[index + 1].x - 0.02f
        val dx = updated.x - sorted[index].x
        val dy = updated.y - sorted[index].y
        val next = sorted.toMutableList()
        val moved = if (lockX != null) {
            updated.clamped(lockX = lockX)
        } else {
            val clampedX = updated.x.coerceIn(minX.coerceAtMost(maxX), maxX.coerceAtLeast(minX))
            val clampedY = updated.y.coerceIn(0f, 1f)
            CurvePoint(
                x = clampedX,
                y = clampedY,
                hInX = (sorted[index].hInX + dx).coerceIn(0f, 1f),
                hInY = (sorted[index].hInY + dy).coerceIn(0f, 1f),
                hOutX = (sorted[index].hOutX + dx).coerceIn(0f, 1f),
                hOutY = (sorted[index].hOutY + dy).coerceIn(0f, 1f),
            )
        }
        next[index] = moved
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
        if (sorted.size >= 8) return this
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
        fun fromPreset(preset: CurvePreset): CurveModel = CurveModel(
            preset = preset,
            points = defaultPointsFor(preset),
            tension = when (preset) {
                CurvePreset.LINEAR -> 0f
                CurvePreset.NATURAL -> 0.55f
                CurvePreset.JUMP -> 0.25f
                else -> 0.5f
            },
            gamma = when (preset) {
                CurvePreset.POWER -> 1.8f
                else -> 1.0f
            },
        )

        fun defaultPointsFor(preset: CurvePreset): List<CurvePoint> = when (preset) {
            CurvePreset.LINEAR -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.33f, 0.33f),
                CurvePoint(1f, 1f, 0.67f, 0.67f, 1f, 1f),
            )
            CurvePreset.EASE_IN -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.42f, 0f),
                CurvePoint(1f, 1f, 0.8f, 0.65f, 1f, 1f),
            )
            CurvePreset.EASE_OUT -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.16f, 0.55f),
                CurvePoint(1f, 1f, 0.58f, 1f, 1f, 1f),
            )
            CurvePreset.S_CURVE -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.45f, 0.02f),
                CurvePoint(1f, 1f, 0.55f, 0.98f, 1f, 1f),
            )
            CurvePreset.POWER -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.35f, 0.35f),
                CurvePoint(0.5f, 0.5f, 0.35f, 0.35f, 0.65f, 0.65f),
                CurvePoint(1f, 1f, 0.72f, 0.72f, 1f, 1f),
            )
            CurvePreset.JUMP -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.25f, 0.05f),
                CurvePoint(0.35f, 0.12f, 0.22f, 0.08f, 0.42f, 0.72f),
                CurvePoint(0.6f, 0.88f, 0.48f, 0.82f, 0.78f, 0.94f),
                CurvePoint(1f, 1f, 0.88f, 0.98f, 1f, 1f),
            )
            CurvePreset.NATURAL -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.22f, 0.12f),
                CurvePoint(0.45f, 0.38f, 0.28f, 0.24f, 0.65f, 0.58f),
                CurvePoint(1f, 1f, 0.78f, 0.92f, 1f, 1f),
            )
            CurvePreset.CUSTOM -> listOf(
                CurvePoint(0f, 0f, 0f, 0f, 0.28f, 0.18f),
                CurvePoint(0.5f, 0.5f, 0.36f, 0.38f, 0.64f, 0.68f),
                CurvePoint(1f, 1f, 0.74f, 0.9f, 1f, 1f),
            )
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
