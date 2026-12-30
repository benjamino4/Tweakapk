package dev.tuner.app

import dev.tuner.app.core.curve.DragPhysics
import dev.tuner.app.core.curve.IosSensiScaleMapper
import dev.tuner.app.core.profile.GameProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V6PresetsAndScaleTest {

    @Test
    fun iosSensiScaleMapperProducesMonotonicSafeValues() {
        val low = IosSensiScaleMapper.map(0)
        val mid75 = IosSensiScaleMapper.map(75)
        val high = IosSensiScaleMapper.map(100)

        assertTrue(low.xGain < mid75.xGain && mid75.xGain < high.xGain)
        assertTrue(low.yGain < mid75.yGain && mid75.yGain < high.yGain)
        assertTrue(low.samples in 6..60)
        assertTrue(mid75.samples in 6..60)
        assertTrue(high.samples in 6..60)
        assertEquals(1.80f, mid75.xGain, 0.01f)
        assertEquals(2.40f, mid75.yGain, 0.01f)
        assertTrue(mid75.formatRawEquivalent().contains("DPI default"))
    }

    @Test
    fun builtInPresetsIncludeAllEightRequestedAndKeepDefaultDpiForIosPresets() {
        val presets = GameProfileStore.builtInPresets()
        val names = presets.map { it.name }.toSet()
        val expected = setOf(
            "Balanced",
            "iOS Normal DPI Drag",
            "iOS Flick",
            "AR Spray",
            "Sniper Scope",
            "Close Flick",
            "Rush",
            "Recoil Heavy",
        )
        assertTrue("Missing presets: ${expected - names}", names.containsAll(expected))
        assertEquals(8, presets.size)

        val byName = presets.associateBy { it.name }
        assertTrue(byName.getValue("Balanced").keepDeviceDefaultDpi)
        assertTrue(byName.getValue("iOS Normal DPI Drag").keepDeviceDefaultDpi)
        assertTrue(byName.getValue("iOS Flick").keepDeviceDefaultDpi)
    }

    @Test
    fun dragPhysicsClampsToV6ExtendedRange() {
        val min = DragPhysics(distancePx = 1f, durationMs = 10L).clamped()
        val max = DragPhysics(distancePx = 5000f, durationMs = 5000L).clamped()

        assertEquals(10f, min.distancePx, 0.001f)
        assertEquals(50L, min.durationMs)
        assertEquals(2000f, max.distancePx, 0.001f)
        assertEquals(2000L, max.durationMs)
    }
}
