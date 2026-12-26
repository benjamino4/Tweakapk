package dev.tuner.app.core.lock

import dev.tuner.app.core.curve.GestureClass
import kotlinx.serialization.Serializable
import java.util.UUID

const val INPUT_SHAPER_COMPLIANCE_TEXT =
    "This tool shapes Android input events only. It does not read, modify, or interact with game files or memory, and it does not capture the screen to detect enemies. Locks and circles are placed by you and are fixed. Live clamping of your finger and tap-through require HOOK tier (root + LSPosed). Non-root clamps scripted gestures only. Moving targets are tracked by your horizontal input; the band only prevents vertical drift. Headshot consistency depends on your placement and practice. Any feature that reads game state or screen to auto-aim is cheating and is not included."

val LOCK_HONEST_LIMITS: List<String> = listOf(
    "Circle/lock is player-placed and fixed. No enemy detection.",
    "Live finger clamp + tap-through need HOOK tier (root).",
    "Stationary touch may time out; watchdog releases.",
    "Re-calibrate per weapon/engagement and after display change.",
    "Game sensitivity still applies on top of shaping.",
    "HOOK tier: per-app, fragile across updates, anti-cheat policy is the game's call; not guaranteed undetected.",
)

@Serializable
enum class LockMode(val label: String) {
    ABSOLUTE("ABS"),
    RELATIVE("REL"),
    PERCENTAGE("PCT"),
}

@Serializable
enum class TriggerType(val label: String) {
    BUTTON("BTN"),
    GESTURE("GEST"),
    KEY_CHORD("KEY"),
    HOOK("HOOK"),
}

/**
 * Player-placed fixed-endpoint touch gesture target.
 * Coordinates are interpreted according to [mode]:
 * - ABSOLUTE: screen pixels (x, y)
 * - RELATIVE: delta pixels from start point (dx, dy)
 * - PERCENTAGE: normalized [0..1] screen fraction (survives density/resolution changes)
 */
@Serializable
data class LockPoint(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mode: LockMode = LockMode.PERCENTAGE,
    val x: Float,
    val y: Float,
    val holdMs: Int = 0,
    val holdRepeatMs: Int = 32,
    val approachEase: Boolean = true,
    val trigger: TriggerType = TriggerType.BUTTON,
    val boundProfileId: String? = null,
    val gestureClass: GestureClass = GestureClass.DRAG,
) {
    /**
     * Resolves the target endpoint in absolute screen pixels, clamped strictly within display bounds.
     */
    fun resolvePixelCoords(
        startPoint: Pair<Float, Float>,
        screenWidth: Int,
        screenHeight: Int,
    ): Pair<Float, Float> {
        val w = screenWidth.coerceAtLeast(1).toFloat()
        val h = screenHeight.coerceAtLeast(1).toFloat()
        val raw = when (mode) {
            LockMode.ABSOLUTE -> x to y
            LockMode.RELATIVE -> (startPoint.first + x) to (startPoint.second + y)
            LockMode.PERCENTAGE -> denormalizeFromPercentage(x, y, screenWidth, screenHeight)
        }
        return raw.first.coerceIn(0f, w) to raw.second.coerceIn(0f, h)
    }

    /**
     * Converts this lock to a PERCENTAGE representation so it re-derives cleanly across config changes.
     */
    fun renormalized(
        oldWidth: Int,
        oldHeight: Int,
        newWidth: Int,
        newHeight: Int,
    ): LockPoint {
        if (mode != LockMode.PERCENTAGE) return this
        val (px, py) = denormalizeFromPercentage(x, y, oldWidth, oldHeight)
        val (nx, ny) = normalizeToPercentage(px, py, newWidth, newHeight)
        return copy(x = nx, y = ny)
    }

    companion object {
        fun normalizeToPercentage(
            pxX: Float,
            pxY: Float,
            screenWidth: Int,
            screenHeight: Int,
        ): Pair<Float, Float> {
            val w = screenWidth.coerceAtLeast(1).toFloat()
            val h = screenHeight.coerceAtLeast(1).toFloat()
            return (pxX / w).coerceIn(0f, 1f) to (pxY / h).coerceIn(0f, 1f)
        }

        fun denormalizeFromPercentage(
            normX: Float,
            normY: Float,
            screenWidth: Int,
            screenHeight: Int,
        ): Pair<Float, Float> {
            val w = screenWidth.coerceAtLeast(1).toFloat()
            val h = screenHeight.coerceAtLeast(1).toFloat()
            return (normX.coerceIn(0f, 1f) * w) to (normY.coerceIn(0f, 1f) * h)
        }
    }
}
