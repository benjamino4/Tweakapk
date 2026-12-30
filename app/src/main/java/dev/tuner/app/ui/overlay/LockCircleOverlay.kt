package dev.tuner.app.ui.overlay

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.compat.NotificationCompat
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.lock.LockCircle
import dev.tuner.app.core.lock.fingerprint
import dev.tuner.app.core.lock.reDerive
import dev.tuner.app.core.lock.toHeadLevelLock
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Floating combat-zone lock circle overlay.
 * - Uses TYPE_APPLICATION_OVERLAY (API 26+) / TYPE_PHONE (API 24-25) via OverlayCompat.
 * - Drag inside circle to move; drag outer radius handle or pinch to resize.
 * - Nudge toolbar (±1px / ±0.5%), Lock, Test, Cancel buttons.
 * - Live mono label chip "Y=0.42 R=0.06", optional ghost trail, LOCKED pulse.
 * - Auto-timeout after 120s idle.
 */
class LockCircleOverlay : Service() {

    companion object {
        const val ACTION_STOP = "dev.tuner.app.action.STOP_CIRCLE_OVERLAY"
        const val ACTION_SET_EDIT_MODE = "dev.tuner.app.action.SET_CIRCLE_EDIT_MODE"
        const val ACTION_TOGGLE_EDIT = "dev.tuner.app.action.TOGGLE_CIRCLE_EDIT"
        const val ACTION_TOGGLE_VISIBILITY = "dev.tuner.app.action.TOGGLE_CIRCLE_VISIBILITY"
        const val EXTRA_EDIT_MODE = "extra_edit_mode"
        const val IDLE_TIMEOUT_MS = 120_000L
        const val NOTIF_ID = 4302

        private val _runningFlow = MutableStateFlow(false)
        val runningFlow: StateFlow<Boolean> = _runningFlow.asStateFlow()

        private val _editModeFlow = MutableStateFlow(false)
        val editModeFlow: StateFlow<Boolean> = _editModeFlow.asStateFlow()

        @Volatile
        var editingCircle: LockCircle? = null
    }

    private var windowManager: WindowManager? = null
    private var circleView: CircleCanvasView? = null
    private var circleParams: WindowManager.LayoutParams? = null
    private var toolbarView: LinearLayout? = null
    private var editHandleView: TextView? = null
    private var labelChip: TextView? = null
    private var editMode: Boolean = false
    private var overlayVisible: Boolean = true
    private var screenOffReceiverRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val idleShutdown = Runnable { stopSelf() }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF &&
                AppGraph.appSettings.settings.value.autoHideOverlayOnScreenOff
            ) {
                setOverlayVisible(false)
            }
        }
    }

    private var screenW = 1080
    private var screenH = 2400
    private var densityDpi = 420
    private var circle = LockCircle()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _runningFlow.value = true
        NotificationCompat.ensureChannels(this)
        ForegroundServiceCompat.startForegroundCompat(this, NOTIF_ID, buildNotification())

        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenOffReceiverRegistered = true
        }

        refreshDisplayMetrics()
        circle = (editingCircle ?: AppGraph.lockRepository.circles.value.firstOrNull() ?: LockCircle()).let {
            reDerive(it, screenW, screenH, densityDpi)
        }
        setupWindows()
        resetIdleTimer()
    }

    private fun buildNotification() = androidx.core.app.NotificationCompat.Builder(this, NotificationCompat.CHANNEL_STATUS)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("TUNER Rail Overlay")
        .setContentText(if (overlayVisible) "Pass-through active · Tap EDIT handle to adjust" else "Overlay hidden · Rail saved")
        .setOngoing(true)
        .addAction(
            0,
            if (overlayVisible) "Hide Overlay" else "Show Overlay",
            OverlayPassThrough.servicePendingIntent(
                this,
                43021,
                Intent(this, LockCircleOverlay::class.java).setAction(ACTION_TOGGLE_VISIBILITY),
            ),
        )
        .addAction(
            0,
            if (editMode) "Done Editing" else "Edit Overlay",
            OverlayPassThrough.servicePendingIntent(
                this,
                43022,
                Intent(this, LockCircleOverlay::class.java).setAction(ACTION_TOGGLE_EDIT),
            ),
        )
        .build()

    private fun refreshNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
        runCatching { nm.notify(NOTIF_ID, buildNotification()) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SET_EDIT_MODE -> {
                setEditMode(intent.getBooleanExtra(EXTRA_EDIT_MODE, true))
            }
            ACTION_TOGGLE_EDIT -> {
                setEditMode(!editMode)
            }
            ACTION_TOGGLE_VISIBILITY -> {
                setOverlayVisible(!overlayVisible)
            }
            else -> {
                if (intent?.hasExtra(EXTRA_EDIT_MODE) == true) {
                    setEditMode(intent.getBooleanExtra(EXTRA_EDIT_MODE, false))
                }
            }
        }
        resetIdleTimer()
        return START_NOT_STICKY
    }

    private fun setOverlayVisible(visible: Boolean) {
        overlayVisible = visible
        circleView?.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible && editMode) {
            setEditMode(false)
        } else {
            toolbarView?.visibility = if (visible && editMode) View.VISIBLE else View.GONE
            refreshNotification()
        }
    }

    private fun setEditMode(enabled: Boolean) {
        editMode = enabled
        _editModeFlow.value = enabled
        val wm = windowManager ?: return
        val cv = circleView ?: return
        val lp = circleParams ?: return
        if (enabled && !overlayVisible) {
            overlayVisible = true
            cv.visibility = View.VISIBLE
        }
        lp.flags = OverlayPassThrough.flagsForEditMode(enabled)
        runCatching { wm.updateViewLayout(cv, lp) }
        toolbarView?.visibility = if (enabled) View.VISIBLE else View.GONE
        OverlayPassThrough.updateEditHandleAppearance(this, editHandleView, enabled)
        updateLabel()
        refreshNotification()
        cv.invalidate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshDisplayMetrics()
        circle = reDerive(circle, screenW, screenH, densityDpi)
        updateLabel()
        circleView?.invalidate()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleShutdown)
        if (screenOffReceiverRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffReceiverRegistered = false
        }
        removeWindows()
        _runningFlow.value = false
        _editModeFlow.value = false
        super.onDestroy()
    }

    private fun refreshDisplayMetrics() {
        val dm = resources.displayMetrics
        screenW = dm.widthPixels.coerceAtLeast(1)
        screenH = dm.heightPixels.coerceAtLeast(1)
        densityDpi = dm.densityDpi.coerceAtLeast(1)
    }

    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(idleShutdown)
        mainHandler.postDelayed(idleShutdown, IDLE_TIMEOUT_MS)
    }

    private fun setupWindows() {
        if (!OverlayCompat.canDraw(this)) {
            stopSelf()
            return
        }
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        windowManager = wm
        val overlayType = OverlayCompat.overlayType()

        val cView = CircleCanvasView(this)
        val passThroughFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            passThroughFlags,
            PixelFormat.TRANSLUCENT,
        )
        circleParams = canvasParams
        runCatching { wm.addView(cView, canvasParams) }
        circleView = cView

        val bar = buildToolbar().apply {
            visibility = if (editMode) View.VISIBLE else View.GONE
        }
        val barParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 48
        }
        runCatching { wm.addView(bar, barParams) }
        toolbarView = bar

        val (handle, _) = OverlayPassThrough.createEditHandle(
            context = this,
            windowManager = wm,
            initialEditMode = editMode,
            initialYDp = 160,
            onToggleEdit = {
                resetIdleTimer()
                setEditMode(!editMode)
            },
        )
        editHandleView = handle
        updateLabel()
    }

    private fun buildToolbar(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6131519"))
            setPadding(16, 10, 16, 10)
        }

        val chip = TextView(this).apply {
            setTextColor(Color.parseColor("#00FF9C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        labelChip = chip
        root.addView(chip)

        val nudgeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nudgeRow.addView(miniBtn("Y-1px") { nudge(0f, -1f / screenH) })
        nudgeRow.addView(miniBtn("Y+1px") { nudge(0f, 1f / screenH) })
        nudgeRow.addView(miniBtn("Y-0.5%") { nudge(0f, -0.005f) })
        nudgeRow.addView(miniBtn("Y+0.5%") { nudge(0f, 0.005f) })
        root.addView(nudgeRow)

        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(miniBtn("LOCK", accent = true) {
            val saved = circle.copy(deviceFingerprint = fingerprint(screenW, screenH, densityDpi))
            AppGraph.lockRepository.saveCircle(saved)
            AppGraph.impactTimeline.record(
                keyId = "circle.save.${saved.name}",
                before = null,
                after = "Y=${"%.2f".format(saved.centerY)} R=${"%.2f".format(saved.radius)}",
                source = ImpactSource.CURVE,
            )
            AppGraph.updateSystemStatus { it.copy(lastCommandStatus = "CIRCLE_SAVED") }
            stopSelf()
        })
        actionRow.addView(miniBtn("TEST") {
            resetIdleTimer()
            val headLock = toHeadLevelLock(circle, screenW, screenH)
            AppGraph.ioScope.launch {
                AppGraph.headLevelExecutor.execute(headLock, tier = "SCRIPTED", screenW = screenW, screenH = screenH)
                mainHandler.post { circleView?.invalidate() }
            }
        })
        actionRow.addView(miniBtn("CANCEL") { stopSelf() })
        root.addView(actionRow)
        return root
    }

    private fun miniBtn(text: String, accent: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(if (accent) Color.parseColor("#07080A") else Color.parseColor("#E6E8EC"))
            setBackgroundColor(if (accent) Color.parseColor("#00FF9C") else Color.parseColor("#12161C"))
            setPadding(18, 8, 18, 8)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener {
                resetIdleTimer()
                onClick()
            }
        }
    }

    private fun nudge(dx: Float, dy: Float) {
        circle = circle.copy(
            centerX = (circle.centerX + dx).coerceIn(0.05f, 0.95f),
            centerY = (circle.centerY + dy).coerceIn(0.05f, 0.95f),
        )
        updateLabel()
        circleView?.invalidate()
    }

    private fun updateLabel() {
        val lockState = if (AppGraph.headLevelExecutor.lockedActive.value) " · LOCKED" else ""
        labelChip?.text = "Y=${"%.2f".format(circle.centerY)} R=${"%.2f".format(circle.radius)}$lockState"
    }

    private fun removeWindows() {
        val wm = windowManager ?: return
        circleView?.let { runCatching { wm.removeView(it) } }
        toolbarView?.let { runCatching { wm.removeView(it) } }
        editHandleView?.let { runCatching { wm.removeView(it) } }
        circleView = null
        toolbarView = null
        editHandleView = null
    }

    private inner class CircleCanvasView(ctx: Context) : View(ctx) {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1400FF9C") // 8% neon accent fill
            style = Paint.Style.FILL
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00FF9C")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6600FF9C")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFB020")
            style = Paint.Style.FILL
        }
        private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#AA3A4150")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }

        private var draggingMove = false
        private var draggingRadius = false
        private val scaleDetector = ScaleGestureDetector(
            ctx,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    resetIdleTimer()
                    val nextR = (circle.radius * detector.scaleFactor).coerceIn(0.02f, 0.35f)
                    circle = circle.copy(radius = nextR)
                    updateLabel()
                    invalidate()
                    return true
                }
            },
        )

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = circle.centerX * width
            val cy = circle.centerY * height
            val rPx = circle.radius * minOf(width, height)

            // Ghost trail of last injected path
            val trail = AppGraph.headLevelExecutor.lastTrail.value
            if (trail.size >= 2) {
                val p = Path()
                trail.forEachIndexed { idx, (tx, ty) ->
                    val px = tx / screenW.coerceAtLeast(1) * width
                    val py = ty / screenH.coerceAtLeast(1) * height
                    if (idx == 0) p.moveTo(px, py) else p.lineTo(px, py)
                }
                canvas.drawPath(p, ghostPaint)
            }

            // Hairline circle + inner tolerance ring + center crosshair
            strokePaint.color = if (AppGraph.headLevelExecutor.lockedActive.value) {
                Color.parseColor("#FFB020")
            } else {
                Color.parseColor("#00FF9C")
            }
            canvas.drawCircle(cx, cy, rPx, fillPaint)
            canvas.drawCircle(cx, cy, rPx, strokePaint)
            canvas.drawCircle(cx, cy, rPx * 0.55f, innerRingPaint)
            canvas.drawLine(cx - 18f, cy, cx + 18f, cy, strokePaint)
            canvas.drawLine(cx, cy - 18f, cx, cy + 18f, strokePaint)

            // Outer radius drag handle
            canvas.drawCircle(cx + rPx, cy, 14f, handlePaint)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            resetIdleTimer()
            val cx = circle.centerX * width
            val cy = circle.centerY * height
            val rPx = circle.radius * minOf(width, height)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val distHandle = hypot(event.x - (cx + rPx), event.y - cy)
                    val distCenter = hypot(event.x - cx, event.y - cy)
                    draggingRadius = distHandle <= 48f
                    draggingMove = !draggingRadius && distCenter <= rPx + 24f
                    return draggingMove || draggingRadius
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) return true
                    if (draggingRadius) {
                        val newR = (hypot(event.x - cx, event.y - cy) / minOf(width, height).coerceAtLeast(1))
                            .coerceIn(0.02f, 0.35f)
                        circle = circle.copy(radius = newR)
                    } else if (draggingMove) {
                        circle = circle.copy(
                            centerX = (event.x / width.coerceAtLeast(1)).coerceIn(0.05f, 0.95f),
                            centerY = (event.y / height.coerceAtLeast(1)).coerceIn(0.05f, 0.95f),
                        )
                    }
                    updateLabel()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    draggingMove = false
                    draggingRadius = false
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
