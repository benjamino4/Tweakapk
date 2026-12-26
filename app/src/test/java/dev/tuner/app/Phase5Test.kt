package dev.tuner.app

import dev.tuner.app.core.shell.CommandLibrary
import dev.tuner.app.core.shell.Safety
import dev.tuner.app.core.shell.SafetyVerdict
import dev.tuner.app.core.shell.ScriptRepository
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5Test {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `command library autocomplete suggests keys, services, and formats adb`() {
        val keySuggestions = CommandLibrary.suggest(
            input = "settings get secure tou",
            knownKeys = listOf("settings.secure.touch_slop", "settings.secure.tap_timeout"),
        )
        assertEquals(1, keySuggestions.size)
        assertEquals("settings get secure touch_slop", keySuggestions.first().insertText)

        val cmdSuggestions = CommandLibrary.suggest(
            input = "cmd therm",
            enumeratedServices = listOf("thermalservice", "SurfaceFlinger"),
        )
        assertTrue(cmdSuggestions.any { it.insertText.contains("thermalservice") })

        assertEquals(
            "adb shell settings get secure touch_slop",
            CommandLibrary.formatAdbCommand("settings get secure touch_slop"),
        )
        assertEquals(
            "adb shell id",
            CommandLibrary.formatAdbCommand("adb shell id"),
        )
    }

    @Test
    fun `safety filter blocks destructive commands and honors expert mode and root`() {
        val safety = Safety()

        assertTrue(safety.evaluate("settings get secure touch_slop", ShellTier.SHIZUKU) is SafetyVerdict.Allowed)
        assertTrue(safety.evaluate("input tap 500 500", ShellTier.SHIZUKU) is SafetyVerdict.Allowed)

        assertTrue(safety.evaluate("rm -rf /data/local/tmp/foo", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("rm -rf /data/local/tmp/foo", ShellTier.SHIZUKU, expertModeEnabled = true) is SafetyVerdict.RequiresConfirm)

        assertTrue(safety.evaluate("wm size reset", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("wm size reset", ShellTier.SHIZUKU, expertModeEnabled = true) is SafetyVerdict.RequiresConfirm)

        assertTrue(safety.evaluate("pm uninstall --user 0 com.android.systemui", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("settings put global device_provisioned 0", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("svc power reboot", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("cmd power set-mode extreme", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)

        // setprop ro.* requires ROOT + expert mode
        assertTrue(safety.evaluate("setprop ro.debuggable 1", ShellTier.SHIZUKU, expertModeEnabled = true) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("setprop ro.debuggable 1", ShellTier.ROOT, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("setprop ro.debuggable 1", ShellTier.ROOT, expertModeEnabled = true) is SafetyVerdict.RequiresConfirm)
    }

    @Test
    fun `script repository runs 3 commands sequentially and logs step results`() = runTest {
        val repo = ScriptRepository(json = json)
        val script = repo.saveScript(
            name = "DIAG_3",
            commands = listOf("id", "settings get secure touch_slop", "wm size"),
            stepDelayMs = 0L,
        )
        val logs = mutableListOf<String>()
        repo.runScript(
            script = script,
            execFn = { cmd -> ShellResult("OUT:$cmd", "", 0, 2L) },
            onStep = { step -> logs += "${step.stepIndex}/${step.totalSteps}:${step.command}:${step.result.exitCode}" },
        )
        assertEquals(
            listOf(
                "1/3:id:0",
                "2/3:settings get secure touch_slop:0",
                "3/3:wm size:0",
            ),
            logs,
        )
        val exported = repo.exportJson()
        val reimported = ScriptRepository(json = json)
        assertEquals(1, reimported.importJson(exported).getOrThrow())
    }
}
