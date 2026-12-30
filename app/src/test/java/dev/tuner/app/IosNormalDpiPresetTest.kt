package dev.tuner.app

import dev.tuner.app.core.curve.CurvePlayer
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.IosNormalDpiPreset
import dev.tuner.app.core.curve.MotionEventType
import dev.tuner.app.core.curve.VelocityProfile
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IosNormalDpiPresetTest {

    @Test
    fun iosNormalDpiDragMatchesExactSpecAndGenerates40MoveEvents() {
        val preset = IosNormalDpiPreset.IOS_NORMAL_DPI_DRAG
        val state = preset.buildTuneState()
        val physics = preset.buildDragPhysics()

        assertEquals("iOS Normal DPI Drag", preset.displayName)
        assertEquals(GestureClass.DRAG, preset.targetGesture)
        assertEquals(1.60f, state.xGain, 0.001f)
        assertEquals(2.20f, state.yGain, 0.001f)
        assertEquals(1.375f, state.yxRatio, 0.01f)
        assertEquals(0.80f, state.smoothness, 0.001f)
        assertEquals(1.0f, state.phases.start, 0.001f)
        assertEquals(1.15f, state.phases.mid, 0.001f)
        assertEquals(0.9f, state.phases.end, 0.001f)
        assertEquals(0.02f, state.deadzone.endInclusive, 0.001f)
        assertEquals(3.0f, state.limit, 0.001f)

        assertEquals(40, physics.samples)
        assertEquals(VelocityProfile.BACK_LOADED, physics.velocityProfile)
        assertTrue(physics.endTaper > 0f)
        assertEquals(20f, physics.brakeZonePx, 0.001f)
        assertTrue(physics.overshootGuard)
        assertTrue(physics.formatPlainSummary().contains("Brake 20px"))

        val fake = FakeShellBackend(fakeTier = ShellTier.SHIZUKU, available = true)
        val player = CurvePlayer(backendProvider = { fake }, tierProvider = { ShellTier.SHIZUKU })
        val script = player.buildScript(state, start = 360f to 1100f, end = 460f to 740f, physics = physics)
        assertEquals(42, script.size)
        assertEquals(MotionEventType.DOWN, script.first().type)
        assertEquals(MotionEventType.UP, script.last().type)
        assertTrue(fake.executedCommands.none { it.contains("wm density") })
    }

    @Test
    fun iosFlickMatchesExactSpecAndGenerates24MoveEvents() {
        val preset = IosNormalDpiPreset.IOS_FLICK
        val state = preset.buildTuneState()
        val physics = preset.buildDragPhysics()

        assertEquals("iOS Flick", preset.displayName)
        assertEquals(GestureClass.SWIPE, preset.targetGesture)
        assertEquals(2.20f, state.xGain, 0.001f)
        assertEquals(1.80f, state.yGain, 0.001f)
        assertEquals(0.45f, state.smoothness, 0.001f)
        assertEquals(0.01f, state.deadzone.endInclusive, 0.001f)
        assertEquals(4.0f, state.limit, 0.001f)

        assertEquals(24, physics.samples)
        assertEquals(VelocityProfile.FRONT_LOADED, physics.velocityProfile)
        assertTrue(physics.endTaper > 0f)
        assertTrue(physics.overshootGuard)

        val fake = FakeShellBackend(fakeTier = ShellTier.SHIZUKU, available = true)
        val player = CurvePlayer(backendProvider = { fake }, tierProvider = { ShellTier.SHIZUKU })
        val script = player.buildScript(state, start = 360f to 1000f, end = 620f to 820f, physics = physics)
        assertEquals(26, script.size)
        assertEquals(MotionEventType.DOWN, script.first().type)
        assertEquals(MotionEventType.UP, script.last().type)
    }

    @Test
    fun frontLoadedAcceleratesEarlierThanBackLoaded() {
        val front = IosNormalDpiPreset.IOS_FLICK.buildDragPhysics()
        val back = IosNormalDpiPreset.IOS_NORMAL_DPI_DRAG.buildDragPhysics()

        // At t=0.35 front-loaded should have traveled significantly farther than back-loaded
        assertTrue(front.shapeProgress(0.35f) > back.shapeProgress(0.35f))
        assertEquals(0f, front.shapeProgress(0f), 0.001f)
        assertEquals(1f, front.shapeProgress(1f), 0.001f)
        assertEquals(0f, back.shapeProgress(0f), 0.001f)
        assertEquals(1f, back.shapeProgress(1f), 0.001f)
    }
}
