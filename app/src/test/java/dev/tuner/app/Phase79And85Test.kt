package dev.tuner.app

import android.content.pm.ServiceInfo
import android.view.WindowManager
import dev.tuner.app.core.compat.AccessibilityCompat
import dev.tuner.app.core.compat.BootstrapStep
import dev.tuner.app.core.compat.Capabilities
import dev.tuner.app.core.compat.EdgeToEdgeCompat
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.compat.GestureSubcommand
import dev.tuner.app.core.compat.InputCompat
import dev.tuner.app.core.compat.KeyAvailability
import dev.tuner.app.core.compat.NotificationCompat
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.compat.SettingsKeyCompat
import dev.tuner.app.core.compat.ShizukuBootstrap
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.HookBridge
import dev.tuner.app.core.curve.HookStatus
import dev.tuner.app.core.lock.AxisLockMode
import dev.tuner.app.core.lock.BandMode
import dev.tuner.app.core.lock.HeadLevelExecutor
import dev.tuner.app.core.lock.HeadLevelLock
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.lock.LockCircle
import dev.tuner.app.core.lock.LockCrashHandler
import dev.tuner.app.core.lock.PointerScopeTracker
import dev.tuner.app.core.lock.SnapBack
import dev.tuner.app.core.lock.clampX
import dev.tuner.app.core.lock.clampY
import dev.tuner.app.core.lock.fingerprint
import dev.tuner.app.core.lock.hasFingerprintMismatch
import dev.tuner.app.core.lock.reDerive
import dev.tuner.app.core.lock.toHeadLevelLock
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.navigation.TunerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

class Phase79And85Test {

    private val unavailableHook = object : HookBridge {
        override fun probe(): HookStatus = HookStatus.Unavailable(HookBridge.REASON_MISSING_MODULE)
        override fun setCurve(curve: CurveModel): Result<String> = Result.failure(IllegalStateException())
        override fun clearCurve(): Result<String> = Result.failure(IllegalStateException())
    }

    @Test
    fun headLevelLockClampYAndXModesWorkCorrectly() {
        val clampLock = HeadLevelLock(
            name = "Clamp",
            headY = 0.40f,
            tolerance = 0.05f,
            centerX = 0.50f,
            deadband = 0.01f,
            axisLock = AxisLockMode.Y_ONLY,
            bandMode = BandMode.CLAMP,
        )
        assertEquals(0.42f, clampY(0.42f, clampLock), 0.0001f)
        assertEquals(0.35f, clampY(0.10f, clampLock), 0.0001f)
        assertEquals(0.45f, clampY(0.80f, clampLock), 0.0001f)
        assertEquals(0.40f, clampY(0.406f, clampLock), 0.0001f) // deadband snaps to headY
        assertEquals(0.90f, clampX(0.90f, clampLock), 0.0001f) // Y_ONLY leaves X untouched

        val bothLock = clampLock.copy(axisLock = AxisLockMode.BOTH)
        assertEquals(0.55f, clampX(0.90f, bothLock), 0.0001f)
        assertEquals(0.45f, clampX(0.10f, bothLock), 0.0001f)

        val snapLock = clampLock.copy(bandMode = BandMode.SNAP)
        assertEquals(0.75f, clampY(0.75f, snapLock, fingerDown = true), 0.0001f) // allows downward drag
        assertEquals(0.40f, clampY(0.75f, snapLock, fingerDown = false), 0.0001f) // snaps on release

        val snapHoldLock = clampLock.copy(bandMode = BandMode.SNAP_HOLD)
        assertEquals(0.65f, clampY(0.65f, snapHoldLock, fingerDown = true), 0.0001f)
        assertEquals(0.40f, clampY(0.65f, snapHoldLock, fingerDown = false), 0.0001f)
    }

    @Test
    fun pointerScopeTrackerEnforcesTapThroughAndProtectsJoystickPointer() {
        val lock = HeadLevelLock(
            name = "Circle",
            headY = 0.42f,
            centerX = 0.55f,
            tolerance = 0.08f,
            tapThrough = true,
            bandMode = BandMode.CLAMP,
        )
        val tracker = PointerScopeTracker()

        // Pointer 1 starts inside circle -> tap-through snaps DOWN y to headY
        val downIn = tracker.onDown(pointerId = 1, nx = 0.56f, ny = 0.46f, lock = lock)
        assertEquals(0.42f, downIn.second, 0.0001f)
        assertTrue(tracker.isClamped(1))

        // Pointer 2 (joystick) starts outside circle -> completely untouched
        val downOut = tracker.onDown(pointerId = 2, nx = 0.12f, ny = 0.85f, lock = lock)
        assertEquals(0.12f, downOut.first, 0.0001f)
        assertEquals(0.85f, downOut.second, 0.0001f)
        assertFalse(tracker.isClamped(2))

        val moveOut = tracker.onMove(pointerId = 2, nx = 0.18f, ny = 0.72f, lock = lock)
        assertEquals(0.18f, moveOut.first, 0.0001f)
        assertEquals(0.72f, moveOut.second, 0.0001f)

        val moveIn = tracker.onMove(pointerId = 1, nx = 0.62f, ny = 0.90f, lock = lock)
        assertEquals(0.50f, moveIn.second, 0.0001f) // clamped to headY + tolerance
        assertEquals(0.62f, moveIn.first, 0.0001f) // Y_ONLY leaves X untouched
    }

    @Test
    fun snapBackScriptsAreMonotonicExactAndRespectNoUpContract() {
        val ret = SnapBack.buildReturnScript(fromY = 1400f, headY = 1000f, returnMs = 120, samples = 10, x = 540f)
        assertEquals(10, ret.size)
        val ys = ret.map { it.split(' ')[4].toInt() }
        val xs = ret.map { it.split(' ')[3].toInt() }
        assertTrue(xs.all { it == 540 })
        assertEquals(1000, ys.last())
        for (i in 1 until ys.size) {
            assertTrue("Return must decrease monotonically toward headY", ys[i] <= ys[i - 1])
        }

        val hold = SnapBack.buildHoldScript(x = 540f, headY = 1000f, holdMs = 320, holdRepeatMs = 32)
        assertEquals(10, hold.size)
        assertTrue(hold.none { it.contains(" UP ") })

        val tap = SnapBack.buildTapAtHead(x = 540f, headY = 1000f)
        assertEquals(listOf("input motionevent DOWN 540 1000", "input motionevent UP 540 1000"), tap)

        val rng = Random(42)
        repeat(20) {
            val d = SnapBack.humanizedHoldDelayMs(32, rng)
            assertTrue("delay out of [24..40]: $d", d in 24L..40L)
        }
    }

    @Test
    fun lockCircleMappingReDeriveAndFingerprintMismatchWork() {
        val circle = LockCircle(
            name = "Main",
            centerX = 0.5f,
            centerY = 0.42f,
            radius = 0.06f,
            deviceFingerprint = fingerprint(1080, 2400, 420),
        )
        val hl = toHeadLevelLock(circle, 1080, 2400)
        assertEquals(0.42f, hl.headY, 0.0001f)
        assertEquals(0.06f, hl.tolerance, 0.0001f)

        val derived = reDerive(circle, 1440, 3200, 560)
        assertEquals(0.5f, derived.centerX, 0.0001f)
        assertEquals(0.42f, derived.centerY, 0.0001f)
        assertEquals("1440x3200@560", derived.deviceFingerprint)

        assertFalse(hasFingerprintMismatch(circle, 1080, 2400, 420))
        assertTrue(hasFingerprintMismatch(circle, 1440, 3200, 560))
    }

    @Test
    fun scriptedHeadLevelClampKeepsAllMovesInsideBandAndCrashHandlerEmitsUp() = runBlocking {
        val backend = FakeShellBackend(fakeTier = ShellTier.SHIZUKU)
        val executor = HeadLevelExecutor(
            backendProvider = { backend },
            tierProvider = { ShellTier.SHIZUKU },
            hookBridge = unavailableHook,
            json = Json,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        val lock = HeadLevelLock(name = "Band", headY = 0.40f, tolerance = 0.05f, bandMode = BandMode.CLAMP, holdMs = 128)
        val seq = executor.buildScriptedSequence(lock, screenW = 1080, screenH = 2400, dragSamples = 8)
        val minY = (0.35f * 2400).roundToInt()
        val maxY = (0.45f * 2400).roundToInt()
        seq.filter { it.startsWith("input motionevent MOVE ") }.forEach { cmd ->
            val y = cmd.split(' ')[4].toInt()
            assertTrue("MOVE y=$y outside [$minY..$maxY]", y in minY..maxY)
        }
        assertTrue(seq.last().startsWith("input motionevent UP "))

        val crashBackend = FakeShellBackend(fakeTier = ShellTier.SHIZUKU)
        val handler = LockCrashHandler(
            backendProvider = { crashBackend },
            lastTargetProvider = { 540 to 1000 },
            delegate = null,
        )
        assertTrue(handler.emitEmergencyUp())
        assertTrue(crashBackend.executedCommands.contains("input motionevent UP 540 1000"))
    }

    @Test
    fun complianceTextContainsKeyRequiredPhrasesVerbatim() {
        assertTrue(INPUT_SHAPER_COMPLIANCE_TEXT.startsWith("This tool shapes Android input events only."))
        assertTrue(INPUT_SHAPER_COMPLIANCE_TEXT.contains("Live clamping of your finger and tap-through require HOOK tier (root + LSPosed)."))
        assertTrue(INPUT_SHAPER_COMPLIANCE_TEXT.contains("Any feature that reads game state or screen to auto-aim is cheating and is not included."))
    }

    @Test
    fun androidCompatHelpersRespectFakeSdkInts() {
        // ShizukuBootstrap plans
        val rootPlan = ShizukuBootstrap.bootstrapPlan(Capabilities(apiLevel = 34, hasRoot = true))
        assertTrue(rootPlan.any { it is BootstrapStep.RootGrant })
        assertTrue(rootPlan.any { it is BootstrapStep.WirelessPairing })

        val oldPlan = ShizukuBootstrap.bootstrapPlan(Capabilities(apiLevel = 27, hasRoot = false))
        assertTrue(oldPlan.any { it is BootstrapStep.PcCommand })
        assertTrue(oldPlan.any { it is BootstrapStep.ExportOnly })

        // ForegroundServiceCompat
        assertNull(ForegroundServiceCompat.foregroundServiceTypeFor(24))
        assertNull(ForegroundServiceCompat.foregroundServiceTypeFor(28))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, ForegroundServiceCompat.foregroundServiceTypeFor(29))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, ForegroundServiceCompat.foregroundServiceTypeFor(33))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, ForegroundServiceCompat.foregroundServiceTypeFor(34))

        // NotificationCompat
        assertFalse(NotificationCompat.requiresChannel(25))
        assertTrue(NotificationCompat.requiresChannel(26))
        assertFalse(NotificationCompat.requiresRuntimePermission(32))
        assertTrue(NotificationCompat.requiresRuntimePermission(33))

        // OverlayCompat
        @Suppress("DEPRECATION")
        assertEquals(WindowManager.LayoutParams.TYPE_PHONE, OverlayCompat.overlayType(25))
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, OverlayCompat.overlayType(26))
        assertNotNull(OverlayCompat.oemHintFor("Xiaomi"))
        assertNotNull(OverlayCompat.oemHintFor("Samsung"))
        assertNull(OverlayCompat.oemHintFor("Google"))

        // AccessibilityCompat & EdgeToEdgeCompat
        assertNull(AccessibilityCompat.restrictedSettingsHint(32))
        assertNotNull(AccessibilityCompat.restrictedSettingsHint(33))
        assertFalse(EdgeToEdgeCompat.usesWindowInsets(29))
        assertTrue(EdgeToEdgeCompat.usesWindowInsets(30))

        // InputCompat
        assertFalse(InputCompat.supportsMotionEvent(27))
        assertTrue(InputCompat.supportsMotionEvent(28))
        assertTrue(InputCompat.commandFor(GestureSubcommand.MOTION_EVENT, "DOWN 1 2", 27).startsWith("input swipe "))
        assertTrue(InputCompat.commandFor(GestureSubcommand.MOTION_EVENT, "DOWN 1 2", 28).startsWith("input motionevent "))

        // SettingsKeyCompat
        val base = KeyDescriptor(
            id = "settings.system.pointer_speed",
            namespace = "settings.system",
            key = "pointer_speed",
            valueType = ValueType.INT,
            currentValue = "0",
            defaultValue = "0",
            safeRange = -7f..7f,
            tier = KeyTier.REAL,
            description = "",
            gameEffect = "",
            writable = true,
            unsupportedReason = null,
        )
        assertEquals(KeyAvailability.PRESENT, SettingsKeyCompat.probeKey(base))
        assertEquals(KeyAvailability.NOT_PRESENT, SettingsKeyCompat.probeKey(base.copy(currentValue = null), "not found"))
        assertEquals(KeyAvailability.READ_DENIED, SettingsKeyCompat.probeKey(base.copy(currentValue = null), "SecurityException"))
        assertEquals(KeyAvailability.WRITE_DENIED, SettingsKeyCompat.probeKey(base.copy(writable = false), "permission denied"))
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun allRoutesIncludingWizardsHaveSafeUniqueSerialNameHashes() {
        val routes = listOf(
            TunerRoute.Bootstrap.serializer(),
            TunerRoute.Tuner.serializer(),
            TunerRoute.Explorer.serializer(),
            TunerRoute.Curve.serializer(),
            TunerRoute.Shaper.serializer(),
            TunerRoute.Locks.serializer(),
            TunerRoute.CircleWizard.serializer(),
            TunerRoute.Wizard.serializer(),
            TunerRoute.Shell.serializer(),
            TunerRoute.Telemetry.serializer(),
            TunerRoute.Profiles.serializer(),
            TunerRoute.AuditLog.serializer(),
            TunerRoute.Settings.serializer(),
        )
        val hashes = routes.map { it.descriptor.serialName.hashCode() }
        assertEquals(hashes.size, hashes.toSet().size)
        routes.forEach { ser ->
            val h = ser.descriptor.serialName.hashCode()
            assertTrue("Unsafe hash for ${ser.descriptor.serialName}: $h", h in 1..0x00FFFFFF)
        }
    }
}
