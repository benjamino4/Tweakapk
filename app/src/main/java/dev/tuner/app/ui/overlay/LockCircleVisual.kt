package dev.tuner.app.ui.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.ui.theme.TunerColors

/**
 * WindowManager host for Compose overlay content with a proper Lifecycle + SavedStateRegistry
 * (no LifecycleService dependency required).
 */
class LockCircleController(private val context: Context) : LifecycleOwner, SavedStateRegistryOwner {
    private val appContext = context.applicationContext
    private val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private var view: View? = null

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private var stateRestored = false

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun show(
        x: Int = 200,
        y: Int = 400,
        content: @Composable () -> Unit,
    ): Boolean {
        if (view != null) return true
        val windowManager = wm ?: return false
        if (!OverlayCompat.canDraw(appContext)) return false

        if (!stateRestored) {
            savedStateController.performRestore(null)
            stateRestored = true
        }
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED

        val composeView = ComposeView(appContext).apply {
            setViewTreeLifecycleOwner(this@LockCircleController)
            setViewTreeSavedStateRegistryOwner(this@LockCircleController)
            setContent(content)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            OverlayCompat.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
        }
        return runCatching {
            windowManager.addView(composeView, lp)
            view = composeView
        }.isSuccess
    }

    fun hide() {
        val v = view ?: return
        runCatching { wm?.removeView(v) }
        view = null
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }
}

@Composable
fun LockCircleVisual(
    centerX: Float,
    centerY: Float,
    radius: Float,
    screenW: Int,
    screenH: Int,
    onMove: (Float, Float) -> Unit,
    onResize: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentCenterX by rememberUpdatedState(centerX)
    val currentCenterY by rememberUpdatedState(centerY)
    val currentRadius by rememberUpdatedState(radius)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnResize by rememberUpdatedState(onResize)

    Canvas(
        modifier = modifier
            .size(280.dp)
            .pointerInput(screenW, screenH) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    if (pan != Offset.Zero) {
                        val nx = (currentCenterX + pan.x / w).coerceIn(0.05f, 0.95f)
                        val ny = (currentCenterY + pan.y / h).coerceIn(0.05f, 0.95f)
                        currentOnMove(nx, ny)
                    }
                    if (zoom != 1f) {
                        val nr = (currentRadius * zoom).coerceIn(0.02f, 0.35f)
                        currentOnResize(nr)
                    }
                }
            },
    ) {
        val cx = currentCenterX.coerceIn(0f, 1f) * size.width
        val cy = currentCenterY.coerceIn(0f, 1f) * size.height
        val r = currentRadius.coerceIn(0.01f, 0.45f) * minOf(size.width, size.height)
        drawCircle(
            color = TunerColors.accent.copy(alpha = 0.08f),
            radius = r,
            center = Offset(cx, cy),
        )
        drawCircle(
            color = TunerColors.accent,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = 2f),
        )
        drawLine(TunerColors.accent, Offset(cx - 6f, cy), Offset(cx + 6f, cy), 1.5f)
        drawLine(TunerColors.accent, Offset(cx, cy - 6f), Offset(cx, cy + 6f), 1.5f)
    }
}
