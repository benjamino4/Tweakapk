package dev.tuner.app.ui.overlay

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import dev.tuner.app.core.compat.OverlayCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Shared pass-through overlay utilities:
 * - Default non-blocking window flags: FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN.
 * - Tiny 36dp draggable EDIT handle window (always touchable, never takes focus) to toggle edit mode.
 * - Safe PendingIntent builder (FLAG_IMMUTABLE on API 23+).
 */
object OverlayPassThrough {
    const val BASE_NON_FOCUS_FLAGS =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    const val DEFAULT_PASS_THROUGH_FLAGS =
        BASE_NON_FOCUS_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

    fun flagsForEditMode(editMode: Boolean): Int =
        if (editMode) BASE_NON_FOCUS_FLAGS else DEFAULT_PASS_THROUGH_FLAGS

    fun servicePendingIntent(
        context: Context,
        requestCode: Int,
        intent: Intent,
    ): PendingIntent {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getService(context, requestCode, intent, flags)
    }

    /**
     * Attaches a tiny 36dp draggable EDIT handle window that toggles [onToggleEdit].
     * Returns a pair of (View, LayoutParams) to update state or remove on destroy.
     */
    fun createEditHandle(
        context: Context,
        windowManager: WindowManager,
        initialEditMode: Boolean,
        initialYDp: Int = 180,
        onToggleEdit: () -> Unit,
    ): Pair<TextView, WindowManager.LayoutParams> {
        val density = context.resources.displayMetrics.density
        val sizePx = (36f * density).roundToInt()

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 10f * density
            setColor(if (initialEditMode) Color.parseColor("#E600FF9C") else Color.parseColor("#D912161C"))
            setStroke((1f * density).roundToInt().coerceAtLeast(1), Color.parseColor(if (initialEditMode) "#FF00FF9C" else "#FF2A3340"))
        }

        val handle = TextView(context).apply {
            text = if (initialEditMode) "DONE" else "EDIT"
            setTextColor(if (initialEditMode) Color.parseColor("#07080A") else Color.parseColor("#00FF9C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            background = bg
            contentDescription = "Toggle overlay edit mode"
        }

        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            OverlayCompat.overlayWindowType(),
            BASE_NON_FOCUS_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (8f * density).roundToInt()
            y = (initialYDp * density).roundToInt()
        }

        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > 6f || abs(dy) > 6f) moved = true
                    if (moved) {
                        lp.x = (startX - dx.roundToInt()).coerceAtLeast(0)
                        lp.y = (startY + dy.roundToInt()).coerceAtLeast(0)
                        runCatching { windowManager.updateViewLayout(handle, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onToggleEdit()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching { windowManager.addView(handle, lp) }
        return handle to lp
    }

    fun updateEditHandleAppearance(context: Context, handle: TextView?, editMode: Boolean) {
        handle ?: return
        val density = context.resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 10f * density
            setColor(if (editMode) Color.parseColor("#E600FF9C") else Color.parseColor("#D912161C"))
            setStroke((1f * density).roundToInt().coerceAtLeast(1), Color.parseColor(if (editMode) "#FF00FF9C" else "#FF2A3340"))
        }
        handle.background = bg
        handle.text = if (editMode) "DONE" else "EDIT"
        handle.setTextColor(if (editMode) Color.parseColor("#07080A") else Color.parseColor("#00FF9C"))
    }
}
