package dev.tuner.app.core.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

sealed interface SafetyVerdict {
    data object Allowed : SafetyVerdict
    data class RequiresConfirm(
        val ruleId: String,
        val reason: String,
        val command: String,
    ) : SafetyVerdict
    data class Blocked(
        val ruleId: String,
        val reason: String,
        val command: String,
    ) : SafetyVerdict
}

@Serializable
private data class ShellPrefs(
    val expertMode: Boolean = false,
)

/**
 * Command safety filter protecting against destructive shell actions.
 * Expert mode unlocks explicit confirmation dialogs for dangerous patterns.
 * Root-only commands (setprop, su, /sys/, mount, setenforce) are always blocked.
 */
class Safety(
    private val json: Json? = null,
    private val storageDir: File? = null,
) {
    private val prefsFile: File? get() = storageDir?.let { File(it, "shell_prefs.json") }

    private val _expertMode = MutableStateFlow(loadExpertMode())
    val expertMode: StateFlow<Boolean> = _expertMode.asStateFlow()

    fun setExpertMode(enabled: Boolean) {
        _expertMode.value = enabled
        persistExpertMode(enabled)
    }

    fun evaluate(
        command: String,
        tier: ShellTier,
        expertModeEnabled: Boolean = _expertMode.value,
    ): SafetyVerdict {
        val normalized = command.trim().replace(Regex("\\s+"), " ")
        val lower = normalized.lowercase()

        // 1. Recursive forced deletion
        if (Regex("""\brm\s+-[a-z]*r[a-z]*f|\brm\s+-[a-z]*f[a-z]*r|\brm\s+-r\s+-f|\brm\s+-rf\b""").containsMatchIn(lower)) {
            return gate("RM_RF", "Recursive forced delete (rm -rf) is destructive.", normalized, expertModeEnabled)
        }

        // 2. wm size reset without confirmation
        if (lower.contains("wm size reset")) {
            return gate("WM_SIZE_RESET", "Resets logical display resolution; confirm before executing.", normalized, expertModeEnabled)
        }

        // 3. Any pm uninstall command
        if (lower.contains("pm uninstall")) {
            return gate("PM_UNINSTALL_SYS", "Uninstalling packages can break device apps, boot, or UI.", normalized, expertModeEnabled)
        }

        // 4. settings put on critical provisioning/setup keys
        if (lower.startsWith("settings put") && (
                lower.contains("device_provisioned") ||
                    lower.contains("setupwizard") ||
                    lower.contains("setup_wizard") ||
                    lower.contains("user_setup_complete")
                )
        ) {
            return gate("CRITICAL_SETTING", "Modifying provisioning/setupwizard keys can lock device setup state.", normalized, expertModeEnabled)
        }

        // 5. Root-only commands are always blocked in non-root builds
        if (isRootOnly(normalized)) {
            val ruleId = if (Regex("""\bsetprop\s+ro\.""").containsMatchIn(lower)) {
                "SETPROP_RO_NO_ROOT"
            } else {
                "ROOT_ONLY_BLOCKED"
            }
            return SafetyVerdict.Blocked(
                ruleId = ruleId,
                reason = "Root-only command blocked in non-root build.",
                command = normalized,
            )
        }

        // 6. svc power reboot / shutdown
        if (lower.contains("svc power reboot") || lower.contains("svc power shutdown")) {
            return gate("POWER_REBOOT", "Will immediately reboot or shut down the device.", normalized, expertModeEnabled)
        }

        // 7. cmd power set-mode extreme
        if (lower.contains("cmd power set-mode") && lower.contains("extreme")) {
            return gate("POWER_EXTREME", "Extreme power mode may throttle or disable critical subsystems.", normalized, expertModeEnabled)
        }

        return SafetyVerdict.Allowed
    }

    fun requiresAutoRevert(command: String): Boolean {
        val c = command.trim().lowercase()
        return c.startsWith("wm size ") || c.startsWith("wm density ")
    }

    fun isRootOnly(command: String): Boolean {
        val c = command.trim().lowercase()
        return Regex("""\bsetprop\b""").containsMatchIn(c) ||
            Regex("""(^|[;&|\s])su(\s|$)""").containsMatchIn(c) ||
            c.contains("/sys/") ||
            Regex("""(^|[;&|\s])mount(\s|$)""").containsMatchIn(c) ||
            Regex("""\bsetenforce\b""").containsMatchIn(c)
    }

    private fun gate(
        ruleId: String,
        reason: String,
        command: String,
        expertModeEnabled: Boolean,
    ): SafetyVerdict {
        return if (expertModeEnabled) {
            SafetyVerdict.RequiresConfirm(ruleId = ruleId, reason = reason, command = command)
        } else {
            SafetyVerdict.Blocked(
                ruleId = ruleId,
                reason = "$reason Enable EXPERT MODE to allow with confirmation.",
                command = command,
            )
        }
    }

    private fun loadExpertMode(): Boolean {
        val file = prefsFile ?: return false
        val codec = json ?: return false
        if (!file.exists()) return false
        return runCatching {
            codec.decodeFromString(ShellPrefs.serializer(), file.readText()).expertMode
        }.getOrDefault(false)
    }

    private fun persistExpertMode(enabled: Boolean) {
        val dir = storageDir ?: return
        val file = prefsFile ?: return
        val codec = json ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            file.writeText(codec.encodeToString(ShellPrefs.serializer(), ShellPrefs(expertMode = enabled)))
        }
    }
}
