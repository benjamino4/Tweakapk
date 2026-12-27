package dev.tuner.app

import dev.tuner.app.core.boost.AccessibilityTuner
import dev.tuner.app.core.boost.BoostOrchestrator
import dev.tuner.app.core.boost.DebloatCatalog
import dev.tuner.app.core.boost.FreeFireDetector
import dev.tuner.app.core.boost.InMemoryPowerToggleStore
import dev.tuner.app.core.boost.PowerToggle
import dev.tuner.app.core.boost.PowerToggleExecutor
import dev.tuner.app.core.boost.ToggleResult
import dev.tuner.app.core.curve.GestureClass
import dev.tuner.app.core.curve.ShaperParams
import dev.tuner.app.core.curve.toMotionScript
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.shell.ExportBackend
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoostModularTest {

    private fun routerFor(backend: FakeShellBackend): ShellRouter {
        val router = ShellRouter(
            shizukuBackend = backend,
            exportBackend = ExportBackend(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        runBlocking { router.reprobe() }
        return router
    }

    @Test
    fun debloatCatalogHasExact18SafeTecnoAndZeroProtectedOverlap() {
        assertEquals(18, DebloatCatalog.SAFE_TECNO.size)
        val never = DebloatCatalog.NEVER_TOUCH
        assertTrue(DebloatCatalog.SAFE_TECNO.none { it.packageName in never })
        assertTrue(DebloatCatalog.HEAVY_FREEZE.none { it.packageName in never })
        assertTrue(DebloatCatalog.ALL_FREEZABLE.none { it.packageName in never })
        assertTrue(DebloatCatalog.SAFE_TECNO.all { it.ramHint.isNotBlank() && it.ffEffect.isNotBlank() })
        val gms = DebloatCatalog.HEAVY_FREEZE.first { it.packageName == DebloatCatalog.GMS_PACKAGE }
        assertTrue(gms.requiresConfirm)
        assertTrue(!gms.warning.isNullOrBlank())
    }

    @Test
    fun freeFireDetectorCachesInstalledPackage() = runBlocking {
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                if (cmd == FreeFireDetector.DETECT_COMMAND) {
                    ShellResult("package:com.dts.freefiremax\n", "", 0, 1L)
                } else {
                    ShellResult("", "", 0, 1L)
                }
            },
        )
        val detector = FreeFireDetector()
        val found = detector.detect(routerFor(backend))
        assertEquals("com.dts.freefiremax", found)
        assertEquals("com.dts.freefiremax", detector.detectedPackage.value)
    }

    @Test
    fun powerToggleExecutorReadsRunsVerifiesAndPersists() = runBlocking {
        var whitelisted = false
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                when {
                    cmd == "cmd deviceidle whitelist" ->
                        ShellResult(if (whitelisted) "user,com.dts.freefireth,10234\n" else "", "", 0, 1L)
                    cmd == "cmd deviceidle whitelist +com.dts.freefireth" -> {
                        whitelisted = true
                        ShellResult("Added: com.dts.freefireth\n", "", 0, 1L)
                    }
                    cmd == "cmd deviceidle whitelist -com.dts.freefireth" -> {
                        whitelisted = false
                        ShellResult("Removed: com.dts.freefireth\n", "", 0, 1L)
                    }
                    else -> ShellResult("", "", 0, 1L)
                }
            },
        )
        val store = InMemoryPowerToggleStore()
        val executor = PowerToggleExecutor(routerFor(backend), store)
        val toggle = PowerToggle(
            id = "ignore_doze",
            label = "Ignore Doze",
            description = "Whitelist Free Fire",
            checkCommand = "cmd deviceidle whitelist",
            enableCommand = "cmd deviceidle whitelist +com.dts.freefireth",
            disableCommand = "cmd deviceidle whitelist -com.dts.freefireth",
            parseState = { if (it.contains("freefireth")) "whitelisted" else "standard" },
            isEnabledFromReadback = { it.contains("freefireth") },
        )

        val ok = executor.apply(toggle, true)
        assertTrue(ok is ToggleResult.Ok)
        assertEquals("OK (standard→whitelisted)", ok.toString())
        assertEquals(true, store.readAll()["ignore_doze"])
        assertEquals(true, executor.states.value["ignore_doze"])
    }

    @Test
    fun boostOrchestratorRunsExact7BoostStepsAndFullRestore() = runBlocking {
        val executed = mutableListOf<String>()
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                executed += cmd
                ShellResult("", "", 0, 1L)
            },
        )
        val router = routerFor(backend)
        val repo = RegistryRepository(
            backendProvider = { router.activeBackend },
            tierProvider = { router.currentTier.value },
            explainersProvider = { emptyMap() },
            json = Json { ignoreUnknownKeys = true },
        )
        val orch = BoostOrchestrator(router, repo)

        executed.clear()
        val boostLogs = orch.runGameBoost("com.dts.freefireth")
        assertEquals(7, boostLogs.size)
        assertTrue(boostLogs.all { it.ok })
        assertEquals(
            listOf(
                "am kill-all",
                "cmd battery saver false",
                "cmd power set-fixed-performance-mode-enabled true",
                "am set-standby-bucket com.dts.freefireth active",
                "cmd deviceidle whitelist +com.dts.freefireth",
                "cmd appops set com.dts.freefireth RUN_ANY_IN_BACKGROUND allow",
                "settings put global touch_exploration_enabled 0",
            ),
            executed,
        )

        executed.clear()
        val restoreLogs = orch.restoreAll("com.dts.freefireth", listOf("com.transsnet.store", "com.android.systemui"))
        assertTrue(restoreLogs.all { it.ok })
        assertTrue(executed.contains("pm enable com.transsnet.store"))
        assertFalse(executed.contains("pm enable com.android.systemui"))
        assertTrue(executed.contains("cmd appops set com.dts.freefireth RUN_ANY_IN_BACKGROUND default"))
        assertTrue(executed.contains("am set-standby-bucket com.dts.freefireth working_set"))
        assertTrue(executed.contains("cmd deviceidle whitelist -com.dts.freefireth"))
        assertTrue(executed.contains("cmd battery saver true"))
        assertTrue(executed.contains("cmd power set-fixed-performance-mode-enabled false"))
        assertTrue(executed.contains("settings put global window_animation_scale 1.0"))
        assertTrue(executed.contains("settings put global transition_animation_scale 1.0"))
        assertTrue(executed.contains("settings put global animator_duration_scale 1.0"))
    }

    @Test
    fun accessibilityTunerNeverClearsEnabledServices() = runBlocking {
        val executed = mutableListOf<String>()
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                executed += cmd
                when (cmd) {
                    "settings get secure enabled_accessibility_services" ->
                        ShellResult("com.example.a/Svc:com.example.b/Svc\n", "", 0, 1L)
                    "settings get global touch_exploration_enabled" ->
                        ShellResult("1\n", "", 0, 1L)
                    else -> ShellResult("", "", 0, 1L)
                }
            },
        )
        val router = routerFor(backend)
        val tuner = AccessibilityTuner()
        val report = tuner.inspect(router)
        assertEquals(2, report.count)
        assertTrue(report.touchExplorationOn)

        val result = tuner.disableTouchExploration(router)
        assertTrue(result is ToggleResult.Ok)
        assertTrue(executed.none { it.contains("put secure enabled_accessibility_services") })
        assertTrue(executed.contains("settings put global touch_exploration_enabled 0"))
    }

    @Test
    fun registryRepositoryRecordsAuditRingBufferEntries() = runBlocking {
        var currentVal = "0"
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            defaultHandler = { cmd ->
                when {
                    cmd == "settings get system pointer_speed" -> ShellResult("$currentVal\n", "", 0, 1L)
                    cmd.startsWith("settings put system pointer_speed ") -> {
                        currentVal = cmd.substringAfterLast(' ')
                        ShellResult("", "", 0, 1L)
                    }
                    else -> ShellResult("", "", 0, 1L)
                }
            },
        )
        val repo = RegistryRepository(
            backendProvider = { backend },
            tierProvider = { ShellTier.SHIZUKU },
            explainersProvider = { emptyMap() },
            json = Json { ignoreUnknownKeys = true },
        )
        val desc = KeyDescriptor(
            id = "settings.system.pointer_speed",
            namespace = "settings.system",
            key = "pointer_speed",
            valueType = ValueType.INT,
            currentValue = "0",
            defaultValue = "0",
            safeRange = -7f..7f,
            tier = KeyTier.REAL,
            description = "Pointer speed",
            gameEffect = "Sensitivity",
            writable = true,
        )
        repo.write(desc, "4", triggerAutoRevert = false)
        assertEquals(1, repo.auditEntries.value.size)
        val entry = repo.auditEntries.value.first()
        assertTrue(entry.ok)
        assertEquals("0", entry.before)
        assertEquals("4", entry.after)
        assertEquals("settings put system pointer_speed 4", entry.command)
    }

    @Test
    fun shaperSupportsBlueStacksFfMaxLowGainsAndSmoothness() {
        val params = ShaperParams(
            swipeXGain = 0.30f,
            swipeYGain = 0.18f,
            smoothness = 0.75f,
            swipeSampleCount = 10,
            swipeLimit = 1.0f,
        )
        assertEquals(0.30f, params.xGainFor(GestureClass.SWIPE), 0.001f)
        assertEquals(0.18f, params.yGainFor(GestureClass.SWIPE), 0.001f)
        assertEquals(0.60f, params.yxRatioFor(GestureClass.SWIPE), 0.01f)
        assertEquals(0.75f, params.smoothness, 0.001f)

        val script = params.toMotionScript(GestureClass.SWIPE, start = 100f to 100f, end = 300f to 300f)
        // dx = 200 * 0.30 = 60 -> endX 160; dy = 200 * 0.18 = 36 -> endY 136
        assertEquals("input motionevent UP 160 136", script.last())
    }
}
