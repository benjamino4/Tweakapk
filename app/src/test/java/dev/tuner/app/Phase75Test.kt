package dev.tuner.app

import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.curve.ShaperPreset
import dev.tuner.app.core.curve.toHookPayload
import dev.tuner.app.core.curve.toMotionScript
import dev.tuner.app.core.curve.toSettingsKeys
import dev.tuner.app.core.lock.LockExecutor
import dev.tuner.app.core.lock.LockMode
import dev.tuner.app.core.lock.LockPoint
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.navigation.TunerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase75Test {

    private fun newExecutor(backend: FakeShellBackend = FakeShellBackend(fakeTier = ShellTier.SHIZUKU)): LockExecutor {
        return LockExecutor(
            backendProvider = { backend },
            tierProvider = { backend.tier() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
    }

    @Test
    fun buildScript_hasExpectedSampleCountHoldRepeatsAndAlwaysEndsWithUp() {
        val shaper = ShaperParams(
            swipeSampleCount = 12,
            dragSampleCount = 20,
            dragDeadzone = 0f..0.05f,
            dragLimit = 1.0f,
            dragGain = 1.0f,
        )
        val lock = LockPoint(
            name = "CenterHold",
            mode = LockMode.ABSOLUTE,
            x = 540f,
            y = 1200f,
            holdMs = 320,
            holdRepeatMs = 32,
            approachEase = true,
            gestureClass = GestureClass.DRAG,
        )
        val executor = newExecutor()
        val script = executor.buildScript(lock, startPoint = 540f to 1600f, shaper = shaper)

        // 1 DOWN + 20 MOVE + (320 / 32 = 10) hold MOVE + 1 UP = 32 commands
        assertEquals(1 + 20 + 10 + 1, script.size)
        assertTrue(script.first().startsWith("input motionevent DOWN "))
        assertTrue(script.last() == "input motionevent UP 540 1200")
        assertTrue(script.count { it.startsWith("input motionevent UP ") } == 1)

        // Verify hold repeats are stationary at target coords
        val holdSlice = script.subList(21, 31)
        assertTrue(holdSlice.all { it == "input motionevent MOVE 540 1200" })
    }

    @Test
    fun buildScript_isMonotonicWithZeroOvershootAndZeroDisplacementInDeadzone() {
        val shaper = ShaperParams(
            dragCurve = CurveModel.fromPreset(CurvePreset.LINEAR),
            dragSampleCount = 20,
            dragDeadzone = 0f..0.20f,
            dragLimit = 1.0f,
            dragGain = 1.8f, // High gain must still never overshoot endpoint
        )
        val lock = LockPoint(
            name = "UpperLock",
            mode = LockMode.ABSOLUTE,
            x = 600f,
            y = 1000f,
            holdMs = 0,
            approachEase = true,
            gestureClass = GestureClass.DRAG,
        )
        val script = newExecutor().buildScript(lock, startPoint = 500f to 1500f, shaper = shaper)
        val moveCoords = script
            .filter { it.startsWith("input motionevent MOVE ") }
            .map { line ->
                val parts = line.split(' ')
                parts[3].toFloat() to parts[4].toFloat()
            }

        // First 4 samples (t = 0.05..0.20) fall inside deadzone -> zero displacement from start (500, 1500)
        for (i in 0..3) {
            assertEquals("Deadzone X at sample ${i + 1}", 500f, moveCoords[i].first, 0.01f)
            assertEquals("Deadzone Y at sample ${i + 1}", 1500f, moveCoords[i].second, 0.01f)
        }

        // Entire sequence must be monotonic toward (600, 1000) and never overshoot
        var prevX = 500f
        var prevY = 1500f
        for ((x, y) in moveCoords) {
            assertTrue("X must be non-decreasing: $x < $prevX", x >= prevX)
            assertTrue("Y must be non-increasing: $y > $prevY", y <= prevY)
            assertTrue("X overshoot: $x > 600", x <= 600f)
            assertTrue("Y overshoot: $y < 1000", y >= 1000f)
            prevX = x
            prevY = y
        }
    }

    @Test
    fun percentageNormalizeAndDenormalizeRoundTripAndBoundsClamp() {
        val (nx, ny) = LockPoint.normalizeToPercentage(pxX = 540f, pxY = 960f, screenWidth = 1080, screenHeight = 2400)
        assertEquals(0.5f, nx, 0.0001f)
        assertEquals(0.4f, ny, 0.0001f)

        val (px, py) = LockPoint.denormalizeFromPercentage(nx, ny, screenWidth = 1440, screenHeight = 3200)
        assertEquals(720f, px, 0.01f)
        assertEquals(1280f, py, 0.01f)

        val lock = LockPoint(name = "PctLock", mode = LockMode.PERCENTAGE, x = 1.5f, y = -0.2f)
        val clamped = lock.resolvePixelCoords(startPoint = 0f to 0f, screenWidth = 1080, screenHeight = 2400)
        assertEquals(1080f, clamped.first, 0.01f)
        assertEquals(0f, clamped.second, 0.01f)
    }

    @Test
    fun shaperToSettingsKeysMapsExpectedKeysAndClampsSafeRanges() {
        val extreme = ShaperParams.fromPreset(ShaperPreset.FLICK).copy(
            swipeGain = 5.0f,
            dragGain = 5.0f,
            swipeDeadzone = 0f..0.9f,
            dragDeadzone = 0f..0.9f,
        )
        val keys = extreme.toSettingsKeys()

        assertTrue(keys.containsKey("settings.system.pointer_speed"))
        assertTrue(keys.containsKey("settings.secure.touch_slop"))
        assertTrue(keys.containsKey("settings.secure.touch_slop_override"))
        assertTrue(keys.containsKey("settings.secure.touch_slop_square"))
        assertTrue(keys.containsKey("device_config.input.pointer_velocity_scaling"))
        assertTrue(keys.containsKey("cmd.wm.density"))

        val pointerSpeed = keys.getValue("settings.system.pointer_speed").toInt()
        val slop = keys.getValue("settings.secure.touch_slop").toInt()
        val density = keys.getValue("cmd.wm.density").toInt()

        assertTrue("pointer_speed out of [-7..7]: $pointerSpeed", pointerSpeed in -7..7)
        assertTrue("touch_slop out of [2..24]: $slop", slop in 2..24)
        assertTrue("density out of [320..560]: $density", density in 320..560)
    }

    @Test
    fun shaperMotionScriptAndHookPayloadAreValid() {
        val params = ShaperParams.fromPreset(ShaperPreset.S_CURVE)
        val cmds = params.toMotionScript(GestureClass.SWIPE, start = 100f to 200f, end = 500f to 200f)
        assertEquals(params.swipeSampleCount + 2, cmds.size)
        assertTrue(cmds.first().startsWith("input motionevent DOWN "))
        assertTrue(cmds.last().startsWith("input motionevent UP "))

        val payload = params.toHookPayload(GestureClass.DRAG).toString(Charsets.UTF_8)
        assertTrue(payload.contains("\"class\":\"DRAG\""))
        assertTrue(payload.contains("\"lut\":["))
    }

    @Test
    fun watchdogTimeoutMathMatchesHoldPlus2000Ms() {
        assertEquals(2500L, LockExecutor.watchdogTimeoutMs(500))
        assertEquals(2000L, LockExecutor.watchdogTimeoutMs(0))
        assertEquals(2000L, LockExecutor.watchdogTimeoutMs(-100))
    }

    @Test
    fun executeAlwaysEmitsGuaranteedUpEvenWhenCommandFailsMidScript() = runBlocking {
        var callCount = 0
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                callCount++
                if (cmd.startsWith("input motionevent MOVE ")) {
                    dev.tuner.app.core.shell.ShellResult(stdout = "", stderr = "injected failure", exitCode = 1, durationMs = 1L)
                } else {
                    dev.tuner.app.core.shell.ShellResult(stdout = "", stderr = "", exitCode = 0, durationMs = 1L)
                }
            },
        )
        val executor = newExecutor(backend)
        val lock = LockPoint(name = "FailTest", mode = LockMode.ABSOLUTE, x = 500f, y = 900f, holdMs = 100)
        val res = executor.execute(lock, startPoint = 500f to 1500f, shaper = ShaperParams(dragSampleCount = 10))

        assertFalse(res.succeeded)
        assertTrue(
            "Expected guaranteed UP command on failure, got: ${backend.executedCommands}",
            backend.executedCommands.any { it.startsWith("input motionevent UP ") },
        )
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun allTunerRouteSerialNamesHaveSafeUniqueResourceIds() {
        val routes = listOf(
            TunerRoute.Bootstrap.serializer(),
            TunerRoute.Tuner.serializer(),
            TunerRoute.Explorer.serializer(),
            TunerRoute.Curve.serializer(),
            TunerRoute.Shaper.serializer(),
            TunerRoute.Locks.serializer(),
            TunerRoute.Shell.serializer(),
            TunerRoute.Telemetry.serializer(),
            TunerRoute.Profiles.serializer(),
            TunerRoute.AuditLog.serializer(),
            TunerRoute.Settings.serializer(),
        )
        val hashes = routes.map { it.descriptor.serialName.hashCode() }
        assertEquals("Route hashCodes must be unique", hashes.size, hashes.toSet().size)
        routes.forEach { ser ->
            val h = ser.descriptor.serialName.hashCode()
            assertTrue(
                "Route ${ser.descriptor.serialName} hash 0x${h.toUInt().toString(16)} outside 1..0x00FFFFFF",
                h in 1..0x00FFFFFF,
            )
        }
    }
}
