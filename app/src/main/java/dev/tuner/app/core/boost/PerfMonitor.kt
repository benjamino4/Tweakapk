package dev.tuner.app.core.boost

import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class PerfSnapshot(
    val cpuPercent: Float? = null,
    val cpuSource: String = "N/A",
    val avgFrameMs: Float? = null,
    val jankyPercent: Float? = null,
    val estimatedFps: Float? = null,
    val gfxSource: String = "N/A",
    val statusText: String = "NOT CHECKED",
)

data class BoostRawSnapshot(
    val windowAnimScale: String = "?",
    val transitionAnimScale: String = "?",
    val animatorDurationScale: String = "?",
    val lowPower: String = "?",
    val touchExplore: String = "?",
    val density: String = "?",
    val size: String = "?",
    val cpuPercent: String = "?",
    val fpsEstimate: String = "?",
)

/**
 * Lightweight non-root CPU / GPU frame monitor using `/proc/stat`, `dumpsys cpuinfo`, and `dumpsys gfxinfo`.
 */
class PerfMonitor(private val shellRouter: ShellRouter) {

    suspend fun sample(ffPkg: String): PerfSnapshot = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            return@withContext PerfSnapshot(statusText = "SHIZUKU OFFLINE")
        }

        // 1. CPU % via /proc/stat delta (fallback to dumpsys cpuinfo)
        var cpuPct: Float? = null
        var cpuSrc = "unavailable"
        val stat1 = readProcStat()
        if (stat1 != null) {
            delay(250L)
            val stat2 = readProcStat()
            if (stat2 != null) {
                val totalDelta = (stat2.first - stat1.first).coerceAtLeast(0L)
                val idleDelta = (stat2.second - stat1.second).coerceAtLeast(0L)
                if (totalDelta > 0L) {
                    cpuPct = (((totalDelta - idleDelta).toFloat() / totalDelta.toFloat()) * 100f)
                        .coerceIn(0f, 100f)
                    cpuSrc = "/proc/stat"
                }
            }
        }
        if (cpuPct == null) {
            val res = shellRouter.exec("dumpsys cpuinfo | tail -n 3", 4_000L)
            if (res.isSuccess) {
                val match = Regex("""(\d+(?:\.\d+)?)%\s*TOTAL""", RegexOption.IGNORE_CASE).find(res.stdout)
                if (match != null) {
                    cpuPct = match.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f)
                    cpuSrc = "dumpsys cpuinfo"
                }
            }
        }

        // 2. Frame stats via dumpsys gfxinfo <ffPkg>
        val gfx = sampleGfxOnly(ffPkg)
        val okStatus = buildString {
            append(if (cpuPct != null) "CPU ${"%.0f".format(cpuPct)}%" else "CPU N/A")
            append(" · ")
            append(
                if (gfx.estimatedFps != null) {
                    "~${"%.0f".format(gfx.estimatedFps)} FPS"
                } else {
                    "FPS N/A (open FF)"
                },
            )
        }
        PerfSnapshot(
            cpuPercent = cpuPct,
            cpuSource = cpuSrc,
            avgFrameMs = gfx.avgFrameMs,
            jankyPercent = gfx.jankyPercent,
            estimatedFps = gfx.estimatedFps,
            gfxSource = gfx.gfxSource,
            statusText = okStatus,
        )
    }

    suspend fun sampleGfxOnly(ffPkg: String): PerfSnapshot = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            return@withContext PerfSnapshot(statusText = "SHIZUKU OFFLINE")
        }
        val res = shellRouter.exec("dumpsys gfxinfo $ffPkg", 4_000L)
        if (!res.isSuccess || res.stdout.isBlank()) {
            return@withContext PerfSnapshot(gfxSource = "gfxinfo empty", statusText = "FPS N/A")
        }
        val out = res.stdout
        // Try percentile 50th/90th/95th or "Janky frames: X (Y%)"
        val p50 = Regex("""50th percentile:\s*(\d+)ms""").find(out)?.groupValues?.get(1)?.toFloatOrNull()
        val p90 = Regex("""90th percentile:\s*(\d+)ms""").find(out)?.groupValues?.get(1)?.toFloatOrNull()
        val jankPct = Regex("""Janky frames:\s*\d+\s*\(([\d.]+)%\)""").find(out)?.groupValues?.get(1)?.toFloatOrNull()

        // Fallback to PROFILEDATA Draw+Prepare+Process+Execute average if available
        val frameMs = p50 ?: p90 ?: parseAverageFrameMsFromProfile(out)
        val estFps = if (frameMs != null && frameMs > 0f) {
            (1000f / frameMs).coerceIn(1f, 120f)
        } else {
            null
        }
        PerfSnapshot(
            avgFrameMs = frameMs,
            jankyPercent = jankPct,
            estimatedFps = estFps,
            gfxSource = if (frameMs != null) "dumpsys gfxinfo" else "no frames yet",
            statusText = if (estFps != null) {
                "${"%.1f".format(frameMs)} ms · ~${"%.0f".format(estFps)} FPS"
            } else {
                "No recent FF frames"
            },
        )
    }

    suspend fun readRawBoostValues(ffPkg: String): BoostRawSnapshot = withContext(Dispatchers.IO) {
        if (shellRouter.currentTier.value == ShellTier.EXPORT) {
            return@withContext BoostRawSnapshot()
        }
        suspend fun read(cmd: String): String =
            shellRouter.exec(cmd, 2_500L).stdout.trim().ifBlank { "?" }

        val win = read("settings get global window_animation_scale")
        val trans = read("settings get global transition_animation_scale")
        val anim = read("settings get global animator_duration_scale")
        val lowPwr = read("settings get global low_power")
        val touchEx = read("settings get global touch_exploration_enabled")
        val wmDensity = read("wm density").lineSequence().lastOrNull()?.substringAfter(':')?.trim() ?: "?"
        val wmSize = read("wm size").lineSequence().lastOrNull()?.substringAfter(':')?.trim() ?: "?"
        val perf = sample(ffPkg)
        BoostRawSnapshot(
            windowAnimScale = win,
            transitionAnimScale = trans,
            animatorDurationScale = anim,
            lowPower = lowPwr,
            touchExplore = touchEx,
            density = wmDensity,
            size = wmSize,
            cpuPercent = perf.cpuPercent?.let { "${"%.0f".format(it)}%" } ?: "N/A",
            fpsEstimate = perf.estimatedFps?.let { "~${"%.0f".format(it)} FPS" } ?: "N/A",
        )
    }

    private suspend fun readProcStat(): Pair<Long, Long>? {
        val res = shellRouter.exec("head -n 1 /proc/stat", 2_500L)
        if (!res.isSuccess) return null
        val line = res.stdout.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
        val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return null
        val total = parts.sum()
        val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
        return total to idle
    }

    private fun parseAverageFrameMsFromProfile(out: String): Float? {
        val lines = out.lineSequence()
            .dropWhile { !it.startsWith("---PROFILEDATA---") }
            .drop(2)
            .takeWhile { !it.startsWith("---PROFILEDATA---") }
            .toList()
        val msValues = mutableListOf<Float>()
        for (line in lines) {
            val cols = line.split(',')
            if (cols.size >= 14) {
                val start = cols.getOrNull(1)?.toLongOrNull() ?: continue
                val finish = cols.getOrNull(13)?.toLongOrNull() ?: continue
                val dtMs = (finish - start) / 1_000_000f
                if (dtMs in 0.5f..500f) msValues += dtMs
            }
        }
        return if (msValues.isEmpty()) null else msValues.average().toFloat()
    }
}
