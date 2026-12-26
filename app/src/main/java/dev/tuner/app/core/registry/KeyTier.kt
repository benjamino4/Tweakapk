package dev.tuner.app.core.registry

import kotlinx.serialization.Serializable

@Serializable
enum class KeyTier {
    REAL,
    EXPERIMENTAL,
    ROOT,
    SCRIPTED,
    HOOK,
}

@Serializable
enum class ValueType {
    INT,
    FLOAT,
    BOOL,
    STRING,
    ENUM,
}

sealed interface WriteResult {
    data class Success(
        val keyId: String,
        val previousValue: String?,
        val writtenValue: String,
        val readBackValue: String?,
    ) : WriteResult

    data class Failed(
        val keyId: String,
        val reason: String,
        val rolledBack: Boolean = false,
        val restoredValue: String? = null,
    ) : WriteResult

    data class Blocked(
        val keyId: String,
        val reason: String,
    ) : WriteResult

    data class ExportLogged(
        val keyId: String,
        val command: String,
    ) : WriteResult
}
