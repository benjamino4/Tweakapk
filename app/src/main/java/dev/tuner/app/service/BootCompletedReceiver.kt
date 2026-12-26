package dev.tuner.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.launch

/**
 * Silent BOOT_COMPLETED receiver that re-probes shell backends and posts a one-tap
 * Shizuku restart notification if Shizuku is installed but offline. Never launches UI.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        AppGraph.init(context)
        AppGraph.ioScope.launch {
            try {
                AppGraph.unlockManager.onBootCompleted()
            } finally {
                pending.finish()
            }
        }
    }
}
