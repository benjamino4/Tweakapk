package dev.tuner.app.core.telemetry

import kotlin.math.hypot
import kotlin.math.max

data class ParsedGetEvent(
    val code: String,
    val value: Long,
    val tsMs: Long,
)

data class CpuStatSnapshot(
    val busy: Long,
    val total: Long,
)

data class ParsedBattery(
    val levelPct: Float,
    val tempC: Float,
    val voltageMv: Int,
)

/**
 * Pure parsers for shell telemetry sources — unit-testable with real Android outputs.
 */
object TelemetryParsers {

    private val getEventRegex = Regex(
        """\[\s*(\d+\.\d+)\]\s+\S+\s+\S+\s+(ABS_MT_POSITION_X|ABS_MT_POSITION_Y|ABS_MT_PRESSURE|ABS_MT_TOUCH_MAJOR|SYN_REPORT)\s+([0-9a-fA-F]+)""",
    )
    private val thermalTempRegex = Regex("""Temperature\{mValue=([0-9.+-]+)""")
    private val refreshRegex = Regex("""fps=([0-9]+(?:\.[0-9]+)?)""")
    private val refreshActiveRegex = Regex("""([0-9]+(?:\.[0-9]+)?)\s*Hz""", RegexOption.IGNORE_CASE)
    private val inputEventTimeRegex = Regex("""eventTime=(\d+)""")

    fun parseGetEventLine(line: String, fallbackTsMs: Long = System.currentTimeMillis()): ParsedGetEvent? {
        val m = getEventRegex.find(line) ?: return null
        val secDouble = m.groupValues[1].toDoubleOrNull()
        val ts = if (secDouble != null && secDouble > 1_000_000_000.0) {
            (secDouble * 1000.0).toLong()
        } else {
            fallbackTsMs
        }
        val code = m.groupValues[2]
        val value = m.groupValues[3].toLongOrNull(16) ?: return null
        return ParsedGetEvent(code = code, value = value, tsMs = ts)
    }

    /**
     * Parses `dumpsys gfxinfo <pkg> framestats` CSV section between `---PROFILEDATA---` markers.
     */
    fun parseGfxInfoFrameStats(output: String, tsMs: Long = System.currentTimeMillis()): Sample.FrameSample? {
        if (output.isBlank()) return null
        val lines = output.lineSequence().map { it.trim() }.toList()
        val startIdx = lines.indexOfFirst { it == "---PROFILEDATA---" }
        if (startIdx == -1) return null
        val dataLines = lines.drop(startIdx + 1)
            .takeWhile { it != "---PROFILEDATA---" }
            .filter { it.isNotEmpty() && !it.startsWith("Flags") }

        val durationsMs = mutableListOf<Float>()
        for (line in dataLines) {
            val cols = line.split(',')
            if (cols.size >= 14) {
                val intendedVsync = cols[1].toLongOrNull() ?: continue
                val frameCompleted = cols[13].toLongOrNull() ?: continue
                if (intendedVsync > 0L && frameCompleted > intendedVsync) {
                    val ms = (frameCompleted - intendedVsync) / 1_000_000f
                    if (ms in 0.5f..500f) {
                        durationsMs += ms
                    }
                }
            }
        }
        if (durationsMs.isEmpty()) return null
        val avgMs = durationsMs.takeLast(16).average().toFloat()
        val fps = (1000f / avgMs.coerceAtLeast(1f)).coerceIn(0f, 240f)
        val jank = durationsMs.takeLast(16).any { it > 16.67f * 1.5f }
        return Sample.FrameSample(frameMs = avgMs, fps = fps, jank = jank, ts = tsMs)
    }

    /**
     * Fallback parser for `dumpsys SurfaceFlinger --latency <layer>`.
     */
    fun parseSurfaceFlingerLatency(output: String, tsMs: Long = System.currentTimeMillis()): Sample.FrameSample? {
        val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 3) return null
        val refreshNs = lines.first().toLongOrNull() ?: 16_666_667L
        val presents = lines.drop(1).mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 3) parts[1].toLongOrNull() else null
        }.filter { it > 0L && it < Long.MAX_VALUE / 2 }
        if (presents.size < 2) return null
        val deltasMs = presents.zipWithNext { a, b -> (b - a) / 1_000_000f }.filter { it in 1f..500f }
        if (deltasMs.isEmpty()) return null
        val avgMs = deltasMs.takeLast(20).average().toFloat()
        val targetMs = refreshNs / 1_000_000f
        return Sample.FrameSample(
            frameMs = avgMs,
            fps = (1000f / avgMs.coerceAtLeast(1f)).coerceIn(0f, 240f),
            jank = avgMs > targetMs * 1.5f,
            ts = tsMs,
        )
    }

    /**
     * Parses first aggregate `cpu ...` line of `/proc/stat`.
     */
    fun parseProcStatLine(output: String): CpuStatSnapshot? {
        val cpuLine = output.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
        val nums = cpuLine.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (nums.size < 4) return null
        val idle = nums[3] + (nums.getOrNull(4) ?: 0L)
        val total = nums.sum()
        return CpuStatSnapshot(busy = (total - idle).coerceAtLeast(0L), total = total)
    }

    fun computeCpuPercent(prev: CpuStatSnapshot, curr: CpuStatSnapshot): Float? {
        val totalDelta = curr.total - prev.total
        if (totalDelta <= 0L) return null
        val busyDelta = (curr.busy - prev.busy).coerceAtLeast(0L)
        return ((busyDelta.toFloat() / totalDelta.toFloat()) * 100f).coerceIn(0f, 100f)
    }

    fun parseThermalTempC(output: String): Float? {
        val temps = thermalTempRegex.findAll(output)
            .mapNotNull { it.groupValues[1].toFloatOrNull() }
            .filter { it in 0f..130f }
            .toList()
        return temps.maxOrNull()
    }

    fun parseBattery(output: String): ParsedBattery? {
        if (output.isBlank()) return null
        var level: Float? = null
        var tempTenths: Float? = null
        var voltage: Int? = null
        output.lineSequence().forEach { line ->
            val t = line.trim()
            when {
                t.startsWith("level:") -> level = t.substringAfter(':').trim().toFloatOrNull()
                t.startsWith("temperature:") -> tempTenths = t.substringAfter(':').trim().toFloatOrNull()
                t.startsWith("voltage:") -> voltage = t.substringAfter(':').trim().toIntOrNull()
            }
        }
        if (level == null && tempTenths == null && voltage == null) return null
        return ParsedBattery(
            levelPct = level ?: 0f,
            tempC = (tempTenths ?: 0f) / 10f,
            voltageMv = voltage ?: 0,
        )
    }

    fun parseRefreshRateHz(output: String): Float? {
        val m1 = refreshRegex.find(output)
        if (m1 != null) {
            val v = m1.groupValues[1].toFloatOrNull()
            if (v != null && v in 24f..240f) return v
        }
        val m2 = refreshActiveRegex.find(output)
        return m2?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it in 24f..240f }
    }

    fun parseInputLatencyHintMs(output: String, nowUptimeMs: Long): Float? {
        val lastEventNs = inputEventTimeRegex.findAll(output)
            .mapNotNull { it.groupValues[1].toLongOrNull() }
            .maxOrNull() ?: return null
        val eventMs = if (lastEventNs > 10_000_000_000L) lastEventNs / 1_000_000L else lastEventNs
        val delta = (nowUptimeMs - eventMs).toFloat()
        return if (delta in 0f..500f) delta else null
    }
}

/**
 * Windowed linear least-squares velocity estimator (equivalent in concept to Android VelocityTracker).
 */
class VelocityEstimator(private val windowMs: Long = 100L) {
    private val points = ArrayDeque<Sample.TouchSample>(32)

    fun add(sample: Sample.TouchSample): Sample.VelocitySample {
        points.addLast(sample)
        val cutoff = sample.ts - windowMs
        while (points.size > 1 && points.first().ts < cutoff) {
            points.removeFirst()
        }
        if (points.size < 2) {
            return Sample.VelocitySample(vx = 0f, vy = 0f, speed = 0f, ts = sample.ts)
        }
        val t0 = points.first().ts.toDouble()
        val n = points.size.toDouble()
        var sumT = 0.0
        var sumT2 = 0.0
        var sumX = 0.0
        var sumTX = 0.0
        var sumY = 0.0
        var sumTY = 0.0
        for (p in points) {
            val t = (p.ts - t0) / 1000.0 // seconds
            sumT += t
            sumT2 += t * t
            sumX += p.x
            sumTX += t * p.x
            sumY += p.y
            sumTY += t * p.y
        }
        val denom = max(n * sumT2 - sumT * sumT, 1e-9)
        val vx = ((n * sumTX - sumT * sumX) / denom).toFloat()
        val vy = ((n * sumTY - sumT * sumY) / denom).toFloat()
        val speed = hypot(vx, vy)
        return Sample.VelocitySample(vx = vx, vy = vy, speed = speed, ts = sample.ts)
    }

    fun clear() = points.clear()
}
