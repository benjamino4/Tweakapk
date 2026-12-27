package dev.tuner.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.R
import dev.tuner.app.MainActivity
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.compat.TunerNotifications
import dev.tuner.app.core.registry.PendingAutoRevert
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service hosting:
 * 1) Persistent status notification displaying dirty key count + "Reset All" action.
 * 2) Auto-revert countdown notification with "Keep" / "Cancel" actions for dangerous keys.
 */
class TunerService : Service() {

    companion object {
        const val CHANNEL_STATUS = "tuner_status_channel"
        const val CHANNEL_REVERT = "tuner_revert_channel"
        const val NOTIF_ID_STATUS = 4101
        const val NOTIF_ID_REVERT = 4102
        const val NOTIF_ID_CURVE = 4103
        const val NOTIF_ID_AUTO_PROFILE = 4104
        const val NOTIF_ID_LOCK = 4105

        const val ACTION_START = "dev.tuner.app.action.START"
        const val ACTION_STOP = "dev.tuner.app.STOP_SERVICE"
        const val ACTION_HOLD_START = "dev.tuner.app.HOLD_START"
        const val ACTION_HOLD_STOP = "dev.tuner.app.HOLD_STOP"
        const val EXTRA_LOCK_ID = "lock_id"
        const val EXTRA_HOLD_MS = "hold_ms"
        const val ACTION_RESET_ALL = "dev.tuner.app.action.RESET_ALL"
        const val ACTION_KEEP_REVERT = "dev.tuner.app.action.KEEP_REVERT"
        const val ACTION_CANCEL_REVERT = "dev.tuner.app.action.CANCEL_REVERT"
        const val ACTION_PLAY_CURVE = "dev.tuner.app.action.PLAY_CURVE"
        const val ACTION_STOP_CURVE = "dev.tuner.app.action.STOP_CURVE"
        const val ACTION_UNDO_AUTO_PROFILE = "dev.tuner.app.action.UNDO_AUTO_PROFILE"
        const val ACTION_EXEC_LOCK = "dev.tuner.app.action.EXEC_LOCK"
        const val ACTION_PANIC_RELEASE = "dev.tuner.app.action.PANIC_RELEASE"

        private val _holdActive = MutableStateFlow(false)
        val holdActive: StateFlow<Boolean> = _holdActive.asStateFlow()

        private val _activeLockName = MutableStateFlow<String?>(null)
        val activeLockName: StateFlow<String?> = _activeLockName.asStateFlow()

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_STATUS,
                    "TUNER Session Status",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows dirty tweak count and quick Reset All action."
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_REVERT,
                    "TUNER Auto-Revert Guard",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Countdown alert to keep or revert dangerous tuning keys."
                },
            )
        }

        fun syncDirtyNotification(context: Context, dirtyCount: Int) {
            if (!AppGraph.appSettings.settings.value.notificationsEnabled) return
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIF_ID_STATUS, buildStatusNotification(context, dirtyCount))
        }

        fun notifyAutoProfileApplied(context: Context, profileName: String, packageName: String) {
            if (!AppGraph.appSettings.settings.value.notificationsEnabled) return
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val undoPi = PendingIntent.getService(
                context,
                401,
                Intent(context, TunerService::class.java).apply { action = ACTION_UNDO_AUTO_PROFILE },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_STATUS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Profile $profileName applied")
                .setContentText("Applied for $packageName")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .addAction(0, "Undo", undoPi)
                .build()
            nm.notify(NOTIF_ID_AUTO_PROFILE, notif)
        }

        fun syncAutoRevertNotification(context: Context, pending: PendingAutoRevert?) {
            ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (pending == null) {
                nm.cancel(NOTIF_ID_REVERT)
                return
            }

            val keepIntent = Intent(context, TunerService::class.java).apply {
                action = ACTION_KEEP_REVERT
            }
            val keepPi = PendingIntent.getService(
                context,
                201,
                keepIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val cancelIntent = Intent(context, TunerService::class.java).apply {
                action = ACTION_CANCEL_REVERT
            }
            val cancelPi = PendingIntent.getService(
                context,
                202,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notif = NotificationCompat.Builder(context, CHANNEL_REVERT)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Reverting in ${pending.secondsRemaining}s — Keep?")
                .setContentText("${pending.descriptor.key} = ${pending.writtenValue} (prev: ${pending.previousValue})")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .addAction(0, "Keep", keepPi)
                .addAction(0, "Cancel", cancelPi)
                .build()

            nm.notify(NOTIF_ID_REVERT, notif)
        }

        private fun buildStatusNotification(context: Context, dirtyCount: Int): Notification {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val resetIntent = Intent(context, TunerService::class.java).apply {
                action = ACTION_RESET_ALL
            }
            val resetPi = PendingIntent.getService(
                context,
                101,
                resetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val statusText = if (dirtyCount == 0) {
                "Stock clean — 0 dirty keys"
            } else {
                "$dirtyCount dirty key${if (dirtyCount == 1) "" else "s"} active"
            }

            return NotificationCompat.Builder(context, CHANNEL_STATUS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("TUNER")
                .setContentText(statusText)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, "Reset All", resetPi)
                .build()
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var holdJob: Job? = null
    private var watchdogJob: Job? = null
    private var isForegroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(applicationContext)
        TunerNotifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        if (intent?.action == ACTION_STOP) {
            releaseAnyHold("stop")
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForegroundStarted = false
            stopSelf()
            return START_NOT_STICKY
        }

        val dirtyCount = AppGraph.registryRepository.dirtyKeys.value.size
        val statusNotif = if (_holdActive.value) {
            TunerNotifications.buildServiceNotification(this, dirtyCount, true, _activeLockName.value)
        } else {
            buildStatusNotification(this, dirtyCount)
        }

        ForegroundServiceCompat.startForegroundCompat(
            service = this,
            notificationId = NOTIF_ID_STATUS,
            notification = statusNotif,
        )
        isForegroundStarted = true

        when (intent?.action) {
            ACTION_HOLD_START -> {
                val lockId = intent.getStringExtra(EXTRA_LOCK_ID)
                val holdMs = intent.getIntExtra(EXTRA_HOLD_MS, 600).coerceAtLeast(0)
                startHold(lockId, holdMs)
            }
            ACTION_HOLD_STOP -> {
                releaseAnyHold("hold_stop")
            }
            ACTION_RESET_ALL -> {
                AppGraph.ioScope.launch {
                    AppGraph.boostEngine.restoreAll()
                    AppGraph.updateSystemStatus {
                        it.copy(activeProfile = "NONE", lastCommandStatus = "RESTORE_ALL")
                    }
                    syncDirtyNotification(this@TunerService, AppGraph.registryRepository.dirtyKeys.value.size)
                }
            }
            ACTION_KEEP_REVERT -> {
                AppGraph.autoRevertGuard.keep()
            }
            ACTION_CANCEL_REVERT -> {
                AppGraph.autoRevertGuard.cancelAndRevert()
            }
            ACTION_PLAY_CURVE -> {
                val payload = AppGraph.pendingCurvePlay
                if (payload != null) {
                    val (curve, cfg) = payload
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    val stopPi = PendingIntent.getService(
                        this,
                        301,
                        Intent(this, TunerService::class.java).apply { action = ACTION_STOP_CURVE },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    val playNotif = NotificationCompat.Builder(this, CHANNEL_STATUS)
                        .setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle("TUNER Curve Playback")
                        .setContentText("Injecting ${curve.preset.name} (${cfg.sampleCount} samples, ${cfg.totalDurationMs}ms)")
                        .setOngoing(true)
                        .setPriority(NotificationCompat.PRIORITY_LOW)
                        .addAction(0, "Stop", stopPi)
                        .build()
                    nm?.notify(NOTIF_ID_CURVE, playNotif)
                    val job = AppGraph.ioScope.launch {
                        try {
                            AppGraph.curvePlayer.play(curve, cfg)
                        } finally {
                            nm?.cancel(NOTIF_ID_CURVE)
                        }
                    }
                    AppGraph.curvePlayer.attachJob(job)
                }
            }
            ACTION_STOP_CURVE -> {
                AppGraph.curvePlayer.stop()
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIF_ID_CURVE)
            }
            ACTION_UNDO_AUTO_PROFILE -> {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIF_ID_AUTO_PROFILE)
                AppGraph.ioScope.launch {
                    AppGraph.undoLastAutoProfile()
                }
            }
            ACTION_EXEC_LOCK -> {
                val payload = AppGraph.pendingLockExecution
                if (payload != null) {
                    val (lock, startPt, dims) = payload
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    val panicPi = PendingIntent.getService(
                        this,
                        501,
                        Intent(this, TunerService::class.java).apply { action = ACTION_PANIC_RELEASE },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    val notif = NotificationCompat.Builder(this, CHANNEL_STATUS)
                        .setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle("TUNER Lock Active: ${lock.name}")
                        .setContentText("Hold ${lock.holdMs}ms · watchdog ${lock.holdMs + 2000}ms")
                        .setOngoing(true)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .addAction(0, "PANIC RELEASE (UP)", panicPi)
                        .build()
                    nm?.notify(NOTIF_ID_LOCK, notif)
                    val job = AppGraph.ioScope.launch {
                        try {
                            AppGraph.lockExecutor.execute(
                                lock = lock,
                                startPoint = startPt,
                                shaper = AppGraph.shaperParams.value,
                                screenWidth = dims.first,
                                screenHeight = dims.second,
                            )
                        } finally {
                            nm?.cancel(NOTIF_ID_LOCK)
                        }
                    }
                    AppGraph.lockExecutor.attachJob(job)
                }
            }
            ACTION_PANIC_RELEASE -> {
                releaseAnyHold("panic")
                AppGraph.lockExecutor.panicRelease()
                AppGraph.headLevelExecutor.panicRelease()
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIF_ID_LOCK)
            }
        }
        return START_STICKY
    }

    private fun startHold(lockId: String?, holdMs: Int) {
        releaseAnyHold("restart")
        _holdActive.value = true
        _activeLockName.value = lockId
        refreshHoldForeground()

        watchdogJob = serviceScope.launch {
            delay(holdMs.toLong() + 2_000L)
            if (_holdActive.value) {
                releaseAnyHold("watchdog")
            }
        }

        holdJob = serviceScope.launch {
            try {
                val deadline = System.currentTimeMillis() + holdMs
                while (System.currentTimeMillis() < deadline && _holdActive.value) {
                    val (x, y) = AppGraph.holdCoords.value
                    AppGraph.shellRouter.exec("input motionevent MOVE ${x.toInt()} ${y.toInt()}", 1_500L)
                    delay(32L)
                }
            } finally {
                withContext(NonCancellable) {
                    runCatching {
                        AppGraph.shellRouter.exec("input motionevent UP 0 0", 1_500L)
                    }
                }
                _holdActive.value = false
                _activeLockName.value = null
                if (isForegroundStarted) refreshHoldForeground()
            }
        }
    }

    private fun releaseAnyHold(reason: String) {
        val wasActive = _holdActive.value
        holdJob?.cancel()
        watchdogJob?.cancel()
        holdJob = null
        watchdogJob = null
        _holdActive.value = false
        _activeLockName.value = null
        if (wasActive) {
            serviceScope.launch {
                runCatching {
                    AppGraph.shellRouter.exec("input motionevent UP 0 0", 1_500L)
                }
            }
        }
        if (isForegroundStarted) refreshHoldForeground()
    }

    private fun refreshHoldForeground() {
        val dirtyCount = AppGraph.registryRepository.dirtyKeys.value.size
        val n = TunerNotifications.buildServiceNotification(
            context = this,
            dirtyCount = dirtyCount,
            holdActive = _holdActive.value,
            holdName = _activeLockName.value,
        )
        ForegroundServiceCompat.startForegroundCompat(this, NOTIF_ID_STATUS, n)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        releaseAnyHold("task_removed")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseAnyHold("destroy")
        serviceScope.cancel()
        super.onDestroy()
    }
}
