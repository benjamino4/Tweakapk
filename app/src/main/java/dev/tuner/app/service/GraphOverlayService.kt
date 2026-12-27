package dev.tuner.app.service

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat as AndroidXNotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.R
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.compat.TunerNotifications
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.overlay.GraphOverlayContent
import dev.tuner.app.ui.theme.TunerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Floating draggable and resizable Compose mini-graph overlay backed by [TelemetryCollector].
 */
class GraphOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    companion object {
        const val ACTION_SHOW = "dev.tuner.app.GRAPH_OVERLAY_SHOW"
        const val ACTION_HIDE = "dev.tuner.app.GRAPH_OVERLAY_HIDE"
        const val ACTION_STOP = "dev.tuner.app.GRAPH_OVERLAY_STOP"
        const val ACTION_SET_EDIT_MODE = "dev.tuner.app.GRAPH_OVERLAY_SET_EDIT_MODE"
        const val EXTRA_EDIT_MODE = "extra_edit_mode"
        const val EXTRA_SOURCE_ID = "extra_source_id"
        private const val NOTIFICATION_ID = 2003

        private val _overlayState = MutableStateFlow(false to TelemetrySourceIds.FRAME)
        val overlayState: StateFlow<Pair<Boolean, String>> = _overlayState.asStateFlow()
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var windowLayoutParams: WindowManager.LayoutParams? = null
    private var editMode: Boolean = false

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        AppGraph.init(this)
        TunerNotifications.ensureChannels(this)
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_SHOW
        when (action) {
            ACTION_HIDE, ACTION_STOP -> {
                hideOverlay()
                _overlayState.value = false to _overlayState.value.second
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SET_EDIT_MODE -> {
                setEditMode(intent?.getBooleanExtra(EXTRA_EDIT_MODE, false) ?: false)
            }
            ACTION_SHOW -> {
                val sourceId = intent?.getStringExtra(EXTRA_SOURCE_ID) ?: _overlayState.value.second
                _overlayState.value = true to sourceId
                ForegroundServiceCompat.startForegroundCompat(
                    service = this,
                    notificationId = NOTIFICATION_ID,
                    notification = buildNotification(),
                )
                if (!OverlayCompat.canDraw(this)) {
                    _overlayState.value = false to sourceId
                    stopSelf()
                    return START_NOT_STICKY
                }
                showOverlay()
            }
        }
        return START_NOT_STICKY
    }

    private fun setEditMode(enabled: Boolean) {
        editMode = enabled
        val wm = windowManager ?: return
        val v = overlayView ?: return
        val lp = windowLayoutParams ?: return
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        lp.flags = if (enabled) base else (base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun showOverlay() {
        val wm = windowManager ?: return
        if (overlayView != null) return

        val density = resources.displayMetrics.density
        val minW = (180f * density).roundToInt()
        val maxW = (resources.displayMetrics.widthPixels * 0.9f).roundToInt().coerceAtLeast(minW)
        val minH = (128f * density).roundToInt()
        val maxH = (resources.displayMetrics.heightPixels * 0.5f).roundToInt().coerceAtLeast(minH)

        val initW = (220f * density).roundToInt().coerceIn(minW, maxW)
        val initH = (148f * density).roundToInt().coerceIn(minH, maxH)

        val lp = WindowManager.LayoutParams(
            initW,
            initH,
            OverlayCompat.overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16f * density).roundToInt()
            y = (88f * density).roundToInt()
        }
        windowLayoutParams = lp

        lifecycleRegistry.currentState = Lifecycle.State.RESUMED

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@GraphOverlayService)
            setViewTreeSavedStateRegistryOwner(this@GraphOverlayService)
            setContent {
                val state by overlayState.collectAsState()
                TunerTheme {
                    GraphOverlayContent(
                        sourceId = state.second,
                        onSelectSource = { nextId ->
                            _overlayState.value = true to nextId
                        },
                        onDrag = { dx, dy ->
                            val params = windowLayoutParams ?: return@GraphOverlayContent
                            params.x = (params.x + dx.roundToInt()).coerceAtLeast(0)
                            params.y = (params.y + dy.roundToInt()).coerceAtLeast(0)
                            runCatching { wm.updateViewLayout(this, params) }
                        },
                        onResize = { dw, dh ->
                            val params = windowLayoutParams ?: return@GraphOverlayContent
                            params.width = (params.width + dw.roundToInt()).coerceIn(minW, maxW)
                            params.height = (params.height + dh.roundToInt()).coerceIn(minH, maxH)
                            runCatching { wm.updateViewLayout(this, params) }
                        },
                        onClose = {
                            _overlayState.value = false to _overlayState.value.second
                            stopSelf()
                        },
                    )
                }
            }
        }

        runCatching {
            wm.addView(view, lp)
            overlayView = view
        }.onFailure {
            _overlayState.value = false to _overlayState.value.second
            stopSelf()
        }
    }

    private fun hideOverlay() {
        overlayView?.let { v ->
            runCatching { windowManager?.removeView(v) }
            overlayView = null
        }
        windowLayoutParams = null
    }

    private fun buildNotification(): Notification =
        AndroidXNotificationCompat.Builder(this, TunerNotifications.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_tuner_mark)
            .setContentTitle("TUNER Telemetry Overlay")
            .setContentText("Floating mini-graph active.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(AndroidXNotificationCompat.PRIORITY_LOW)
            .build()

    override fun onDestroy() {
        hideOverlay()
        _overlayState.value = false to _overlayState.value.second
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }
}
