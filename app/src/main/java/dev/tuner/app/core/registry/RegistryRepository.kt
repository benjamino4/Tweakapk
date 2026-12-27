package dev.tuner.app.core.registry

import dev.tuner.app.core.shell.ShellBackend
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs

@Serializable
data class RegistryAuditEntry(
    val ts: Long,
    val command: String,
    val ok: Boolean,
    val before: String?,
    val after: String,
    val error: String? = null,
)

@Serializable
data class RegistryExportPayload(
    val version: Int = 1,
    val exportedAtMs: Long,
    val stockSnapshot: Map<String, String> = emptyMap(),
    val currentValues: Map<String, String> = emptyMap(),
    val favorites: List<String> = emptyList(),
)

/**
 * Live Android registry engine backed by ShellRouter (settings, device_config, props, appops, cmd -l, overlay).
 * Never fabricates key values when a backend is unavailable.
 */
class RegistryRepository(
    private val backendProvider: () -> ShellBackend,
    private val tierProvider: () -> ShellTier,
    private val explainersProvider: () -> Map<String, ExplainerEntry>,
    private val json: Json,
    private val storageDir: File? = null,
    private val onDirtyCountChanged: (Int) -> Unit = {},
    private val onWriteAudit: (keyId: String, oldValue: String?, newValue: String, result: String, detail: String?) -> Unit = { _, _, _, _, _ -> },
    private val onDangerousWriteApplied: (descriptor: KeyDescriptor, previousValue: String, writtenValue: String) -> Unit = { _, _, _ -> },
) {
    companion object {
        const val DEFAULT_DESCRIPTION = "Android framework setting — no bundled explainer"
        const val DEFAULT_GAME_EFFECT = "Unknown impact — inspect value and test cautiously."

        val SETTINGS_NAMESPACES = listOf("system", "secure", "global")
        val DEVICE_CONFIG_NAMESPACES = listOf(
            "input",
            "view",
            "window_manager",
            "activity_manager",
            "systemui",
            "launcher",
            "netd",
            "runtime",
            "game_driver",
            "profiler",
        )

        private const val STOCK_FILE = "stock_snapshot.json"
        private const val FAVORITES_FILE = "favorites.json"
        private const val AUDIT_RING_CAPACITY = 200
    }

    private val mutex = Mutex()

    private val _keys = MutableStateFlow<List<KeyDescriptor>>(emptyList())
    val keys: StateFlow<List<KeyDescriptor>> = _keys.asStateFlow()

    private val _cmdServices = MutableStateFlow<List<String>>(emptyList())
    val cmdServices: StateFlow<List<String>> = _cmdServices.asStateFlow()

    private val _overlays = MutableStateFlow<List<String>>(emptyList())
    val overlays: StateFlow<List<String>> = _overlays.asStateFlow()

    private val _stockSnapshot = MutableStateFlow<Map<String, String>>(loadStockSnapshot())
    val stockSnapshot: StateFlow<Map<String, String>> = _stockSnapshot.asStateFlow()

    private val _dirtyKeys = MutableStateFlow<Set<String>>(emptySet())
    val dirtyKeys: StateFlow<Set<String>> = _dirtyKeys.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(loadFavorites())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _auditEntries = MutableStateFlow<List<RegistryAuditEntry>>(emptyList())
    val auditEntries: StateFlow<List<RegistryAuditEntry>> = _auditEntries.asStateFlow()

    private fun recordWriteAudit(
        keyId: String,
        command: String,
        ok: Boolean,
        before: String?,
        after: String,
        resultTag: String,
        detail: String?,
        error: String? = null,
    ) {
        val entry = RegistryAuditEntry(
            ts = System.currentTimeMillis(),
            command = command,
            ok = ok,
            before = before,
            after = after,
            error = error,
        )
        _auditEntries.value = (listOf(entry) + _auditEntries.value).take(AUDIT_RING_CAPACITY)
        onWriteAudit(keyId, before, after, resultTag, detail)
    }

    suspend fun enumerate(): List<KeyDescriptor> = withContext(Dispatchers.IO) {
        val backend = backendProvider()
        val tier = tierProvider()
        if (tier == ShellTier.EXPORT) {
            _lastError.value = "EXPORT_MODE: read-only, connect Shizuku to enumerate live keys."
            _keys.value = emptyList()
            _cmdServices.value = emptyList()
            _overlays.value = emptyList()
            return@withContext emptyList()
        }

        val explainers = explainersProvider()
        val result = ArrayList<KeyDescriptor>(512)
        val errors = mutableListOf<String>()

        // 1. settings list system | secure | global
        for (ns in SETTINGS_NAMESPACES) {
            val cmdRes = backend.exec("settings list $ns")
            if (cmdRes.isSuccess) {
                val namespace = "settings.$ns"
                RegistryParsers.parseKeyValueLines(cmdRes.stdout).forEach { (k, v) ->
                    val id = "$namespace.$k"
                    val exp = explainers[id]
                    val valueType = exp?.valueType ?: RegistryParsers.inferValueType(v)
                    result += KeyDescriptor(
                        id = id,
                        namespace = namespace,
                        key = k,
                        valueType = valueType,
                        currentValue = v,
                        defaultValue = exp?.defaultValue,
                        safeRange = exp?.safeRange(),
                        tier = exp?.tier ?: KeyTier.REAL,
                        description = exp?.description ?: DEFAULT_DESCRIPTION,
                        gameEffect = exp?.gameEffect ?: DEFAULT_GAME_EFFECT,
                        writable = true,
                        enumValues = exp?.enumValues ?: emptyList(),
                    )
                }
            } else {
                errors += "settings/$ns: ${cmdRes.stderr.ifBlank { "exit ${cmdRes.exitCode}" }}"
            }
        }

        // 2. device_config list <ns>
        for (ns in DEVICE_CONFIG_NAMESPACES) {
            val cmdRes = backend.exec("device_config list $ns")
            if (cmdRes.isSuccess) {
                val namespace = "device_config.$ns"
                RegistryParsers.parseKeyValueLines(cmdRes.stdout).forEach { (k, v) ->
                    val id = "$namespace.$k"
                    val exp = explainers[id]
                    val valueType = exp?.valueType ?: RegistryParsers.inferValueType(v)
                    result += KeyDescriptor(
                        id = id,
                        namespace = namespace,
                        key = k,
                        valueType = valueType,
                        currentValue = v,
                        defaultValue = exp?.defaultValue,
                        safeRange = exp?.safeRange(),
                        tier = KeyTier.EXPERIMENTAL,
                        description = exp?.description ?: DEFAULT_DESCRIPTION,
                        gameEffect = exp?.gameEffect ?: DEFAULT_GAME_EFFECT,
                        writable = false,
                        unsupportedReason = "device_config flag — probe write permission before editing.",
                        enumValues = exp?.enumValues ?: emptyList(),
                    )
                }
            }
        }

        // 3. getprop
        val propRes = backend.exec("getprop")
        if (propRes.isSuccess) {
            RegistryParsers.parseGetpropLines(propRes.stdout).forEach { (k, v) ->
                val id = "prop.$k"
                val exp = explainers[id]
                val isRo = k.startsWith("ro.")
                result += KeyDescriptor(
                    id = id,
                    namespace = "prop",
                    key = k,
                    valueType = exp?.valueType ?: RegistryParsers.inferValueType(v),
                    currentValue = v,
                    defaultValue = exp?.defaultValue,
                    safeRange = exp?.safeRange(),
                    tier = if (isRo) KeyTier.EXPERIMENTAL else (exp?.tier ?: KeyTier.REAL),
                    description = exp?.description ?: if (isRo) {
                        "Read-only Android system property (ro.*)."
                    } else {
                        "Android system property (read-only in non-root build)."
                    },
                    gameEffect = exp?.gameEffect ?: DEFAULT_GAME_EFFECT,
                    writable = false,
                    unsupportedReason = if (isRo) {
                        "ro.* property is read-only."
                    } else {
                        "System properties are read-only in non-root build."
                    },
                    enumValues = exp?.enumValues ?: emptyList(),
                )
            }
        } else {
            errors += "getprop: ${propRes.stderr.ifBlank { "exit ${propRes.exitCode}" }}"
        }

        // 4. cmd -l (service list stored separately for Shell explorer)
        val servicesRes = backend.exec("cmd -l")
        if (servicesRes.isSuccess) {
            _cmdServices.value = RegistryParsers.parseCmdServices(servicesRes.stdout)
        } else {
            _cmdServices.value = emptyList()
        }

        // 5. cmd overlay list
        val overlayRes = backend.exec("cmd overlay list")
        if (overlayRes.isSuccess) {
            _overlays.value = RegistryParsers.parseOverlayList(overlayRes.stdout)
        } else {
            _overlays.value = emptyList()
        }

        val sorted = result.sortedWith(compareBy({ it.namespace }, { it.key }))
        mutex.withLock {
            _keys.value = sorted
            _lastError.value = if (errors.isNotEmpty() && sorted.isEmpty()) {
                errors.joinToString(" | ")
            } else {
                null
            }
            recomputeDirtyLocked()
        }
        sorted
    }

    suspend fun readAppOps(pkg: String): List<String> = withContext(Dispatchers.IO) {
        if (tierProvider() == ShellTier.EXPORT || pkg.isBlank() || pkg == "--") {
            return@withContext emptyList()
        }
        val res = backendProvider().exec("cmd appops get $pkg")
        if (!res.isSuccess) return@withContext emptyList()
        res.stdout.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    }

    suspend fun read(d: KeyDescriptor): String? = withContext(Dispatchers.IO) {
        if (tierProvider() == ShellTier.EXPORT) return@withContext null
        val cmd = d.toShellReadCommand() ?: return@withContext null
        val res = backendProvider().exec(cmd)
        if (!res.isSuccess) return@withContext null
        RegistryParsers.normalizeReadOutput(res.stdout)
    }

    suspend fun probeWritable(d: KeyDescriptor): Boolean = withContext(Dispatchers.IO) {
        if (tierProvider() == ShellTier.EXPORT) return@withContext false
        if (d.isReadOnlyProp || d.namespace == "prop") return@withContext false
        if (!d.namespace.startsWith("device_config.")) return@withContext d.writable

        val current = read(d) ?: return@withContext false
        val writeCmd = d.toShellWriteCommand(current) ?: return@withContext false
        val writeRes = backendProvider().exec(writeCmd)
        val ok = writeRes.isSuccess
        mutex.withLock {
            _keys.value = _keys.value.map { item ->
                if (item.id == d.id) {
                    item.copy(
                        writable = ok,
                        unsupportedReason = if (ok) null else "WRITE_DENIED: ${writeRes.stderr.ifBlank { "exit ${writeRes.exitCode}" }}",
                    )
                } else {
                    item
                }
            }
        }
        ok
    }

    suspend fun write(d: KeyDescriptor, value: String, triggerAutoRevert: Boolean = true): WriteResult = withContext(Dispatchers.IO) {
        val backend = backendProvider()
        val tier = tierProvider()
        val writeCmd = d.toShellWriteCommand(value)
            ?: run {
                val reason = "UNSUPPORTED_NAMESPACE: ${d.namespace}"
                recordWriteAudit(d.id, d.id, false, d.currentValue, value, "BLOCKED", reason, reason)
                return@withContext WriteResult.Blocked(d.id, reason)
            }

        if (tier == ShellTier.EXPORT) {
            backend.exec(writeCmd)
            recordWriteAudit(d.id, writeCmd, false, d.currentValue, value, "EXPORT_LOGGED", writeCmd, "EXPORT_MODE")
            return@withContext WriteResult.ExportLogged(d.id, writeCmd)
        }

        if (d.isReadOnlyProp) {
            val reason = "READ_ONLY_PROP: ${d.key} is read-only in non-root builds."
            recordWriteAudit(d.id, writeCmd, false, d.currentValue, value, "BLOCKED", reason, reason)
            return@withContext WriteResult.Blocked(d.id, reason)
        }

        if (d.namespace == "prop") {
            val reason = "NON_ROOT_BLOCKED: setprop is disabled in non-root builds."
            recordWriteAudit(d.id, writeCmd, false, d.currentValue, value, "BLOCKED", reason, reason)
            return@withContext WriteResult.Blocked(d.id, reason)
        }

        // Always read current value BEFORE writing
        val previous = read(d) ?: d.currentValue

        mutex.withLock {
            if (previous != null && !_stockSnapshot.value.containsKey(d.id)) {
                val updatedStock = _stockSnapshot.value + (d.id to previous)
                _stockSnapshot.value = updatedStock
                persistStockSnapshot(updatedStock)
            }
        }

        val writeRes = backend.exec(writeCmd)
        if (!writeRes.isSuccess) {
            val reason = writeRes.stderr.ifBlank { "WRITE_FAILED: exit ${writeRes.exitCode}" }
            recordWriteAudit(d.id, writeCmd, false, previous, value, "FAILED", reason, reason)
            return@withContext WriteResult.Failed(
                keyId = d.id,
                reason = reason,
            )
        }

        // Read back AFTER writing to verify persistence
        val readBack = read(d)
        if (!valuesMatch(d.valueType, value, readBack)) {
            var rolledBack = false
            if (previous != null) {
                val rollbackCmd = d.toShellWriteCommand(previous)
                if (rollbackCmd != null) {
                    rolledBack = backend.exec(rollbackCmd).isSuccess
                }
            }
            val reason = "READBACK_MISMATCH: wrote '$value' but read '${readBack ?: "null"}'"
            recordWriteAudit(
                d.id,
                writeCmd,
                false,
                previous,
                value,
                if (rolledBack) "ROLLED_BACK" else "FAILED",
                reason,
                reason,
            )
            return@withContext WriteResult.Failed(
                keyId = d.id,
                reason = reason,
                rolledBack = rolledBack,
                restoredValue = if (rolledBack) previous else null,
            )
        }

        mutex.withLock {
            _keys.value = _keys.value.map { item ->
                if (item.id == d.id) {
                    item.copy(
                        currentValue = readBack ?: value,
                        writable = true,
                        unsupportedReason = null,
                    )
                } else {
                    item
                }
            }
            recomputeDirtyLocked()
        }

        recordWriteAudit(
            d.id,
            writeCmd,
            true,
            previous,
            readBack ?: value,
            "OK",
            "readBack=${readBack ?: value}",
        )
        if (triggerAutoRevert && d.isDangerous && previous != null && previous != value) {
            onDangerousWriteApplied(d, previous, value)
        }

        WriteResult.Success(
            keyId = d.id,
            previousValue = previous,
            writtenValue = value,
            readBackValue = readBack,
        )
    }

    suspend fun restoreOne(id: String): WriteResult = withContext(Dispatchers.IO) {
        val stockVal = _stockSnapshot.value[id]
            ?: return@withContext WriteResult.Blocked(id, "NO_STOCK_SNAPSHOT: key not yet modified.")
        val descriptor = _keys.value.firstOrNull { it.id == id }
            ?: return@withContext WriteResult.Blocked(id, "KEY_NOT_ENUMERATED: $id")
        write(descriptor, stockVal, triggerAutoRevert = false)
    }

    suspend fun restoreAll(): Map<String, WriteResult> = withContext(Dispatchers.IO) {
        val targets = _dirtyKeys.value.toList()
        val results = LinkedHashMap<String, WriteResult>()
        for (id in targets) {
            results[id] = restoreOne(id)
        }
        results
    }

    fun toggleFavorite(id: String) {
        val next = _favorites.value.toMutableSet().apply {
            if (!add(id)) remove(id)
        }
        _favorites.value = next
        persistFavorites(next)
    }

    fun exportRegistryJson(): String {
        val currentMap = _keys.value
            .filter { it.currentValue != null }
            .associate { it.id to (it.currentValue ?: "") }
        val payload = RegistryExportPayload(
            exportedAtMs = System.currentTimeMillis(),
            stockSnapshot = _stockSnapshot.value,
            currentValues = currentMap,
            favorites = _favorites.value.toList().sorted(),
        )
        return json.encodeToString(RegistryExportPayload.serializer(), payload)
    }

    suspend fun importRegistryJson(rawJson: String): Result<RegistryExportPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.decodeFromString(RegistryExportPayload.serializer(), rawJson)
            mutex.withLock {
                if (payload.stockSnapshot.isNotEmpty()) {
                    val merged = _stockSnapshot.value + payload.stockSnapshot
                    _stockSnapshot.value = merged
                    persistStockSnapshot(merged)
                }
                if (payload.favorites.isNotEmpty()) {
                    val mergedFav = _favorites.value + payload.favorites
                    _favorites.value = mergedFav
                    persistFavorites(mergedFav)
                }
                recomputeDirtyLocked()
            }
            payload
        }
    }

    private fun recomputeDirtyLocked() {
        val stock = _stockSnapshot.value
        val dirty = _keys.value.asSequence()
            .filter { descriptor ->
                val stockVal = stock[descriptor.id]
                stockVal != null && descriptor.currentValue != null &&
                    !valuesMatch(descriptor.valueType, stockVal, descriptor.currentValue)
            }
            .map { it.id }
            .toSet()
        _dirtyKeys.value = dirty
        onDirtyCountChanged(dirty.size)
    }

    private fun valuesMatch(type: ValueType, expected: String, actual: String?): Boolean {
        if (actual == null) return false
        val e = expected.trim()
        val a = actual.trim()
        if (e == a) return true
        return when (type) {
            ValueType.FLOAT -> {
                val ef = e.toFloatOrNull()
                val af = a.toFloatOrNull()
                ef != null && af != null && abs(ef - af) < 0.005f
            }
            ValueType.BOOL -> e.equals(a, ignoreCase = true)
            else -> false
        }
    }

    private fun loadStockSnapshot(): Map<String, String> {
        val file = storageDir?.let { File(it, STOCK_FILE) } ?: return emptyMap()
        if (!file.exists()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, String>>(file.readText())
        }.getOrDefault(emptyMap())
    }

    private fun persistStockSnapshot(map: Map<String, String>) {
        val dir = storageDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            File(dir, STOCK_FILE).writeText(json.encodeToString(kotlinx.serialization.serializer<Map<String, String>>(), map))
        }
    }

    private fun loadFavorites(): Set<String> {
        val file = storageDir?.let { File(it, FAVORITES_FILE) } ?: return emptySet()
        if (!file.exists()) return emptySet()
        return runCatching {
            json.decodeFromString<List<String>>(file.readText()).toSet()
        }.getOrDefault(emptySet())
    }

    private fun persistFavorites(favs: Set<String>) {
        val dir = storageDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            File(dir, FAVORITES_FILE).writeText(json.encodeToString(kotlinx.serialization.serializer<List<String>>(), favs.toList().sorted()))
        }
    }
}
