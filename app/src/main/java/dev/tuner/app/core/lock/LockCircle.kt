package dev.tuner.app.core.lock

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Normalized floating combat-zone lock circle.
 * Normalized [0..1] coordinates are source of truth; pixels are derived at use time.
 */
@Serializable
data class LockCircle(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "CIRCLE",
    val centerX: Float = 0.5f,
    val centerY: Float = 0.42f,
    val radius: Float = 0.06f,
    val axisLock: AxisLockMode = AxisLockMode.Y_ONLY,
    val bandMode: BandMode = BandMode.CLAMP,
    val edgeBehavior: EdgeBehavior = EdgeBehavior.HOLD,
    val engageOn: EngageOn = EngageOn.RELEASE,
    val returnMs: Int = 120,
    val holdMs: Int = 600,
    val visibleInGame: Boolean = true,
    val boundProfileId: String? = null,
    val deviceFingerprint: String = "0x0@0",
)

/**
 * Maps a [LockCircle] to its equivalent [HeadLevelLock] (headY = centerY, tolerance = radius).
 */
fun toHeadLevelLock(
    circle: LockCircle,
    screenW: Int = 1080,
    screenH: Int = 2400,
): HeadLevelLock {
    val _w = screenW.coerceAtLeast(1)
    val _h = screenH.coerceAtLeast(1)
    val normRadius = circle.radius.coerceIn(0.01f, 0.45f)
    return HeadLevelLock(
        id = circle.id,
        name = circle.name,
        headY = circle.centerY.coerceIn(0f, 1f),
        tolerance = normRadius,
        centerX = circle.centerX.coerceIn(0f, 1f),
        axisLock = circle.axisLock,
        bandMode = circle.bandMode,
        edgeBehavior = circle.edgeBehavior,
        engageOn = circle.engageOn,
        returnMs = circle.returnMs.coerceIn(16, 800),
        holdMs = circle.holdMs.coerceIn(0, 5000),
        boundProfileId = circle.boundProfileId,
    )
}

/**
 * Re-derives normalized coordinates via pixel projection and stamps the current display fingerprint.
 */
fun reDerive(
    circle: LockCircle,
    screenW: Int,
    screenH: Int,
    densityDpi: Int = 0,
): LockCircle {
    val w = screenW.coerceAtLeast(1).toFloat()
    val h = screenH.coerceAtLeast(1).toFloat()
    val pxX = (circle.centerX.coerceIn(0f, 1f) * w)
    val pxY = (circle.centerY.coerceIn(0f, 1f) * h)
    val nx = (pxX / w).coerceIn(0f, 1f)
    val ny = (pxY / h).coerceIn(0f, 1f)
    val r = circle.radius.coerceIn(0.01f, 0.45f)
    val fp = if (densityDpi > 0) fingerprint(screenW, screenH, densityDpi) else circle.deviceFingerprint
    return circle.copy(
        centerX = nx,
        centerY = ny,
        radius = r,
        deviceFingerprint = fp,
    )
}

fun fingerprint(screenW: Int, screenH: Int, density: Int): String = "${screenW}x${screenH}@${density}"

fun hasFingerprintMismatch(
    circle: LockCircle,
    screenW: Int,
    screenH: Int,
    density: Int,
): Boolean {
    if (circle.deviceFingerprint.isBlank() || circle.deviceFingerprint == "0x0@0") return false
    return circle.deviceFingerprint != fingerprint(screenW, screenH, density)
}

object LockCircleMath {
    fun fingerprint(w: Int, h: Int, density: Float): String =
        "${w}x${h}@${"%.2f".format(java.util.Locale.US, density)}"

    fun toHeadLevelLock(c: LockCircle, screenW: Int, screenH: Int): HeadLevelLock =
        HeadLevelLock(
            id = c.id,
            name = "circle-${c.id}",
            headY = c.centerY,
            tolerance = c.radius,
            centerX = c.centerX,
            axisLock = c.axisLock,
            bandMode = c.bandMode,
            edgeBehavior = c.edgeBehavior,
            engageOn = c.engageOn,
            returnMs = c.returnMs,
            holdMs = c.holdMs,
            boundProfileId = c.boundProfileId,
        )

    fun reDerive(c: LockCircle, screenW: Int, screenH: Int, density: Float): LockCircle {
        val fp = fingerprint(screenW, screenH, density)
        return if (fp == c.deviceFingerprint) c
        else c.copy(deviceFingerprint = fp)
    }

    fun centerPx(c: LockCircle, w: Int, h: Int): Pair<Float, Float> =
        c.centerX * w to c.centerY * h

    fun radiusPx(c: LockCircle, w: Int, h: Int): Float =
        c.radius * minOf(w, h)
}

