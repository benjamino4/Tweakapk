package dev.tuner.app

import dev.tuner.app.core.shell.BootAction
import dev.tuner.app.core.shell.BootstrapMethod
import dev.tuner.app.core.shell.InMemoryUnlockStore
import dev.tuner.app.core.shell.LaunchDestination
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.shell.UnlockManager
import dev.tuner.app.core.shell.UnlockPersistedFlags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase86Test {

    @Test
    fun probeTransitionsAndNeverTrustsStaleGrantedFlagWhenOffline() = runBlocking {
        val store = InMemoryUnlockStore(
            UnlockPersistedFlags(
                unlockTier = ShellTier.SHIZUKU.name,
                unlockGranted = true,
                unlockBootstrapMethod = BootstrapMethod.WIRELESS_PAIRING.name,
                wizardDone = true,
            ),
        )
        var rootOnline = false
        var shizukuOnline = false
        var nowMs = 1000L

        val mgr = UnlockManager(
            store = store,
            rootProbe = { rootOnline },
            shizukuProbe = { shizukuOnline },
            shizukuInstalledCheck = { true },
            shizukuStartOnBootCheck = { false },
            clockMs = { nowMs },
            apiLevelProvider = { 34 },
        )

        // 1) Stale persisted flag with offline backend -> NOT trusted as granted, offline banner shown
        val offline = mgr.probe()
        assertFalse(offline.granted)
        assertEquals(ShellTier.EXPORT, offline.tier)
        assertEquals(UnlockManager.OFFLINE_BANNER_TEXT, offline.offlineBannerMessage)
        assertEquals(LaunchDestination.MAIN_WITH_OFFLINE_BANNER, mgr.launchDestination(offline))

        // 2) Shizuku comes online -> granted & persisted with WIRELESS_PAIRING on API 34
        shizukuOnline = true
        nowMs = 2000L
        val shizuku = mgr.probe()
        assertTrue(shizuku.granted)
        assertEquals(ShellTier.SHIZUKU, shizuku.tier)
        assertEquals(BootstrapMethod.WIRELESS_PAIRING, shizuku.bootstrapMethod)
        assertNull(shizuku.offlineBannerMessage)
        assertEquals(LaunchDestination.MAIN_UI, mgr.launchDestination(shizuku))

        // 3) Root becomes live -> auto-upgrades to ROOT & bootPersistent=true forever
        rootOnline = true
        nowMs = 3000L
        val root = mgr.probe()
        assertTrue(root.granted)
        assertTrue(root.bootPersistent)
        assertEquals(ShellTier.ROOT, root.tier)
        assertEquals(BootstrapMethod.ROOT, root.bootstrapMethod)
        assertEquals(3000L, store.read().unlockLastGrantedAt)
    }

    @Test
    fun bootCompletedHandlesRootShizukuInstalledOfflineAndNoBackend() = runBlocking {
        var notifCount = 0
        val store = InMemoryUnlockStore()

        // Case A: Root available -> AUTO_GRANTED, zero notification
        val rootMgr = UnlockManager(
            store = store,
            rootProbe = { true },
            shizukuProbe = { false },
            shizukuInstalledCheck = { false },
            postOfflineNotification = { notifCount++ },
        )
        assertEquals(BootAction.AUTO_GRANTED, rootMgr.onBootCompleted())
        assertEquals(0, notifCount)

        // Case B: Shizuku installed + offline -> NOTIFY_SHIZUKU_RESTART + posts notification
        val offlineShizukuMgr = UnlockManager(
            store = store,
            rootProbe = { false },
            shizukuProbe = { false },
            shizukuInstalledCheck = { true },
            postOfflineNotification = { notifCount++ },
        )
        assertEquals(BootAction.NOTIFY_SHIZUKU_RESTART, offlineShizukuMgr.onBootCompleted())
        assertEquals(1, notifCount)

        // Case C: Shizuku already started on boot -> AUTO_GRANTED
        val liveShizukuMgr = UnlockManager(
            store = store,
            rootProbe = { false },
            shizukuProbe = { true },
            shizukuInstalledCheck = { true },
            shizukuStartOnBootCheck = { true },
            postOfflineNotification = { notifCount++ },
        )
        assertEquals(BootAction.AUTO_GRANTED, liveShizukuMgr.onBootCompleted())
        assertTrue(liveShizukuMgr.state.value.bootPersistent)
        assertEquals(1, notifCount)

        // Case D: Neither installed nor rooted -> NONE
        val noneMgr = UnlockManager(
            store = store,
            rootProbe = { false },
            shizukuProbe = { false },
            shizukuInstalledCheck = { false },
            postOfflineNotification = { notifCount++ },
        )
        assertEquals(BootAction.NONE, noneMgr.onBootCompleted())
        assertEquals(1, notifCount)
    }

    @Test
    fun flagsPersistAcrossSimulatedRestart() = runBlocking {
        val backingStore = InMemoryUnlockStore()

        // Session 1: complete wizards and grant Shizuku on API 28 (PC command path)
        val session1 = UnlockManager(
            store = backingStore,
            rootProbe = { false },
            shizukuProbe = { true },
            shizukuInstalledCheck = { true },
            clockMs = { 5555L },
            apiLevelProvider = { 28 },
        )
        session1.probe()
        session1.markWizardDone(true)
        session1.markCircleWizardDone(true)

        // Simulated process restart: new UnlockManager instance reading the same store
        val session2 = UnlockManager(
            store = backingStore,
            rootProbe = { false },
            shizukuProbe = { false },
            shizukuInstalledCheck = { true },
            apiLevelProvider = { 28 },
        )
        val flags = session2.readPersistedFlags()
        assertEquals(ShellTier.SHIZUKU.name, flags.unlockTier)
        assertTrue(flags.unlockGranted)
        assertEquals(BootstrapMethod.PC_COMMAND.name, flags.unlockBootstrapMethod)
        assertEquals(5555L, flags.unlockLastGrantedAt)
        assertTrue(flags.wizardDone)
        assertTrue(flags.circleWizardDone)

        val stateAfterRestart = session2.probe()
        assertFalse(stateAfterRestart.granted)
        assertNotNull(stateAfterRestart.offlineBannerMessage)
        assertEquals(LaunchDestination.MAIN_WITH_OFFLINE_BANNER, session2.launchDestination(stateAfterRestart))
    }

    @Test
    fun firstRunLaunchRoutesToWizardBeforeWizardDone() = runBlocking {
        val mgr = UnlockManager(
            store = InMemoryUnlockStore(),
            rootProbe = { false },
            shizukuProbe = { false },
            shizukuInstalledCheck = { false },
        )
        val state = mgr.probe()
        assertEquals(LaunchDestination.FIRST_RUN_WIZARD, mgr.launchDestination(state))
    }

    @Test
    fun registryExplainersAssetParsesCleanlyWithAllRequiredKeys() {
        val file = java.io.File("src/main/assets/registry_explainers.json")
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val entries = json.decodeFromString<Map<String, dev.tuner.app.core.registry.ExplainerEntry>>(file.readText())
        val required = listOf(
            "settings.secure.touch_slop",
            "settings.secure.pointer_speed",
            "settings.secure.touch_slop_override",
            "settings.secure.touch_slop_square",
            "settings.global.window_animation_scale",
            "settings.global.low_power",
            "device_config.input.*",
            "prop.debug.hwui.*",
            "sysfs:/sys/class/touchscreen/*",
            "cmd.appops.RUN_ANY_IN_BACKGROUND",
            "cmd.power.set-fixed-performance-mode-enabled",
            "cmd.thermalservice.override-status",
            "input.motionevent",
            "input.draganddrop",
            "wm.density",
            "wm.size",
        )
        required.forEach { key ->
            assertTrue("Missing explainer key: $key", entries.containsKey(key))
        }
    }
}
