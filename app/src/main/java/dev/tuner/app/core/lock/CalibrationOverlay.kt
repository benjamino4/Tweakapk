package dev.tuner.app.core.lock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Paint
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.R
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Full-screen semi-transparent calibration overlay (SYSTEM_ALERT_WINDOW).
 * Interactive elements: draggable start marker, draggable lock crosshair,
 * ±1px / ±0.5% nudge steppers, Test, Repeat x3 scatter plot, Save Lock, Cancel.
 * Auto-dismisses after 120 seconds of idle inactivity.
 */
class CalibrationOverlay : Service() {

    companion object {
        private const val CHANNEL_ID = "tuner_calib_channel"
        private const val NOTIF_ID = 4110
        private const val IDLE_TIMEOUT_MS = 120_000L
        const val ACTION_STOP = "dev.tuner.app.calib.STOP"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }

    private var wm: WindowManager? = null
    private var rootView: View? = null
    private var calibView: CalibCanvasView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val idleDismiss = Runnable { stopSelf() }

    private var screenW = 1080
    private var screenH = 2400
    private var startX = 280f
    private var startY = 1500f
    private var lockX = 540f
    private var lockY = 960f
    private var scatterPoints = emptyList<Pair<Float, Float>>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundSafe()
        if (rootView == null) {
            attachOverlay()
        }
        resetIdleTimer()
        _isRunning.value = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(idleDismiss)
        rootView?.let { runCatching { wm?.removeView(it) } }
        rootView = null
        calibView = null
        _isRunning.value = false
        super.onDestroy()
    }

    private fun resetIdleTimer() {
        handler.removeCallbacks(idleDismiss)
        handler.postDelayed(idleDismiss, IDLE_TIMEOUT_MS)
    }

    private fun startForegroundSafe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "TUNER Calibration", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("TUNER Lock Calibration")
            .setContentText("Drag crosshair to place fixed endpoint (auto-closes after 120s idle)")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    private fun attachOverlay() {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        wm = windowManager
        val dm = resources.displayMetrics
        screenW = dm.widthPixels.coerceAtLeast(1)
        screenH = dm.heightPixels.coerceAtLeast(1)
        startX = screenW * 0.25f
        startY = screenH * 0.65f
        lockX = screenW * 0.5f
        lockY = screenH * 0.42f

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )

        val root = FrameLayout(this).apply {
            setBackgroundColor(0x550B0C0E)
        }

        val canvasView = CalibCanvasView(this)
        calibView = canvasView
        root.addView(
            canvasView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        val density = dm.density
        val pad = (8 * density).toInt()
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE131519.toInt())
            setPadding(pad, pad, pad, pad)
        }

        val title = makeLabel("CALIBRATION // FIXED ENDPOINT (120s IDLE)", 0xFFC6F24E.toInt())
        bar.addView(title)

        val nudgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nudgeRow.addView(makeBtn("-1px X") { nudge(-1f, 0f) })
        nudgeRow.addView(makeBtn("+1px X") { nudge(1f, 0f) })
        nudgeRow.addView(makeBtn("-0.5% Y") { nudge(0f, -screenH * 0.005f) })
        nudgeRow.addView(makeBtn("+0.5% Y") { nudge(0f, screenH * 0.005f) })
        bar.addView(nudgeRow)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actionRow.addView(makeBtn("TEST", 0xFFE6E8EC.toInt()) { runTest(repeat = 1) })
        actionRow.addView(makeBtn("x3", 0xFFF2A93B.toInt()) { runTest(repeat = 3) })
        actionRow.addView(makeBtn("SAVE", 0xFFC6F24E.toInt()) { saveAndClose() })
        actionRow.addView(makeBtn("CANCEL", 0xFFF2554E.toInt()) { stopSelf() })
        bar.addView(actionRow)

        val barParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply {
            bottomMargin = (32 * density).toInt()
            leftMargin = pad
            rightMargin = pad
        }
        root.addView(bar, barParams)

        rootView = root
        runCatching { windowManager.addView(root, params) }
    }

    private fun nudge(dx: Float, dy: Float) {
        lockX = (lockX + dx).coerceIn(0f, screenW.toFloat())
        lockY = (lockY + dy).coerceIn(0f, screenH.toFloat())
        resetIdleTimer()
        calibView?.invalidate()
    }

    private fun currentDraftLock(): LockPoint {
        val (nx, ny) = LockPoint.normalizeToPercentage(lockX, lockY, screenW, screenH)
        return LockPoint(
            name = "LOCK_${System.currentTimeMillis() % 1000}",
            mode = LockMode.PERCENTAGE,
            x = nx,
            y = ny,
        )
    }

    private fun runTest(repeat: Int) {
        resetIdleTimer()
        val draft = currentDraftLock()
        val shaper = AppGraph.shaperParams.value
        AppGraph.ioScope.launch {
            if (repeat == 3) {
                scatterPoints = AppGraph.lockExecutor.repeatX3(
                    draft, startX to startY, shaper, screenW, screenH,
                )
            } else {
                val res = AppGraph.lockExecutor.execute(
                    draft, startX to startY, shaper, screenW, screenH,
                )
                scatterPoints = listOf(res.endpointPx)
            }
            handler.post { calibView?.invalidate() }
        }
    }

    private fun saveAndClose() {
        resetIdleTimer()
        val saved = currentDraftLock()
        AppGraph.lockRepository.save(saved)
        AppGraph.impactTimeline.record(
            keyId = "lock.saved.${saved.name}",
            before = null,
            after = "${"%.1f".format(saved.x * 100)}%,${"%.1f".format(saved.y * 100)}%",
            source = dev.tuner.app.core.telemetry.ImpactSource.CURVE,
        )
        stopSelf()
    }

    private fun makeLabel(text: String, color: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(color)
        textSize = 10f
        typeface = Typeface.MONOSPACE
        setPadding(4, 4, 4, 8)
    }

    private fun makeBtn(label: String, color: Int = 0xFFE6E8EC.toInt(), onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = "[$label]"
            setTextColor(color)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(4, 16, 4, 16)
            setOnClickListener { onClick() }
        }

    private inner class CalibCanvasView(context: Context) : View(context) {
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFC6F24E.toInt()
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        private val startPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6E8EC.toInt()
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA3A4150.toInt()
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        private val scatterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2A93B.toInt()
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE6E8EC.toInt()
            typeface = Typeface.MONOSPACE
            textSize = 24f
        }
        private var dragging: Int = 0 // 0=none, 1=start, 2=lock

        override fun onTouchEvent(event: MotionEvent): Boolean {
            resetIdleTimer()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val dLock = hypot(event.x - lockX, event.y - lockY)
                    val dStart = hypot(event.x - startX, event.y - startY)
                    dragging = when {
                        dLock < 96f && dLock <= dStart -> 2
                        dStart < 96f -> 1
                        else -> 2
                    }
                    if (dragging == 2) {
                        lockX = event.x.coerceIn(0f, screenW.toFloat())
                        lockY = event.y.coerceIn(0f, screenH.toFloat())
                    } else {
                        startX = event.x.coerceIn(0f, screenW.toFloat())
                        startY = event.y.coerceIn(0f, screenH.toFloat())
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging == 2) {
                        lockX = event.x.coerceIn(0f, screenW.toFloat())
                        lockY = event.y.coerceIn(0f, screenH.toFloat())
                    } else if (dragging == 1) {
                        startX = event.x.coerceIn(0f, screenW.toFloat())
                        startY = event.y.coerceIn(0f, screenH.toFloat())
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = 0
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // Connecting vector
            canvas.drawLine(startX, startY, lockX, lockY, ghostPaint)

            // Ghost trail of last executed path
            val trail = AppGraph.lockExecutor.lastTrail.value
            for (i in 1 until trail.size) {
                canvas.drawLine(trail[i - 1].first, trail[i - 1].second, trail[i].first, trail[i].second, ghostPaint)
            }

            // Start marker
            canvas.drawCircle(startX, startY, 26f, startPaint)
            canvas.drawText("START", startX + 32f, startY + 8f, textPaint)

            // Fixed lock crosshair
            canvas.drawCircle(lockX, lockY, 34f, linePaint)
            canvas.drawLine(lockX - 52f, lockY, lockX + 52f, lockY, linePaint)
            canvas.drawLine(lockX, lockY - 52f, lockX, lockY + 52f, linePaint)
            val pctX = (lockX / screenW) * 100f
            val pctY = (lockY / screenH) * 100f
            canvas.drawText(
                "LOCK ${"%.1f".format(pctX)}% ${"%.1f".format(pctY)}%",
                lockX + 40f,
                lockY - 12f,
                textPaint,
            )

            // Repeat x3 endpoint scatter mini-plot
            if (scatterPoints.isNotEmpty()) {
                scatterPoints.forEach { (sx, sy) ->
                    canvas.drawCircle(sx, sy, 6f, scatterPaint)
                }
            }
        }
    }
}
