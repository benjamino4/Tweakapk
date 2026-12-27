package dev.tuner.app

import dev.tuner.app.core.shell.ShizukuBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

class ShizukuBackendWaitTest {

    private class FakeShizukuRemoteProcess(
        private val stdoutText: String = "",
        private val stderrText: String = "",
        private val delayMs: Long = 0L,
        private val exitCodeResult: Int = 0,
        private val hangUntilDestroyed: Boolean = false,
    ) : Process() {
        private val done = AtomicBoolean(false)
        private val latch = CountDownLatch(1)
        val destroyed = AtomicBoolean(false)
        val destroyedForcibly = AtomicBoolean(false)
        val stdinClosed = AtomicBoolean(false)

        override fun getOutputStream(): OutputStream = object : ByteArrayOutputStream() {
            override fun close() {
                stdinClosed.set(true)
                super.close()
            }
        }
        override fun getInputStream(): InputStream = ByteArrayInputStream(stdoutText.toByteArray())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(stderrText.toByteArray())

        override fun waitFor(): Int {
            if (hangUntilDestroyed) {
                try {
                    latch.await()
                } catch (_: InterruptedException) {
                    // Unblocked on timeout destroy
                }
                return -1
            }
            if (delayMs > 0L) {
                Thread.sleep(delayMs)
            }
            done.set(true)
            return exitCodeResult
        }

        override fun exitValue(): Int {
            // Mirrors ShizukuRemoteProcess throwing IllegalArgumentException before exit
            if (!done.get()) {
                throw IllegalArgumentException("process hasn't exited")
            }
            return exitCodeResult
        }

        override fun destroy() {
            destroyed.set(true)
            latch.countDown()
        }

        override fun destroyForcibly(): Process {
            destroyedForcibly.set(true)
            destroyed.set(true)
            latch.countDown()
            return this
        }
    }

    @Test
    fun `id command succeeds even when exitValue throws IllegalArgumentException while running`() {
        val fake = FakeShizukuRemoteProcess(
            stdoutText = "uid=2000(shell) gid=2000(shell)\n",
            delayMs = 80L,
            exitCodeResult = 0,
        )
        val result = ShizukuBackend.runProcessWithTimeout(fake, timeoutMs = 2_000L)
        assertTrue(result.isSuccess)
        assertEquals(0, result.exitCode)
        assertEquals("uid=2000(shell) gid=2000(shell)", result.stdout)
        assertTrue(fake.stdinClosed.get())
        assertFalse(result.stderr.contains("SHIZUKU_EXEC_FAILED"))
    }

    @Test
    fun `touch_slop command reads value cleanly after waitFor completes`() {
        val fake = FakeShizukuRemoteProcess(
            stdoutText = "8\n",
            delayMs = 50L,
            exitCodeResult = 0,
        )
        val result = ShizukuBackend.runProcessWithTimeout(fake, timeoutMs = 2_000L)
        assertTrue(result.isSuccess)
        assertEquals("8", result.stdout)
        assertTrue(fake.stdinClosed.get())
    }

    @Test
    fun `hanging process times out and destroys forcibly`() {
        val fake = FakeShizukuRemoteProcess(hangUntilDestroyed = true)
        val result = ShizukuBackend.runProcessWithTimeout(fake, timeoutMs = 150L)
        assertEquals(-2, result.exitCode)
        assertTrue(result.stderr.contains("TIMEOUT"))
        assertTrue(fake.destroyed.get())
    }

    @Test
    fun `null process returns SHIZUKU_PROCESS_NULL error`() {
        val result = ShizukuBackend.runProcessWithTimeout(process = null, timeoutMs = 1_000L)
        assertEquals(-1, result.exitCode)
        assertEquals(ShizukuBackend.PROCESS_NULL_ERROR, result.stderr)
    }
}
