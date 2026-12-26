package dev.tuner.app.core.registry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class AuditEntry(
    val timestampMs: Long,
    val keyId: String,
    val oldValue: String?,
    val newValue: String,
    val result: String,
    val detail: String? = null,
)

/**
 * Ring-buffer dirty-key audit log persisted to a local JSON file.
 */
class AuditLogRepository(
    private val json: Json,
    private val storageDir: File? = null,
    private val capacity: Int = 200,
) {
    companion object {
        private const val FILE_NAME = "audit_log.json"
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
    ) {
        val entry = AuditEntry(
            timestampMs = System.currentTimeMillis(),
            keyId = keyId,
            oldValue = oldValue,
            newValue = newValue,
            result = result,
            detail = detail,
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
            "${e.timestampMs} | ${e.keyId} | ${e.oldValue ?: "null"} -> ${e.newValue} | ${e.result}${e.detail?.let { " ($it)" } ?: ""}"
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
