package dev.tuner.app.core.shell

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class ShellScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val commands: List<String>,
    val stepDelayMs: Long = 250L,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class ScriptStepLog(
    val stepIndex: Int,
    val totalSteps: Int,
    val command: String,
    val result: ShellResult,
)

/**
 * JSON-persisted shell script repository with sequential runner and per-step delay.
 */
class ScriptRepository(
    private val json: Json,
    private val storageDir: File? = null,
) {
    companion object {
        private const val FILE_NAME = "scripts.json"
    }

    private val lock = Any()
    private val _scripts = MutableStateFlow<List<ShellScript>>(loadScripts())
    val scripts: StateFlow<List<ShellScript>> = _scripts.asStateFlow()

    fun saveScript(
        name: String,
        commands: List<String>,
        stepDelayMs: Long = 250L,
    ): ShellScript {
        val cleaned = commands.map { it.trim() }.filter { it.isNotEmpty() }
        val script = ShellScript(
            name = name.trim().ifEmpty { "SCRIPT_${_scripts.value.size + 1}" },
            commands = cleaned,
            stepDelayMs = stepDelayMs.coerceIn(0L, 10_000L),
        )
        synchronized(lock) {
            val next = _scripts.value + script
            _scripts.value = next
            persist(next)
        }
        return script
    }

    fun deleteScript(id: String) {
        synchronized(lock) {
            val next = _scripts.value.filterNot { it.id == id }
            _scripts.value = next
            persist(next)
        }
    }

    suspend fun runScript(
        script: ShellScript,
        execFn: suspend (String) -> ShellResult,
        onStep: (ScriptStepLog) -> Unit,
    ) {
        script.commands.forEachIndexed { idx, cmd ->
            val result = execFn(cmd)
            onStep(
                ScriptStepLog(
                    stepIndex = idx + 1,
                    totalSteps = script.commands.size,
                    command = cmd,
                    result = result,
                ),
            )
            if (idx < script.commands.lastIndex && script.stepDelayMs > 0L) {
                delay(script.stepDelayMs)
            }
        }
    }

    fun exportJson(): String {
        return json.encodeToString(kotlinx.serialization.serializer<List<ShellScript>>(), _scripts.value)
    }

    fun importJson(raw: String): Result<Int> = runCatching {
        val parsed = json.decodeFromString<List<ShellScript>>(raw)
        synchronized(lock) {
            val existingIds = _scripts.value.map { it.id }.toSet()
            val normalized = parsed.map { s ->
                if (s.id in existingIds) s.copy(id = UUID.randomUUID().toString()) else s
            }
            val next = _scripts.value + normalized
            _scripts.value = next
            persist(next)
        }
        parsed.size
    }

    private fun loadScripts(): List<ShellScript> {
        val file = storageDir?.let { File(it, FILE_NAME) } ?: return emptyList()
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ShellScript>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<ShellScript>) {
        val dir = storageDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            File(dir, FILE_NAME).writeText(
                json.encodeToString(kotlinx.serialization.serializer<List<ShellScript>>(), list),
            )
        }
    }
}
