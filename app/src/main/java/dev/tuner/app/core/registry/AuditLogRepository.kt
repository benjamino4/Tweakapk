package dev.tuner.app.core.registry

import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class AuditEntry(
    val timestampMs: Long,
    val keyId: String,
    val oldValue: String?,
    val newValue: String,
    val result: String,
    val detail: String? = null,
    val id: String = UUID.randomUUID().toString(),
    val category: String = "TWEAK",
)

data class AuditRevertResult(
    val entryId: String,
    val keyId: String,
    val ok: Boolean,
    val message: String,
)

/**
 * Ring-buffer dirty-key audit log persisted to a local JSON file, with single-entry
 * revert and multi-entry rollback support.
 */
class AuditLogRepository(
    private val json: Json,
    private val storageDir: File? = null,
    private val capacity: Int = 200,
) {
    companion object {
        private const val FILE_NAME = "audit_log.json"

        fun inferCategory(keyId: String): String = when {
            keyId.startsWith("boost.") || keyId.startsWith("autoprofile.") -> "BOOST"
            keyId.startsWith("curve.") -> "CURVE"
            keyId.startsWith("thermal.") -> "THERMAL"
            keyId.startsWith("launch.") -> "LAUNCH"
            keyId.startsWith("profile.") || keyId.startsWith("game_profile.") -> "PROFILE"
            keyId.startsWith("wm.") -> "DISPLAY"
            else -> "TWEAK"
        }
    }

    private val lock = Any()
    private val _entries = MutableStateFlow<List<AuditEntry>>(loadEntries())
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    fun append(
        keyId: String,
        oldValue: String?,
        newValue: String,
        result: String,
        detail: String? = null,
        category: String? = null,
    ) {
        val entry = AuditEntry(
            timestampMs = System.currentTimeMillis(),
            keyId = keyId,
            oldValue = oldValue,
            newValue = newValue,
            result = result,
            detail = detail,
            id = UUID.randomUUID().toString(),
            category = category ?: inferCategory(keyId),
        )
        synchronized(lock) {
            val next = (listOf(entry) + _entries.value).take(capacity)
            _entries.value = next
            persist(next)
        }
    }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
            persist(emptyList())
        }
    }

    fun exportText(): String {
        return _entries.value.joinToString("\n") { e ->
            "${e.timestampMs} | [${e.category}] ${e.keyId} | ${e.oldValue ?: "null"} -> ${e.newValue} | ${e.result}${e.detail?.let { " ($it)" } ?: ""}"
        }
    }

    /**
     * Reverts a single audit entry using its recorded `oldValue`, stock snapshot, or inverse command.
     */
    suspend fun revertEntry(
        entryId: String,
        registry: RegistryRepository,
        router: ShellRouter,
        ffPackage: String = "com.dts.freefireth",
    ): AuditRevertResult = withContext(Dispatchers.IO) {
        val entry = _entries.value.firstOrNull { it.id == entryId }
            ?: return@withContext AuditRevertResult(entryId, "?", false, "FAILED: entry not found")

        if (router.currentTier.value == ShellTier.EXPORT) {
            return@withContext AuditRevertResult(entryId, entry.keyId, false, "FAILED: SHIZUKU OFFLINE")
        }

        val outcome = when {
            entry.keyId == "wm.density" -> {
                val target = entry.oldValue?.takeIf { it.isNotBlank() && it != "stock" } ?: "reset"
                val cmd = if (target == "reset") "wm density reset" else "wm density $target"
                val res = router.exec(cmd, 4_000L)
                res.isSuccess to if (res.isSuccess) "OK ($cmd)" else "FAILED: ${res.stderr.ifBlank { "exit ${res.exitCode}" }}"
            }
            entry.keyId == "wm.resolution" -> {
                val r1 = router.exec("wm size reset", 4_000L)
                val r2 = router.exec("wm density reset", 4_000L)
                (r1.isSuccess && r2.isSuccess) to if (r1.isSuccess && r2.isSuccess) "OK (wm reset)" else "FAILED: wm reset error"
            }
            entry.keyId.startsWith("settings.") || entry.keyId.startsWith("device_config.") -> {
                val restoreVal = entry.oldValue ?: registry.stockSnapshot.value[entry.keyId]
                if (restoreVal.isNullOrBlank()) {
                    false to "FAILED: no prior value recorded"
                } else {
                    val parts = entry.keyId.split(".")
                    if (parts.size < 3) {
                        false to "FAILED: invalid key id"
                    } else {
                        val desc = registry.keys.value.firstOrNull { it.id == entry.keyId } ?: KeyDescriptor(
                            id = entry.keyId,
                            namespace = parts.subList(0, 2).joinToString("."),
                            key = parts.drop(2).joinToString("."),
                            valueType = ValueType.STRING,
                            currentValue = entry.newValue,
                            defaultValue = restoreVal,
                            safeRange = null,
                            writable = true,
                            tier = KeyTier.REAL,
                            description = "",
                            gameEffect = "",
                            unsupportedReason = null,
                        )
                        when (val wr = registry.write(desc, restoreVal, triggerAutoRevert = false)) {
                            is WriteResult.Success -> true to "OK (${entry.newValue}→$restoreVal)"
                            is WriteResult.Failed -> false to "FAILED: ${wr.reason}"
                            is WriteResult.Blocked -> false to "FAILED: ${wr.reason}"
                            is WriteResult.ExportLogged -> false to "FAILED: OFFLINE"
                        }
                    }
                }
            }
            entry.keyId.startsWith("boost.") -> {
                val id = entry.keyId.removePrefix("boost.")
                val wasOn = entry.newValue.equals("ON", ignoreCase = true)
                val invCmd = inverseBoostCommand(id, wasOn, ffPackage)
                if (invCmd == null) {
                    false to "FAILED: non-reversible boost action"
                } else {
                    val res = router.exec(invCmd, 4_000L)
                    res.isSuccess to if (res.isSuccess) "OK ($invCmd)" else "FAILED: ${res.stderr.ifBlank { "exit ${res.exitCode}" }}"
                }
            }
            else -> false to "FAILED: entry type not auto-reversible"
        }

        append(
            keyId = "revert.${entry.keyId}",
            oldValue = entry.newValue,
            newValue = entry.oldValue ?: "stock",
            result = if (outcome.first) "OK" else "FAILED",
            detail = outcome.second,
            category = "ROLLBACK",
        )
        AuditRevertResult(entryId, entry.keyId, outcome.first, outcome.second)
    }

    /**
     * Rolls back up to the last [count] reversible entries (skipping previous rollback/export/curve logs).
     */
    suspend fun rollbackLast(
        count: Int,
        registry: RegistryRepository,
        router: ShellRouter,
        ffPackage: String = "com.dts.freefireth",
    ): List<AuditRevertResult> = withContext(Dispatchers.IO) {
        val candidates = _entries.value
            .filter {
                it.result == "OK" &&
                    it.category != "ROLLBACK" &&
                    (it.keyId.startsWith("settings.") ||
                        it.keyId.startsWith("device_config.") ||
                        it.keyId.startsWith("wm.") ||
                        it.keyId.startsWith("boost."))
            }
            .take(count.coerceAtLeast(1))
        if (candidates.isEmpty()) {
            return@withContext listOf(AuditRevertResult("none", "none", false, "FAILED: no reversible entries"))
        }
        candidates.map { revertEntry(it.id, registry, router, ffPackage) }
    }

    private fun inverseBoostCommand(boostId: String, wasOn: Boolean, ffPkg: String): String? = when (boostId) {
        "keep_alive" -> "cmd appops set $ffPkg RUN_ANY_IN_BACKGROUND ${if (wasOn) "default" else "allow"}"
        "pin_active" -> "am set-standby-bucket $ffPkg ${if (wasOn) "working_set" else "active"}"
        "ignore_doze" -> "cmd deviceidle whitelist ${if (wasOn) "-" else "+"}$ffPkg"
        "disable_battery_saver" -> "cmd battery saver ${if (wasOn) "true" else "false"}"
        "fixed_perf_mode" -> "cmd power set-fixed-performance-mode-enabled ${if (wasOn) "false" else "true"}"
        "boost_ui_speed" -> "settings put global window_animation_scale ${if (wasOn) "1.0" else "0.5"}"
        else -> when {
            boostId.startsWith("debloat_") -> {
                val pkg = boostId.removePrefix("debloat_")
                if (wasOn) "pm enable $pkg" else "pm disable-user --user 0 $pkg"
            }
            boostId == "freeze_gms" -> if (wasOn) "pm enable com.google.android.gms" else "pm disable-user --user 0 com.google.android.gms"
            boostId == "freeze_docs" -> if (wasOn) "pm enable com.google.android.apps.docs" else "pm disable-user --user 0 com.google.android.apps.docs"
            boostId == "freeze_maps" -> if (wasOn) "pm enable com.google.android.apps.maps" else "pm disable-user --user 0 com.google.android.apps.maps"
            boostId == "freeze_talkback" -> if (wasOn) "pm enable com.google.android.marvin.talkback" else "pm disable-user --user 0 com.google.android.marvin.talkback"
            else -> null
        }
    }

    private fun loadEntries(): List<AuditEntry> {
        val file = storageDir?.let { File(it, FILE_NAME) } ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<AuditEntry>>(file.readText()).take(capacity)
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<AuditEntry>) {
        val dir = storageDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            File(dir, FILE_NAME).writeText(
                json.encodeToString(kotlinx.serialization.serializer<List<AuditEntry>>(), list),
            )
        }
    }
}
