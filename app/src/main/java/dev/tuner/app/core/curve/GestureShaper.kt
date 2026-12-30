package dev.tuner.app.core.curve

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.encoding.encodeStructure
import kotlin.math.pow
import kotlin.math.roundToInt

@Serializable
enum class GestureClass(val label: String) {
    SWIPE("SWIPE"),
    DRAG("DRAG"),
}

@Serializable
enum class ShaperPreset(val label: String) {
    LINEAR("LIN"),
    EASE_IN("E-IN"),
    EASE_OUT("E-OUT"),
    S_CURVE("S-CV"),
    FLICK("FLICK"),
    RECOIL("RECOIL"),
    SNIPER_HOLD("HOLD"),
    CUSTOM("CUST"),
}

/**
 * Custom kotlinx.serialization serializer for [ClosedFloatingPointRange]<Float>.
 */
object FloatRangeSerializer : KSerializer<ClosedFloatingPointRange<Float>> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("FloatRange") {
        element<Float>("start")
        element<Float>("end")
    }

    override fun serialize(encoder: Encoder, value: ClosedFloatingPointRange<Float>) {
        encoder.encodeStructure(descriptor) {
            encodeFloatElement(descriptor, 0, value.start)
            encodeFloatElement(descriptor, 1, value.endInclusive)
        }
    }

    override fun deserialize(decoder: Decoder): ClosedFloatingPointRange<Float> {
        var start = 0f
        var end = 0.05f
        decoder.decodeStructure(descriptor) {
            while (true) {
                when (val idx = decodeElementIndex(descriptor)) {
                    0 -> start = decodeFloatElement(descriptor, 0)
                    1 -> end = decodeFloatElement(descriptor, 1)
                    CompositeDecoder.DECODE_DONE -> break
                    else -> error("Unexpected index: $idx")
                }
            }
        }
        return start.coerceIn(0f, 1f)..end.coerceIn(start.coerceIn(0f, 1f), 1f)
    }
}

@Serializable
enum class VelocityProfile(val label: String) {
    LINEAR("LINEAR"),
    EASE_OUT("EASE-OUT"),
    S_CURVE("S-CURVE"),
    FLICK_BRAKE("FLICK-BRAKE"),
    CONSTANT_CAP("CAP"),
    FRONT_LOADED("FRONT-LOAD"),
    BACK_LOADED("BACK-LOAD"),
}

/**
 * Physical drag/swipe constraints applied on top of shaped curve evaluation.
 * Enforces distance clamp, end taper, max speed / braking zone, overshoot guard,
 * optional rail Y clamp, and two-stage drag (Pull -> X micro-correct).
 */
@Serializable
data class DragPhysics(
    val distancePx: Float = 260f,
    val durationMs: Long = 160L,
    val samples: Int = 24,
    val accelMs: Long = 35L,
    val velocityProfile: VelocityProfile = VelocityProfile.EASE_OUT,
    val maxSpeed: Float = 4.0f,
    val brakeDistance: Float = 0.22f,
    val brakeZonePx: Float = 0f,
    val endTaper: Float = 0.35f,
    val overshootGuard: Boolean = true,
    val twoStageDrag: Boolean = false,
    val xMicroCorrectPx: Float = 18f,
    val railYClampNorm: Float = 1.0f,
) {
    fun effectiveBrakeFraction(): Float =
        if (brakeZonePx > 0f) {
            (brakeZonePx / distancePx.coerceAtLeast(40f)).coerceIn(0f, 0.60f)
        } else {
            brakeDistance.coerceIn(0f, 0.60f)
        }

    fun clamped(): DragPhysics = copy(
        distancePx = distancePx.coerceIn(10f, 2000f),
        durationMs = durationMs.coerceIn(50L, 2000L),
        samples = samples.coerceIn(6, 60),
        accelMs = accelMs.coerceIn(0L, 500L),
        maxSpeed = maxSpeed.coerceIn(0.5f, 12.0f),
        brakeDistance = brakeDistance.coerceIn(0f, 0.60f),
        brakeZonePx = brakeZonePx.coerceIn(0f, 300f),
        endTaper = endTaper.coerceIn(0f, 1.0f),
        xMicroCorrectPx = xMicroCorrectPx.coerceIn(-120f, 120f),
        railYClampNorm = railYClampNorm.coerceIn(0.30f, 1.0f),
    )

    /**
     * Shapes normalized progress t in [0..1] through velocity profile and braking/end taper.
     */
    fun shapeProgress(tRaw: Float): Float {
        val t = tRaw.coerceIn(0f, 1f)
        val effBrake = effectiveBrakeFraction()
        val profiled = when (velocityProfile) {
            VelocityProfile.LINEAR -> t
            VelocityProfile.EASE_OUT -> 1f - (1f - t) * (1f - t)
            VelocityProfile.S_CURVE -> t * t * (3f - 2f * t)
            VelocityProfile.FLICK_BRAKE -> {
                val brakeStart = (1f - effBrake.coerceIn(0.05f, 0.6f))
                if (t <= brakeStart) {
                    (t / brakeStart.coerceAtLeast(1e-3f)) * 0.88f
                } else {
                    val u = ((t - brakeStart) / (1f - brakeStart).coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
                    0.88f + 0.12f * (1f - (1f - u) * (1f - u))
                }
            }
            VelocityProfile.CONSTANT_CAP -> t
            VelocityProfile.FRONT_LOADED -> 1f - (1f - t).pow(3)
            VelocityProfile.BACK_LOADED -> t.pow(2.2f)
        }
        val taperStart = (1f - effBrake).coerceIn(0.4f, 1f)
        return if (endTaper > 0f && profiled > taperStart) {
            val u = ((profiled - taperStart) / (1f - taperStart).coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
            val damped = u - endTaper * 0.35f * (u * (1f - u))
            (taperStart + (1f - taperStart) * damped).coerceIn(0f, 1f)
        } else {
            profiled.coerceIn(0f, 1f)
        }
    }

    /**
     * Computes guard-clamped displacement step relative to previous position.
     * Enforces overshoot guard, max speed (px/ms), distance clamp, and rail Y clamp.
     */
    fun clampStep(
        startX: Float,
        startY: Float,
        prevX: Float,
        prevY: Float,
        rawX: Float,
        rawY: Float,
        targetX: Float,
        targetY: Float,
        stepDelayMs: Long,
    ): Pair<Float, Float> {
        var nx = rawX
        var ny = rawY
        val dt = stepDelayMs.coerceAtLeast(4L).toFloat()

        // Max speed clamp (px/ms)
        val maxDelta = maxSpeed.coerceIn(0.5f, 12.0f) * dt
        val stepDx = nx - prevX
        val stepDy = ny - prevY
        val stepDist = kotlin.math.hypot(stepDx, stepDy)
        if (stepDist > maxDelta && stepDist > 1e-3f) {
            val scale = maxDelta / stepDist
            nx = prevX + stepDx * scale
            ny = prevY + stepDy * scale
        }

        // Overshoot guard keeps coordinates inside [start, target] envelope per axis
        if (overshootGuard) {
            val minX = minOf(startX, targetX)
            val maxX = maxOf(startX, targetX)
            val minY = minOf(startY, targetY)
            val maxY = maxOf(startY, targetY)
            nx = nx.coerceIn(minX, maxX)
            ny = ny.coerceIn(minY, maxY)
        }

        // Distance clamp relative to start
        val totalDx = nx - startX
        val totalDy = ny - startY
        val totalDist = kotlin.math.hypot(totalDx, totalDy)
        val maxAllowedDist = distancePx.coerceIn(10f, 2000f)
        if (totalDist > maxAllowedDist && totalDist > 1e-3f) {
            val scale = maxAllowedDist / totalDist
            nx = startX + totalDx * scale
            ny = startY + totalDy * scale
        }

        // Rail Y clamp fraction relative to vertical span
        val spanY = targetY - startY
        if (railYClampNorm < 0.999f && kotlin.math.abs(spanY) > 1e-3f) {
            val limitY = startY + spanY * railYClampNorm.coerceIn(0.30f, 1.0f)
            ny = if (spanY < 0f) ny.coerceAtLeast(limitY) else ny.coerceAtMost(limitY)
        }

        return nx to ny
    }

    fun formatPlainSummary(): String {
        val brakeLabel = if (brakeZonePx > 0f) {
            "${brakeZonePx.roundToInt()}px"
        } else {
            "${(brakeDistance * 100).roundToInt()}%"
        }
        return "Dist ${distancePx.roundToInt()}px · ${durationMs}ms · $samples pts · Accel ${accelMs}ms · ${velocityProfile.label} · Max ${"%.1f".format(maxSpeed)}px/ms · Brake $brakeLabel · Taper ${(endTaper * 100).roundToInt()}% · Overshoot ${if (overshootGuard) "GUARD" else "OFF"}${if (twoStageDrag) " · 2-STAGE (${xMicroCorrectPx.roundToInt()}px)" else ""}"
    }
}

/**
 * Non-root iOS-feel presets that keep Android `wm density` at device default
 * and amplify motion in normalized coordinates instead of altering display DPI.
 */
enum class IosNormalDpiPreset(
    val displayName: String,
    val targetGesture: GestureClass,
    val summary: String,
    val testTag: String,
) {
    IOS_NORMAL_DPI_DRAG(
        displayName = "iOS Normal DPI Drag",
        targetGesture = GestureClass.DRAG,
        summary = "X 1.60 · Y 2.20 · Y/X ~1.37 · 40 evt · Back-loaded · DZ 2% · Max 3.0x · Brake 20px",
        testTag = "curve_ios_normal_dpi_drag",
    ),
    IOS_FLICK(
        displayName = "iOS Flick",
        targetGesture = GestureClass.SWIPE,
        summary = "X 2.20 · Y 1.80 · Y/X ~0.82 · 24 evt · Front-loaded · DZ 1% · Max 4.0x",
        testTag = "curve_ios_flick",
    );

    fun buildTuneState(): GraphTuneState = when (this) {
        IOS_NORMAL_DPI_DRAG -> GraphTuneState(
            gesture = GestureClass.DRAG,
            points = CurveModel.defaultPointsFor(CurvePreset.S_CURVE),
            xGain = 1.60f,
            yGain = 2.20f,
            smoothness = 0.80f,
            deadzone = 0f..0.02f,
            limit = 3.0f,
            phases = CurvePhase(start = 1.0f, mid = 1.15f, end = 0.9f),
            stepDelayMs = 6,
            registered = false,
        )
        IOS_FLICK -> GraphTuneState(
            gesture = GestureClass.SWIPE,
            points = CurveModel.defaultPointsFor(CurvePreset.EASE_OUT),
            xGain = 2.20f,
            yGain = 1.80f,
            smoothness = 0.45f,
            deadzone = 0f..0.01f,
            limit = 4.0f,
            phases = CurvePhase(start = 1.15f, mid = 1.0f, end = 0.85f),
            stepDelayMs = 5,
            registered = false,
        )
    }

    fun buildDragPhysics(): DragPhysics = when (this) {
        IOS_NORMAL_DPI_DRAG -> DragPhysics(
            distancePx = 260f,
            durationMs = 220L,
            samples = 40,
            accelMs = 28L,
            velocityProfile = VelocityProfile.BACK_LOADED,
            maxSpeed = 4.5f,
            brakeDistance = 20f / 260f,
            brakeZonePx = 20f,
            endTaper = 0.35f,
            overshootGuard = true,
            twoStageDrag = false,
        ).clamped()
        IOS_FLICK -> DragPhysics(
            distancePx = 320f,
            durationMs = 120L,
            samples = 24,
            accelMs = 16L,
            velocityProfile = VelocityProfile.FRONT_LOADED,
            maxSpeed = 7.0f,
            brakeDistance = 0.14f,
            brakeZonePx = 0f,
            endTaper = 0.25f,
            overshootGuard = true,
            twoStageDrag = false,
        ).clamped()
    }

    companion object {
        const val EXPLANATION =
            "iPhone-like feel at default DPI. We keep Android DPI normal and amplify drag in normalized coordinates, so UI stays sharp and drag feels fast like iOS."
    }
}

/**
 * Result of mapping the beginner-friendly iOS Sensi Scale (0..100) into concrete settings
 * and curve parameters while keeping Android `wm density` at device default.
 */
data class IosSensiMapping(
    val scale: Int,
    val pointerSpeed: Int,
    val xGain: Float,
    val yGain: Float,
    val smoothness: Float,
    val samples: Int,
    val deadzoneEnd: Float,
    val maxPull: Float,
) {
    fun formatRawEquivalent(): String =
        "$scale → X ${"%.2f".format(xGain)} · Y ${"%.2f".format(yGain)} · $samples samples · Pointer ${if (pointerSpeed >= 0) "+$pointerSpeed" else "$pointerSpeed"} (DPI default)"
}

object IosSensiScaleMapper {
    fun map(rawScale: Int): IosSensiMapping {
        val s = rawScale.coerceIn(0, 100)
        val t = s / 100f
        val xGain = ((0.60f + t * 1.60f) * 100f).roundToInt() / 100f   // 0.60..2.20
        val yGain = ((0.75f + t * 2.20f) * 100f).roundToInt() / 100f   // 0.75..2.95
        val pointerSpeed = (-2f + t * 9f).roundToInt().coerceIn(-7, 7) // -2..+7 safe default range
        val smoothness = ((0.35f + t * 0.55f) * 100f).roundToInt() / 100f
        val samples = (6 + smoothness * 54f).roundToInt().coerceIn(6, 60)
        val deadzone = ((0.06f - t * 0.045f) * 100f).roundToInt() / 100f
        val maxPull = ((1.4f + t * 2.6f) * 10f).roundToInt() / 10f     // 1.4..4.0x
        return IosSensiMapping(
            scale = s,
            pointerSpeed = pointerSpeed,
            xGain = xGain,
            yGain = yGain,
            smoothness = smoothness,
            samples = samples,
            deadzoneEnd = deadzone.coerceIn(0.01f, 0.06f),
            maxPull = maxPull,
        )
    }
}

/**
 * Complete per-gesture graph tuning state persisted to active profile JSON and DataStore.
 */
@Serializable
data class GraphTuneState(
    val gesture: GestureClass,
    val points: List<CurvePoint>,
    val xGain: Float = 1.0f,
    val yGain: Float = 1.0f,
    val smoothness: Float = 0.65f,
    @Serializable(with = FloatRangeSerializer::class)
    val deadzone: ClosedFloatingPointRange<Float> = 0f..0.05f,
    val limit: Float = 1.50f,
    val phases: CurvePhase = CurvePhase(),
    val splitXY: Boolean = false,
    val xPoints: List<CurvePoint>? = null,
    val yPoints: List<CurvePoint>? = null,
    val xLimit: Float? = null,
    val yLimit: Float? = null,
    @Serializable(with = FloatRangeSerializer::class)
    val xDeadzone: ClosedFloatingPointRange<Float>? = null,
    @Serializable(with = FloatRangeSerializer::class)
    val yDeadzone: ClosedFloatingPointRange<Float>? = null,
    val stepDelayMs: Int = 12,
    val registered: Boolean = false,
) {
    val yxRatio: Float
        get() = yGain.coerceIn(0.05f, 50.00f) / xGain.coerceIn(0.05f, 50.00f)

    fun effectiveXPoints(): List<CurvePoint> =
        if (splitXY && !xPoints.isNullOrEmpty() && xPoints.size >= 2) xPoints else points

    fun effectiveYPoints(): List<CurvePoint> =
        if (splitXY && !yPoints.isNullOrEmpty() && yPoints.size >= 2) yPoints else points

    fun effectiveXLimit(): Float =
        (if (splitXY) xLimit ?: limit else limit).coerceIn(0.10f, 10.00f)

    fun effectiveYLimit(): Float =
        (if (splitXY) yLimit ?: limit else limit).coerceIn(0.10f, 10.00f)

    fun effectiveXDeadzone(): ClosedFloatingPointRange<Float> {
        val dz = if (splitXY) xDeadzone ?: deadzone else deadzone
        val end = dz.endInclusive.coerceIn(0f, 0.50f)
        return 0f..end
    }

    fun effectiveYDeadzone(): ClosedFloatingPointRange<Float> {
        val dz = if (splitXY) yDeadzone ?: deadzone else deadzone
        val end = dz.endInclusive.coerceIn(0f, 0.50f)
        return 0f..end
    }

    fun sampleCount(): Int = (6 + smoothness.coerceIn(0f, 1f) * 54f).roundToInt().coerceIn(6, 60)

    fun totalDurationMs(): Long = (sampleCount() * stepDelayMs.coerceIn(1, 100)).toLong()

    fun toCurveModel(overridePoints: List<CurvePoint>? = null): CurveModel =
        CurveModel.fromPoints(overridePoints ?: points, smoothness)

    fun formatRegisteredStatus(): String =
        "REGISTERED ${gesture.label} · ${points.size} pts · Pull X ${"%.2f".format(xGain)}x Y ${"%.2f".format(yGain)}x · Max ${"%.2f".format(limit)}x · Start ${phaseWord(phases.start)} · Mid ${phaseWord(phases.mid)} · End ${phaseWord(phases.end)} · Deadzone ${(deadzone.endInclusive * 100).roundToInt()}% · Smooth ${(smoothness * 100).roundToInt()}%"

    fun formatUnregisteredStatus(): String =
        "CUSTOM ${gesture.label} (unsaved) · ${points.size} pts · Pull X ${"%.2f".format(xGain)}x Y ${"%.2f".format(yGain)}x · Max ${"%.2f".format(limit)}x · Start ${phaseWord(phases.start)} · Mid ${phaseWord(phases.mid)} · End ${phaseWord(phases.end)} · Deadzone ${(deadzone.endInclusive * 100).roundToInt()}% · Smooth ${(smoothness * 100).roundToInt()}%"

    fun formatAuditDetail(): String =
        "gesture=${gesture.label} pts=${points.size} xGain=${"%.2f".format(xGain)} yGain=${"%.2f".format(yGain)} dz=${"%.2f".format(deadzone.endInclusive)} lim=${"%.2f".format(limit)} phases=${phases.formatCompact()} splitXY=$splitXY smooth=${"%.2f".format(smoothness)}"

    companion object {
        fun defaultFor(gesture: GestureClass): GraphTuneState = when (gesture) {
            GestureClass.SWIPE -> GraphTuneState(
                gesture = GestureClass.SWIPE,
                points = CurveModel.defaultPointsFor(CurvePreset.S_CURVE),
                xGain = 1.0f,
                yGain = 1.0f,
                smoothness = 0.70f,
                deadzone = 0f..0.04f,
                limit = 1.50f,
                phases = CurvePhase(1.0f, 1.0f, 1.0f),
            )
            GestureClass.DRAG -> GraphTuneState(
                gesture = GestureClass.DRAG,
                points = CurveModel.defaultPointsFor(CurvePreset.EASE_OUT),
                xGain = 1.0f,
                yGain = 1.25f,
                smoothness = 0.65f,
                deadzone = 0f..0.05f,
                limit = 1.50f,
                phases = CurvePhase(1.0f, 1.0f, 1.0f),
            )
        }
    }
}

/**
 * Input shaping parameters for SWIPE (fast flick) and DRAG (sustained tracking) gesture classes.
 * Operates strictly on input coordinates/timing — never reads game state or screen pixels.
 */
data class ShaperParams(
    val swipeCurve: CurveModel = CurveModel.fromPreset(CurvePreset.EASE_OUT),
    val dragCurve: CurveModel = CurveModel.fromPreset(CurvePreset.S_CURVE),
    val swipeDeadzone: ClosedFloatingPointRange<Float> = 0.0f..0.06f,
    val dragDeadzone: ClosedFloatingPointRange<Float> = 0.0f..0.04f,
    val swipeLimit: Float = 1.5f,
    val dragLimit: Float = 1.5f,
    val swipeGain: Float = 1.0f,
    val dragGain: Float = 1.0f,
    val swipeXGain: Float = 1.0f,
    val swipeYGain: Float = 1.0f,
    val dragXGain: Float = 1.0f,
    val dragYGain: Float = 1.0f,
    val swipeSampleCount: Int = 24,
    val dragSampleCount: Int = 32,
    val swipeStepDelayMs: Int = 8,
    val dragStepDelayMs: Int = 16,
    val smoothness: Float = 0.65f,
    val preset: ShaperPreset = ShaperPreset.S_CURVE,
    val swipeTuneState: GraphTuneState = GraphTuneState.defaultFor(GestureClass.SWIPE),
    val dragTuneState: GraphTuneState = GraphTuneState.defaultFor(GestureClass.DRAG),
    val previousRegisteredSwipePoints: List<CurvePoint>? = null,
    val previousRegisteredDragPoints: List<CurvePoint>? = null,
) {
    fun tuneStateFor(cls: GestureClass): GraphTuneState = when (cls) {
        GestureClass.SWIPE -> swipeTuneState
        GestureClass.DRAG -> dragTuneState
    }

    fun previousRegisteredPointsFor(cls: GestureClass): List<CurvePoint>? = when (cls) {
        GestureClass.SWIPE -> previousRegisteredSwipePoints
        GestureClass.DRAG -> previousRegisteredDragPoints
    }

    fun curveFor(cls: GestureClass): CurveModel = when (cls) {
        GestureClass.SWIPE -> swipeCurve
        GestureClass.DRAG -> dragCurve
    }

    fun deadzoneFor(cls: GestureClass): ClosedFloatingPointRange<Float> = when (cls) {
        GestureClass.SWIPE -> swipeDeadzone
        GestureClass.DRAG -> dragDeadzone
    }

    fun limitFor(cls: GestureClass): Float = when (cls) {
        GestureClass.SWIPE -> swipeLimit
        GestureClass.DRAG -> dragLimit
    }

    fun gainFor(cls: GestureClass): Float = when (cls) {
        GestureClass.SWIPE -> swipeGain
        GestureClass.DRAG -> dragGain
    }

    fun xGainFor(cls: GestureClass): Float = when (cls) {
        GestureClass.SWIPE -> swipeXGain
        GestureClass.DRAG -> dragXGain
    }.coerceIn(0.05f, 50.00f)

    fun yGainFor(cls: GestureClass): Float = when (cls) {
        GestureClass.SWIPE -> swipeYGain
        GestureClass.DRAG -> dragYGain
    }.coerceIn(0.05f, 50.00f)

    fun yxRatioFor(cls: GestureClass): Float =
        yGainFor(cls) / xGainFor(cls).coerceAtLeast(0.01f)

    fun sampleCountFor(cls: GestureClass): Int = when (cls) {
        GestureClass.SWIPE -> swipeSampleCount
        GestureClass.DRAG -> dragSampleCount
    }

    fun stepDelayFor(cls: GestureClass): Int = when (cls) {
        GestureClass.SWIPE -> swipeStepDelayMs
        GestureClass.DRAG -> dragStepDelayMs
    }

    /**
     * Evaluates shaped output displacement multiplier for normalized input t in [0..1].
     * Inputs inside deadzone produce strictly 0f displacement.
     * Applies curve -> phases -> gain -> limit clamp.
     */
    fun evaluateShaped(cls: GestureClass, input: Float): Float {
        val state = tuneStateFor(cls)
        if (state.registered) {
            return curveFor(cls).evaluate(
                t = input,
                phases = state.phases,
                deadzone = state.deadzone,
                gain = gainFor(cls),
                limit = state.limit,
            )
        }
        val t = input.coerceIn(0f, 1f)
        val dz = deadzoneFor(cls)
        val dzEnd = dz.endInclusive.coerceIn(0f, 0.5f)
        if (dzEnd > 0f && t <= dzEnd) return 0f
        val remapped = ((t - dzEnd) / (1f - dzEnd).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        val curved = curveFor(cls).evaluate(remapped)
        val gained = curved * gainFor(cls).coerceIn(0.05f, 50.00f)
        val maxLim = limitFor(cls).coerceIn(0.10f, 10.00f)
        return gained.coerceIn(0f, maxLim)
    }

    /**
     * Ease-out tail shaping approaching 1.0 with guaranteed monotonic no-overshoot.
     */
    fun evaluateTail(u: Float, easeOutTail: Boolean = true): Float {
        val cu = u.coerceIn(0f, 1f)
        if (!easeOutTail) return cu
        return (1f - (1f - cu).pow(2)).coerceIn(0f, 1f)
    }

    companion object {
        fun fromPreset(preset: ShaperPreset): ShaperParams = when (preset) {
            ShaperPreset.LINEAR -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.LINEAR),
                dragCurve = CurveModel.fromPreset(CurvePreset.LINEAR),
                swipeDeadzone = 0f..0.02f,
                dragDeadzone = 0f..0.02f,
                swipeGain = 1.0f,
                dragGain = 1.0f,
                swipeLimit = 1.0f,
                dragLimit = 1.0f,
                preset = preset,
            )
            ShaperPreset.EASE_IN -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.EASE_IN),
                dragCurve = CurveModel.fromPreset(CurvePreset.EASE_IN),
                swipeGain = 1.0f,
                dragGain = 0.95f,
                preset = preset,
            )
            ShaperPreset.EASE_OUT -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.EASE_OUT),
                dragCurve = CurveModel.fromPreset(CurvePreset.EASE_OUT),
                swipeGain = 1.05f,
                dragGain = 1.0f,
                preset = preset,
            )
            ShaperPreset.S_CURVE -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.S_CURVE),
                dragCurve = CurveModel.fromPreset(CurvePreset.S_CURVE),
                preset = preset,
            )
            ShaperPreset.FLICK -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.EASE_OUT),
                dragCurve = CurveModel.fromPreset(CurvePreset.NATURAL),
                swipeDeadzone = 0f..0.03f,
                swipeGain = 1.35f,
                swipeLimit = 1.5f,
                swipeSampleCount = 12,
                swipeStepDelayMs = 6,
                preset = preset,
            )
            ShaperPreset.RECOIL -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.LINEAR),
                dragCurve = CurveModel.fromPreset(CurvePreset.EASE_IN),
                dragDeadzone = 0f..0.05f,
                dragGain = 0.85f,
                dragLimit = 1.2f,
                dragSampleCount = 32,
                dragStepDelayMs = 14,
                preset = preset,
            )
            ShaperPreset.SNIPER_HOLD -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.NATURAL),
                dragCurve = CurveModel(
                    preset = CurvePreset.CUSTOM,
                    points = listOf(
                        CurvePoint(0f, 0f, 0f, 0f, 0.35f, 0.04f),
                        CurvePoint(0.6f, 0.35f, 0.45f, 0.2f, 0.78f, 0.68f),
                        CurvePoint(1f, 1f, 0.86f, 0.95f, 1f, 1f),
                    ),
                    tension = 0.5f,
                    gamma = 1.25f,
                ),
                dragDeadzone = 0f..0.08f,
                dragGain = 0.75f,
                dragLimit = 1.0f,
                dragSampleCount = 36,
                dragStepDelayMs = 16,
                preset = preset,
            )
            ShaperPreset.CUSTOM -> ShaperParams(preset = ShaperPreset.CUSTOM)
        }
    }
}

/**
 * REAL tier approximation: maps shaped drag/swipe response onto standard Android
 * framework settings keys and candidate probe keys, clamped strictly to safe ranges.
 */
fun ShaperParams.toSettingsKeys(
    solver: CurveSolver = CurveSolver,
    baseline: BaselineCalibration = BaselineCalibration(),
): Map<String, String> {
    val solved = solver.solve(target = dragCurve, baseline = baseline)
    val avgGain = ((swipeGain + dragGain) * 0.5f).coerceIn(0.2f, 2.5f)
    val adjustedPointerSpeed = (solved.bestCombo.pointerSpeed + ((avgGain - 1f) * 3f).roundToInt())
        .coerceIn(-7, 7)
    val deadzoneFrac = ((dragDeadzone.endInclusive + swipeDeadzone.endInclusive) * 0.5f).coerceIn(0f, 0.3f)
    val adjustedSlop = (solved.bestCombo.touchSlop + (deadzoneFrac * 40f).roundToInt())
        .coerceIn(2, 24)
    val clampedDensity = solved.bestCombo.density.coerceIn(320, 560)

    return linkedMapOf(
        CurveSolver.KEY_POINTER_SPEED to adjustedPointerSpeed.toString(),
        CurveSolver.KEY_TOUCH_SLOP to adjustedSlop.toString(),
        "settings.secure.touch_slop_override" to adjustedSlop.toString(),
        "settings.secure.touch_slop_square" to (adjustedSlop * adjustedSlop).coerceIn(4, 576).toString(),
        "device_config.input.pointer_velocity_scaling" to ("%.2f".format(avgGain)),
        CurveSolver.KEY_DENSITY to clampedDensity.toString(),
    )
}

/**
 * SCRIPTED tier: generates `input motionevent` sequence directly from a [GraphTuneState].
 * Supports splitXY independent X/Y curves, per-zone phase multipliers, deadzone, independent
 * X/Y gains (0.10..10.00), and output limit clamping (0.50..2.00).
 */
fun GraphTuneState.toMotionScript(
    start: Pair<Float, Float>,
    end: Pair<Float, Float>,
): List<String> {
    val n = sampleCount()
    val sx = start.first
    val sy = start.second
    val dx = end.first - sx
    val dy = end.second - sy

    val out = ArrayList<String>(n + 2)
    out += "input motionevent DOWN ${sx.roundToInt()} ${sy.roundToInt()}"
    var lastX = sx
    var lastY = sy
    for (i in 1..n) {
        val t = i.toFloat() / n
        val (ox, oy) = CurveModel.evaluateSplit(t, this)
        val x = sx + dx * ox
        val y = sy + dy * oy
        lastX = x
        lastY = y
        out += "input motionevent MOVE ${x.roundToInt()} ${y.roundToInt()}"
    }
    out += "input motionevent UP ${lastX.roundToInt()} ${lastY.roundToInt()}"
    return out
}

/**
 * SCRIPTED tier: generates `input motionevent` sequence applying registered [GraphTuneState]
 * when available, otherwise applying the live ShaperParams fields with independent X/Y gains.
 */
fun ShaperParams.toMotionScript(
    cls: GestureClass,
    start: Pair<Float, Float>,
    end: Pair<Float, Float>,
): List<String> {
    val state = tuneStateFor(cls)
    if (state.registered) {
        return state.toMotionScript(start, end)
    }
    val fallback = state.copy(
        points = curveFor(cls).points,
        xGain = xGainFor(cls),
        yGain = yGainFor(cls),
        smoothness = smoothness.coerceIn(0f, 1f),
        deadzone = deadzoneFor(cls),
        limit = limitFor(cls).coerceIn(0.10f, 10.00f),
    )
    return fallback.toMotionScript(start, end)
}

fun phaseWord(value: Float): String = when {
    value < 0.85f -> "Soft"
    value > 1.15f -> "Strong"
    else -> "Normal"
}
