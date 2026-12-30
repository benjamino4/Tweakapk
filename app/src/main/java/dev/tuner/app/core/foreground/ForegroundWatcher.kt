package dev.tuner.app.core.foreground

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ForegroundSource(val label: String) {
    ACCESSIBILITY("ACCESSIBILITY"),
    USAGE_STATS("USAGE_STATS"),
    NONE("INACTIVE"),
}

/**
 * Tracks the active foreground application package:
 * 1) Primary: TunerAccessibilityService (TYPE_WINDOW_STATE_CHANGED, no root)
 * 2) Fallback: UsageStatsManager polling when PACKAGE_USAGE_STATS is granted
 */
class ForegroundWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPackageChanged: (String) -> Unit = {},
) {
    private val _foregroundPackage = MutableStateFlow("--")
    val foregroundPackage: StateFlow<String> = _foregroundPackage.asStateFlow()

    private val _activeSource = MutableStateFlow(ForegroundSource.NONE)
    val activeSource: StateFlow<ForegroundSource> = _activeSource.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private var usagePollJob: Job? = null

    @Suppress("DEPRECATION")
    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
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

    fun onAccessibilityConnected() {
        _accessibilityConnected.value = true
        _activeSource.value = ForegroundSource.ACCESSIBILITY
        stopUsagePolling()
    }

    fun onAccessibilityDisconnected() {
        _accessibilityConnected.value = false
        syncFallbackPolling()
    }

    fun onAccessibilityWindowChanged(packageName: String?) {
        val clean = packageName?.trim().orEmpty()
        if (clean.isEmpty() || clean == context.packageName) return
        if (isIgnoredSystemUiPackage(clean)) return
        _activeSource.value = ForegroundSource.ACCESSIBILITY
        publishPackage(clean)
    }

    fun syncFallbackPolling() {
        if (_accessibilityConnected.value) {
            stopUsagePolling()
            _activeSource.value = ForegroundSource.ACCESSIBILITY
            return
        }
        if (hasUsageStatsPermission()) {
            _activeSource.value = ForegroundSource.USAGE_STATS
            startUsagePolling()
        } else {
            stopUsagePolling()
            _activeSource.value = ForegroundSource.NONE
        }
    }

    fun stopAll() {
        stopUsagePolling()
    }

    private fun startUsagePolling() {
        if (usagePollJob?.isActive == true) return
        usagePollJob = scope.launch(Dispatchers.IO) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return@launch
            while (isActive) {
                if (!hasUsageStatsPermission()) {
                    _activeSource.value = ForegroundSource.NONE
                    break
                }
                val end = System.currentTimeMillis()
                val start = end - 10_000L
                val stats = runCatching {
                    usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
                }.getOrNull()
                val recent = stats?.maxByOrNull { it.lastTimeUsed }?.packageName
                if (!recent.isNullOrBlank() && recent != context.packageName && !isIgnoredSystemUiPackage(recent)) {
                    publishPackage(recent)
                }
                delay(1500L)
            }
        }
    }

    private fun stopUsagePolling() {
        usagePollJob?.cancel()
        usagePollJob = null
    }

    private fun publishPackage(pkg: String) {
        if (_foregroundPackage.value == pkg) return
        _foregroundPackage.value = pkg
        onPackageChanged(pkg)
    }

    private fun isIgnoredSystemUiPackage(pkg: String): Boolean {
        return pkg == "android" || pkg == "com.android.systemui"
    }
}
