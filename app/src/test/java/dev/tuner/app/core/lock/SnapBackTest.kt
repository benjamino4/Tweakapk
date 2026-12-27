package dev.tuner.app.core.lock

import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapBackTest {

    @Test
    fun return_endsExactlyAtHead() {
        val s = SnapBack.buildReturnScript(1000f, 400f, 120, 10, 500f)
        val last = s.last()
        assertTrue(last.endsWith(" 400"))
    }

    @Test
    fun return_isMonotonic() {
        val s = SnapBack.buildReturnScript(1000f, 400f, 120, 8, 500f)
        val ys = s.map { it.substringAfterLast(" ").toFloat() }
        for (i in 1 until ys.size) {
            assertTrue(ys[i] <= ys[i - 1])
        }
    }

    @Test
    fun hold_noUpEmitted() {
        val s = SnapBack.buildHoldScript(500f, 400f, 600, 32)
        assertTrue(s.isNotEmpty())
        assertTrue(s.none { it.contains("UP") })
        assertEquals(18, s.size) // 600/32 = 18
    }

    @Test
    fun tap_isDownThenUp() {
        val s = SnapBack.buildTapAtHead(500f, 400f)
        assertEquals(2, s.size)
        assertTrue(s[0].contains("DOWN"))
        assertTrue(s[1].contains("UP"))
    }

    @Test
    fun clampY_withinBand_free() {
        val lock = HeadLevelLock("1", "t", headY = 0.5f, tolerance = 0.1f)
        assertEquals(0.52f, HeadLevelMath.clampY(0.52f, lock), 0.0001f)
    }

    @Test
    fun clampY_aboveBand_clamped() {
        val lock = HeadLevelLock("1", "t", headY = 0.5f, tolerance = 0.1f)
        assertEquals(0.6f, HeadLevelMath.clampY(0.9f, lock), 0.0001f)
    }

    @Test
    fun clampY_belowBand_clamped() {
        val lock = HeadLevelLock("1", "t", headY = 0.5f, tolerance = 0.1f)
        assertEquals(0.4f, HeadLevelMath.clampY(0.1f, lock), 0.0001f)
    }

    @Test
    fun snapMode_allowsDownWhileFingerDown() {
        val lock = HeadLevelLock(
            id = "1",
            name = "t",
            headY = 0.5f,
            tolerance = 0.1f,
            bandMode = BandMode.SNAP,
        )
        assertEquals(0.9f, HeadLevelMath.clampY(0.9f, lock), 0.0001f)
    }

    @Test
    fun circleInsideCheck() {
        assertTrue(HeadLevelMath.isInsideCircle(0.5f, 0.5f, 0.5f, 0.5f, 0.1f))
        assertFalse(HeadLevelMath.isInsideCircle(0.9f, 0.9f, 0.5f, 0.5f, 0.1f))
    }

    @Test
    fun circleFingerprintMismatch() {
        val c = LockCircle(
            id = "1",
            centerX = 0.5f,
            centerY = 0.5f,
            radius = 0.1f,
            axisLock = AxisLockMode.Y_ONLY,
            bandMode = BandMode.CLAMP,
            returnMs = 120,
            holdMs = 600,
            visibleInGame = true,
            boundProfileId = null,
            deviceFingerprint = "1080x2400@2.75",
        )
        val re = LockCircleMath.reDerive(c, 1440, 3200, 3.5f)
        assertNotEquals(c.deviceFingerprint, re.deviceFingerprint)
        assertEquals("1440x3200@3.50", re.deviceFingerprint)
        assertEquals(720f to 1600f, LockCircleMath.centerPx(re, 1440, 3200))
        assertEquals(144f, LockCircleMath.radiusPx(re, 1440, 3200), 0.001f)
    }

    @Test
    fun executor_buildAndRunReturn_alwaysEmitsUp() = runBlocking {
        val backend = FakeShellBackend(fakeTier = ShellTier.SHIZUKU)
        val router = ShellRouter(
            shizukuBackend = backend,
            exportBackend = FakeShellBackend(fakeTier = ShellTier.EXPORT, available = true),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        router.reprobe()
        val executor = LockExecutor(router)
        val lock = HeadLevelLock(
            id = "1",
            name = "snap-test",
            headY = 0.4f,
            tolerance = 0.1f,
            bandMode = BandMode.SNAP,
            returnMs = 120,
            returnSamples = 5,
        )
        executor.buildAndRunReturn(lock, fromY = 0.7f, x = 0.5f, screenW = 1080, screenH = 2400)
        assertEquals(6, backend.executedCommands.size)
        assertEquals("input motionevent MOVE 540 960", backend.executedCommands[4])
        assertEquals("input motionevent UP 0 0", backend.executedCommands.last())
    }
}
