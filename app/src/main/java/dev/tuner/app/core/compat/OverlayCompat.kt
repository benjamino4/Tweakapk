package dev.tuner.app.core.compat

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager

object OverlayCompat {

    private val oemHints: Map<String, String> = mapOf(
        "xiaomi" to "MIUI/HyperOS: Enable 'Display pop-up windows while running in the background' in App Info → Other permissions.",
        "redmi" to "MIUI/HyperOS: Enable 'Display pop-up windows while running in the background' in App Info → Other permissions.",
        "poco" to "MIUI/HyperOS: Enable 'Display pop-up windows while running in the background' in App Info → Other permissions.",
        "oppo" to "ColorOS: Allow 'Display over other apps' and disable Battery Optimization in App Management.",
        "realme" to "Realme UI/ColorOS: Allow 'Display over other apps' and lock TUNER in recents.",
        "oneplus" to "OxygenOS/ColorOS: Enable 'Display over other apps' and set Battery to Don't optimize.",
        "samsung" to "OneUI: Enable 'Appear on top' and set TUNER to Unrestricted battery.",
        "vivo" to "FuntouchOS: Enable 'Display over other apps' and 'Autostart' in iManager.",
    )

    fun canDraw(context: Context, apiLevel: Int = Build.VERSION.SDK_INT): Boolean {
        if (apiLevel < Build.VERSION_CODES.M) return true
        return Settings.canDrawOverlays(context)
    }

    fun requestPermission(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    @Suppress("DEPRECATION")
    fun overlayType(apiLevel: Int = Build.VERSION.SDK_INT): Int =
        if (apiLevel >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

    fun oemHintFor(manufacturer: String = Build.MANUFACTURER.orEmpty()): String? {
        val lower = manufacturer.lowercase()
        return oemHints.entries.firstOrNull { lower.contains(it.key) }?.value
    }

    fun overlayWindowType(): Int = overlayType()

    fun oemHint(): String? = oemHintFor()
}
