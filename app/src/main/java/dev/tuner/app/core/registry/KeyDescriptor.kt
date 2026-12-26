package dev.tuner.app.core.registry

/**
 * Full metadata descriptor for an enumerated or bundled Android tuning key.
 */
data class KeyDescriptor(
    val id: String,
    val namespace: String,
    val key: String,
    val valueType: ValueType,
    val currentValue: String?,
    val defaultValue: String?,
    val safeRange: ClosedFloatingPointRange<Float>?,
    val tier: KeyTier,
    val description: String,
    val gameEffect: String,
    val writable: Boolean,
    val unsupportedReason: String? = null,
    val enumValues: List<String> = emptyList(),
) {
    val isReadOnlyProp: Boolean
        get() = namespace == "prop" && key.startsWith("ro.")

    val isDangerous: Boolean
        get() = isReadOnlyProp ||
            key.contains("wm_size", ignoreCase = true) ||
            key.contains("wm_density", ignoreCase = true) ||
            key.equals("display_size_forced", ignoreCase = true) ||
            key.equals("display_density_forced", ignoreCase = true) ||
            key.contains("selinux", ignoreCase = true) ||
            id.startsWith("prop.ro.")

    fun toAdbCommand(targetValue: String? = currentValue): String {
        val v = targetValue ?: "<value>"
        return when {
            namespace.startsWith("settings.") -> {
                val settingsNs = namespace.removePrefix("settings.")
                dev.tuner.app.core.shell.CommandLibrary.formatAdbCommand("settings put $settingsNs $key $v")
            }
            namespace.startsWith("device_config.") -> {
                val dcNs = namespace.removePrefix("device_config.")
                dev.tuner.app.core.shell.CommandLibrary.formatAdbCommand("device_config put $dcNs $key $v")
            }
            namespace == "prop" -> dev.tuner.app.core.shell.CommandLibrary.formatAdbCommand("setprop $key $v")
            namespace.startsWith("cmd.appops") -> dev.tuner.app.core.shell.CommandLibrary.formatAdbCommand("cmd appops set $key $v")
            else -> "# Unsupported write namespace: $namespace ($key=$v)"
        }
    }

    fun toShellWriteCommand(value: String): String? {
        val safeVal = shellQuote(value)
        return when {
            namespace.startsWith("settings.") -> {
                val settingsNs = namespace.removePrefix("settings.")
                "settings put $settingsNs $key $safeVal"
            }
            namespace.startsWith("device_config.") -> {
                val dcNs = namespace.removePrefix("device_config.")
                "device_config put $dcNs $key $safeVal"
            }
            namespace == "prop" -> "setprop $key $safeVal"
            namespace.startsWith("cmd.appops.") -> {
                val pkg = namespace.removePrefix("cmd.appops.")
                "cmd appops set $pkg $key $safeVal"
            }
            else -> null
        }
    }

    fun toShellReadCommand(): String? {
        return when {
            namespace.startsWith("settings.") -> {
                val settingsNs = namespace.removePrefix("settings.")
                "settings get $settingsNs $key"
            }
            namespace.startsWith("device_config.") -> {
                val dcNs = namespace.removePrefix("device_config.")
                "device_config get $dcNs $key"
            }
            namespace == "prop" -> "getprop $key"
            namespace.startsWith("cmd.appops.") -> {
                val pkg = namespace.removePrefix("cmd.appops.")
                "cmd appops get $pkg $key"
            }
            else -> null
        }
    }
}

private fun shellQuote(value: String): String {
    if (value.isEmpty()) return "''"
    val safeUnquoted = value.all { it.isLetterOrDigit() || it in "._-/:,@+" }
    return if (safeUnquoted) value else "'${value.replace("'", "'\"'\"'")}'"
}
