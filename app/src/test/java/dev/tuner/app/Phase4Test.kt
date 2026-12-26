package dev.tuner.app

import dev.tuner.app.core.profile.ProfileRepository
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.AutoRevertGuard
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Phase4Test {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `audit log ring buffer enforces capacity and clear`() {
        val log = AuditLogRepository(json = json, capacity = 3)
        log.append("k1", "0", "1", "OK")
        log.append("k2", "0", "2", "OK")
        log.append("k3", "0", "3", "OK")
        log.append("k4", "0", "4", "OK")
        assertEquals(3, log.entries.value.size)
        assertEquals("k4", log.entries.value.first().keyId)
        log.clear()
        assertTrue(log.entries.value.isEmpty())
    }

    @Test
    fun `auto revert guard restores previous value on timeout and cancels on keep`() = runTest {
        var revertedTo: String? = null
        val guard = AutoRevertGuard(
            scope = this,
            onRevert = { _, prev -> revertedTo = prev },
        )
        val dangerous = KeyDescriptor(
            id = "settings.global.display_size_forced",
            namespace = "settings.global",
            key = "display_size_forced",
            valueType = ValueType.STRING,
            currentValue = "1080x2400",
            defaultValue = "",
            safeRange = null,
            tier = KeyTier.EXPERIMENTAL,
            description = "",
            gameEffect = "",
            writable = true,
        )

        // Keep cancels revert
        guard.arm(dangerous, "1080x2400", "720x1600", timeoutSeconds = 2)
        advanceTimeBy(1000L)
        runCurrent()
        guard.keep()
        advanceTimeBy(3000L)
        runCurrent()
        assertNull(revertedTo)

        // Letting timeout expire triggers revert
        guard.arm(dangerous, "1080x2400", "720x1600", timeoutSeconds = 2)
        advanceTimeBy(2500L)
        runCurrent()
        assertEquals("1080x2400", revertedTo)
    }

    @Test
    fun `profile save, bind, reorder, export, import, and apply round-trip`() = runTest {
        val store = mutableMapOf("settings.system.pointer_speed" to "0")
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            available = true,
            defaultHandler = { cmd ->
                when {
                    cmd == "settings list system" -> ShellResult("pointer_speed=${store["settings.system.pointer_speed"]}", "", 0, 1L)
                    cmd == "settings get system pointer_speed" -> ShellResult(store["settings.system.pointer_speed"] ?: "null", "", 0, 1L)
                    cmd.startsWith("settings put system pointer_speed ") -> {
                        store["settings.system.pointer_speed"] = cmd.substringAfterLast(' ')
                        ShellResult("", "", 0, 1L)
                    }
                    else -> ShellResult("", "", 0, 1L)
                }
            },
        )
        val registry = RegistryRepository(
            backendProvider = { backend },
            tierProvider = { ShellTier.SHIZUKU },
            explainersProvider = { emptyMap() },
            json = json,
        )
        val desc = registry.enumerate().first { it.id == "settings.system.pointer_speed" }
        registry.write(desc, "3")

        val profilesRepo = ProfileRepository(json = json)
        val saved = profilesRepo.saveFromDirtySet("FPS_MODE", registry)
        val second = profilesRepo.saveProfile("CALM", mapOf(desc.id to "0"))
        assertEquals("3", saved.values[desc.id])

        profilesRepo.bindGamePackage(saved.id, "com.example.game")
        assertEquals(saved.id, profilesRepo.findBoundProfile("com.example.game")?.id)

        profilesRepo.moveUp(second.id)
        assertEquals(second.id, profilesRepo.profiles.value.first().id)

        val exported = profilesRepo.exportJson()
        val importedRepo = ProfileRepository(json = json)
        val importRes = importedRepo.importJson(exported)
        assertTrue(importRes.isSuccess)
        assertEquals(2, importRes.getOrThrow())

        // Apply calm profile resets pointer_speed to 0
        val summary = profilesRepo.applyProfile(second, registry)
        assertEquals(1, summary.succeeded)
        assertEquals("0", store["settings.system.pointer_speed"])
    }
}
