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
    fun `safety filter blocks destructive and root-only commands and honors expert mode`() {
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

        // Root-only commands are always blocked in non-root build
        assertTrue(safety.evaluate("setprop ro.debuggable 1", ShellTier.SHIZUKU, expertModeEnabled = false) is SafetyVerdict.Blocked)
        assertTrue(safety.evaluate("setprop ro.debuggable 1", ShellTier.SHIZUKU, expertModeEnabled = true) is SafetyVerdict.Blocked)
        assertTrue(safety.isRootOnly("setprop persist.sys.foo 1"))
        assertTrue(safety.isRootOnly("su -c id"))
        assertTrue(safety.isRootOnly("cat /sys/class/touchscreen/ts0/report_rate"))
        assertTrue(safety.isRootOnly("mount -o remount,rw /"))
        assertTrue(safety.isRootOnly("setenforce 0"))
        assertTrue(safety.requiresAutoRevert("wm density 400"))
        assertTrue(safety.requiresAutoRevert("wm size 1080x2400"))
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
