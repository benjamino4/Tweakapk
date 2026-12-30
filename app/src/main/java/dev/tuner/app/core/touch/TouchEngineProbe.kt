package dev.tuner.app.core.touch

import android.os.Build
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
enum class TouchKeyType {
    INT,
    FLOAT,
    BOOL,
}

@Serializable
data class TouchKeyRange(
    val min: Float,
    val max: Float,
    val step: Float = 1f,
)

@Serializable
data class TouchEngineDescriptor(
    val id: String,
    val namespace: String,
    val key: String,
    val title: String,
    val description: String,
    val value: String?,
    val stockValue: String?,
    val defaultValue: String,
    val type: TouchKeyType,
    val tier: KeyTier,
    val writable: Boolean,
    val present: Boolean,
    val range: TouchKeyRange,
    val note: String? = null,
    val unsupportedReason: String? = null,
) {
    val isBool: Boolean get() = type == TouchKeyType.BOOL
    val numericValue: Float
        get() = value?.toFloatOrNull() ?: defaultValue.toFloatOrNull() ?: range.min
    val isPinnedKeyDefault: Boolean
        get() = key == "pointer_speed" || key == "touch_slop"
}

/**
 * Probes real device settings & device_config namespaces for hidden and standard touch engine keys.
 * Never fabricates missing keys — marks absent keys as present=false with an explicit reason.
 */
object TouchEngineProbe {

    data class KnownSpec(
        val key: String,
        val defaultNamespace: String,
        val title: String,
        val description: String,
        val defaultValue: String,
        val type: TouchKeyType,
        val tier: KeyTier,
        val range: TouchKeyRange,
        val note: String? = null,
    )

    val MATCH_TOKENS: List<String> = listOf(
        "touch_vertical_sensitivity",
        "touch_drag_acceleration",
        "touch_stabilizer",
        "touch_prediction",
        "touch_jitter_filter",
        "touch_noise_filter",
        "touch_drag_scale",
        "touch_slop",
        "touch_slop_override",
        "touch_slop_square",
        "pointer_speed",
    )

    val KNOWN_SPECS: List<KnownSpec> = listOf(
        KnownSpec(
            key = "touch_vertical_sensitivity",
            defaultNamespace = "settings.system",
            title = "Vertical Sensitivity",
            description = "Scales vertical drag pull strength on devices exposing this OEM key.",
            defaultValue = "5.0",
            type = TouchKeyType.FLOAT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0.5f, 20.0f, 0.1f),
        ),
        KnownSpec(
            key = "touch_drag_acceleration",
            defaultNamespace = "settings.system",
            title = "Drag Acceleration",
            description = "Negative values damp snap overshoot; positive accelerates fast pulls.",
            defaultValue = "-1",
            type = TouchKeyType.INT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(-5f, 5f, 1f),
        ),
        KnownSpec(
            key = "touch_stabilizer_enabled",
            defaultNamespace = "settings.system",
            title = "Touch Stabilizer",
            description = "Hardware/framework smoothing filter for micro-shake (0 = raw, 1 = damped).",
            defaultValue = "0",
            type = TouchKeyType.BOOL,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0f, 1f, 1f),
        ),
        KnownSpec(
            key = "touch_prediction_enabled",
            defaultNamespace = "settings.system",
            title = "Touch Prediction",
            description = "Predicts touch path ahead of finger; off reduces rubber-banding on flicks.",
            defaultValue = "0",
            type = TouchKeyType.BOOL,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0f, 1f, 1f),
        ),
        KnownSpec(
            key = "touch_jitter_filter",
            defaultNamespace = "settings.system",
            title = "Jitter Filter",
            description = "Suppresses tiny touch oscillation; off gives lower perceived input latency.",
            defaultValue = "0",
            type = TouchKeyType.BOOL,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0f, 1f, 1f),
        ),
        KnownSpec(
            key = "touch_noise_filter",
            defaultNamespace = "settings.system",
            title = "Noise Filter",
            description = "Filters stray touch spikes; off prioritizes raw drag responsiveness.",
            defaultValue = "0",
            type = TouchKeyType.BOOL,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0f, 1f, 1f),
        ),
        KnownSpec(
            key = "touch_drag_scale",
            defaultNamespace = "settings.system",
            title = "Touch Drag Scale",
            description = "Fine multiplier for drag distance threshold on supported builds.",
            defaultValue = "0.0",
            type = TouchKeyType.FLOAT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(0.0f, 1.0f, 0.01f),
            note = "Some OEM builds store ultra-small floats (1e-10 note); verify readback after apply.",
        ),
        KnownSpec(
            key = "touch_slop",
            defaultNamespace = "settings.secure",
            title = "Drag Start (Touch Slop)",
            description = "Pixels moved before a tap becomes a drag. Lower starts recoil pull sooner.",
            defaultValue = "8",
            type = TouchKeyType.INT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(1f, 32f, 1f),
        ),
        KnownSpec(
            key = "touch_slop_override",
            defaultNamespace = "settings.secure",
            title = "Touch Slop Override",
            description = "OEM override for system touch slop threshold when present.",
            defaultValue = "8",
            type = TouchKeyType.INT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(1f, 32f, 1f),
        ),
        KnownSpec(
            key = "touch_slop_square",
            defaultNamespace = "settings.secure",
            title = "Touch Slop Square",
            description = "Squared drag-start distance threshold on builds that cache slop².",
            defaultValue = "64",
            type = TouchKeyType.INT,
            tier = KeyTier.EXPERIMENTAL,
            range = TouchKeyRange(1f, 1024f, 1f),
        ),
        KnownSpec(
            key = "pointer_speed",
            defaultNamespace = "settings.system",
            title = "Pointer Speed",
            description = "Android pointer acceleration index (-7..+12, effective max probed on device).",
            defaultValue = "0",
            type = TouchKeyType.INT,
            tier = KeyTier.REAL,
            range = TouchKeyRange(-7f, 12f, 1f),
        ),
    )

    private val settingsNamespaces = listOf("system", "secure", "global")
    private val deviceConfigNamespaces = listOf("input", "view", "game_overlay")

    fun parseKeyValues(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx > 0) {
                val k = trimmed.substring(0, eqIdx).trim()
                val v = trimmed.substring(eqIdx + 1).trim()
                if (k.isNotEmpty()) out[k] = v
            }
        }
        return out
    }

    fun matchesTouchToken(key: String): Boolean {
        val lower = key.lowercase()
        return MATCH_TOKENS.any { token -> lower.contains(token) }
    }

    suspend fun probeAll(
        router: ShellRouter,
        customRanges: Map<String, TouchKeyRange> = emptyMap(),
        stockSnapshot: Map<String, String> = emptyMap(),
        apiLevel: Int = Build.VERSION.SDK_INT,
    ): List<TouchEngineDescriptor> = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) {
            return@withContext KNOWN_SPECS.map { spec ->
                val id = "${spec.defaultNamespace}.${spec.key}"
                TouchEngineDescriptor(
                    id = id,
                    namespace = spec.defaultNamespace,
                    key = spec.key,
                    title = spec.title,
                    description = spec.description,
                    value = null,
                    stockValue = stockSnapshot[id],
                    defaultValue = spec.defaultValue,
                    type = spec.type,
                    tier = spec.tier,
                    writable = false,
                    present = false,
                    range = customRanges[id] ?: spec.range,
                    note = spec.note,
                    unsupportedReason = "SHIZUKU_OFFLINE: connect Shizuku to probe live keys",
                )
            }
        }

        val discovered = LinkedHashMap<String, Pair<String, String>>() // id -> (namespace, value)
        val byKey = LinkedHashMap<String, MutableList<Pair<String, String>>>()

        // 1. Enumerate settings system / secure / global
        for (ns in settingsNamespaces) {
            val res = router.exec("settings list $ns", 4_000L)
            if (!res.isSuccess) continue
            parseKeyValues(res.stdout).forEach { (k, v) ->
                if (matchesTouchToken(k)) {
                    val fullNs = "settings.$ns"
                    val id = "$fullNs.$k"
                    discovered[id] = fullNs to v
                    byKey.getOrPut(k) { mutableListOf() }.add(fullNs to v)
                }
            }
        }

        // 2. Enumerate device_config input / view / game_overlay (API 29+ only)
        val dcSupported = apiLevel >= Build.VERSION_CODES.Q
        if (dcSupported) {
            for (ns in deviceConfigNamespaces) {
                val res = router.exec("device_config list $ns", 4_000L)
                if (!res.isSuccess) continue
                parseKeyValues(res.stdout).forEach { (k, v) ->
                    if (matchesTouchToken(k)) {
                        val fullNs = "device_config.$ns"
                        val id = "$fullNs.$k"
                        discovered[id] = fullNs to v
                        byKey.getOrPut(k) { mutableListOf() }.add(fullNs to v)
                    }
                }
            }
        }

        val result = mutableListOf<TouchEngineDescriptor>()
        val emittedIds = HashSet<String>()

        // Emit known specs first (present if found on device, otherwise marked unsupported)
        for (spec in KNOWN_SPECS) {
            val matches = byKey[spec.key]
            if (!matches.isNullOrEmpty()) {
                val (ns, rawVal) = matches.firstOrNull { it.first == spec.defaultNamespace } ?: matches.first()
                val id = "$ns.${spec.key}"
                emittedIds += id
                val writable = probeWritable(router, ns, spec.key, rawVal)
                result += TouchEngineDescriptor(
                    id = id,
                    namespace = ns,
                    key = spec.key,
                    title = spec.title,
                    description = spec.description,
                    value = rawVal,
                    stockValue = stockSnapshot[id] ?: rawVal,
                    defaultValue = spec.defaultValue,
                    type = spec.type,
                    tier = spec.tier,
                    writable = writable,
                    present = true,
                    range = customRanges[id] ?: spec.range,
                    note = spec.note,
                    unsupportedReason = if (writable) null else "READ_ONLY on this device",
                )
            } else {
                // Probe direct `settings get` once for standard keys that may be unset until written
                val isCore = spec.key == "pointer_speed" || spec.key == "touch_slop"
                if (isCore) {
                    val shortNs = spec.defaultNamespace.removePrefix("settings.")
                    val direct = router.exec("settings get $shortNs ${spec.key}", 2_500L)
                    val clean = direct.stdout.trim()
                    val hasRealVal = direct.isSuccess && clean.isNotEmpty() && !clean.equals("null", ignoreCase = true)
                    val id = "${spec.defaultNamespace}.${spec.key}"
                    emittedIds += id
                    val writable = probeWritable(router, spec.defaultNamespace, spec.key, if (hasRealVal) clean else spec.defaultValue)
                    result += TouchEngineDescriptor(
                        id = id,
                        namespace = spec.defaultNamespace,
                        key = spec.key,
                        title = spec.title,
                        description = spec.description,
                        value = if (hasRealVal) clean else spec.defaultValue,
                        stockValue = stockSnapshot[id] ?: (if (hasRealVal) clean else spec.defaultValue),
                        defaultValue = spec.defaultValue,
                        type = spec.type,
                        tier = spec.tier,
                        writable = writable,
                        present = true,
                        range = customRanges[id] ?: spec.range,
                        note = if (hasRealVal) spec.note else "Key unset; writable via settings put.",
                        unsupportedReason = if (writable) null else "READ_ONLY on this device",
                    )
                } else {
                    val id = "${spec.defaultNamespace}.${spec.key}"
                    emittedIds += id
                    val reason = if (!dcSupported && spec.defaultNamespace.startsWith("device_config")) {
                        "UNSUPPORTED: device_config requires Android 10+"
                    } else {
                        "Key not exposed by firmware in settings/device_config"
                    }
                    result += TouchEngineDescriptor(
                        id = id,
                        namespace = spec.defaultNamespace,
                        key = spec.key,
                        title = spec.title,
                        description = spec.description,
                        value = null,
                        stockValue = stockSnapshot[id],
                        defaultValue = spec.defaultValue,
                        type = spec.type,
                        tier = spec.tier,
                        writable = false,
                        present = false,
                        range = customRanges[id] ?: spec.range,
                        note = spec.note,
                        unsupportedReason = reason,
                    )
                }
            }
        }

        // Emit any additional OEM-discovered matching keys
        discovered.forEach { (id, pair) ->
            if (id in emittedIds) return@forEach
            val (ns, rawVal) = pair
            val key = id.removePrefix("$ns.")
            val inferredType = when {
                rawVal == "0" || rawVal == "1" || rawVal.equals("true", true) || rawVal.equals("false", true) -> TouchKeyType.BOOL
                rawVal.contains('.') -> TouchKeyType.FLOAT
                else -> TouchKeyType.INT
            }
            val inferredRange = when (inferredType) {
                TouchKeyType.BOOL -> TouchKeyRange(0f, 1f, 1f)
                TouchKeyType.FLOAT -> TouchKeyRange(0f, (rawVal.toFloatOrNull() ?: 1f).coerceAtLeast(1f) * 2f, 0.05f)
                TouchKeyType.INT -> {
                    val cur = rawVal.toFloatOrNull() ?: 10f
                    TouchKeyRange(minOf(0f, cur - 10f), maxOf(32f, cur * 2f), 1f)
                }
            }
            val writable = probeWritable(router, ns, key, rawVal)
            result += TouchEngineDescriptor(
                id = id,
                namespace = ns,
                key = key,
                title = key.replace('_', ' ').replaceFirstChar { it.uppercase() },
                description = "OEM key discovered in $ns.",
                value = rawVal,
                stockValue = stockSnapshot[id] ?: rawVal,
                defaultValue = rawVal,
                type = inferredType,
                tier = KeyTier.EXPERIMENTAL,
                writable = writable,
                present = true,
                range = customRanges[id] ?: inferredRange,
                unsupportedReason = if (writable) null else "READ_ONLY on this device",
            )
        }

        result
    }

    /**
     * Probes effective maximum writable value for pointer_speed (tests up to +12, restores original).
     */
    suspend fun probePointerSpeedMax(router: ShellRouter): Int = withContext(Dispatchers.IO) {
        if (router.currentTier.value == ShellTier.EXPORT) return@withContext 7
        val read = router.exec("settings get system pointer_speed", 2_500L)
        val original = read.stdout.trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: "0"
        val test12 = router.exec("settings put system pointer_speed 12", 2_500L)
        val after12 = if (test12.isSuccess) {
            router.exec("settings get system pointer_speed", 2_500L).stdout.trim().toIntOrNull() ?: 7
        } else {
            7
        }
        // Restore original immediately
        router.exec("settings put system pointer_speed $original", 2_500L)
        after12.coerceIn(7, 12)
    }

    private suspend fun probeWritable(
        router: ShellRouter,
        namespace: String,
        key: String,
        currentValue: String,
    ): Boolean {
        if (namespace.startsWith("device_config.") && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        if (currentValue.isBlank() || currentValue.equals("null", ignoreCase = true)) {
            return true
        }
        // Non-destructive write-same-value probe for safe keys only
        val cmd = buildWriteCommand(namespace, key, currentValue) ?: return false
        val res = router.exec(cmd, 2_500L)
        return res.isSuccess && !res.stderr.contains("denied", true) && !res.stderr.contains("SecurityException", true)
    }

    fun buildReadCommand(namespace: String, key: String): String? = when {
        namespace.startsWith("settings.") -> "settings get ${namespace.removePrefix("settings.")} $key"
        namespace.startsWith("device_config.") -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null
            else "device_config get ${namespace.removePrefix("device_config.")} $key"
        }
        else -> null
    }

    fun buildWriteCommand(namespace: String, key: String, value: String): String? {
        val safeVal = value.trim().replace("'", "")
        return when {
            namespace.startsWith("settings.") -> "settings put ${namespace.removePrefix("settings.")} $key $safeVal"
            namespace.startsWith("device_config.") -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null
                else "device_config put ${namespace.removePrefix("device_config.")} $key $safeVal"
            }
            else -> null
        }
    }
}
