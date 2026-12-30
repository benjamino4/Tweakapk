package dev.tuner.app.core.bench

import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
data class BenchmarkSnapshot(
    val timestampMs: Long = 0L,
    val eventCount: Int = 10,
    val totalShellMs: Long = 0L,
    val avgShellMs: Double = 0.0,
    val okEvents: Int = 0,
    val failedEvents: Int = 0,
    val ffFrameAvgMs: Double? = null,
    val ffPackage: String = "",
    val statusText: String = "",
) {
    fun formatSummary(): String {
        val shellAvg = String.format(Locale.US, "%.1f", avgShellMs)
        val ffAvg = ffFrameAvgMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "N/A"
        return "Shell avg: $shellAvg ms ($eventCount events) · FF frame avg: $ffAvg"
    }
}

@Serializable
data class BenchmarkHistory(
    val before: BenchmarkSnapshot? = null,
    val after: BenchmarkSnapshot? = null,
)

data class BenchmarkUiState(
    val running: Boolean = false,
    val before: BenchmarkSnapshot? = null,
    val after: BenchmarkSnapshot? = null,
    val statusMessage: String? = null,
)

/**
 * Measures real shell input round-trip latency (10 `input motionevent` events) and
 * optionally parses `dumpsys gfxinfo <ffPkg> framestats` for frame time comparison.
 */
class BenchmarkEngine(
    private val shellRouter: ShellRouter,
    private val json: Json,
    private val storageDir: File,
) {
    companion object {
        private const val FILE_NAME = "benchmark_history.json"
        const val DEFAULT_EVENT_COUNT = 10
    }

    private val file: File get() = File(storageDir, FILE_NAME)
    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<BenchmarkUiState> = _state.asStateFlow()

    private fun loadInitial(): BenchmarkUiState {
        if (!file.exists()) return BenchmarkUiState()
        return runCatching {
            val h = json.decodeFromString(BenchmarkHistory.serializer(), file.readText())
            BenchmarkUiState(before = h.before, after = h.after)
        }.getOrDefault(BenchmarkUiState())
    }

    private fun persist(before: BenchmarkSnapshot?, after: BenchmarkSnapshot?) {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            file.writeText(
                json.encodeToString(
                    BenchmarkHistory.serializer(),
                    BenchmarkHistory(before = before, after = after),
                ),
            )
        }
    }

    suspend fun runBenchmark(ffPackage: String): BenchmarkSnapshot = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            val offline = BenchmarkSnapshot(
                timestampMs = System.currentTimeMillis(),
                eventCount = DEFAULT_EVENT_COUNT,
                statusText = "BACKEND OFFLINE",
            )
            _state.update { it.copy(running = false, statusMessage = "BACKEND OFFLINE") }
            return@withContext offline
        }

        _state.update { it.copy(running = true, statusMessage = "RUNNING 10 EVENTS...") }
        try {
            // Safe corner coordinates (1, 1) to avoid activating center UI controls.
            val commands = buildList {
                add("input motionevent DOWN 1 1")
                for (i in 1..8) {
                    add("input motionevent MOVE ${1 + i} 1")
                }
                add("input motionevent UP 9 1")
            }

            var okCount = 0
            var failCount = 0
            var totalNanos = 0L

            for (cmd in commands) {
                val start = System.nanoTime()
                val res = shellRouter.exec(cmd, 3_000L)
                totalNanos += (System.nanoTime() - start)
                if (res.isSuccess) okCount++ else failCount++
            }

            val totalMs = totalNanos / 1_000_000L
            val avgMs = if (commands.isNotEmpty()) {
                (totalNanos / 1_000_000.0) / commands.size.toDouble()
            } else {
                0.0
            }

            val ffFrameAvg = readFreeFireFrameAvgMs(ffPackage)
            val status = if (failCount == 0) {
                "OK · $okCount/${commands.size} events"
            } else {
                "PARTIAL · $okCount OK / $failCount FAILED"
            }

            val latest = BenchmarkSnapshot(
                timestampMs = System.currentTimeMillis(),
                eventCount = commands.size,
                totalShellMs = totalMs,
                avgShellMs = avgMs,
                okEvents = okCount,
                failedEvents = failCount,
                ffFrameAvgMs = ffFrameAvg,
                ffPackage = ffPackage,
                statusText = status,
            )

            val prevAfter = _state.value.after
            val nextBefore = prevAfter ?: _state.value.before
            persist(nextBefore, latest)
            _state.update {
                it.copy(
                    running = false,
                    before = nextBefore,
                    after = latest,
                    statusMessage = latest.formatSummary(),
                )
            }
            latest
        } catch (t: Throwable) {
            val err = BenchmarkSnapshot(
                timestampMs = System.currentTimeMillis(),
                eventCount = DEFAULT_EVENT_COUNT,
                failedEvents = DEFAULT_EVENT_COUNT,
                statusText = "FAILED: ${t.message ?: "benchmark error"}",
            )
            _state.update { it.copy(running = false, statusMessage = err.statusText) }
            err
        }
    }

    private suspend fun readFreeFireFrameAvgMs(ffPackage: String): Double? {
        if (ffPackage.isBlank()) return null
        val res = shellRouter.exec("dumpsys gfxinfo $ffPackage framestats", 4_000L)
        if (!res.isSuccess || res.stdout.isBlank()) return null
        return parseGfxInfoFrameAvgMs(res.stdout)
    }

    internal fun parseGfxInfoFrameAvgMs(raw: String): Double? {
        val lines = raw.lineSequence().toList()
        val startIdx = lines.indexOfFirst { it.contains("---PROFILEDATA---") }
        if (startIdx >= 0) {
            val durationsMs = mutableListOf<Double>()
            for (i in (startIdx + 1) until lines.size) {
                val line = lines[i].trim()
                if (line.contains("---PROFILEDATA---")) break
                if (line.startsWith("Flags,") || line.isEmpty()) continue
                val cols = line.split(',')
                // Column 1 = IntendedVsync, Column 13 = FrameCompleted (nanoseconds)
                if (cols.size >= 14) {
                    val intended = cols[1].trim().toLongOrNull() ?: continue
                    val completed = cols[13].trim().toLongOrNull() ?: continue
                    if (completed > intended && intended > 0L) {
                        val ms = (completed - intended) / 1_000_000.0
                        if (ms in 0.5..500.0) {
                            durationsMs += ms
                        }
                    }
                }
            }
            if (durationsMs.isNotEmpty()) {
                return durationsMs.average()
            }
        }
        // Fallback: parse "50th percentile: Xms" line if PROFILEDATA has no rows yet
        val pct50 = Regex("""50th percentile:\s*(\d+(?:\.\d+)?)\s*ms""", RegexOption.IGNORE_CASE)
            .find(raw)
            ?.groupValues
            ?.get(1)
            ?.toDoubleOrNull()
        return pct50
    }
}
