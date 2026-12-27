package dev.tuner.app.core.compat

import android.app.Notification
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.Build

object ForegroundServiceCompat {

    /**
     * Computes the foreground service type constant for the given API level.
     * - API 34+: FOREGROUND_SERVICE_TYPE_SPECIAL_USE
     * - API 29-33: FOREGROUND_SERVICE_TYPE_DATA_SYNC
     * - API 24-28: null (plain startForeground)
     */
    fun foregroundServiceTypeFor(apiLevel: Int = Build.VERSION.SDK_INT): Int? = when {
        apiLevel >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        apiLevel >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        else -> null
    }

    fun startForegroundCompat(
        service: Service,
        notificationId: Int,
        notification: Notification,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ) {
        val fgsType = foregroundServiceTypeFor(apiLevel)
        runCatching {
            if (fgsType != null && apiLevel >= Build.VERSION_CODES.Q) {
                service.startForeground(notificationId, notification, fgsType)
            } else {
                service.startForeground(notificationId, notification)
            }
        }.onFailure {
            runCatching { service.startForeground(notificationId, notification) }
        }
    }

    fun startForeground(service: Service, notificationId: Int, notification: Notification) {
        startForegroundCompat(service, notificationId, notification)
    }

    fun manifestType(apiLevel: Int = Build.VERSION.SDK_INT): String =
        if (apiLevel >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) "specialUse" else "dataSync"
}
