package dev.tuner.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ResetActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_RESET_ALL = "dev.tuner.app.RESET_ALL"
        const val ACTION_PANIC_UP = "dev.tuner.app.PANIC_UP"
        const val ACTION_UNDO_PROFILE = "dev.tuner.app.UNDO_PROFILE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppGraph.init(context)
                when (intent.action) {
                    ACTION_RESET_ALL -> AppGraph.boostEngine.restoreAll()
                    ACTION_PANIC_UP -> AppGraph.shellRouter.exec("input motionevent UP 0 0", 1_500L)
                    ACTION_UNDO_PROFILE -> {
                        AppGraph.autoProfileEngine.undoLast()
                        AppGraph.undoLastAutoProfile()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
