package dev.tuner.app.core.lock

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure script generators for snap-back return, stationary hold (no UP), and tap-at-head.
 * All coordinates are absolute screen pixels. Zero Android dependencies.
 */
object SnapBack {

    /**
     * Generates ease-out cubic MOVE samples from [fromY] back to [headY] with X strictly unchanged.
     * Always ends exactly at ([x], [headY]).
     */
    fun buildReturnScript(
        fromY: Float,
        headY: Float,
        returnMs: Int = 120,
        samples: Int = 10,
        x: Float,
    ): List<String> {
        val count = samples.coerceAtLeast(1)
        val ix = x.roundToInt()
        val endY = headY.roundToInt()
        val delta = headY - fromY
        val out = ArrayList<String>(count)
        for (i in 1..count) {
            val t = i.toFloat() / count
            // Ease-out cubic: 1 - (1 - t)^3
            val eased = (1f - (1f - t).pow(3)).coerceIn(0f, 1f)
            val py = if (i == count) endY else (fromY + delta * eased).roundToInt()
            out += "input motionevent MOVE $ix $py"
        }
        return out
    }

    /**
     * Generates repeated stationary MOVE events at ([x], [headY]) with NO UP event.
     * Optional [jitterPx] applies subtle ±1px horizontal micro-jitter below deadband.
     */
    fun buildHoldScript(
        x: Float,
        headY: Float,
        holdMs: Int = 600,
        holdRepeatMs: Int = 32,
        jitterPx: Int = 0,
        random: Random? = null,
    ): List<String> {
        if (holdMs <= 0) return emptyList()
        val step = holdRepeatMs.coerceAtLeast(8)
        val count = (holdMs / step).coerceAtLeast(1)
        val baseX = x.roundToInt()
        val hy = headY.roundToInt()
        val j = jitterPx.coerceIn(0, 1)
        return List(count) {
            val jx = if (j > 0 && random != null) baseX + random.nextInt(-j, j + 1) else baseX
            "input motionevent MOVE $jx $hy"
        }
    }

    /**
     * Generates a single DOWN + UP tap at ([x], [headY]).
     */
    fun buildTapAtHead(x: Float, headY: Float): List<String> {
        val ix = x.roundToInt()
        val iy = headY.roundToInt()
        return listOf(
            "input motionevent DOWN $ix $iy",
            "input motionevent UP $ix $iy",
        )
    }

    /**
     * Humanizes hold repeat interval by ±8ms (clamped >= 8ms).
     */
    fun humanizedHoldDelayMs(baseMs: Int, random: Random = Random.Default): Long {
        val base = baseMs.coerceAtLeast(8)
        val offset = random.nextInt(-8, 9)
        return (base + offset).coerceAtLeast(8).toLong()
    }

    /**
     * Computes step delay between return samples derived from returnMs / samples.
     */
    fun returnStepDelayMs(returnMs: Int, samples: Int): Long {
        val s = samples.coerceAtLeast(1)
        return (returnMs.coerceAtLeast(8) / s).coerceAtLeast(4).toLong()
    }
}
