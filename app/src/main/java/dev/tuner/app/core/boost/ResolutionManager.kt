package dev.tuner.app.core.boost

import dev.tuner.app.core.registry.AutoRevertGuard
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.ValueType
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
import kotlin.math.roundToInt

@Serializable
data class ResolutionPreset(
    val id: String,
    val label: String,
    val width: Int,
    val height: Int,
    val density: Int,
    val isStock: Boolean = false,
)

@Serializable
data class ResolutionPersistedConfig(
    val autoApplyForFf: Boolean = false,
    val selectedPresetId: String = "stock_720",
    val customWidth: Int = 540,
    val customHeight: Int = 1200,
    val customDensity: Int = 240,
    val stockSize: String? = null,
    val stockDensity: Int? = null,
)

data class ResolutionUiState(
    val stockWidth: Int = 720,
    val stockHeight: Int = 1600,
    val stockDensity: Int = 320,
    val currentWidth: Int = 720,
    val currentHeight: Int = 1600,
    val currentDensity: Int = 320,
    val selectedPresetId: String = "stock_720",
    val autoApplyForFf: Boolean = false,
    val customWidth: Int = 540,
    val customHeight: Int = 1200,
    val customDensity: Int = 240,
    val busy: Boolean = false,
    val statusText: String? = null,
) {
    val stockLabel: String get() = "${stockWidth}x${stockHeight} @ ${stockDensity}dpi"
    val currentLabel: String get() = "${currentWidth}x${currentHeight} @ ${currentDensity}dpi"
}

/**
 * Manages safe wm size + wm density downscaling for Free Fire GPU load relief.
 * Always arms [AutoRevertGuard] (15s) on manual apply so the user can never get locked out.
 */
class ResolutionManager(
    private val router: ShellRouter,
    private val autoRevertGuard: AutoRevertGuard,
    private val json: Json,
    private val storageDir: File,
) {
    companion object {
        const val KEY_ID = "wm.resolution"
        const val HONESTY_NOTE =
            "Lowering resolution reduces GPU rendering load only. It does not boost CPU clock or modify game files."

        fun presetsFor(stockW: Int, stockH: Int, stockDpi: Int): List<ResolutionPreset> {
            val aspect = stockH.toFloat() / stockW.coerceAtLeast(1).toFloat()
            fun scaled(targetW: Int, id: String, label: String): ResolutionPreset {
                val h = ((targetW * aspect) / 2f).roundToInt() * 2
                val dpi = (stockDpi * (targetW.toFloat() / stockW.coerceAtLeast(1))).roundToInt().coerceIn(120, 640)
                return ResolutionPreset(id, label, targetW, h.coerceAtLeast(640), dpi)
            }
            return listOf(
                ResolutionPreset("stock_720", "720p Stock", stockW, stockH, stockDpi, isStock = true),
                scaled(600, "res_600", "600p"),
                scaled(540, "res_540", "540p"),
                scaled(480, "res_480", "480p"),
            )
        }
    }

    private val file = File(storageDir, "resolution_config.json")
    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<ResolutionUiState> = _state.asStateFlow()

    @Volatile
    private var autoAppliedActive = false

    private fun loadInitial(): ResolutionUiState {
        if (!file.exists()) return ResolutionUiState()
        return runCatching {
            val cfg = json.decodeFromString(ResolutionPersistedConfig.serializer(), file.readText())
            val sw = cfg.stockSize?.substringBefore('x')?.toIntOrNull() ?: 720
            val sh = cfg.stockSize?.substringAfter('x')?.toIntOrNull() ?: 1600
            val sd = cfg.stockDensity ?: 320
            ResolutionUiState(
                stockWidth = sw,
                stockHeight = sh,
                stockDensity = sd,
                currentWidth = sw,
                currentHeight = sh,
                currentDensity = sd,
                selectedPresetId = cfg.selectedPresetId,
                autoApplyForFf = cfg.autoApplyForFf,
                customWidth = cfg.customWidth,
                customHeight = cfg.customHeight,
                customDensity = cfg.customDensity,
            )
        }.getOrDefault(ResolutionUiState())
    }

    private fun persist() {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val s = _state.value
            val cfg = ResolutionPersistedConfig(
                autoApplyForFf = s.autoApplyForFf,
                selectedPresetId = s.selectedPresetId,
                customWidth = s.customWidth,
                customHeight = s.customHeight,
                customDensity = s.customDensity,
                stockSize = "${s.stockWidth}x${s.stockHeight}",
                stockDensity = s.stockDensity,
            )
            file.writeText(json.encodeToString(ResolutionPersistedConfig.serializer(), cfg))
        }
    }

    fun presets(): List<ResolutionPreset> {
        val s = _state.value
        return presetsFor(s.stockWidth, s.stockHeight, s.stockDensity)
    }

    fun selectPreset(id: String) {
        _state.update { it.copy(selectedPresetId = id) }
        persist()
    }

    fun updateCustom(width: Int, height: Int, density: Int) {
        _state.update {
            it.copy(
                selectedPresetId = "custom",
                customWidth = width.coerceIn(360, 1440),
                customHeight = height.coerceIn(640, 3200),
                customDensity = density.coerceIn(120, 640),
            )
        }
        persist()
    }

    fun setAutoApplyForFf(enabled: Boolean) {
        _state.update { it.copy(autoApplyForFf = enabled) }
        persist()
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) return@withContext
        val sizeOut = router.exec("wm size", 3_000L).stdout
        val densOut = router.exec("wm density", 3_000L).stdout

        val physSize = parseSize(sizeOut, "Physical size")
        val overSize = parseSize(sizeOut, "Override size")
        val physDens = parseDensity(densOut, "Physical density")
        val overDens = parseDensity(densOut, "Override density")

        _state.update { s ->
            val sw = physSize?.first ?: s.stockWidth
            val sh = physSize?.second ?: s.stockHeight
            val sd = physDens ?: s.stockDensity
            s.copy(
                stockWidth = sw,
                stockHeight = sh,
                stockDensity = sd,
                currentWidth = overSize?.first ?: sw,
                currentHeight = overSize?.second ?: sh,
                currentDensity = overDens ?: sd,
            )
        }
        persist()
    }

    suspend fun applySelected(armAutoRevert: Boolean = true): String = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) {
            val msg = "SHIZUKU_OFFLINE"
            _state.update { it.copy(statusText = msg) }
            return@withContext msg
        }
        val s = _state.value
        val preset = if (s.selectedPresetId == "custom") {
            ResolutionPreset("custom", "Custom", s.customWidth, s.customHeight, s.customDensity)
        } else {
            presets().firstOrNull { it.id == s.selectedPresetId } ?: presets().first()
        }
        if (preset.isStock) return@withContext restoreStock()

        _state.update { it.copy(busy = true) }
        try {
            val before = "${s.currentWidth}x${s.currentHeight}@${s.currentDensity}"
            val sizeRes = router.exec("wm size ${preset.width}x${preset.height}", 4_000L)
            if (!sizeRes.isSuccess) {
                val err = "FAILED: ${sizeRes.stderr.ifBlank { "wm size error" }.take(50)}"
                _state.update { it.copy(statusText = err) }
                return@withContext err
            }
            val densRes = router.exec("wm density ${preset.density}", 4_000L)
            if (!densRes.isSuccess) {
                router.exec("wm size reset", 3_000L)
                val err = "FAILED: ${densRes.stderr.ifBlank { "wm density error" }.take(50)}"
                _state.update { it.copy(statusText = err) }
                return@withContext err
            }

            if (armAutoRevert) {
                val desc = KeyDescriptor(
                    id = KEY_ID,
                    namespace = "wm",
                    key = "resolution",
                    valueType = ValueType.STRING,
                    currentValue = "${preset.width}x${preset.height}@${preset.density}",
                    defaultValue = "reset",
                    safeRange = null,
                    writable = true,
                    tier = KeyTier.REAL,
                    description = "Display resolution & density",
                    gameEffect = "Reduces GPU load only.",
                    unsupportedReason = null,
                )
                autoRevertGuard.arm(
                    descriptor = desc,
                    previousValue = "reset",
                    writtenValue = "${preset.width}x${preset.height}@${preset.density}",
                    timeoutSeconds = 15,
                )
            }

            refresh()
            val after = "${_state.value.currentWidth}x${_state.value.currentHeight}@${_state.value.currentDensity}"
            val msg = "OK ($before→$after)" + if (armAutoRevert) " · 15s auto-revert" else ""
            _state.update { it.copy(statusText = msg) }
            msg
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    suspend fun restoreStock(): String = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) {
            val msg = "SHIZUKU_OFFLINE"
            _state.update { it.copy(statusText = msg) }
            return@withContext msg
        }
        _state.update { it.copy(busy = true) }
        try {
            val r1 = router.exec("wm size reset", 4_000L)
            val r2 = router.exec("wm density reset", 4_000L)
            autoAppliedActive = false
            refresh()
            val msg = if (r1.isSuccess && r2.isSuccess) {
                "OK (restored stock ${_state.value.stockLabel})"
            } else {
                "FAILED: ${(r1.stderr + " " + r2.stderr).trim().take(60)}"
            }
            _state.update { it.copy(statusText = msg) }
            msg
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    suspend fun onForegroundPackageChanged(pkg: String, ffPkg: String) {
        if (!_state.value.autoApplyForFf) return
        if (router.currentTier.value == ShellTier.EXPORT) return
        if (pkg.equals(ffPkg, ignoreCase = true) && !autoAppliedActive) {
            autoAppliedActive = true
            applySelected(armAutoRevert = false)
        } else if (!pkg.equals(ffPkg, ignoreCase = true) && autoAppliedActive) {
            autoAppliedActive = false
            restoreStock()
        }
    }

    private fun parseSize(raw: String, label: String): Pair<Int, Int>? {
        val m = Regex("""$label:\s*(\d+)x(\d+)""").find(raw) ?: return null
        val w = m.groupValues[1].toIntOrNull() ?: return null
        val h = m.groupValues[2].toIntOrNull() ?: return null
        return w to h
    }

    private fun parseDensity(raw: String, label: String): Int? =
        Regex("""$label:\s*(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
}
