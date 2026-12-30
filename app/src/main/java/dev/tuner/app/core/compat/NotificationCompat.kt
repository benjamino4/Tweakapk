package dev.tuner.app.core.compat

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat as AndroidXNotificationCompat
import androidx.core.content.ContextCompat
import com.example.R

object NotificationCompat {

    const val CHANNEL_STATUS = "tuner_status_channel"
    const val CHANNEL_REVERT = "tuner_revert_channel"
    const val REQ_POST_NOTIFICATIONS = 9001

    fun requiresChannel(apiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        apiLevel >= Build.VERSION_CODES.O

    fun requiresRuntimePermission(apiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        apiLevel >= Build.VERSION_CODES.TIRAMISU

    fun ensureChannels(context: Context, apiLevel: Int = Build.VERSION.SDK_INT) {
        if (!requiresChannel(apiLevel)) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_STATUS,
                "TUNER Session Status",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shows dirty tweak count, Reset All, and Panic UP release."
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

    fun requestPostNotificationsIfNeeded(
        activity: Activity,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        if (!requiresRuntimePermission(apiLevel)) return false
        val granted = ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return false
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQ_POST_NOTIFICATIONS,
        )
        return true
    }

    fun buildServiceNotification(
        context: Context,
        title: String,
        body: String,
        contentIntent: PendingIntent?,
        resetAction: PendingIntent,
        panicAction: PendingIntent? = null,
    ): Notification {
        val builder = AndroidXNotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(
                if (panicAction != null) AndroidXNotificationCompat.PRIORITY_HIGH
                else AndroidXNotificationCompat.PRIORITY_LOW,
            )
            .addAction(0, "Reset All", resetAction)

        contentIntent?.let { builder.setContentIntent(it) }
        panicAction?.let { builder.addAction(0, "PANIC RELEASE (UP)", it) }
        return builder.build()
    }
}

object TunerNotifications {
    const val CH_SERVICE = NotificationCompat.CHANNEL_STATUS
    const val CH_RESET = NotificationCompat.CHANNEL_REVERT
    const val CH_PROFILE = "profile"
    const val ID_SERVICE = 1001
    const val ID_RESTART = 1002

    fun ensureChannels(context: Context) {
        NotificationCompat.ensureChannels(context)
        if (!NotificationCompat.requiresChannel()) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_PROFILE, "Profiles", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun buildServiceNotification(
        context: Context,
        dirtyCount: Int,
        holdActive: Boolean,
        holdName: String?,
    ): Notification {
        val open = PendingIntent.getActivity(
            context,
            0,
            android.content.Intent(context, dev.tuner.app.MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val reset = PendingIntent.getService(
            context,
            1,
            android.content.Intent(context, dev.tuner.app.service.TunerService::class.java)
                .setAction(dev.tuner.app.service.TunerService.ACTION_RESET_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val panic = if (holdActive) {
            PendingIntent.getService(
                context,
                2,
                android.content.Intent(context, dev.tuner.app.service.TunerService::class.java)
                    .setAction(dev.tuner.app.service.TunerService.ACTION_PANIC_RELEASE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        } else {
            null
        }
        val body = "Dirty: $dirtyCount" + if (holdActive) " · HOLD: ${holdName ?: "LOCK"}" else ""
        return NotificationCompat.buildServiceNotification(
            context = context,
            title = "TUNER",
            body = body,
            contentIntent = open,
            resetAction = reset,
            panicAction = panic,
        )
    }

    fun postRestartShizuku(context: Context) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val launchIntent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            ?: android.content.Intent(context, dev.tuner.app.MainActivity::class.java)
        val open = PendingIntent.getActivity(
            context,
            3,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = AndroidXNotificationCompat.Builder(context, CH_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("TUNER: backend offline")
            .setContentText("Tap to restart Shizuku (no PC needed)")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(ID_RESTART, n)
    }

    fun postProfileApplied(
        context: Context,
        profileName: String,
        pkg: String,
        bodyOverride: String? = null,
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val undo = PendingIntent.getBroadcast(
            context,
            4,
            android.content.Intent(context, dev.tuner.app.service.ResetActionReceiver::class.java)
                .setAction(dev.tuner.app.service.ResetActionReceiver.ACTION_UNDO_PROFILE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = AndroidXNotificationCompat.Builder(context, CH_PROFILE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(if (bodyOverride != null) "TUNER" else "TUNER: profile applied")
            .setContentText(bodyOverride ?: "$profileName for $pkg")
            .addAction(0, "Undo", undo)
            .setAutoCancel(true)
            .build()
        nm.notify(1003, n)
    }
}
