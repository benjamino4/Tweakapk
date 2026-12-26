package dev.tuner.app.core.registry

/**
 * Pure line parsers for live Android shell enumeration commands.
 */
object RegistryParsers {
    private val propRegex = Regex("""^\[([^\]]+)\]:\s*\[(.*)\]$""")

    /**
     * Parses `key=value` output from `settings list <ns>` and `device_config list <ns>`.
     * Preserves '=' characters inside values.
     */
    fun parseKeyValueLines(output: String): List<Pair<String, String>> {
        if (output.isBlank()) return emptyList()
        return output.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() && it.contains('=') }
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1)
                if (key.isEmpty() || key.startsWith("ERROR") || key.startsWith("cmd:")) return@mapNotNull null
                key to value
            }
            .toList()
    }

    /**
     * Parses `[key]: [value]` output from `getprop`.
     */
    fun parseGetpropLines(output: String): List<Pair<String, String>> {
        if (output.isBlank()) return emptyList()
        return output.lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val match = propRegex.matchEntire(line) ?: return@mapNotNull null
                match.groupValues[1] to match.groupValues[2]
            }
            .toList()
    }

    /**
     * Parses `cmd -l` service names.
     */
    fun parseCmdServices(output: String): List<String> {
        if (output.isBlank()) return emptyList()
        return output.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.startsWith("Currently running services", ignoreCase = true) &&
                    !line.contains(' ')
            }
            .distinct()
            .sorted()
            .toList()
    }

    /**
     * Parses `cmd overlay list` output lines preserving package grouping markers.
     */
    fun parseOverlayList(output: String): List<String> {
        if (output.isBlank()) return emptyList()
        return output.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }

    /**
     * Infers a ValueType when no explainer override exists.
     */
    fun inferValueType(value: String?): ValueType {
        if (value == null) return ValueType.STRING
        val trimmed = value.trim()
        if (trimmed == "0" || trimmed == "1") return ValueType.INT
        if (trimmed.equals("true", ignoreCase = true) || trimmed.equals("false", ignoreCase = true)) {
            return ValueType.BOOL
        }
        if (trimmed.toIntOrNull() != null || trimmed.toLongOrNull() != null) return ValueType.INT
        if (trimmed.toFloatOrNull() != null) return ValueType.FLOAT
        return ValueType.STRING
    }

    /**
     * Normalizes shell `settings get` / `device_config get` responses where `"null"` means unset.
     */
    fun normalizeReadOutput(raw: String): String? {
        val trimmed = raw.trim()
        return if (trimmed.isEmpty() || trimmed == "null") null else trimmed
    }
}
