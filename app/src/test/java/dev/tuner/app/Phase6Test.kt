package dev.tuner.app

import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.core.telemetry.ImpactTimeline
import dev.tuner.app.core.telemetry.RingBuffer
import dev.tuner.app.core.telemetry.Sample
import dev.tuner.app.core.telemetry.TelemetryParsers
import dev.tuner.app.core.telemetry.VelocityEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6Test {

    @Test
    fun ringBufferEvictsOldestAndSlicesWindow() {
        val buf = RingBuffer<Sample.CpuSample>(capacity = 3)
        buf.add(Sample.CpuSample(10f, ts = 1000L))
        buf.add(Sample.CpuSample(20f, ts = 2000L))
        buf.add(Sample.CpuSample(30f, ts = 3000L))
        buf.add(Sample.CpuSample(40f, ts = 4000L))

        assertEquals(3, buf.size)
        assertEquals(40f, buf.latest?.pct)
        assertEquals(listOf(20f, 30f, 40f), buf.snapshot().map { it.pct })
        assertEquals(listOf(20f, 30f), buf.window(1500L, 3500L).map { it.pct })

        val sampled = buf.downsample(
            source = (0L until 100L).map { Sample.CpuSample(it.toFloat(), ts = it) },
            maxPoints = 10,
        )
        assertEquals(10, sampled.size)
        assertEquals(0f, sampled.first().pct)
        assertEquals(99f, sampled.last().pct)
    }

    @Test
    fun parseGetEventAndVelocityEstimator() {
        val xLine = "[ 1700000001.100000] /dev/input/event3: EV_ABS ABS_MT_POSITION_X 000001f4"
        val parsed = TelemetryParsers.parseGetEventLine(xLine, fallbackTsMs = 5000L)
        assertNotNull(parsed)
        assertEquals("ABS_MT_POSITION_X", parsed?.code)
        assertEquals(500L, parsed?.value)
        assertEquals(1700000001100L, parsed?.tsMs)

        val synLine = "[    12.345] /dev/input/event3: EV_SYN SYN_REPORT 00000000"
        val synParsed = TelemetryParsers.parseGetEventLine(synLine, fallbackTsMs = 9999L)
        assertNotNull(synParsed)
        assertEquals("SYN_REPORT", synParsed?.code)
        assertEquals(9999L, synParsed?.tsMs)

        assertNull(TelemetryParsers.parseGetEventLine("random noise"))

        // VelocityEstimator linear motion: +1000 px/s in X, 0 in Y
        val est = VelocityEstimator(windowMs = 200L)
        est.add(Sample.TouchSample(0f, 0f, 1f, 1f, ts = 0L))
        est.add(Sample.TouchSample(50f, 0f, 1f, 1f, ts = 50L))
        val v = est.add(Sample.TouchSample(100f, 0f, 1f, 1f, ts = 100L))
        assertEquals(1000f, v.vx, 1f)
        assertEquals(0f, v.vy, 1f)
        assertEquals(1000f, v.speed, 1f)
    }

    @Test
    fun parseGfxInfoFrameStatsAndSurfaceFlingerFallback() {
        val gfxOutput = """
            Applications Graphics Acceleration Info:
            ---PROFILEDATA---
            Flags,IntendedVsync,Vsync,OldestInputEvent,NewestInputEvent,HandleInputStart,AnimationStart,PerformTraversalsStart,DrawStart,SyncQueued,SyncStart,IssueDrawCommandsStart,SwapBuffers,FrameCompleted
            0,1000000000,1000000000,0,0,0,0,0,0,0,0,0,0,1010000000
            0,1016000000,1016000000,0,0,0,0,0,0,0,0,0,0,1026000000
            ---PROFILEDATA---
        """.trimIndent()
        val frame = TelemetryParsers.parseGfxInfoFrameStats(gfxOutput, tsMs = 42L)
        assertNotNull(frame)
        assertEquals(10f, frame!!.frameMs, 0.1f)
        assertEquals(100f, frame.fps, 1f)
        assertFalse(frame.jank)
        assertEquals(42L, frame.ts)

        val sfOutput = """
            16666666
            0 1000000000 1000000000
            0 1016666666 1016666666
            0 1033333332 1033333332
        """.trimIndent()
        val sfFrame = TelemetryParsers.parseSurfaceFlingerLatency(sfOutput, tsMs = 77L)
        assertNotNull(sfFrame)
        assertEquals(60f, sfFrame!!.fps, 1f)
        assertFalse(sfFrame.jank)
        assertEquals(77L, sfFrame.ts)
    }

    @Test
    fun parseProcStatThermalBatteryRefreshAndInputLatency() {
        val s1 = TelemetryParsers.parseProcStatLine("cpu  100 0 100 200 0 0 0 0")
        val s2 = TelemetryParsers.parseProcStatLine("cpu  150 0 150 200 0 0 0 0")
        assertNotNull(s1)
        assertNotNull(s2)
        val pct = TelemetryParsers.computeCpuPercent(s1!!, s2!!)
        assertNotNull(pct)
        assertEquals(100f, pct!!, 0.1f)

        val thermalOut = """
            Current temperatures from HAL:
            Temperature{mValue=38.5, mType=0, mName=CPU0, mStatus=0}
            Temperature{mValue=44.2, mType=0, mName=CPU1, mStatus=0}
        """.trimIndent()
        assertEquals(44.2f, TelemetryParsers.parseThermalTempC(thermalOut)!!, 0.01f)

        val batteryOut = """
            Current Battery Service state:
              level: 82
              voltage: 4180
              temperature: 335
        """.trimIndent()
        val bat = TelemetryParsers.parseBattery(batteryOut)
        assertNotNull(bat)
        assertEquals(82f, bat!!.levelPct, 0.01f)
        assertEquals(33.5f, bat.tempC, 0.01f)
        assertEquals(4180, bat.voltageMv)

        assertEquals(120f, TelemetryParsers.parseRefreshRateHz("DisplayMode{fps=120.00001}")!!, 0.1f)
        assertEquals(90f, TelemetryParsers.parseRefreshRateHz("active mode 90 Hz")!!, 0.1f)

        val inputOut = "MotionEvent(eventTime=50000000000)"
        assertEquals(12f, TelemetryParsers.parseInputLatencyHintMs(inputOut, nowUptimeMs = 50012L)!!, 0.1f)
        assertNull(TelemetryParsers.parseInputLatencyHintMs("eventTime=10000000000", nowUptimeMs = 50000L))
    }

    @Test
    fun impactTimelineRecordsFiltersAndEnforcesCapacity() {
        val timeline = ImpactTimeline(capacity = 3)
        timeline.record("settings.system.pointer_speed", "0", "4", ImpactSource.TWEAK, ts = 100L)
        timeline.record("settings.secure.touch_slop", "8", "4", ImpactSource.TWEAK, ts = 200L)
        timeline.record("profile.arena", null, "ARENA", ImpactSource.PROFILE, ts = 300L)
        timeline.record("cmd.shell", null, "wm density", ImpactSource.SHELL, ts = 400L)

        assertEquals(3, timeline.events.value.size)
        assertEquals(200L, timeline.events.value.first().ts)
        assertEquals(listOf(200L, 300L), timeline.eventsInWindow(150L, 350L).map { it.ts })
        assertTrue(timeline.events.value.last().source == ImpactSource.SHELL)

        timeline.clear()
        assertTrue(timeline.events.value.isEmpty())
    }

    @Test
    fun routeIdsStayOutsideAndroidResourceRange() {
        val routes = listOf(
            dev.tuner.app.navigation.TunerRoute.Bootstrap.serializer(),
            dev.tuner.app.navigation.TunerRoute.Tuner.serializer(),
            dev.tuner.app.navigation.TunerRoute.Explorer.serializer(),
            dev.tuner.app.navigation.TunerRoute.Curve.serializer(),
            dev.tuner.app.navigation.TunerRoute.Shell.serializer(),
            dev.tuner.app.navigation.TunerRoute.Telemetry.serializer(),
            dev.tuner.app.navigation.TunerRoute.Profiles.serializer(),
            dev.tuner.app.navigation.TunerRoute.AuditLog.serializer(),
        )
        val ids = routes.map { it.descriptor.serialName.hashCode() }
        ids.forEach { id ->
            assertTrue("Route id $id must be in 1..0x00FFFFFF", id in 1..0x00FFFFFF)
        }
        assertEquals(routes.size, ids.toSet().size)
    }
}
