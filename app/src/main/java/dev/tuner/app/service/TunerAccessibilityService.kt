package dev.tuner.app.service

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.tuner.app.core.lock.TriggerType
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.launch

/**
 * Minimal AccessibilityService reading only TYPE_WINDOW_STATE_CHANGED package names
 * for per-game auto-profile switching, plus optional Vol-Down + Vol-Up 2s key-chord
 * panic/lock trigger. Never retrieves window content or text.
 */
class TunerAccessibilityService : AccessibilityService() {

    private var volUpDown = false
    private var volDownDown = false
    private var chordStartMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        runCatching { AppGraph.foregroundWatcher.onAccessibilityConnected() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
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
        val lock = AppGraph.lockRepository.locks.value.firstOrNull { it.trigger == TriggerType.KEY_CHORD } ?: return
        val dm = resources.displayMetrics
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
    }

    override fun onInterrupt() {
        // No-op: service does not hold active audio/feedback queues.
    }

    override fun onDestroy() {
        runCatching { AppGraph.foregroundWatcher.onAccessibilityDisconnected() }
        super.onDestroy()
    }
}
