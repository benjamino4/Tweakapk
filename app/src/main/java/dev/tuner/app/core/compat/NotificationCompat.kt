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
