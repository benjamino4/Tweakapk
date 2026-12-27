package dev.tuner.app.core.compat

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier

data class Capabilities(
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val hasShizuku: Boolean = false,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false,
    val hasUsageStats: Boolean = false,
    val hasNotifications: Boolean = false,
    val deviceConfigAvailable: Boolean = false,
    val geteventAvailable: Boolean = false,
    val draganddropAvailable: Boolean = false,
) {
    fun reasonForShellMissing(): String? = when {
        hasShizuku -> null
        apiLevel >= Build.VERSION_CODES.R -> "SHIZUKU_MISSING: Pair Wireless Debugging (Android 11+)"
        else -> "SHIZUKU_MISSING: Run universal PC ADB command (Android 10)"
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
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): Capabilities {
        val overlay = runCatching { OverlayCompat.canDraw(context, apiLevel) }.getOrDefault(false)
        val a11y = runCatching { AccessibilityCompat.isServiceEnabled(context) }.getOrDefault(false)
        val usage = runCatching { hasUsageStatsPermission(context, apiLevel) }.getOrDefault(false)
        val notifs = runCatching { hasNotificationPermission(context, apiLevel) }.getOrDefault(true)
        val deviceConfig = apiLevel >= Build.VERSION_CODES.Q && hasShizuku
        val dnd = InputCompat.supportsDragAndDrop(apiLevel)

        return Capabilities(
            apiLevel = apiLevel,
            hasShizuku = hasShizuku,
            hasOverlay = overlay,
            hasAccessibility = a11y,
            hasUsageStats = usage,
            hasNotifications = notifs,
            deviceConfigAvailable = deviceConfig,
            geteventAvailable = false,
            draganddropAvailable = dnd,
        )
    }

    suspend fun probe(context: Context, router: ShellRouter): Capabilities {
        val api = Build.VERSION.SDK_INT
        val tier = router.reprobe()
        val hasShizuku = isShizukuInstalled(context) && tier == ShellTier.SHIZUKU
        return Capabilities(
            apiLevel = api,
            hasShizuku = hasShizuku,
            hasOverlay = runCatching { OverlayCompat.canDraw(context, api) }.getOrDefault(false),
            hasAccessibility = runCatching { AccessibilityCompat.isServiceEnabled(context) }.getOrDefault(false),
            hasUsageStats = runCatching { hasUsageStatsPermission(context, api) }.getOrDefault(false),
            hasNotifications = runCatching { hasNotificationPermission(context, api) }.getOrDefault(true),
            deviceConfigAvailable = api >= Build.VERSION_CODES.Q && hasShizuku,
            geteventAvailable = false,
            draganddropAvailable = InputCompat.supportsDragAndDrop(api),
        )
    }

    private fun isShizukuInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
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
