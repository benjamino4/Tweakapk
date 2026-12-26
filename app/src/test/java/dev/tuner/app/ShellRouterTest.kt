package dev.tuner.app

import dev.tuner.app.core.shell.ExportBackend
import dev.tuner.app.core.shell.FakeShellBackend
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellRouterTest {

    @Test
    fun `router prefers ROOT over SHIZUKU and EXPORT`() = runTest {
        val router = ShellRouter(
            rootBackend = FakeShellBackend(
                fakeTier = ShellTier.ROOT,
                available = true,
                cannedResponses = mapOf("id" to ShellResult("uid=0(root)", "", 0, 2L)),
            ),
            shizukuBackend = FakeShellBackend(
                fakeTier = ShellTier.SHIZUKU,
                available = true,
                cannedResponses = mapOf("id" to ShellResult("uid=2000(shell)", "", 0, 3L)),
            ),
            exportBackend = ExportBackend(),
            scope = TestScope(),
        )

        val tier = router.reprobe()
        assertEquals(ShellTier.ROOT, tier)
        assertTrue(router.routerState.value.isUnlocked)
        assertEquals("uid=0(root)", router.exec("id").stdout)
    }

    @Test
    fun `router selects SHIZUKU when ROOT unavailable`() = runTest {
        val router = ShellRouter(
            rootBackend = FakeShellBackend(fakeTier = ShellTier.ROOT, available = false),
            shizukuBackend = FakeShellBackend(
                fakeTier = ShellTier.SHIZUKU,
                available = true,
                cannedResponses = mapOf("id" to ShellResult("uid=2000(shell)", "", 0, 4L)),
            ),
            exportBackend = ExportBackend(),
            scope = TestScope(),
        )

        assertEquals(ShellTier.SHIZUKU, router.reprobe())
        assertTrue(router.routerState.value.isUnlocked)
        assertEquals("uid=2000(shell)", router.exec("id").stdout)
    }

    @Test
    fun `router falls back to EXPORT and logs commands`() = runTest {
        val export = ExportBackend()
        val router = ShellRouter(
            rootBackend = FakeShellBackend(fakeTier = ShellTier.ROOT, available = false),
            shizukuBackend = FakeShellBackend(fakeTier = ShellTier.SHIZUKU, available = false),
            exportBackend = export,
            scope = TestScope(),
        )

        assertEquals(ShellTier.EXPORT, router.reprobe())
        assertFalse(router.routerState.value.isUnlocked)

        val result = router.exec("settings get system pointer_speed")
        assertEquals(-1, result.exitCode)
        assertEquals(ExportBackend.EXPORT_MESSAGE, result.stderr)
        assertEquals(1, export.loggedCommands.value.size)

        val lines = router.stream("id").toList()
        assertEquals(listOf(ExportBackend.EXPORT_MESSAGE), lines)
        assertEquals(2, export.loggedCommands.value.size)
    }
}
