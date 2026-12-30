package dev.tuner.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.TelemetrySourceIds
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.overlay.OverlayPassThrough
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Draggable, resizable, semi-transparent floating mini-graph overlay (TYPE_APPLICATION_OVERLAY).
 * Displays live Touch Velocity or FPS from AppGraph.telemetryCollector.
 */
class OverlayGraphService : Service() {

    companion object {
        private const val CHANNEL_ID = "tuner_overlay_channel"
        private const val NOTIF_ID = 4109
        const val ACTION_STOP = "dev.tuner.app.overlay.STOP"
        const val ACTION_TOGGLE_EDIT = "dev.tuner.app.overlay.TOGGLE_EDIT"
        const val ACTION_TOGGLE_VISIBILITY = "dev.tuner.app.overlay.TOGGLE_VISIBILITY"

        private val _runningFlow = MutableStateFlow(false)
        val runningFlow: StateFlow<Boolean> = _runningFlow.asStateFlow()

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var rootParams: WindowManager.LayoutParams? = null
    private var editHandleView: TextView? = null
    private var graphView: MiniOverlayGraphView? = null
    private var modeButton: TextView? = null
    private var showFps = true
    private var editMode = false
    private var overlayVisible = true
    private var screenOffReceiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            graphView?.invalidate()
            handler.postDelayed(this, 100L)
        }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF &&
                AppGraph.appSettings.settings.value.autoHideOverlayOnScreenOff
            ) {
                setOverlayVisible(false)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenOffReceiverRegistered = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_EDIT -> {
                setEditMode(!editMode)
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_VISIBILITY -> {
                setOverlayVisible(!overlayVisible)
                return START_NOT_STICKY
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        if (rootView == null) {
            attachOverlay()
        }
        isRunning = true
        _runningFlow.value = true
        return START_NOT_STICKY
    }

    private fun setOverlayVisible(visible: Boolean) {
        overlayVisible = visible
        rootView?.visibility = if (visible) View.VISIBLE else View.GONE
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
            rootView?.visibility = View.VISIBLE
        }
        val wm = windowManager ?: return
        val rv = rootView ?: return
        val lp = rootParams ?: return
        lp.flags = OverlayPassThrough.flagsForEditMode(enabled)
        runCatching { wm.updateViewLayout(rv, lp) }
        OverlayPassThrough.updateEditHandleAppearance(this, editHandleView, enabled)
        refreshNotification()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        if (screenOffReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffReceiverRegistered = false
        }
        editHandleView?.let { h ->
            runCatching { windowManager?.removeView(h) }
        }
        rootView?.let { v ->
            runCatching { windowManager?.removeView(v) }
        }
        editHandleView = null
        rootView = null
        graphView = null
        isRunning = false
        _runningFlow.value = false
        super.onDestroy()
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("TUNER Overlay Active")
        .setContentText(if (overlayVisible) "Pass-through · Tap EDIT handle to drag/resize" else "Overlay hidden")
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOngoing(true)
        .addAction(
            0,
            if (overlayVisible) "Hide Overlay" else "Show Overlay",
            OverlayPassThrough.servicePendingIntent(
                this,
                41091,
                Intent(this, OverlayGraphService::class.java).setAction(ACTION_TOGGLE_VISIBILITY),
            ),
        )
        .addAction(
            0,
            if (editMode) "Done Editing" else "Edit Overlay",
            OverlayPassThrough.servicePendingIntent(
                this,
                41092,
                Intent(this, OverlayGraphService::class.java).setAction(ACTION_TOGGLE_EDIT),
            ),
        )
        .build()

    private fun refreshNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.notify(NOTIF_ID, buildNotification()) }
    }

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "TUNER Overlay", NotificationManager.IMPORTANCE_LOW),
            )
        }
        ForegroundServiceCompat.startForegroundCompat(
            service = this,
            notificationId = NOTIF_ID,
            notification = buildNotification(),
        )
    }

    private fun attachOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm

        val density = resources.displayMetrics.density
        val initialW = (210 * density).toInt()
        val initialH = (112 * density).toInt()

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            initialW,
            initialH,
            layoutType,
            OverlayPassThrough.DEFAULT_PASS_THROUGH_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (120 * density).toInt()
        }
        rootParams = params

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xD912161C.toInt())
            setPadding(
                (6 * density).toInt(),
                (4 * density).toInt(),
                (6 * density).toInt(),
                (4 * density).toInt(),
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleText = TextView(this).apply {
            text = "TUNER OVL"
            setTextColor(0xFF7D8A99.toInt())
            textSize = 9f
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val modeBtn = TextView(this).apply {
            text = "[FPS]"
            setTextColor(0xFF00FF9C.toInt())
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setPadding((6 * density).toInt(), 0, (6 * density).toInt(), 0)
            setOnClickListener {
                showFps = !showFps
                text = if (showFps) "[FPS]" else "[VEL]"
                graphView?.showFps = showFps
                graphView?.invalidate()
            }
        }
        modeButton = modeBtn

        val closeBtn = TextView(this).apply {
            text = "[X]"
            setTextColor(0xFFFF3B30.toInt())
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setOnClickListener { stopSelf() }
        }
        header.addView(titleText)
        header.addView(modeBtn)
        header.addView(closeBtn)

        val graph = MiniOverlayGraphView(this).also {
            it.showFps = showFps
            it.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        graphView = graph

        val resizeHandle = TextView(this).apply {
            text = "◢"
            setTextColor(0xFF7A828F.toInt())
            textSize = 9f
            gravity = Gravity.END
        }

        // Drag header to reposition
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        // Drag corner handle to resize
        var startW = initialW
        var startH = initialH
        resizeHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startW = params.width
                    startH = params.height
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.width = (startW + (event.rawX - touchX).toInt()).coerceIn((140 * density).toInt(), (420 * density).toInt())
                    params.height = (startH + (event.rawY - touchY).toInt()).coerceIn((80 * density).toInt(), (260 * density).toInt())
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        container.addView(header)
        container.addView(graph)
        container.addView(resizeHandle)

        rootView = container
        runCatching { wm.addView(container, params) }
        val (handle, _) = OverlayPassThrough.createEditHandle(
            context = this,
            windowManager = wm,
            initialEditMode = editMode,
            initialYDp = 64,
            onToggleEdit = { setEditMode(!editMode) },
        )
        editHandleView = handle
        handler.post(tickRunnable)
    }

    private class MiniOverlayGraphView(context: Context) : View(context) {
        var showFps: Boolean = true
        private val gridPaint = Paint().apply {
            color = 0xFF151C24.toInt()
            strokeWidth = 1f
        }
        private val tracePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00FF9C.toInt()
            strokeWidth = 2.2f
            style = Paint.Style.STROKE
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6E8EC.toInt()
            typeface = Typeface.MONOSPACE
            textSize = 22f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawLine(0f, h / 2f, w, h / 2f, gridPaint)
            canvas.drawLine(w / 2f, 0f, w / 2f, h, gridPaint)

            val collector = runCatching { AppGraph.telemetryCollector }.getOrNull() ?: return
            val bufId = if (showFps) TelemetrySourceIds.FRAME else TelemetrySourceIds.VELOCITY
            val buf = collector.buffers[bufId] ?: return
            val values = buf.snapshot().takeLast(60).mapNotNull { s ->
                when {
                    showFps && s is Sample.FrameSample -> s.fps
                    !showFps && s is Sample.VelocitySample -> s.speed
                    else -> null
                }
            }
            if (values.isEmpty()) {
                canvas.drawText(if (showFps) "FPS: --" else "VEL: --", 4f, h / 2f, labelPaint)
                return
            }
            val latest = values.last()
            canvas.drawText(
                if (showFps) "${"%.0f".format(latest)} fps" else "${"%.0f".format(latest)} px/s",
                4f,
                22f,
                labelPaint,
            )
            if (values.size >= 2) {
                val min = values.minOrNull() ?: 0f
                val max = (values.maxOrNull() ?: 1f).let { if (it <= min) min + 1f else it }
                val span = max - min
                val path = Path()
                values.forEachIndexed { idx, v ->
                    val x = (idx.toFloat() / (values.size - 1)) * w
                    val y = h - 4f - ((v - min) / span) * (h - 28f)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, tracePaint)
            }
        }
    }
}
