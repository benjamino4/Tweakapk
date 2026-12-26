package dev.tuner.app.core.shell

data class CommandSuggestion(
    val insertText: String,
    val label: String,
    val hint: String,
)

/**
 * Built-in Android shell command metadata for autocomplete and PC `adb shell` export.
 */
object CommandLibrary {

    val baseCommands: List<CommandSuggestion> = listOf(
        CommandSuggestion("settings list system", "settings list system", "List system settings"),
        CommandSuggestion("settings list secure", "settings list secure", "List secure settings"),
        CommandSuggestion("settings list global", "settings list global", "List global settings"),
        CommandSuggestion("settings get ", "settings get", "<ns> <key>"),
        CommandSuggestion("settings put ", "settings put", "<ns> <key> <val>"),
        CommandSuggestion("wm size", "wm size", "Read/override display size"),
        CommandSuggestion("wm density", "wm density", "Read/override display DPI"),
        CommandSuggestion("input tap ", "input tap", "<x> <y>"),
        CommandSuggestion("input swipe ", "input swipe", "<x1> <y1> <x2> <y2> [ms]"),
        CommandSuggestion("input draganddrop ", "input draganddrop", "<x1> <y1> <x2> <y2> [ms]"),
        CommandSuggestion("input motionevent ", "input motionevent", "DOWN|MOVE|UP <x> <y>"),
        CommandSuggestion("input keyevent ", "input keyevent", "<keycode>"),
        CommandSuggestion("input text ", "input text", "<string>"),
        CommandSuggestion("getprop ", "getprop", "[prop]"),
        CommandSuggestion("dumpsys input", "dumpsys input", "Input subsystem state"),
        CommandSuggestion("dumpsys window", "dumpsys window", "Window manager state"),
        CommandSuggestion("dumpsys gfxinfo ", "dumpsys gfxinfo", "<pkg> frame stats"),
        CommandSuggestion("dumpsys SurfaceFlinger", "dumpsys SurfaceFlinger", "Compositor state"),
        CommandSuggestion("dumpsys battery", "dumpsys battery", "Battery telemetry"),
        CommandSuggestion("dumpsys thermalservice", "dumpsys thermalservice", "Thermal status"),
        CommandSuggestion("dumpsys cpuinfo", "dumpsys cpuinfo", "CPU load snapshot"),
        CommandSuggestion("dumpsys meminfo", "dumpsys meminfo", "Memory breakdown"),
        CommandSuggestion("cmd -l", "cmd -l", "List binder services"),
        CommandSuggestion("cmd activity ", "cmd activity", "Activity service"),
        CommandSuggestion("cmd package ", "cmd package", "Package service"),
        CommandSuggestion("cmd window ", "cmd window", "Window service"),
        CommandSuggestion("cmd battery ", "cmd battery", "Battery service"),
        CommandSuggestion("cmd netpolicy ", "cmd netpolicy", "Network policy"),
        CommandSuggestion("cmd power ", "cmd power", "Power service"),
        CommandSuggestion("cmd appops ", "cmd appops", "AppOps service"),
        CommandSuggestion("cmd overlay list", "cmd overlay list", "List RRO overlays"),
        CommandSuggestion("cmd role ", "cmd role", "Role service"),
        CommandSuggestion("cmd deviceidle ", "cmd deviceidle", "Doze state"),
        CommandSuggestion("cmd thermalservice ", "cmd thermalservice", "Thermal service"),
        CommandSuggestion("appops get ", "appops get", "<pkg> [op]"),
        CommandSuggestion("appops set ", "appops set", "<pkg> <op> <mode>"),
        CommandSuggestion("svc wifi ", "svc wifi", "enable|disable"),
        CommandSuggestion("svc data ", "svc data", "enable|disable"),
        CommandSuggestion("svc power ", "svc power", "stayon|shutdown|reboot"),
        CommandSuggestion("svc usb ", "svc usb", "getFunctions|setFunctions"),
        CommandSuggestion("svc nfc ", "svc nfc", "enable|disable"),
        CommandSuggestion("svc bluetooth ", "svc bluetooth", "enable|disable"),
        CommandSuggestion("am ", "am", "Activity manager CLI"),
        CommandSuggestion("pm ", "pm", "Package manager CLI"),
        CommandSuggestion("id", "id", "Show active uid/gid"),
    )

    val dumpsysTargets = listOf(
        "input",
        "window",
        "gfxinfo",
        "SurfaceFlinger",
        "battery",
        "thermalservice",
        "cpuinfo",
        "meminfo",
    )

    val cmdServicesBuiltIn = listOf(
        "-l",
        "activity",
        "package",
        "window",
        "battery",
        "netpolicy",
        "power",
        "appops",
        "overlay",
        "role",
        "deviceidle",
        "thermalservice",
    )

    val svcTargets = listOf("wifi", "data", "power", "usb", "nfc", "bluetooth")

    /**
     * Produces contextual autocomplete suggestions matching the current input prefix,
     * including live-enumerated registry keys and `cmd -l` services.
     */
    fun suggest(
        input: String,
        knownKeys: List<String> = emptyList(),
        enumeratedServices: List<String> = emptyList(),
        limit: Int = 8,
    ): List<CommandSuggestion> {
        val trimmed = input.trimStart()
        if (trimmed.isEmpty()) return baseCommands.take(limit)

        // Complete keys after `settings get/put <ns> <partial>`
        val settingsMatch = Regex("""^(settings\s+(?:get|put)\s+(system|secure|global)\s+)(\S*)$""").matchEntire(trimmed)
        if (settingsMatch != null) {
            val prefix = settingsMatch.groupValues[1]
            val ns = settingsMatch.groupValues[2]
            val keyPartial = settingsMatch.groupValues[3].lowercase()
            return knownKeys
                .filter { it.startsWith("settings.$ns.") }
                .map { it.removePrefix("settings.$ns.") }
                .filter { keyPartial.isEmpty() || it.lowercase().contains(keyPartial) }
                .distinct()
                .sorted()
                .take(limit)
                .map { key -> CommandSuggestion("$prefix$key", key, "settings/$ns") }
        }

        // Complete props after `getprop <partial>`
        if (trimmed.startsWith("getprop ")) {
            val propPartial = trimmed.removePrefix("getprop ").trim().lowercase()
            return knownKeys
                .filter { it.startsWith("prop.") }
                .map { it.removePrefix("prop.") }
                .filter { propPartial.isEmpty() || it.lowercase().contains(propPartial) }
                .take(limit)
                .map { prop -> CommandSuggestion("getprop $prop", prop, "prop") }
        }

        // Complete services after `cmd <partial>`
        if (trimmed.startsWith("cmd ") && !trimmed.removePrefix("cmd ").contains(' ')) {
            val svcPartial = trimmed.removePrefix("cmd ").lowercase()
            val allServices = (cmdServicesBuiltIn + enumeratedServices).distinct()
            return allServices
                .filter { svcPartial.isEmpty() || it.lowercase().contains(svcPartial) }
                .take(limit)
                .map { svc -> CommandSuggestion("cmd $svc ", svc, "cmd service") }
        }

        val lower = trimmed.lowercase()
        return baseCommands
            .filter {
                it.insertText.lowercase().startsWith(lower) ||
                    it.label.lowercase().contains(lower) ||
                    it.hint.lowercase().contains(lower)
            }
            .take(limit)
    }

    /**
     * Generates the exact PC export command string (`adb shell ...`).
     */
    fun formatAdbCommand(shellCommand: String): String {
        val clean = shellCommand.trim()
        return if (clean.startsWith("adb ")) clean else "adb shell $clean"
    }
}
