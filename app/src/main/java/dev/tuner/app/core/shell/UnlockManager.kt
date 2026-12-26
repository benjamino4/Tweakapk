package dev.tuner.app.core.shell

import android.app.Activity
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat as AndroidXNotificationCompat
import com.example.R
import dev.tuner.app.core.compat.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BootstrapMethod(val label: String) {
    NONE("NONE"),
    ROOT("ROOT"),
    WIRELESS_PAIRING("WIRELESS_PAIR"),
    PC_COMMAND("PC_ADB"),
    EXPORT("EXPORT"),
}

enum class LaunchDestination {
    MAIN_UI,
    MAIN_WITH_OFFLINE_BANNER,
    FIRST_RUN_WIZARD,
}

enum class BootAction {
    NONE,
    AUTO_GRANTED,
    NOTIFY_SHIZUKU_RESTART,
}

data class UnlockState(
    val tier: ShellTier = ShellTier.EXPORT,
    val granted: Boolean = false,
    val bootPersistent: Boolean = false,
    val lastGrantedAt: Long = 0L,
    val bootstrapMethod: BootstrapMethod = BootstrapMethod.NONE,
    val shizukuInstalled: Boolean = false,
    val shizukuStartOnBootDetected: Boolean? = null,
    val wizardDone: Boolean = false,
    val offlineBannerMessage: String? = null,
)

/**
 * Manages one-time ADB/Shizuku/Root unlock persistence across restarts and reboots.
 * Flags are read at launch, but trusted ONLY after a live backend probe succeeds.
 */
class UnlockManager(
    private val store: UnlockFlagStore,
    private val rootProbe: suspend () -> Boolean,
    private val shizukuProbe: suspend () -> Boolean,
    private val shizukuInstalledCheck: () -> Boolean,
    private val shizukuStartOnBootCheck: () -> Boolean? = { null },
    private val requestShizukuPermission: (() -> Unit)? = null,
    private val postOfflineNotification: () -> Unit = {},
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val apiLevelProvider: () -> Int = { Build.VERSION.SDK_INT },
) {
    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val NOTIF_ID_BACKEND_OFFLINE = 4401
        const val OFFLINE_BANNER_TEXT = "Backend offline — tap to restart"
        const val OFFLINE_NOTIF_TEXT = "Tuner: backend offline — tap to restart Shizuku"
        const val START_ON_BOOT_HINT =
            "Enable Shizuku start-on-boot to avoid the one-tap restart after reboot"

        fun isShizukuInstalled(context: Context): Boolean {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        SHIZUKU_PACKAGE,
                        PackageManager.PackageInfoFlags.of(0),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
                }
                true
            }.getOrDefault(false)
        }

        /**
         * Attempts to inspect whether Shizuku exposes a boot-start preference/flag.
         * Returns null when not exposed by Shizuku or restricted by Android policy.
         */
        fun detectShizukuStartOnBoot(context: Context): Boolean? {
            return runCatching {
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getApplicationInfo(
                        SHIZUKU_PACKAGE,
                        PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getApplicationInfo(SHIZUKU_PACKAGE, PackageManager.GET_META_DATA)
                }
                val meta = appInfo.metaData
                if (meta != null && meta.containsKey("start_on_boot")) {
                    meta.getBoolean("start_on_boot")
                } else {
                    null
                }
            }.getOrNull()
        }

        fun openShizukuStartScreen(context: Context): Boolean {
            return runCatching {
                val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                    ?: return false
                if (context !is Activity) launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                true
            }.getOrDefault(false)
        }

        fun postShizukuRestartNotification(context: Context) {
            NotificationCompat.ensureChannels(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            val actionPi = launchIntent?.let {
                PendingIntent.getActivity(
                    context,
                    4401,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val builder = AndroidXNotificationCompat.Builder(context, NotificationCompat.CHANNEL_STATUS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(OFFLINE_NOTIF_TEXT)
                .setContentText("Tap to open Shizuku (no PC or pairing code needed).")
                .setAutoCancel(true)
                .setPriority(AndroidXNotificationCompat.PRIORITY_DEFAULT)
            if (actionPi != null) {
                builder.setContentIntent(actionPi)
                builder.addAction(0, "Restart Shizuku", actionPi)
            }
            nm.notify(NOTIF_ID_BACKEND_OFFLINE, builder.build())
        }
    }

    private val _state = MutableStateFlow(UnlockState())
    val state: StateFlow<UnlockState> = _state.asStateFlow()

    /**
     * Reads persisted flags, runs live root + Shizuku probes, and updates [state].
     * Never trusts persisted `unlock_granted` unless a live backend responds.
     */
    suspend fun probe(): UnlockState {
        val persisted = store.read()
        val api = apiLevelProvider()
        val installed = runCatching { shizukuInstalledCheck() }.getOrDefault(false)
        val startOnBoot = if (installed) runCatching { shizukuStartOnBootCheck() }.getOrNull() else null
        val rootLive = runCatching { rootProbe() }.getOrDefault(false)
        val shizukuLive = if (!rootLive) runCatching { shizukuProbe() }.getOrDefault(false) else false

        val savedMethod = runCatching {
            BootstrapMethod.valueOf(persisted.unlockBootstrapMethod)
        }.getOrDefault(BootstrapMethod.NONE)

        val next = when {
            rootLive -> {
                val ts = clockMs()
                store.saveUnlock(ShellTier.ROOT, granted = true, method = BootstrapMethod.ROOT, lastGrantedAt = ts)
                UnlockState(
                    tier = ShellTier.ROOT,
                    granted = true,
                    bootPersistent = true,
                    lastGrantedAt = ts,
                    bootstrapMethod = BootstrapMethod.ROOT,
                    shizukuInstalled = installed,
                    shizukuStartOnBootDetected = startOnBoot,
                    wizardDone = persisted.wizardDone,
                    offlineBannerMessage = null,
                )
            }
            shizukuLive -> {
                val ts = clockMs()
                val method = if (savedMethod == BootstrapMethod.NONE || savedMethod == BootstrapMethod.EXPORT) {
                    if (api >= Build.VERSION_CODES.R) BootstrapMethod.WIRELESS_PAIRING else BootstrapMethod.PC_COMMAND
                } else {
                    savedMethod
                }
                store.saveUnlock(ShellTier.SHIZUKU, granted = true, method = method, lastGrantedAt = ts)
                UnlockState(
                    tier = ShellTier.SHIZUKU,
                    granted = true,
                    bootPersistent = startOnBoot == true,
                    lastGrantedAt = ts,
                    bootstrapMethod = method,
                    shizukuInstalled = installed,
                    shizukuStartOnBootDetected = startOnBoot,
                    wizardDone = persisted.wizardDone,
                    offlineBannerMessage = null,
                )
            }
            else -> {
                // Live probe failed — never trust stale unlock_granted=true as live
                val banner = if (persisted.wizardDone || persisted.unlockGranted) OFFLINE_BANNER_TEXT else null
                UnlockState(
                    tier = ShellTier.EXPORT,
                    granted = false,
                    bootPersistent = false,
                    lastGrantedAt = persisted.unlockLastGrantedAt,
                    bootstrapMethod = savedMethod,
                    shizukuInstalled = installed,
                    shizukuStartOnBootDetected = startOnBoot,
                    wizardDone = persisted.wizardDone,
                    offlineBannerMessage = banner,
                )
            }
        }
        _state.value = next
        return next
    }

    /**
     * Determines the launch route based on live probe status and persisted wizard completion.
     */
    fun launchDestination(current: UnlockState = _state.value): LaunchDestination = when {
        current.granted && current.tier != ShellTier.EXPORT -> LaunchDestination.MAIN_UI
        current.wizardDone -> LaunchDestination.MAIN_WITH_OFFLINE_BANNER
        else -> LaunchDestination.FIRST_RUN_WIZARD
    }

    /**
     * Version-aware grant flow:
     * - Root live -> auto-granted
     * - Shizuku installed/running -> request Shizuku permission or open Shizuku start screen
     * - API 30+ -> wireless pairing step in wizard
     * - API 24-29 -> PC command block in wizard
     */
    suspend fun requestGrant(
        context: Context? = null,
        onOpenWizard: () -> Unit = {},
    ): UnlockState {
        val current = probe()
        if (current.granted) return current

        when {
            current.shizukuInstalled -> {
                requestShizukuPermission?.invoke()
                if (context != null) openShizukuStartScreen(context)
            }
            else -> {
                onOpenWizard()
            }
        }
        return _state.value
    }

    /**
     * Handles BOOT_COMPLETED silently:
     * - If root or Shizuku is already live -> auto-granted.
     * - If Shizuku is installed but not running -> posts one-tap restart notification.
     * - Otherwise -> no-op.
     */
    suspend fun onBootCompleted(): BootAction {
        val probed = probe()
        return when {
            probed.granted -> BootAction.AUTO_GRANTED
            probed.shizukuInstalled -> {
                runCatching { postOfflineNotification() }
                BootAction.NOTIFY_SHIZUKU_RESTART
            }
            else -> BootAction.NONE
        }
    }

    suspend fun markWizardDone(done: Boolean = true) {
        store.setWizardDone(done)
        _state.value = _state.value.copy(wizardDone = done)
    }

    suspend fun markCircleWizardDone(done: Boolean = true) {
        store.setCircleWizardDone(done)
    }

    suspend fun readPersistedFlags(): UnlockPersistedFlags = store.read()
}
