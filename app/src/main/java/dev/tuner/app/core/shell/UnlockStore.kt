package dev.tuner.app.core.shell

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.tunerUnlockDataStore by preferencesDataStore(name = "tuner_unlock_prefs")

data class UnlockPersistedFlags(
    val unlockTier: String = ShellTier.EXPORT.name,
    val unlockGranted: Boolean = false,
    val unlockBootstrapMethod: String = BootstrapMethod.NONE.name,
    val unlockLastGrantedAt: Long = 0L,
    val wizardDone: Boolean = false,
    val circleWizardDone: Boolean = false,
    val savedPcCommand: String = "",
)

/**
 * Abstraction over DataStore-backed unlock persistence flags so unit tests can
 * simulate process restarts cleanly without Android Context.
 */
interface UnlockFlagStore {
    suspend fun read(): UnlockPersistedFlags
    suspend fun saveUnlock(tier: ShellTier, granted: Boolean, method: BootstrapMethod, lastGrantedAt: Long)
    suspend fun setWizardDone(done: Boolean)
    suspend fun setCircleWizardDone(done: Boolean)
    suspend fun savePcCommand(cmd: String) {}
}

class DataStoreUnlockStore(
    private val context: Context,
) : UnlockFlagStore {

    companion object {
        val KEY_UNLOCK_TIER = stringPreferencesKey("unlock_tier")
        val KEY_UNLOCK_GRANTED = booleanPreferencesKey("unlock_granted")
        val KEY_UNLOCK_BOOTSTRAP_METHOD = stringPreferencesKey("unlock_bootstrap_method")
        val KEY_UNLOCK_LAST_GRANTED_AT = longPreferencesKey("unlock_last_granted_at")
        val KEY_WIZARD_DONE = booleanPreferencesKey("wizard_done")
        val KEY_CIRCLE_WIZARD_DONE = booleanPreferencesKey("circle_wizard_done")
        val KEY_SAVED_PC_COMMAND = stringPreferencesKey("saved_pc_command")
    }

    override suspend fun read(): UnlockPersistedFlags {
        return context.tunerUnlockDataStore.data.map { prefs ->
            UnlockPersistedFlags(
                unlockTier = prefs[KEY_UNLOCK_TIER] ?: ShellTier.EXPORT.name,
                unlockGranted = prefs[KEY_UNLOCK_GRANTED] ?: false,
                unlockBootstrapMethod = prefs[KEY_UNLOCK_BOOTSTRAP_METHOD] ?: BootstrapMethod.NONE.name,
                unlockLastGrantedAt = prefs[KEY_UNLOCK_LAST_GRANTED_AT] ?: 0L,
                wizardDone = prefs[KEY_WIZARD_DONE] ?: false,
                circleWizardDone = prefs[KEY_CIRCLE_WIZARD_DONE] ?: false,
                savedPcCommand = prefs[KEY_SAVED_PC_COMMAND] ?: "",
            )
        }.first()
    }

    override suspend fun saveUnlock(
        tier: ShellTier,
        granted: Boolean,
        method: BootstrapMethod,
        lastGrantedAt: Long,
    ) {
        context.tunerUnlockDataStore.edit { prefs ->
            prefs[KEY_UNLOCK_TIER] = tier.name
            prefs[KEY_UNLOCK_GRANTED] = granted
            prefs[KEY_UNLOCK_BOOTSTRAP_METHOD] = method.name
            prefs[KEY_UNLOCK_LAST_GRANTED_AT] = lastGrantedAt
        }
    }

    override suspend fun setWizardDone(done: Boolean) {
        context.tunerUnlockDataStore.edit { prefs ->
            prefs[KEY_WIZARD_DONE] = done
        }
    }

    override suspend fun setCircleWizardDone(done: Boolean) {
        context.tunerUnlockDataStore.edit { prefs ->
            prefs[KEY_CIRCLE_WIZARD_DONE] = done
        }
    }

    override suspend fun savePcCommand(cmd: String) {
        context.tunerUnlockDataStore.edit { prefs ->
            prefs[KEY_SAVED_PC_COMMAND] = cmd
        }
    }
}

class InMemoryUnlockStore(
    initial: UnlockPersistedFlags = UnlockPersistedFlags(),
) : UnlockFlagStore {
    @Volatile
    private var flags: UnlockPersistedFlags = initial

    override suspend fun read(): UnlockPersistedFlags = flags

    override suspend fun saveUnlock(
        tier: ShellTier,
        granted: Boolean,
        method: BootstrapMethod,
        lastGrantedAt: Long,
    ) {
        flags = flags.copy(
            unlockTier = tier.name,
            unlockGranted = granted,
            unlockBootstrapMethod = method.name,
            unlockLastGrantedAt = lastGrantedAt,
        )
    }

    override suspend fun setWizardDone(done: Boolean) {
        flags = flags.copy(wizardDone = done)
    }

    override suspend fun setCircleWizardDone(done: Boolean) {
        flags = flags.copy(circleWizardDone = done)
    }

    override suspend fun savePcCommand(cmd: String) {
        flags = flags.copy(savedPcCommand = cmd)
    }
}
