package dev.tuner.app.core.compat

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat

data class Capabilities(
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val hasShizuku: Boolean = false,
    val hasRoot: Boolean = false,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false,
    val hasUsageStats: Boolean = false,
    val hasNotifications: Boolean = false,
    val deviceConfigAvailable: Boolean = false,
    val geteventAvailable: Boolean = false,
    val draganddropAvailable: Boolean = false,
) {
    fun reasonForShellMissing(): String? = when {
        hasRoot || hasShizuku -> null
        apiLevel >= Build.VERSION_CODES.R -> "SHIZUKU_MISSING: Pair Wireless Debugging (API 30+)"
        else -> "SHIZUKU_MISSING: Run adb start.sh via PC (API 24-29)"
    }

    fun reasonForOverlayMissing(): String? =
        if (hasOverlay) null else "OVERLAY_DENIED: Grant Display over other apps"

    fun reasonForAccessibilityMissing(): String? =
        if (hasAccessibility) null else "A11Y_OFF: Enable TUNER AccessibilityService"
}

/**
 * Probes device capabilities safely across API 24-37+. Never throws.
 */
object AndroidCompat {

    fun probe(
        context: Context,
        hasShizuku: Boolean = false,
        hasRoot: Boolean = false,
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): Capabilities {
        val overlay = runCatching { OverlayCompat.canDraw(context, apiLevel) }.getOrDefault(false)
        val a11y = runCatching { AccessibilityCompat.isServiceEnabled(context) }.getOrDefault(false)
        val usage = runCatching { hasUsageStatsPermission(context, apiLevel) }.getOrDefault(false)
        val notifs = runCatching { hasNotificationPermission(context, apiLevel) }.getOrDefault(true)
        val deviceConfig = apiLevel >= Build.VERSION_CODES.Q && (hasShizuku || hasRoot)
        val getevent = hasRoot
        val dnd = InputCompat.supportsDragAndDrop(apiLevel)

        return Capabilities(
            apiLevel = apiLevel,
            hasShizuku = hasShizuku,
            hasRoot = hasRoot,
            hasOverlay = overlay,
            hasAccessibility = a11y,
            hasUsageStats = usage,
            hasNotifications = notifs,
            deviceConfigAvailable = deviceConfig,
            geteventAvailable = getevent,
            draganddropAvailable = dnd,
        )
    }

    private fun hasNotificationPermission(context: Context, apiLevel: Int): Boolean {
        if (apiLevel < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun hasUsageStatsPermission(context: Context, apiLevel: Int): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (apiLevel >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}
