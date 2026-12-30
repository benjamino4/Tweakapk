package dev.tuner.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.tuner.app.core.lock.BandMode
import dev.tuner.app.core.lock.LockExecutor
import dev.tuner.app.core.lock.TriggerType
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Minimal AccessibilityService reading only TYPE_WINDOW_STATE_CHANGED package names
 * for per-game auto-profile switching, plus optional Vol-Down + Vol-Up 2s key-chord
 * panic/lock trigger. Never retrieves window content or text.
 */
class TunerAccessibilityService : AccessibilityService() {

    companion object {
        private val _foregroundPackage = MutableStateFlow<String?>(null)
        val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

        @Volatile
        private var activeRef: WeakReference<TunerAccessibilityService>? = null

        val isConnected: Boolean
            get() = activeRef?.get() != null

        fun dispatchLookSwipe(
            dxPx: Float,
            dyPx: Float,
            durationMs: Long = 28L,
            onResult: (Boolean) -> Unit = {},
        ): Boolean {
            val svc = activeRef?.get() ?: run {
                onResult(false)
                return false
            }
            val dm = svc.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1).toFloat()
            val h = dm.heightPixels.coerceAtLeast(1).toFloat()
            val startX = (w * 0.62f).coerceIn(24f, w - 24f)
            val startY = (h * 0.50f).coerceIn(24f, h - 24f)
            val endX = (startX + dxPx).coerceIn(12f, w - 12f)
            val endY = (startY + dyPx).coerceIn(12f, h - 12f)
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(endX, endY)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(10L, 400L))
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            return runCatching {
                svc.dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            onResult(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            onResult(false)
                        }
                    },
                    null,
                )
            }.getOrElse {
                onResult(false)
                false
            }
        }
    }

    private var volUpDown = false
    private var volDownDown = false
    private var chordStartMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeRef = WeakReference(this)
        runCatching { AppGraph.init(applicationContext) }
        runCatching { AppGraph.foregroundWatcher.onAccessibilityConnected() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isNotBlank() && pkg != packageName) {
            _foregroundPackage.value = pkg
            runCatching { AppGraph.autoProfileEngine.onForegroundChanged(pkg) }
        }
        runCatching { AppGraph.foregroundWatcher.onAccessibilityWindowChanged(pkg) }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        val now = System.currentTimeMillis()
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> volUpDown = event.action == KeyEvent.ACTION_DOWN
            KeyEvent.KEYCODE_VOLUME_DOWN -> volDownDown = event.action == KeyEvent.ACTION_DOWN
            else -> return false
        }
        if (volUpDown && volDownDown) {
            if (chordStartMs == 0L) {
                chordStartMs = now
            } else if (now - chordStartMs >= 2000L) {
                chordStartMs = 0L
                handleKeyChordTrigger()
            }
        } else {
            chordStartMs = 0L
        }
        return false
    }

    private fun handleKeyChordTrigger() {
        // Panic release takes precedence if a lock hold is currently active
        if (AppGraph.lockExecutor.isExecuting.value) {
            AppGraph.lockExecutor.panicRelease()
            return
        }
        val lock = AppGraph.lockRepository.locks.value.firstOrNull { it.trigger == TriggerType.KEY_CHORD }
        val dm = resources.displayMetrics
        if (lock != null) {
            AppGraph.impactTimeline.record(
                keyId = "trigger.key_chord.${lock.name}",
                before = null,
                after = "FIRED",
                source = ImpactSource.CURVE,
            )
            AppGraph.ioScope.launch {
                AppGraph.lockExecutor.execute(
                    lock = lock,
                    startPoint = (dm.widthPixels * 0.25f) to (dm.heightPixels * 0.65f),
                    shaper = AppGraph.shaperParams.value,
                    screenWidth = dm.widthPixels,
                    screenHeight = dm.heightPixels,
                )
            }
            return
        }

        val headLock = AppGraph.activeLock.value ?: return
        val (curX, _) = AppGraph.holdCoords.value
        AppGraph.holdCoords.value = curX to (headLock.headY * dm.heightPixels)
        if (headLock.bandMode == BandMode.SNAP_HOLD) {
            val intent = Intent(this, TunerService::class.java)
                .setAction(TunerService.ACTION_HOLD_START)
                .putExtra(TunerService.EXTRA_LOCK_ID, headLock.id)
                .putExtra(TunerService.EXTRA_HOLD_MS, headLock.holdMs)
            runCatching { startService(intent) }
        } else {
            AppGraph.ioScope.launch {
                LockExecutor(AppGraph.shellRouter).buildAndRunReturn(
                    lock = headLock,
                    fromY = headLock.headY,
                    x = 0.5f,
                    screenW = dm.widthPixels,
                    screenH = dm.heightPixels,
                )
            }
        }
    }

    override fun onInterrupt() {
        // No-op: service does not hold active audio/feedback queues.
    }

    override fun onDestroy() {
        if (activeRef?.get() === this) activeRef = null
        runCatching { AppGraph.foregroundWatcher.onAccessibilityDisconnected() }
        super.onDestroy()
    }
}
