package dev.tuner.app.core.thermal

import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
enum class ThermalLevel {
    NORMAL,
    WARN,
    HOT,
    UNKNOWN,
}

@Serializable
data class ThermalConfig(
    val warnThresholdC: Float = 42f,
    val hotThresholdC: Float = 46f,
    val autoCooldownEnabled: Boolean = false,
)

data class ThermalSnapshot(
    val level: ThermalLevel = ThermalLevel.UNKNOWN,
    val tempC: Float? = null,
    val thermalServiceStatus: Int? = null,
    val statusNote: String = "NOT CHECKED",
    val warnThresholdC: Float = 42f,
    val hotThresholdC: Float = 46f,
    val autoCooldownEnabled: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val lastCooldownAction: String? = null,
    val checking: Boolean = false,
) {
    val bannerText: String?
        get() = when (level) {
            ThermalLevel.HOT -> {
                val t = tempC?.let { String.format(Locale.US, "%.0f°C", it) } ?: "HOT"
                "DEVICE HOT ($t) — throttling likely"
            }
            ThermalLevel.WARN -> {
                val t = tempC?.let { String.format(Locale.US, "%.0f°C", it) } ?: "WARM"
                "DEVICE WARM ($t) — performance may throttle"
            }
            else -> null
        }

    val tempLabel: String
        get() = tempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"
}

/**
 * Monitors device temperature and thermal throttling via `dumpsys battery` and
 * `dumpsys thermalservice`. Supports optional auto cool-down to relax heavy tweaks on HOT.
 */
class ThermalGuard(
    private val shellRouter: ShellRouter,
    private val json: Json,
    private val storageDir: File,
    private val onAutoCooldownTriggered: suspend (tempC: Float?) -> String = { "NO_HANDLER" },
) {
    companion object {
        private const val FILE_NAME = "thermal_config.json"
        private const val COOLDOWN_DEBOUNCE_MS = 90_000L
    }

    private val file: File get() = File(storageDir, FILE_NAME)
    private val config = loadConfig()
    private val _state = MutableStateFlow(
        ThermalSnapshot(
            warnThresholdC = config.warnThresholdC,
            hotThresholdC = config.hotThresholdC,
            autoCooldownEnabled = config.autoCooldownEnabled,
        ),
    )
    val state: StateFlow<ThermalSnapshot> = _state.asStateFlow()

    @Volatile
    private var lastCooldownMs: Long = 0L

    private fun loadConfig(): ThermalConfig {
        if (!file.exists()) return ThermalConfig()
        return runCatching {
            json.decodeFromString(ThermalConfig.serializer(), file.readText())
        }.getOrDefault(ThermalConfig())
    }

    private fun persistConfig() {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val cur = _state.value
            val cfg = ThermalConfig(
                warnThresholdC = cur.warnThresholdC,
                hotThresholdC = cur.hotThresholdC,
                autoCooldownEnabled = cur.autoCooldownEnabled,
            )
            file.writeText(json.encodeToString(ThermalConfig.serializer(), cfg))
        }
    }

    fun setAutoCooldown(enabled: Boolean) {
        _state.update { it.copy(autoCooldownEnabled = enabled) }
        persistConfig()
    }

    fun updateThresholds(warnC: Float, hotC: Float) {
        val safeWarn = warnC.coerceIn(35f, 52f)
        val safeHot = hotC.coerceIn(safeWarn + 1f, 58f)
        _state.update { it.copy(warnThresholdC = safeWarn, hotThresholdC = safeHot) }
        persistConfig()
        val temp = _state.value.tempC
        if (temp != null) {
            _state.update {
                it.copy(level = classify(temp, it.thermalServiceStatus, safeWarn, safeHot))
            }
        }
    }

    suspend fun refresh(): ThermalSnapshot = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            _state.update {
                it.copy(
                    level = ThermalLevel.UNKNOWN,
                    statusNote = "BACKEND OFFLINE",
                    checking = false,
                )
            }
            return@withContext _state.value
        }

        _state.update { it.copy(checking = true) }
        try {
            val battRes = shellRouter.exec("dumpsys battery", 3_000L)
            val thermRes = shellRouter.exec("dumpsys thermalservice", 3_000L)

            val tempC = parseBatteryTempC(battRes.stdout)
                ?: parseThermalServiceTempC(thermRes.stdout)
            val serviceStatus = parseThermalServiceStatus(thermRes.stdout)
            val cur = _state.value
            val level = classify(tempC, serviceStatus, cur.warnThresholdC, cur.hotThresholdC)

            val note = buildString {
                if (tempC != null) {
                    append(String.format(Locale.US, "%.1f°C", tempC))
                } else {
                    append("N/A")
                }
                if (serviceStatus != null) {
                    append(" · status=$serviceStatus")
                }
                append(" · ${level.name}")
            }

            var cooldownMsg = cur.lastCooldownAction
            if (level == ThermalLevel.HOT && cur.autoCooldownEnabled) {
                val now = System.currentTimeMillis()
                if (now - lastCooldownMs >= COOLDOWN_DEBOUNCE_MS) {
                    lastCooldownMs = now
                    cooldownMsg = onAutoCooldownTriggered(tempC)
                }
            }

            val updated = cur.copy(
                level = level,
                tempC = tempC,
                thermalServiceStatus = serviceStatus,
                statusNote = note,
                lastUpdatedMs = System.currentTimeMillis(),
                lastCooldownAction = cooldownMsg,
                checking = false,
            )
            _state.value = updated
            updated
        } catch (t: Throwable) {
            _state.update {
                it.copy(
                    level = ThermalLevel.UNKNOWN,
                    statusNote = "FAILED: ${t.message ?: "thermal read error"}",
                    checking = false,
                )
            }
            _state.value
        }
    }

    private fun classify(
        tempC: Float?,
        serviceStatus: Int?,
        warnThreshold: Float,
        hotThreshold: Float,
    ): ThermalLevel {
        if (tempC == null && serviceStatus == null) return ThermalLevel.UNKNOWN
        if ((tempC != null && tempC >= hotThreshold) || (serviceStatus != null && serviceStatus >= 3)) {
            return ThermalLevel.HOT
        }
        if ((tempC != null && tempC >= warnThreshold) || (serviceStatus != null && serviceStatus >= 1)) {
            return ThermalLevel.WARN
        }
        return ThermalLevel.NORMAL
    }

    internal fun parseBatteryTempC(raw: String): Float? {
        val m = Regex("""temperature:\s*(\d+)""", RegexOption.IGNORE_CASE).find(raw) ?: return null
        val tenths = m.groupValues[1].toFloatOrNull() ?: return null
        return (tenths / 10f).takeIf { it in 0f..90f }
    }

    internal fun parseThermalServiceStatus(raw: String): Int? {
        val m = Regex("""Thermal Status:\s*(\d+)""", RegexOption.IGNORE_CASE).find(raw)
            ?: Regex("""mStatus=(\d+)""").find(raw)
            ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    internal fun parseThermalServiceTempC(raw: String): Float? {
        val matches = Regex("""mValue=([0-9]+(?:\.[0-9]+)?)""").findAll(raw)
            .mapNotNull { it.groupValues[1].toFloatOrNull() }
            .filter { it in 15f..95f }
            .toList()
        return matches.maxOrNull()
    }
}
