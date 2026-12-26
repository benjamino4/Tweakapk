package dev.tuner.app

import dev.tuner.app.core.registry.ExplainerEntry
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryParsers
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistryTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `parsers extract settings, props, and cmd services`() {
        val settings = RegistryParsers.parseKeyValueLines(
            "touch_slop=8\npointer_speed=-1\nbadline\nkey_with_eq=a=b=c\n",
        )
        assertEquals(3, settings.size)
        assertEquals("a=b=c", settings[2].second)

        val props = RegistryParsers.parseGetpropLines(
            "[ro.build.version.sdk]: [35]\n[debug.hwui.renderer]: [skiagl]\n",
        )
        assertEquals(2, props.size)
        assertEquals("ro.build.version.sdk" to "35", props[0])

        val services = RegistryParsers.parseCmdServices(
            "Currently running services:\n  SurfaceFlinger\n  input\n  game\n",
        )
        assertEquals(listOf("SurfaceFlinger", "game", "input"), services)
    }

    @Test
    fun `enumerate, write, read-back, dirty tracking, and restore work`() = runTest {
        val store = mutableMapOf(
            "settings.secure.touch_slop" to "8",
            "settings.system.pointer_speed" to "0",
        )
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            available = true,
            defaultHandler = { cmd ->
                when {
                    cmd == "settings list secure" -> ShellResult("touch_slop=${store["settings.secure.touch_slop"]}", "", 0, 1L)
                    cmd == "settings list system" -> ShellResult("pointer_speed=${store["settings.system.pointer_speed"]}", "", 0, 1L)
                    cmd == "settings list global" -> ShellResult("window_animation_scale=1.0", "", 0, 1L)
                    cmd.startsWith("device_config list ") -> ShellResult("flag_a=true", "", 0, 1L)
                    cmd == "getprop" -> ShellResult("[ro.product.model]: [TEST_DEV]\n[debug.test]: [1]", "", 0, 1L)
                    cmd == "cmd -l" -> ShellResult("input\nSurfaceFlinger", "", 0, 1L)
                    cmd == "cmd overlay list" -> ShellResult("android", "", 0, 1L)
                    cmd == "settings get secure touch_slop" -> ShellResult(store["settings.secure.touch_slop"] ?: "null", "", 0, 1L)
                    cmd.startsWith("settings put secure touch_slop ") -> {
                        store["settings.secure.touch_slop"] = cmd.substringAfterLast(' ')
                        ShellResult("", "", 0, 1L)
                    }
                    else -> ShellResult("", "", 0, 1L)
                }
            },
        )

        val repo = RegistryRepository(
            backendProvider = { backend },
            tierProvider = { ShellTier.SHIZUKU },
            explainersProvider = {
                mapOf(
                    "settings.secure.touch_slop" to ExplainerEntry(
                        description = "Drag threshold",
                        gameEffect = "Faster micro-aim",
                        valueType = ValueType.INT,
                        defaultValue = "8",
                        min = 1f,
                        max = 64f,
                        tier = KeyTier.EXPERIMENTAL,
                    ),
                )
            },
            json = json,
        )

        val list = repo.enumerate()
        val slop = list.first { it.id == "settings.secure.touch_slop" }
        assertEquals("Drag threshold", slop.description)
        assertEquals(listOf("SurfaceFlinger", "input"), repo.cmdServices.value)

        // Write valid value -> updates stockSnapshot and dirtyKeys
        val writeRes = repo.write(slop, "12")
        assertTrue(writeRes is WriteResult.Success)
        assertEquals("8", repo.stockSnapshot.value[slop.id])
        assertTrue(slop.id in repo.dirtyKeys.value)

        // Restore one -> returns to stock and clears dirty flag
        val restoreRes = repo.restoreOne(slop.id)
        assertTrue(restoreRes is WriteResult.Success)
        assertEquals("8", store["settings.secure.touch_slop"])
        assertFalse(slop.id in repo.dirtyKeys.value)
    }

    @Test
    fun `write rolls back when read-back mismatches`() = runTest {
        var current = "8"
        val backend = FakeShellBackend(
            fakeTier = ShellTier.SHIZUKU,
            available = true,
            defaultHandler = { cmd ->
                when {
                    cmd == "settings list secure" -> ShellResult("touch_slop=$current", "", 0, 1L)
                    cmd == "settings get secure touch_slop" -> ShellResult(current, "", 0, 1L)
                    cmd == "settings put secure touch_slop 99" -> {
                        // Simulate OEM ignoring the write!
                        ShellResult("", "", 0, 1L)
                    }
                    cmd == "settings put secure touch_slop 8" -> {
                        current = "8"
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
            json = json,
        )
        val slop = repo.enumerate().first { it.id == "settings.secure.touch_slop" }
        val result = repo.write(slop, "99")
        assertTrue(result is WriteResult.Failed)
        val failed = result as WriteResult.Failed
        assertTrue(failed.rolledBack)
        assertEquals("8", failed.restoredValue)
    }

    @Test
    fun `export mode prevents enumeration and logs writes`() = runTest {
        val backend = FakeShellBackend(fakeTier = ShellTier.EXPORT, available = true)
        val repo = RegistryRepository(
            backendProvider = { backend },
            tierProvider = { ShellTier.EXPORT },
            explainersProvider = { emptyMap() },
            json = json,
        )
        assertTrue(repo.enumerate().isEmpty())
        val dummy = dev.tuner.app.core.registry.KeyDescriptor(
            id = "settings.secure.touch_slop",
            namespace = "settings.secure",
            key = "touch_slop",
            valueType = ValueType.INT,
            currentValue = "8",
            defaultValue = "8",
            safeRange = 1f..64f,
            tier = KeyTier.EXPERIMENTAL,
            description = "",
            gameEffect = "",
            writable = true,
        )
        val res = repo.write(dummy, "4")
        assertTrue(res is WriteResult.ExportLogged)
        assertTrue(backend.executedCommands.any { it.contains("settings put secure touch_slop 4") })
    }
}
