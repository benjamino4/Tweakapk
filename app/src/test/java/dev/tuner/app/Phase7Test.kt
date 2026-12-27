package dev.tuner.app

import dev.tuner.app.core.curve.BaselineCalibration
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.curve.CurvePlayer
import dev.tuner.app.core.curve.CurvePreset
import dev.tuner.app.core.curve.CurveSolver
import dev.tuner.app.core.curve.MotionEventType
import dev.tuner.app.core.curve.toMotionScript
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7Test {

    @Test
    fun curveModelPresetsEvaluateAndDerivativeWork() {
        val linear = CurveModel.fromPreset(CurvePreset.LINEAR)
        assertEquals(0f, linear.evaluate(0f), 0.01f)
        assertEquals(0.5f, linear.evaluate(0.5f), 0.03f)
        assertEquals(1f, linear.evaluate(1f), 0.01f)
        assertEquals(1f, linear.derivative(0.5f), 0.12f)
        assertTrue(linear.toSampleCount() in 16..80)

        val easeIn = CurveModel.fromPreset(CurvePreset.EASE_IN)
        val easeOut = CurveModel.fromPreset(CurvePreset.EASE_OUT)
        assertTrue("Ease-in should sit below ease-out mid-curve", easeIn.evaluate(0.35f) < easeOut.evaluate(0.35f))

        val sCurve = CurveModel.fromPreset(CurvePreset.S_CURVE)
        assertTrue("S-curve derivative peaks mid-range", sCurve.derivative(0.5f) > sCurve.derivative(0.05f))

        // Add and remove point
        val withPt = linear.addPoint(0.5f, 0.7f)
        assertEquals(3, withPt.points.size)
        assertEquals(CurvePreset.CUSTOM, withPt.preset)
        val removed = withPt.removePoint(1)
        assertEquals(2, removed.points.size)
    }

    @Test
    fun curveSolverFindsHighFidelityForLinearAndRecommendsHookForJump() {
        val linear = CurveModel.fromPreset(CurvePreset.LINEAR)
        val baseline = BaselineCalibration(pointerSpeed = 0, touchSlop = 8, density = 420)
        val linearRes = CurveSolver.solve(target = linear, baseline = baseline)
        assertTrue("Expected high fidelity for linear curve, got ${linearRes.fidelityScore}", linearRes.fidelityScore >= 70)
        assertFalse(linearRes.approximateMatch)
        assertEquals(3, linearRes.deltas.size)

        // Sharp non-empirical step/jump curve should trigger approximate-match notice
        val step = CurveModel(
            preset = CurvePreset.CUSTOM,
            points = listOf(
                dev.tuner.app.core.curve.CurvePoint(0f, 0f, 0f, 0f, 0.05f, 0f),
                dev.tuner.app.core.curve.CurvePoint(0.45f, 0.0f, 0.4f, 0f, 0.46f, 0.99f),
                dev.tuner.app.core.curve.CurvePoint(0.50f, 1.0f, 0.49f, 0.99f, 0.55f, 1.0f),
                dev.tuner.app.core.curve.CurvePoint(0.75f, 0.1f, 0.7f, 0.1f, 0.8f, 0.9f),
                dev.tuner.app.core.curve.CurvePoint(1f, 1f, 0.95f, 1f, 1f, 1f),
            ),
            tension = 0.5f,
            gamma = 1f,
        )
        val stepRes = CurveSolver.solve(target = step, baseline = baseline)
        assertTrue("Expected low fidelity for discontinuous curve, got ${stepRes.fidelityScore}", stepRes.fidelityScore < 70)
        assertTrue(stepRes.approximateMatch)
        assertNotNull(stepRes.recommendation)
        assertTrue(stepRes.recommendation!!.contains("non-root", ignoreCase = true) || stepRes.recommendation!!.contains("scripted", ignoreCase = true))
    }

    @Test
    fun curvePlayerBuildsOrderedCommandsAndPlaysViaShell() = runTest {
        val fake = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            available = true,
            defaultHandler = {
                ShellResult(stdout = "", stderr = "", exitCode = 0, durationMs = 1L)
            },
        )
        var started = false
        val player = CurvePlayer(
            backendProvider = { fake },
            tierProvider = { ShellTier.SHIZUKU },
            onPlayStarted = { _, _ -> started = true },
        )
        val curve = CurveModel.fromPreset(CurvePreset.S_CURVE)
        val cfg = CurvePlayConfig(sampleCount = 10, totalDurationMs = 120L, startX = 100f, startY = 500f, endX = 600f, endY = 500f)
        val cmds = player.buildCommands(curve, cfg)
        assertEquals(12, cmds.size) // 1 DOWN + 10 MOVE + 1 UP
        assertEquals(MotionEventType.DOWN, cmds.first().type)
        assertEquals(MotionEventType.UP, cmds.last().type)
        assertTrue(cmds.first().toShellCommand().startsWith("input motionevent DOWN"))
        assertTrue(cmds.last().toShellCommand().startsWith("input motionevent UP"))

        val res = player.play(curve, cfg)
        assertTrue(res.isSuccess)
        assertTrue(started)
        assertEquals(12, fake.executedCommands.size)
        assertEquals(12, player.recordedPath.value.size)
    }

    @Test
    fun curvePlayerBlocksInExportMode() = runTest {
        val fake = FakeShellBackend(fakeTier = ShellTier.EXPORT, available = true)
        val player = CurvePlayer(
            backendProvider = { fake },
            tierProvider = { ShellTier.EXPORT },
        )
        val res = player.play(
            CurveModel.fromPreset(CurvePreset.LINEAR),
            CurvePlayConfig(sampleCount = 8, totalDurationMs = 100L),
        )
        assertTrue(res.isFailure)
    }

    @Test
    fun xyDragGainAppliesIndependentlyBeforeEasingAndPersistsToProfile() {
        val fake = FakeShellBackend(fakeTier = ShellTier.SHIZUKU, available = true)
        val player = CurvePlayer(backendProvider = { fake }, tierProvider = { ShellTier.SHIZUKU })
        val cfg = CurvePlayConfig(
            sampleCount = 8,
            totalDurationMs = 120L,
            startX = 100f,
            startY = 500f,
            endX = 300f, // base dx = +200
            endY = 300f, // base dy = -200
            xGain = 0.80f, // scaled dx = +160 -> finalX = 260
            yGain = 1.20f, // scaled dy = -240 -> finalY = 260
        )
        val cmds = player.buildCommands(CurveModel.fromPreset(CurvePreset.LINEAR), cfg)
        assertEquals(260f, cmds.last().x, 0.5f)
        assertEquals(260f, cmds.last().y, 0.5f)

        val shaper = dev.tuner.app.core.curve.ShaperParams(
            swipeXGain = 1.25f,
            swipeYGain = 1.00f,
            dragXGain = 1.00f,
            dragYGain = 1.35f,
            swipeLimit = 1.0f,
            dragLimit = 1.0f,
        )
        assertEquals(0.80f, shaper.yxRatioFor(dev.tuner.app.core.curve.GestureClass.SWIPE), 0.01f)
        assertEquals(1.35f, shaper.yxRatioFor(dev.tuner.app.core.curve.GestureClass.DRAG), 0.01f)

        val swipeScript = shaper.toMotionScript(
            cls = dev.tuner.app.core.curve.GestureClass.SWIPE,
            start = 100f to 500f,
            end = 300f to 300f,
        )
        val dragScript = shaper.toMotionScript(
            cls = dev.tuner.app.core.curve.GestureClass.DRAG,
            start = 100f to 500f,
            end = 300f to 300f,
        )
        assertEquals("input motionevent UP 350 300", swipeScript.last())
        assertEquals("input motionevent UP 300 230", dragScript.last())

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val repo = dev.tuner.app.core.profile.ProfileRepository(json = json)
        val gains = dev.tuner.app.core.profile.AxisGainProfile(1.25f, 1.00f, 1.00f, 1.35f)
        repo.saveAxisGains(gains)
        val exported = repo.exportJson()
        val repo2 = dev.tuner.app.core.profile.ProfileRepository(json = json)
        assertTrue(repo2.importJson(exported).isSuccess)
        assertEquals(gains, repo2.loadLatestAxisGains())
    }
}
