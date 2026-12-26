package dev.tuner.app.core.compat

import android.content.Context
import android.os.Build
import java.io.File

sealed interface BootstrapStep {
    val id: String
    val title: String
    val description: String
    val copyCommand: String?

    data class RootGrant(
        override val title: String = "GRANT ROOT ACCESS",
        override val description: String = "Root detected. Approve TUNER in your superuser manager (Magisk / KernelSU / APatch) for full REAL + ROOT capabilities.",
        override val copyCommand: String? = "su -c id",
    ) : BootstrapStep {
        override val id: String = "ROOT_GRANT"
    }

    data class WirelessPairing(
        override val title: String = "WIRELESS DEBUGGING PAIRING (API 30+)",
        override val description: String = "Install Shizuku, enable Developer Options → Wireless Debugging, pair using the 6-digit code, then start Shizuku and tap Grant.",
        override val copyCommand: String? = "adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh",
    ) : BootstrapStep {
        override val id: String = "WIRELESS_PAIRING"
    }

    data class PcCommand(
        val command: String = PC_ADB_COMMAND,
        override val title: String = "PC ADB COMMAND (API 24-29)",
        override val description: String = "Connect via USB with USB Debugging enabled, then run this one-time command on your computer after each reboot:",
    ) : BootstrapStep {
        override val id: String = "PC_COMMAND"
        override val copyCommand: String = command
    }

    data class ExportOnly(
        override val title: String = "EXPORT-ONLY FALLBACK",
        override val description: String = "Without Root or Shizuku, TUNER can still design curves, shapers, locks, and export ADB commands/JSON scripts manually.",
        override val copyCommand: String? = null,
    ) : BootstrapStep {
        override val id: String = "EXPORT_ONLY"
    }

    companion object {
        const val PC_ADB_COMMAND =
            "adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh"
    }
}

object ShizukuBootstrap {

    /**
     * Returns an ordered bootstrap plan suited for the device's API level and privileges.
     */
    fun bootstrapPlan(capabilities: Capabilities): List<BootstrapStep> {
        val steps = mutableListOf<BootstrapStep>()
        if (capabilities.hasRoot) {
            steps += BootstrapStep.RootGrant()
        }
        if (capabilities.apiLevel >= Build.VERSION_CODES.R) {
            steps += BootstrapStep.WirelessPairing()
        } else {
            steps += BootstrapStep.PcCommand()
        }
        steps += BootstrapStep.ExportOnly()
        return steps
    }

    /**
     * Copies assets/start.sh into getExternalFilesDir(null)/start.sh for the PC-command path.
     */
    fun generateStartShAsset(context: Context): Result<File> = runCatching {
        val targetDir = context.getExternalFilesDir(null) ?: context.filesDir
        val outFile = File(targetDir, "start.sh")
        context.assets.open("start.sh").use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        outFile
    }
}
