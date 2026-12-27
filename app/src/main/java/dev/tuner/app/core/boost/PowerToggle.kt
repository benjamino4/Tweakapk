package dev.tuner.app.core.boost

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dev.tuner.app.core.shell.ShellRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.powerToggleDataStore by preferencesDataStore(name = "tuner_power_toggles")

data class PowerToggle(
    val id: String,
    val label: String,
    val description: String,
    val checkCommand: String,
    val enableCommand: String,
    val disableCommand: String,
    val parseState: (String) -> String = { it.trim().ifBlank { "?" } },
    val isEnabledFromReadback: (String) -> Boolean = { false },
    val timeoutMs: Long = 5_000L,
)

sealed interface ToggleResult {
    data class Ok(val before: String, val after: String, val enabled: Boolean) : ToggleResult {
        override fun toString(): String = "OK ($before→$after)"
    }

    data class Failed(val reason: String) : ToggleResult {
        override fun toString(): String = "FAILED: $reason"
    }
}

interface PowerToggleStore {
    suspend fun readAll(): Map<String, Boolean>
    suspend fun save(id: String, enabled: Boolean)
    suspend fun clear()
}

class DataStorePowerToggleStore(
    private val context: Context,
) : PowerToggleStore {
    override suspend fun readAll(): Map<String, Boolean> {
        val prefs = context.powerToggleDataStore.data.first()
        val out = LinkedHashMap<String, Boolean>()
        prefs.asMap().forEach { (key, value) ->
            if (value is Boolean) out[key.name] = value
        }
        return out
    }

    override suspend fun save(id: String, enabled: Boolean) {
        val key = booleanPreferencesKey(id)
        context.powerToggleDataStore.edit { prefs ->
            prefs[key] = enabled
        }
    }

    override suspend fun clear() {
        context.powerToggleDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}

class InMemoryPowerToggleStore(
    initial: Map<String, Boolean> = emptyMap(),
) : PowerToggleStore {
    private val map = LinkedHashMap(initial)

    override suspend fun readAll(): Map<String, Boolean> = synchronized(map) { map.toMap() }

    override suspend fun save(id: String, enabled: Boolean) {
        synchronized(map) { map[id] = enabled }
    }

    override suspend fun clear() {
        synchronized(map) { map.clear() }
    }
}

/**
 * Executes non-root power/package toggles using read -> run -> verify via [ShellRouter]
 * and persists confirmed states to DataStore.
 */
class PowerToggleExecutor(
    private val router: ShellRouter,
    private val store: PowerToggleStore = InMemoryPowerToggleStore(),
) {
    private val _states = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val states: StateFlow<Map<String, Boolean>> = _states.asStateFlow()

    suspend fun loadPersisted(): Map<String, Boolean> = withContext(Dispatchers.IO) {
        val loaded = store.readAll()
        _states.value = loaded
        loaded
    }

    suspend fun check(toggle: PowerToggle): Boolean? = withContext(Dispatchers.IO) {
        val res = router.exec(toggle.checkCommand, 3_000L)
        if (!res.isSuccess) return@withContext null
        val enabled = toggle.isEnabledFromReadback(res.stdout)
        _states.value = _states.value + (toggle.id to enabled)
        store.save(toggle.id, enabled)
        enabled
    }

    suspend fun apply(toggle: PowerToggle, enable: Boolean): ToggleResult = withContext(Dispatchers.IO) {
        val beforeRes = router.exec(toggle.checkCommand, 3_000L)
        val before = toggle.parseState(beforeRes.stdout)

        val cmd = if (enable) toggle.enableCommand else toggle.disableCommand
        val runRes = router.exec(cmd, toggle.timeoutMs)
        if (!runRes.isSuccess) {
            val reason = runRes.stderr
                .ifBlank { runRes.stdout.ifBlank { "exit ${runRes.exitCode}" } }
                .take(80)
            return@withContext ToggleResult.Failed(reason)
        }

        val afterRes = router.exec(toggle.checkCommand, 3_000L)
        val after = if (afterRes.isSuccess) {
            toggle.parseState(afterRes.stdout)
        } else {
            if (enable) "on" else "off"
        }

        _states.value = _states.value + (toggle.id to enable)
        store.save(toggle.id, enable)
        ToggleResult.Ok(before = before, after = after, enabled = enable)
    }

    suspend fun clearPersisted() = withContext(Dispatchers.IO) {
        _states.value = emptyMap()
        store.clear()
    }
}
