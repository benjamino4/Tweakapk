package dev.tuner.app.core.compat

import android.os.Build

enum class GestureSubcommand {
    TAP,
    SWIPE,
    DRAG_AND_DROP,
    MOTION_EVENT,
}

object InputCompat {

    fun supportsDragAndDrop(apiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        apiLevel >= Build.VERSION_CODES.N // API 24+

    fun supportsMotionEvent(apiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        apiLevel >= Build.VERSION_CODES.P // API 28+ reliably supports `input motionevent`

    /**
     * Builds the `input` shell subcommand for the requested gesture with fallback on older APIs.
     */
    fun commandFor(
        gesture: GestureSubcommand,
        args: String,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): String {
        val cleanArgs = args.trim()
        return when (gesture) {
            GestureSubcommand.TAP -> "input tap $cleanArgs"
            GestureSubcommand.SWIPE -> "input swipe $cleanArgs"
            GestureSubcommand.DRAG_AND_DROP -> {
                if (supportsDragAndDrop(apiLevel)) "input draganddrop $cleanArgs"
                else "input swipe $cleanArgs"
            }
            GestureSubcommand.MOTION_EVENT -> {
                if (supportsMotionEvent(apiLevel)) "input motionevent $cleanArgs"
                else "input swipe $cleanArgs"
            }
        }
    }

    fun supportsKeyeventLongpress(): Boolean = true

    fun gestureCommand(
        gesture: String,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
    ): String = when (gesture) {
        "swipe" -> "input swipe $x1 $y1 $x2 $y2 $durationMs"
        "draganddrop" -> if (supportsDragAndDrop()) {
            "input draganddrop $x1 $y1 $x2 $y2 $durationMs"
        } else {
            "input swipe $x1 $y1 $x2 $y2 $durationMs"
        }
        else -> "input tap $x1 $y1"
    }
}
