package dev.tuner.app.core.lock

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

@Serializable
enum class AxisLockMode(val label: String) {
    Y_ONLY("Y-ONLY"),
    X_ONLY("X-ONLY"),
    BOTH("BOTH"),
}

@Serializable
enum class BandMode(val label: String) {
    CLAMP("CLAMP"),
    SNAP("SNAP"),
    SNAP_HOLD("SNAP+H"),
}

@Serializable
enum class EdgeBehavior(val label: String) {
    HOLD("HOLD"),
    RELEASE("REL"),
}

@Serializable
enum class EngageOn(val label: String) {
    RELEASE("REL"),
    THRESHOLD("THR"),
    MANUAL("MAN"),
}

/**
 * Player-defined fixed head-level band lock.
 * Coordinates (headY, centerX, tolerance) are normalized [0..1] screen fractions.
 * Non-root build: executes scripted gestures and settings-level approximations only.
 */
@Serializable
data class HeadLevelLock(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val headY: Float,
    val tolerance: Float = 0.06f,
    val centerX: Float = 0.5f,
    val deadband: Float = 0.0f,
    val axisLock: AxisLockMode = AxisLockMode.Y_ONLY,
    val bandMode: BandMode = BandMode.CLAMP,
    val edgeBehavior: EdgeBehavior = EdgeBehavior.HOLD,
    val engageOn: EngageOn = EngageOn.RELEASE,
    val returnMs: Int = 120,
    val returnSamples: Int = 10,
    val holdRepeatMs: Int = 32,
    val holdMs: Int = 600,
    val releaseOnNextDown: Boolean = true,
    val boundProfileId: String? = null,
    val trigger: TriggerType = TriggerType.BUTTON,
)

/**
 * Clamps normalized Y according to [HeadLevelLock] band mode and tolerance.
 * - CLAMP: free within [headY - tolerance, headY + tolerance]; outside clamps to nearest edge.
 *   When [deadband] > 0 and |y - headY| <= deadband, snaps to headY to suppress micro-jitter.
 * - SNAP / SNAP_HOLD: allows downward drag while finger is down; returns to headY on release.
 */
fun clampY(
    y: Float,
    lock: HeadLevelLock,
    fingerDown: Boolean = true,
): Float {
    if (lock.axisLock == AxisLockMode.X_ONLY) return y.coerceIn(0f, 1f)
    val clamped = y.coerceIn(0f, 1f)
    val head = lock.headY.coerceIn(0f, 1f)
    val tol = lock.tolerance.coerceIn(0f, 0.5f)
    val minY = (head - tol).coerceAtLeast(0f)
    val maxY = (head + tol).coerceAtMost(1f)

    return when (lock.bandMode) {
        BandMode.CLAMP -> {
            if (lock.deadband > 0f && abs(clamped - head) <= lock.deadband) {
                head
            } else {
                clamped.coerceIn(minY, maxY)
            }
        }
        BandMode.SNAP, BandMode.SNAP_HOLD -> {
            if (fingerDown) {
                // Allow downward movement (higher Y in Android coords) while finger is down;
                // prevent upward overshoot above headY - tolerance.
                if (clamped < minY) minY else clamped
            } else {
                head
            }
        }
    }
}

/**
 * Clamps normalized X when [AxisLockMode.BOTH] or [AxisLockMode.X_ONLY] is selected.
 * Leaves X untouched when [AxisLockMode.Y_ONLY].
 */
fun clampX(
    x: Float,
    lock: HeadLevelLock,
): Float {
    val cx = x.coerceIn(0f, 1f)
    return when (lock.axisLock) {
        AxisLockMode.Y_ONLY -> cx
        AxisLockMode.X_ONLY, AxisLockMode.BOTH -> {
            val center = lock.centerX.coerceIn(0f, 1f)
            val tol = lock.tolerance.coerceIn(0f, 0.5f)
            val minX = (center - tol).coerceAtLeast(0f)
            val maxX = (center + tol).coerceAtMost(1f)
            cx.coerceIn(minX, maxX)
        }
    }
}

/**
 * Returns true if normalized point (nx, ny) lies within the combat circle (plus optional margin).
 */
fun isInsideCombatZone(
    nx: Float,
    ny: Float,
    centerX: Float,
    centerY: Float,
    radius: Float,
    margin: Float = 0.0f,
): Boolean {
    return hypot(nx - centerX, ny - centerY) <= (radius + margin).coerceAtLeast(0f)
}

/**
 * Tracks active pointer IDs so only pointers that started inside the LockCircle combat zone
 * get clamped. Joystick / HUD pointers outside the circle pass through completely untouched.
 */
class PointerScopeTracker {
    private val clampedPointers = mutableSetOf<Int>()

    fun onDown(
        pointerId: Int,
        nx: Float,
        ny: Float,
        lock: HeadLevelLock,
        margin: Float = 0.01f,
    ): Pair<Float, Float> {
        val inside = isInsideCombatZone(nx, ny, lock.centerX, lock.headY, lock.tolerance, margin)
        return if (inside) {
            clampedPointers += pointerId
            val outY = clampY(ny, lock, fingerDown = true)
            val outX = clampX(nx, lock)
            outX to outY
        } else {
            clampedPointers -= pointerId
            nx to ny
        }
    }

    fun onMove(
        pointerId: Int,
        nx: Float,
        ny: Float,
        lock: HeadLevelLock,
    ): Pair<Float, Float> {
        if (pointerId !in clampedPointers) return nx to ny
        return clampX(nx, lock) to clampY(ny, lock, fingerDown = true)
    }

    fun onUp(pointerId: Int): Boolean {
        return clampedPointers.remove(pointerId)
    }

    fun isClamped(pointerId: Int): Boolean = pointerId in clampedPointers

    fun clear() {
        clampedPointers.clear()
    }
}

object HeadLevelMath {
    fun clampY(y: Float, lock: HeadLevelLock): Float {
        val lo = (lock.headY - lock.tolerance).coerceIn(0f, 1f)
        val hi = (lock.headY + lock.tolerance).coerceIn(0f, 1f)
        return when (lock.bandMode) {
            BandMode.CLAMP -> y.coerceIn(lo, hi)
            BandMode.SNAP, BandMode.SNAP_HOLD -> y // allowed while finger down
        }
    }

    fun clampX(x: Float, centerX: Float, radius: Float, lock: HeadLevelLock): Float {
        if (lock.axisLock != AxisLockMode.BOTH && lock.axisLock != AxisLockMode.X_ONLY) return x
        return x.coerceIn(centerX - radius, centerX + radius)
    }

    fun isInsideCircle(x: Float, y: Float, cx: Float, cy: Float, r: Float): Boolean {
        val dx = x - cx
        val dy = y - cy
        return dx * dx + dy * dy <= r * r
    }
}

