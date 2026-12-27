package dev.tuner.app.core.compat

import android.os.Build
import dev.tuner.app.core.shell.ShellRouter

sealed interface BootstrapStep {
    val id: String
    val title: String
    val description: String
    val copyCommand: String?

    data class WirelessPairing(
        override val title: String = "WIRELESS DEBUGGING PAIRING (ANDROID 11+)",
        override val description: String = "Install Shizuku, open Developer Options → Wireless Debugging, pair using the 6-digit code, then start Shizuku and return here to grant.",
        override val copyCommand: String? = PC_ADB_COMMAND,
    ) : BootstrapStep {
        override val id: String = "WIRELESS_PAIRING"
    }

    data class PcCommand(
        val command: String = PC_ADB_COMMAND,
        override val title: String = "PC ADB COMMAND (ANDROID 10 / NON-ROOT)",
        override val description: String = "Android 10 (non-root): run this once on PC with USB debugging. After reboot, run it again (one command). Android 11+: Wireless Debugging pairing instead.",
    ) : BootstrapStep {
        override val id: String = "PC_COMMAND"
        override val copyCommand: String = command
    }

    data class ExportOnly(
        override val title: String = "EXPORT-ONLY FALLBACK",
        override val description: String = "Without Shizuku, you can still inspect settings, design curves, and copy ADB commands manually.",
        override val copyCommand: String? = null,
    ) : BootstrapStep {
        override val id: String = "EXPORT_ONLY"
    }

    companion object {
        const val PC_ADB_COMMAND =
            "adb shell 'p=\$(pm path moe.shizuku.privileged.api | cut -d: -f2); d=\${p%/*}; lib=\$(find \"\$d/lib\" -name libshizuku.so 2>/dev/null | head -1); [ -n \"\$lib\" ] && \"\$lib\" || echo \"Shizuku lib not found\"'"
    }
}

object ShizukuBootstrap {

    const val UNIVERSAL_PC_COMMAND: String = BootstrapStep.PC_ADB_COMMAND

    /**
     * Returns an ordered bootstrap plan suited for the device's API level and privileges.
     */
    fun bootstrapPlan(capabilities: Capabilities): List<BootstrapStep> {
        val steps = mutableListOf<BootstrapStep>()
        if (capabilities.apiLevel >= Build.VERSION_CODES.R) {
            steps += BootstrapStep.WirelessPairing()
        } else {
            steps += BootstrapStep.PcCommand()
        }
        steps += BootstrapStep.ExportOnly()
        return steps
    }

    suspend fun plan(router: ShellRouter): BootstrapStep {
        router.reprobe()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BootstrapStep.WirelessPairing()
        } else {
            BootstrapStep.PcCommand()
        }
    }

    fun wirelessPairingHint(): String =
        "Settings → Developer options → Wireless debugging → Pair device with pairing code. " +
            "Enter the 6-digit code in Shizuku's pairing dialog, then tap Start."
}
