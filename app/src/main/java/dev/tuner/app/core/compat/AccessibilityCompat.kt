package dev.tuner.app.core.compat

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import dev.tuner.app.service.TunerAccessibilityService

object AccessibilityCompat {

    fun isServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, TunerAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun restrictedSettingsHint(apiLevel: Int = Build.VERSION.SDK_INT): String? {
        return if (apiLevel >= Build.VERSION_CODES.TIRAMISU) {
            "API 33+: If toggle is greyed out, open App Info → ⋮ menu → 'Allow restricted settings', then return here."
        } else {
            null
        }
    }

    fun isServiceEnabled(context: Context, serviceClass: String): Boolean {
        val expected = "${context.packageName}/$serviceClass"
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun openSettings(activity: Activity) = openAccessibilitySettings(activity)

    fun usageStatsHint(): String =
        "Settings → Apps → Special app access → Usage access → TUNER → Allow."

    fun openUsageAccess(activity: Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
    }
}
