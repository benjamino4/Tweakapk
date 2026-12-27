package dev.tuner.app.core.curve

import kotlinx.serialization.Serializable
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
 * Input shaping parameters for SWIPE (fast flick) and DRAG (sustained tracking) gesture classes.
 * Operates strictly on input coordinates/timing — never reads game state or screen pixels.
 */
data class ShaperParams(
    val swipeCurve: CurveModel = CurveModel.fromPreset(CurvePreset.EASE_OUT),
    val dragCurve: CurveModel = CurveModel.fromPreset(CurvePreset.S_CURVE),
    val swipeDeadzone: ClosedFloatingPointRange<Float> = 0.0f..0.06f,
    val dragDeadzone: ClosedFloatingPointRange<Float> = 0.0f..0.04f,
    val swipeLimit: Float = 1.0f,
    val dragLimit: Float = 1.0f,
    val swipeGain: Float = 1.0f,
    val dragGain: Float = 1.0f,
    val swipeXGain: Float = 1.0f,
    val swipeYGain: Float = 1.0f,
    val dragXGain: Float = 1.0f,
    val dragYGain: Float = 1.0f,
    val swipeSampleCount: Int = 12,
    val dragSampleCount: Int = 30,
    val swipeStepDelayMs: Int = 8,
    val dragStepDelayMs: Int = 16,
    val smoothness: Float = 0.5f,
    val preset: ShaperPreset = ShaperPreset.S_CURVE,
) {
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
    }.coerceIn(0.10f, 1.50f)

    fun yGainFor(cls: GestureClass): Float = when (cls) {
        GestureClass.SWIPE -> swipeYGain
        GestureClass.DRAG -> dragYGain
    }.coerceIn(0.10f, 1.50f)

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
     * Applies curve -> gain -> limit clamp (no overshoot beyond limit).
     */
    fun evaluateShaped(cls: GestureClass, input: Float): Float {
        val t = input.coerceIn(0f, 1f)
        val dz = deadzoneFor(cls)
        val dzStart = dz.start.coerceIn(0f, 0.45f)
        val dzEnd = dz.endInclusive.coerceIn(dzStart, 0.5f)
        if (t <= dzEnd) return 0f
        val remapped = ((t - dzEnd) / (1f - dzEnd).coerceAtLeast(1e-4f)).coerceIn(0f, 1f)
        val curved = curveFor(cls).evaluate(remapped)
        val gained = curved * gainFor(cls).coerceIn(0.2f, 2.5f)
        val maxLim = limitFor(cls).coerceIn(0.1f, 1.5f)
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
                swipeLimit = 1.0f,
                swipeSampleCount = 10,
                swipeStepDelayMs = 6,
                preset = preset,
            )
            ShaperPreset.RECOIL -> ShaperParams(
                swipeCurve = CurveModel.fromPreset(CurvePreset.LINEAR),
                dragCurve = CurveModel.fromPreset(CurvePreset.EASE_IN),
                dragDeadzone = 0f..0.05f,
                dragGain = 0.85f,
                dragLimit = 0.9f,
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
 * SCRIPTED tier: generates `input motionevent` sequence applying deadzone, curve, gain,
 * limit clamp, and monotonic ease-out tail with guaranteed no overshoot and final UP.
 */
fun ShaperParams.toMotionScript(
    cls: GestureClass,
    start: Pair<Float, Float>,
    end: Pair<Float, Float>,
): List<String> {
    val n = sampleCountFor(cls).coerceIn(4, 120)
    val sx = start.first
    val sy = start.second
    val xGain = xGainFor(cls)
    val yGain = yGainFor(cls)
    // Apply independent X/Y gains before easing and limit clamp
    val dx = (end.first - sx) * xGain
    val dy = (end.second - sy) * yGain
    val limitCap = limitFor(cls).coerceIn(0.1f, 1.0f)

    val out = ArrayList<String>(n + 2)
    out += "input motionevent DOWN ${sx.roundToInt()} ${sy.roundToInt()}"
    var prevFrac = 0f
    for (i in 1..n) {
        val t = i.toFloat() / n
        val shaped = evaluateShaped(cls, t)
        val eased = evaluateTail((shaped / limitCap.coerceAtLeast(0.1f)).coerceIn(0f, 1f), easeOutTail = true) * limitCap
        val clamped = eased.coerceIn(prevFrac, limitCap)
        prevFrac = clamped
        val x = sx + dx * clamped
        val y = sy + dy * clamped
        out += "input motionevent MOVE ${x.roundToInt()} ${y.roundToInt()}"
    }
    val finalX = sx + dx * limitCap.coerceIn(0f, 1f)
    val finalY = sy + dy * limitCap.coerceIn(0f, 1f)
    out += "input motionevent UP ${finalX.roundToInt()} ${finalY.roundToInt()}"
    return out
}
