package dev.tuner.app.core.boost

import dev.tuner.app.core.shell.ShellRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Detects installed Free Fire package(s) (`com.dts.freefireth` / `com.dts.freefiremax`)
 * via non-root shell, caching the latest result in a [StateFlow].
 */
class FreeFireDetector(
    initialPackage: String? = null,
) {
    companion object {
        const val DEFAULT_PACKAGE = "com.dts.freefireth"
        const val DETECT_COMMAND = "cmd package list packages | grep -i dts.freefire"
    }

    private val _detectedPackage = MutableStateFlow(initialPackage)
    val detectedPackage: StateFlow<String?> = _detectedPackage.asStateFlow()

    private val _candidates = MutableStateFlow<List<String>>(emptyList())
    val candidates: StateFlow<List<String>> = _candidates.asStateFlow()

    suspend fun detect(router: ShellRouter): String? = withContext(Dispatchers.IO) {
        val res = router.exec(DETECT_COMMAND, 4_000L)
        if (!res.isSuccess && res.stdout.isBlank()) {
            _candidates.value = emptyList()
            return@withContext _detectedPackage.value
        }
        val found = parsePackages(res.stdout)
        _candidates.value = found
        val chosen = found.firstOrNull { it == DEFAULT_PACKAGE } ?: found.firstOrNull()
        if (chosen != null) {
            _detectedPackage.value = chosen
        }
        chosen
    }

    fun setCached(pkg: String?) {
        _detectedPackage.value = pkg
    }

    internal fun parsePackages(stdout: String): List<String> = stdout
        .lineSequence()
        .map { it.trim().removePrefix("package:").trim() }
        .filter { it.isNotBlank() && it.contains("dts.freefire", ignoreCase = true) }
        .distinct()
        .toList()
}
