package dev.tuner.app.service

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat as AndroidXNotificationCompat
import androidx.core.content.ContextCompat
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
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.overlay.CalibrationOverlayContent
import dev.tuner.app.ui.overlay.OverlayPassThrough
import dev.tuner.app.ui.theme.TunerTheme
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground overlay service hosting the Compose [CalibrationOverlayContent] for placing
 * fixed LockPoints. Uses a manual LifecycleOwner + SavedStateRegistryOwner wrapper so no
 * extra lifecycle-service dependency is required.
 */
class CalibrationOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    companion object {
        const val ACTION_SHOW = "dev.tuner.app.CALIBRATION_SHOW"
        const val ACTION_DISMISS = "dev.tuner.app.CALIBRATION_DISMISS"
        const val ACTION_SET_EDIT_MODE = "dev.tuner.app.CALIBRATION_SET_EDIT_MODE"
        const val ACTION_TOGGLE_EDIT = "dev.tuner.app.CALIBRATION_TOGGLE_EDIT"
        const val ACTION_TOGGLE_VISIBILITY = "dev.tuner.app.CALIBRATION_TOGGLE_VISIBILITY"
        const val EXTRA_EDIT_MODE = "extra_edit_mode"
        private const val NOTIFICATION_ID = 2002
        private const val IDLE_TIMEOUT_MS = 120_000L

        private val activeInstance = AtomicBoolean(false)
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val handler = Handler(Looper.getMainLooper())
    private val idleDismissRunnable = Runnable { stopSelf() }

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var editHandleView: TextView? = null
    private var windowLayoutParams: WindowManager.LayoutParams? = null
    private var editMode: Boolean = false
    private var overlayVisible: Boolean = true
    private var screenOffReceiverRegistered = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF &&
                AppGraph.appSettings.settings.value.autoHideOverlayOnScreenOff
            ) {
                setOverlayVisible(false)
            }
        }
    }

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
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenOffReceiverRegistered = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SET_EDIT_MODE) {
            setEditMode(intent.getBooleanExtra(EXTRA_EDIT_MODE, false))
            resetIdleTimer()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TOGGLE_EDIT) {
            setEditMode(!editMode)
            resetIdleTimer()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TOGGLE_VISIBILITY) {
            setOverlayVisible(!overlayVisible)
            resetIdleTimer()
            return START_NOT_STICKY
        }

        ForegroundServiceCompat.startForegroundCompat(
            service = this,
            notificationId = NOTIFICATION_ID,
            notification = buildNotification(),
        )

        if (!OverlayCompat.canDraw(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Single overlay at a time
        if (overlayView != null || !activeInstance.compareAndSet(false, true)) {
            resetIdleTimer()
            return START_NOT_STICKY
        }

        editMode = intent?.getBooleanExtra(EXTRA_EDIT_MODE, false) ?: false
        showOverlay()
        resetIdleTimer()
        return START_NOT_STICKY
    }

    private fun setOverlayVisible(visible: Boolean) {
        overlayVisible = visible
        overlayView?.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible && editMode) {
            setEditMode(false)
        } else {
            refreshNotification()
        }
    }

    private fun setEditMode(enabled: Boolean) {
        editMode = enabled
        if (enabled && !overlayVisible) {
            overlayVisible = true
            overlayView?.visibility = View.VISIBLE
        }
        val wm = windowManager ?: return
        val v = overlayView ?: return
        val lp = windowLayoutParams ?: return
        lp.flags = OverlayPassThrough.flagsForEditMode(enabled)
        runCatching { wm.updateViewLayout(v, lp) }
        OverlayPassThrough.updateEditHandleAppearance(this, editHandleView, enabled)
        refreshNotification()
    }

    private fun showOverlay() {
        val wm = windowManager ?: run {
            stopSelf()
            return
        }
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(1)
        val screenH = dm.heightPixels.coerceAtLeast(1)

        lifecycleRegistry.currentState = Lifecycle.State.RESUMED

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@CalibrationOverlayService)
            setViewTreeSavedStateRegistryOwner(this@CalibrationOverlayService)
            setContent {
                TunerTheme {
                    CalibrationOverlayContent(
                        screenW = screenW,
                        screenH = screenH,
                        onInteraction = { resetIdleTimer() },
                        onSave = { draft ->
                            val boundProfileId = AppGraph.profileRepository.activeProfileId.value
                            val saved = draft.copy(boundProfileId = boundProfileId)
                            AppGraph.lockRepository.save(saved)
                            AppGraph.impactTimeline.record(
                                keyId = "lock.${saved.name}.SAVED",
                                before = null,
                                after = "${"%.1f".format(saved.x * 100f)}%,${"%.1f".format(saved.y * 100f)}%",
                                source = ImpactSource.CURVE,
                            )
                            stopSelf()
                        },
                        onCancel = { stopSelf() },
                    )
                }
            }
        }

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            OverlayCompat.overlayWindowType(),
            if (editMode) baseFlags else (baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        windowLayoutParams = lp

        runCatching {
            wm.addView(view, lp)
            overlayView = view
            val (handle, _) = OverlayPassThrough.createEditHandle(
                context = this,
                windowManager = wm,
                initialEditMode = editMode,
                initialYDp = 280,
                onToggleEdit = {
                    resetIdleTimer()
                    setEditMode(!editMode)
                },
            )
            editHandleView = handle
        }.onFailure {
            activeInstance.set(false)
            stopSelf()
        }
    }

    private fun resetIdleTimer() {
        handler.removeCallbacks(idleDismissRunnable)
        handler.postDelayed(idleDismissRunnable, IDLE_TIMEOUT_MS)
    }

    private fun refreshNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification =
        AndroidXNotificationCompat.Builder(this, TunerNotifications.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_tuner_mark)
            .setContentTitle("TUNER Calibration")
            .setContentText(if (overlayVisible) "Pass-through · Tap EDIT handle to adjust" else "Overlay hidden")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(AndroidXNotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                if (overlayVisible) "Hide Overlay" else "Show Overlay",
                OverlayPassThrough.servicePendingIntent(
                    this,
                    20021,
                    Intent(this, CalibrationOverlayService::class.java).setAction(ACTION_TOGGLE_VISIBILITY),
                ),
            )
            .addAction(
                0,
                if (editMode) "Done Editing" else "Edit Overlay",
                OverlayPassThrough.servicePendingIntent(
                    this,
                    20022,
                    Intent(this, CalibrationOverlayService::class.java).setAction(ACTION_TOGGLE_EDIT),
                ),
            )
            .build()

    override fun onDestroy() {
        handler.removeCallbacks(idleDismissRunnable)
        if (screenOffReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffReceiverRegistered = false
        }
        editHandleView?.let { h ->
            runCatching { windowManager?.removeView(h) }
            editHandleView = null
        }
        overlayView?.let { v ->
            runCatching { windowManager?.removeView(v) }
            overlayView = null
            activeInstance.set(false)
        }
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }
}
