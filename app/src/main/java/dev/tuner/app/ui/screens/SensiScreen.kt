package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sinasamaki.chroma.dial.Dial
import com.sinasamaki.chroma.dial.DialColors
import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class SensiSliderSpec(
    val id: String,
    val label: String,
    val effectLine: String,
    val min: Float,
    val max: Float,
    val defaultValue: Float,
    val unit: String,
    val tier: KeyTier,
    val namespace: String,
    val key: String,
)

private val SENSI_SPECS = listOf(
    SensiSliderSpec(
        id = "settings.system.pointer_speed",
        label = "Pointer Speed",
        effectLine = "Scales aim movement speed.",
        min = -7f,
        max = 7f,
        defaultValue = 0f,
        unit = "",
        tier = KeyTier.REAL,
        namespace = "settings.system",
        key = "pointer_speed",
    ),
    SensiSliderSpec(
        id = "settings.secure.touch_slop",
        label = "Drag Start / Touch Slop",
        effectLine = "Lower = recoil pull starts sooner; too low = accidental taps.",
        min = 1f,
        max = 32f,
        defaultValue = 8f,
        unit = "px",
        tier = KeyTier.EXPERIMENTAL,
        namespace = "settings.secure",
        key = "touch_slop",
    ),
    SensiSliderSpec(
        id = "settings.secure.long_press_timeout",
        label = "Long Press Delay",
        effectLine = "Faster long-press recognition for scope and hold actions.",
        min = 100f,
        max = 1500f,
        defaultValue = 400f,
        unit = "ms",
        tier = KeyTier.REAL,
        namespace = "settings.secure",
        key = "long_press_timeout",
    ),
)

@Composable
fun SensiScreen(
    registry: RegistryRepository,
    shellRouter: ShellRouter,
    boostEngine: BoostEngine,
    hapticsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val shellTier by shellRouter.currentTier.collectAsStateWithLifecycle()
    val isOnline = shellTier != ShellTier.EXPORT
    val keys by registry.keys.collectAsStateWithLifecycle()
    val stockSnapshot by registry.stockSnapshot.collectAsStateWithLifecycle()
    val boostState by boostEngine.state.collectAsStateWithLifecycle()

    val keyMap = remember(keys) { keys.associateBy { it.id } }

    // Draft numeric values for the 3 core touch/aim settings + Display DPI
    val drafts = remember {
        mutableStateMapOf(
            "settings.system.pointer_speed" to 0f,
            "settings.secure.touch_slop" to 8f,
            "settings.secure.long_press_timeout" to 400f,
        )
    }
    val results = remember { mutableStateMapOf<String, String>() }
    val busyKeys = remember { mutableStateMapOf<String, Boolean>() }

    var dpiValue by remember { mutableFloatStateOf(480f) }
    var dpiStock by remember { mutableStateOf<Float?>(null) }
    var dpiResult by remember { mutableStateOf<String?>(null) }
    var dpiBusy by remember { mutableStateOf(false) }

    var animScaleHalf by remember { mutableStateOf(false) }
    var animResult by remember { mutableStateOf<String?>(null) }
    var animBusy by remember { mutableStateOf(false) }

    var exploreResult by remember { mutableStateOf<String?>(null) }
    var exploreBusy by remember { mutableStateOf(false) }

    var batchStatus by remember { mutableStateOf<String?>(null) }
    var batchBusy by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }

    LaunchedEffect(isOnline) {
        if (isOnline) {
            registry.enumerate()
            val dpiRead = shellRouter.exec("wm density", 3_000L)
            if (dpiRead.isSuccess) {
                val phys = Regex("""Override density:\s*(\d+)""").find(dpiRead.stdout)?.groupValues?.get(1)
                    ?: Regex("""Physical density:\s*(\d+)""").find(dpiRead.stdout)?.groupValues?.get(1)
                val parsed = phys?.toFloatOrNull()
                if (parsed != null) {
                    dpiValue = parsed.coerceIn(420f, 560f)
                    if (dpiStock == null) dpiStock = parsed
                }
            }
            val animRead = shellRouter.exec("settings get global window_animation_scale", 3_000L)
            if (animRead.isSuccess) {
                val v = animRead.stdout.trim().toFloatOrNull()
                if (v != null) animScaleHalf = v <= 0.6f
            }
            boostEngine.checkAccessibility()
        }
    }

    LaunchedEffect(keys) {
        SENSI_SPECS.forEach { spec ->
            val current = keyMap[spec.id]?.currentValue?.toFloatOrNull()
            if (current != null && busyKeys[spec.id] != true) {
                drafts[spec.id] = current.coerceIn(spec.min, spec.max)
            }
        }
    }

    fun descriptorFor(spec: SensiSliderSpec): KeyDescriptor {
        return keyMap[spec.id] ?: KeyDescriptor(
            id = spec.id,
            namespace = spec.namespace,
            key = spec.key,
            currentValue = null,
            defaultValue = spec.defaultValue.roundToInt().toString(),
            valueType = ValueType.INT,
            safeRange = spec.min..spec.max,
            writable = true,
            tier = spec.tier,
            description = spec.effectLine,
            gameEffect = spec.effectLine,
            unsupportedReason = null,
        )
    }

    fun applySingleSetting(spec: SensiSliderSpec, value: Float) {
        if (!isOnline) {
            results[spec.id] = "SHIZUKU OFFLINE — tap banner to unlock"
            return
        }
        val rounded = value.roundToInt().toString()
        val desc = descriptorFor(spec)
        scope.launch {
            busyKeys[spec.id] = true
            try {
                val before = shellRouter.exec(
                    "settings get ${spec.namespace.removePrefix("settings.")} ${spec.key}",
                    3_000L,
                ).stdout.trim().ifBlank { "unset" }
                when (val wr = registry.write(desc, rounded)) {
                    is WriteResult.Success -> {
                        results[spec.id] = "OK ($before→${wr.readBackValue ?: wr.writtenValue})"
                    }
                    is WriteResult.Failed -> results[spec.id] = "FAILED: ${wr.reason}"
                    is WriteResult.Blocked -> results[spec.id] = "FAILED: ${wr.reason}"
                    is WriteResult.ExportLogged -> results[spec.id] = "BACKEND OFFLINE — start Shizuku"
                }
            } finally {
                busyKeys[spec.id] = false
            }
        }
    }

    fun applyDpi(targetDpi: Int) {
        if (!isOnline) {
            dpiResult = "SHIZUKU OFFLINE — tap banner to unlock"
            return
        }
        scope.launch {
            dpiBusy = true
            try {
                val readBefore = shellRouter.exec("wm density", 3_000L).stdout
                val before = Regex("""Override density:\s*(\d+)""").find(readBefore)?.groupValues?.get(1)
                    ?: Regex("""Physical density:\s*(\d+)""").find(readBefore)?.groupValues?.get(1)
                    ?: "stock"
                val writeRes = shellRouter.exec("wm density $targetDpi", 4_000L)
                if (!writeRes.isSuccess) {
                    dpiResult = "FAILED: ${writeRes.stderr.ifBlank { "exit ${writeRes.exitCode}" }.take(60)}"
                    return@launch
                }
                val readAfter = shellRouter.exec("wm density", 3_000L).stdout
                val after = Regex("""Override density:\s*(\d+)""").find(readAfter)?.groupValues?.get(1)
                    ?: targetDpi.toString()
                dpiResult = "OK ($before→$after) · 15s auto-revert"

                // Arm 15-second auto-revert safety guard so wrong DPI never locks the user out
                val dpiDesc = KeyDescriptor(
                    id = "wm.density",
                    namespace = "wm",
                    key = "density",
                    currentValue = after,
                    defaultValue = before,
                    valueType = ValueType.INT,
                    safeRange = 420f..560f,
                    writable = true,
                    tier = KeyTier.REAL,
                    description = "Display density (DPI)",
                    gameEffect = "Scales touch micro-aim precision.",
                    unsupportedReason = null,
                )
                AppGraph.autoRevertGuard.arm(
                    descriptor = dpiDesc,
                    previousValue = if (before == "stock") "reset" else before,
                    writtenValue = targetDpi.toString(),
                    timeoutSeconds = 15,
                )
            } finally {
                dpiBusy = false
            }
        }
    }

    fun applyAnimScale(half: Boolean) {
        if (!isOnline) {
            animResult = "SHIZUKU OFFLINE — tap banner to unlock"
            return
        }
        val target = if (half) "0.5" else "1.0"
        val keys = listOf(
            "window_animation_scale",
            "transition_animation_scale",
            "animator_duration_scale",
        )
        scope.launch {
            animBusy = true
            try {
                var firstBefore: String? = null
                var firstAfter: String? = null
                var failureReason: String? = null
                keys.forEachIndexed { idx, key ->
                    val desc = KeyDescriptor(
                        id = "settings.global.$key",
                        namespace = "settings.global",
                        key = key,
                        valueType = ValueType.FLOAT,
                        currentValue = null,
                        defaultValue = "1.0",
                        safeRange = 0f..2f,
                        writable = true,
                        tier = KeyTier.REAL,
                        description = "Global UI animation scale ($key)",
                        gameEffect = "Reduces transition delay between screens.",
                        unsupportedReason = null,
                    )
                    when (val res = registry.write(desc, target, triggerAutoRevert = false)) {
                        is WriteResult.Success -> {
                            if (idx == 0) {
                                firstBefore = res.previousValue ?: "1.0"
                                firstAfter = res.readBackValue ?: target
                            }
                        }
                        is WriteResult.Failed -> failureReason = res.reason
                        is WriteResult.Blocked -> failureReason = res.reason
                        is WriteResult.ExportLogged -> failureReason = "SHIZUKU_OFFLINE"
                    }
                }
                if (failureReason == null) {
                    animScaleHalf = half
                    animResult = "OK (${firstBefore ?: "1.0"}→${firstAfter ?: target})"
                } else {
                    animResult = "FAILED: $failureReason"
                }
            } finally {
                animBusy = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
            .testTag("sensi_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top quick actions: APPLY ALL / RESET STOCK
        Panel(glow = isOnline) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "TOUCH & AIM",
                    trailing = {
                        MonoText(
                            text = if (isOnline) "LIVE" else "OFFLINE",
                            style = TunerType.monoSmall,
                            color = if (isOnline) TunerColors.accent else TunerColors.warn,
                        )
                    },
                )
                MonoText(
                    text = "Adjust aim feel for Free Fire. Every write reads back the real Android value.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = if (batchBusy) "APPLYING..." else "APPLY ALL",
                        accent = true,
                        enabled = isOnline && !batchBusy,
                        onClick = {
                            scope.launch {
                                batchBusy = true
                                batchStatus = "Applying sensitivity settings..."
                                var okCount = 0
                                try {
                                    SENSI_SPECS.forEach { spec ->
                                        val value = (drafts[spec.id] ?: spec.defaultValue).roundToInt().toString()
                                        val before = shellRouter.exec(
                                            "settings get ${spec.namespace.removePrefix("settings.")} ${spec.key}",
                                            3_000L,
                                        ).stdout.trim().ifBlank { "unset" }
                                        when (val wr = registry.write(descriptorFor(spec), value)) {
                                            is WriteResult.Success -> {
                                                okCount++
                                                results[spec.id] = "OK ($before→${wr.readBackValue ?: wr.writtenValue})"
                                            }
                                            is WriteResult.Failed -> results[spec.id] = "FAILED: ${wr.reason}"
                                            is WriteResult.Blocked -> results[spec.id] = "FAILED: ${wr.reason}"
                                            is WriteResult.ExportLogged -> results[spec.id] = "OFFLINE"
                                        }
                                    }
                                    batchStatus = "APPLY ALL: $okCount/${SENSI_SPECS.size} OK"
                                } finally {
                                    batchBusy = false
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sensi_apply_all_button"),
                    )
                    TunerButton(
                        label = "RESET STOCK",
                        enabled = isOnline && !batchBusy,
                        onClick = {
                            scope.launch {
                                batchBusy = true
                                try {
                                    val res = boostEngine.restoreAll()
                                    val okCount = res.count { it.ok }
                                    batchStatus = "RESET STOCK: $okCount/${res.size} OK"
                                    dpiResult = "OK (reset to stock)"
                                    animScaleHalf = false
                                    animResult = "OK (→1.0)"
                                    registry.enumerate()
                                } finally {
                                    batchBusy = false
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sensi_reset_stock_button"),
                    )
                }
                batchStatus?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.contains("FAILED")) TunerColors.danger else TunerColors.accent,
                    )
                }
            }
        }

        // Primary rotary dial controls (Pointer Speed, Drag Start / Touch Slop)
        val primarySpecs = remember { SENSI_SPECS.filter { it.key != "long_press_timeout" } }
        val extraSpecs = remember { SENSI_SPECS.filter { it.key == "long_press_timeout" } }

        primarySpecs.forEach { spec ->
            val currentVal = drafts[spec.id] ?: spec.defaultValue
            val stockVal = stockSnapshot[spec.id]?.toFloatOrNull()
            val statusText = results[spec.id]
            val isBusy = busyKeys[spec.id] == true
            val disabledReason = if (!isOnline) "Shizuku offline — tap banner" else null

            Panel(
                glow = isOnline && !isBusy,
                modifier = Modifier.testTag("sensi_card_${spec.key}"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val dialEnabled = isOnline && !isBusy
                    val haptics = LocalHapticFeedback.current
                    val sweep = 270f
                    val rangeSpan = (spec.max - spec.min).coerceAtLeast(1f)
                    val currentFraction = ((currentVal - spec.min) / rangeSpan).coerceIn(0f, 1f)
                    val currentDegree = currentFraction * sweep
                    val accentColor = when {
                        !dialEnabled -> TunerColors.graphGhost
                        spec.tier == KeyTier.EXPERIMENTAL -> TunerColors.warn
                        else -> TunerColors.accent
                    }

                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .semantics {
                                contentDescription =
                                    "${spec.label}: ${currentVal.roundToInt()}${spec.unit}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Dial(
                            degree = currentDegree,
                            onDegreeChange = { deg ->
                                if (dialEnabled) {
                                    val snapped = (spec.min + (deg / sweep).coerceIn(0f, 1f) * rangeSpan)
                                        .roundToInt()
                                        .toFloat()
                                        .coerceIn(spec.min, spec.max)
                                    val prev = (drafts[spec.id] ?: spec.defaultValue).roundToInt()
                                    if (snapped.roundToInt() != prev) {
                                        drafts[spec.id] = snapped
                                        if (hapticsEnabled) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("sensi_dial_${spec.key}"),
                            startDegrees = 225f,
                            sweepDegrees = sweep,
                            onDegreeChangeFinished = {
                                if (dialEnabled) {
                                    val finalVal = drafts[spec.id] ?: currentVal
                                    applySingleSetting(spec, finalVal)
                                }
                            },
                            valueRange = spec.min..spec.max,
                            enabled = dialEnabled,
                            colors = DialColors.default(
                                inactiveTrackColor = TunerColors.line,
                                activeTrackColor = accentColor,
                                thumbColor = TunerColors.bg,
                                thumbStrokeColor = accentColor,
                                inactiveTickColor = TunerColors.graphGhost,
                                activeTickColor = accentColor.copy(alpha = 0.85f),
                            ),
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            MonoText(
                                text = currentVal.roundToInt().toString(),
                                style = TunerType.value14.copy(fontWeight = FontWeight.Bold),
                                color = if (dialEnabled) TunerColors.textPrimary else TunerColors.textMuted,
                            )
                            if (spec.unit.isNotEmpty()) {
                                MonoText(
                                    text = spec.unit,
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textMuted,
                                )
                            } else if (stockVal != null) {
                                MonoText(
                                    text = "S:${stockVal.roundToInt()}",
                                    style = TunerType.monoSmall,
                                    color = TunerColors.textMuted,
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = spec.label.uppercase(),
                                style = TunerType.value13,
                                color = TunerColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.5.dp,
                                    color = TunerColors.accent,
                                )
                            } else {
                                TierChip(tier = spec.tier)
                            }
                        }
                        MonoText(
                            text = spec.effectLine,
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                        HairSlider(
                            value = currentVal,
                            range = spec.min..spec.max,
                            onValueChange = { v -> drafts[spec.id] = v },
                            defaultValue = spec.defaultValue,
                            enabled = isOnline && !isBusy,
                            isInteger = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = "NOW: ${currentVal.roundToInt()}${spec.unit}" +
                                    if (stockVal != null) " · STK:${stockVal.roundToInt()}" else "",
                                style = TunerType.monoSmall,
                                color = TunerColors.accent,
                                modifier = Modifier.weight(1f),
                            )
                            TunerButton(
                                label = "SET",
                                enabled = isOnline && !isBusy,
                                onClick = { applySingleSetting(spec, currentVal) },
                            )
                        }
                        val feedback = statusText ?: disabledReason
                        if (feedback != null) {
                            MonoText(
                                text = feedback,
                                style = TunerType.monoSmall,
                                color = when {
                                    feedback.startsWith("OK") -> TunerColors.accent
                                    feedback.startsWith("FAILED") -> TunerColors.danger
                                    else -> TunerColors.warn
                                },
                            )
                        }
                    }
                }
            }
        }

        // Display DPI (with 15s auto-revert safety guard)
        Panel(modifier = Modifier.testTag("sensi_card_dpi")) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "DISPLAY DPI (WM DENSITY)",
                        style = TunerType.value13,
                        color = TunerColors.textPrimary,
                    )
                    if (dpiBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.5.dp,
                            color = TunerColors.accent,
                        )
                    } else {
                        TierChip(tier = KeyTier.REAL)
                    }
                }
                MonoText(
                    text = "Higher DPI gives finer micro-aim. Auto-reverts after 15s if you don't tap KEEP.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                HairSlider(
                    value = dpiValue,
                    range = 420f..560f,
                    onValueChange = { dpiValue = it },
                    defaultValue = dpiStock ?: 480f,
                    enabled = isOnline && !dpiBusy,
                    isInteger = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "${dpiValue.roundToInt()} dpi" +
                            if (dpiStock != null) " (stock ${dpiStock!!.roundToInt()})" else "",
                        style = TunerType.value13,
                        color = TunerColors.accent,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "APPLY DPI",
                        accent = true,
                        enabled = isOnline && !dpiBusy,
                        onClick = { applyDpi(dpiValue.roundToInt()) },
                        modifier = Modifier.testTag("apply_dpi_button"),
                    )
                    TunerButton(
                        label = "RESET",
                        enabled = isOnline && !dpiBusy,
                        onClick = {
                            scope.launch {
                                dpiBusy = true
                                try {
                                    val r = shellRouter.exec("wm density reset", 4_000L)
                                    dpiResult = if (r.isSuccess) "OK (reset to physical)" else "FAILED: ${r.stderr.take(50)}"
                                } finally {
                                    dpiBusy = false
                                }
                            }
                        },
                    )
                }
                dpiResult?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                    )
                }
            }
        }

        // Expandable MORE section for Long Press Delay & UI Animation Scale
        TunerButton(
            label = if (showMore) "[ - LESS ]" else "[ + MORE: LONG PRESS & ANIMATIONS ]",
            accent = showMore,
            onClick = { showMore = !showMore },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sensi_more_toggle"),
        )

        if (showMore) {
            extraSpecs.forEach { spec ->
                val currentVal = drafts[spec.id] ?: spec.defaultValue
                val stockVal = stockSnapshot[spec.id]?.toFloatOrNull()
                val statusText = results[spec.id]
                val isBusy = busyKeys[spec.id] == true
                Panel(modifier = Modifier.testTag("sensi_card_${spec.key}")) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = spec.label.uppercase(),
                                style = TunerType.value13,
                                color = TunerColors.textPrimary,
                            )
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.5.dp,
                                    color = TunerColors.accent,
                                )
                            } else {
                                TierChip(tier = spec.tier)
                            }
                        }
                        MonoText(
                            text = spec.effectLine,
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                        HairSlider(
                            value = currentVal,
                            range = spec.min..spec.max,
                            onValueChange = { v -> drafts[spec.id] = v },
                            defaultValue = spec.defaultValue,
                            enabled = isOnline && !isBusy,
                            isInteger = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = "NOW: ${currentVal.roundToInt()}${spec.unit}" +
                                    if (stockVal != null) " · STK:${stockVal.roundToInt()}" else "",
                                style = TunerType.monoSmall,
                                color = TunerColors.accent,
                                modifier = Modifier.weight(1f),
                            )
                            TunerButton(
                                label = "SET",
                                enabled = isOnline && !isBusy,
                                onClick = { applySingleSetting(spec, currentVal) },
                            )
                        }
                        statusText?.let { feedback ->
                            MonoText(
                                text = feedback,
                                style = TunerType.monoSmall,
                                color = when {
                                    feedback.startsWith("OK") -> TunerColors.accent
                                    feedback.startsWith("FAILED") -> TunerColors.danger
                                    else -> TunerColors.warn
                                },
                            )
                        }
                    }
                }
            }

            // UI Animation Scale (0.5x / 1.0x)
            Panel(modifier = Modifier.testTag("sensi_card_anim")) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(
                            text = "UI ANIMATION SCALE",
                            style = TunerType.value13,
                            color = TunerColors.textPrimary,
                        )
                        if (animBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.5.dp,
                                color = TunerColors.accent,
                            )
                        } else {
                            TierChip(tier = KeyTier.REAL)
                        }
                    }
                    MonoText(
                        text = "0.5x makes menus and scope transitions snappier on 2GB RAM.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RectOptionButton(
                            label = "0.5x FAST",
                            active = animScaleHalf,
                            enabled = isOnline && !animBusy,
                            onClick = { applyAnimScale(true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("anim_half_button"),
                        )
                        RectOptionButton(
                            label = "1.0x STOCK",
                            active = !animScaleHalf,
                            enabled = isOnline && !animBusy,
                            onClick = { applyAnimScale(false) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("anim_stock_button"),
                        )
                    }
                    animResult?.let { msg ->
                        MonoText(
                            text = msg,
                            style = TunerType.monoSmall,
                            color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                        )
                    }
                }
            }
        }

        // Touch Exploration toggle + Accessibility Check card
        Panel(modifier = Modifier.testTag("sensi_card_accessibility")) {
            val a11y = boostState.a11y
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "ACCESSIBILITY & TOUCH EXPLORE",
                    trailing = {
                        MonoText(
                            text = "${a11y.activeServices.size} ACTIVE",
                            style = TunerType.monoSmall,
                            color = if (a11y.activeServices.isEmpty()) TunerColors.accent else TunerColors.warn,
                        )
                    },
                )
                MonoText(
                    text = "Extra accessibility services or Touch Exploration can add drag delay. Check active services here — this app never clears your service list automatically.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(
                        text = "Touch Exploration: ${if (a11y.touchExplorationOn) "ON" else "OFF"}",
                        style = TunerType.value13,
                        color = if (a11y.touchExplorationOn) TunerColors.warn else TunerColors.accent,
                        modifier = Modifier.weight(1f),
                    )
                    if (exploreBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.5.dp,
                            color = TunerColors.accent,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RectOptionButton(
                        label = "ON",
                        active = a11y.touchExplorationOn,
                        enabled = isOnline && !exploreBusy,
                        onClick = {
                            scope.launch {
                                exploreBusy = true
                                try {
                                    exploreResult = boostEngine.setTouchExploration(true)
                                } finally {
                                    exploreBusy = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    RectOptionButton(
                        label = "OFF",
                        active = !a11y.touchExplorationOn,
                        enabled = isOnline && !exploreBusy,
                        onClick = {
                            scope.launch {
                                exploreBusy = true
                                try {
                                    exploreResult = boostEngine.setTouchExploration(false)
                                } finally {
                                    exploreBusy = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TunerButton(
                        label = "DISABLE TOUCH EXPLORATION",
                        accent = a11y.touchExplorationOn,
                        enabled = isOnline && !exploreBusy,
                        onClick = {
                            scope.launch {
                                exploreBusy = true
                                try {
                                    exploreResult = boostEngine.setTouchExploration(false)
                                } finally {
                                    exploreBusy = false
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("disable_touch_explore_button"),
                    )
                }
                TunerButton(
                    label = "CHECK ACCESSIBILITY",
                    enabled = isOnline,
                    onClick = {
                        scope.launch {
                            boostEngine.checkAccessibility()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("check_accessibility_button"),
                )
                exploreResult?.let { msg ->
                    MonoText(
                        text = msg,
                        style = TunerType.monoSmall,
                        color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                    )
                }
                HairlineDivider(color = TunerColors.line)
                MonoText(
                    text = "Status: ${a11y.statusText}",
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                )
                if (a11y.activeServices.isEmpty()) {
                    MonoText(
                        text = "No extra accessibility services enabled.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                } else {
                    a11y.activeServices.forEach { svc ->
                        MonoText(
                            text = "• $svc",
                            style = TunerType.monoSmall,
                            color = TunerColors.warn,
                        )
                    }
                }
            }
        }

        // Verbatim compliance note
        Panel(
            borderColor = TunerColors.line,
            modifier = Modifier.testTag("sensi_compliance_panel"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
internal fun SensiOfflineBanner() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(TunerColors.warn.copy(alpha = 0.14f))
            .border(1.dp, TunerColors.warn, RoundedCornerShape(2.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("offline_start_shizuku_banner"),
    ) {
        MonoText(
            text = "SHIZUKU OFFLINE — tap to unlock",
            style = TunerType.label11,
            color = TunerColors.warn,
        )
    }
}

@Composable
internal fun RectOptionButton(
    label: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(2.dp)
    val bg = when {
        !enabled -> TunerColors.bg.copy(alpha = 0.55f)
        active -> TunerColors.accent.copy(alpha = 0.14f)
        else -> TunerColors.surface
    }
    val border = when {
        !enabled -> TunerColors.line.copy(alpha = 0.45f)
        active -> TunerColors.accent
        else -> TunerColors.line
    }
    val fg: Color = when {
        !enabled -> TunerColors.textMuted.copy(alpha = 0.5f)
        active -> TunerColors.accent
        else -> TunerColors.textPrimary
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = if (active) TunerColors.bg.copy(alpha = 0.25f) else TunerColors.accent.copy(alpha = 0.2f)),
                onClick = onClick,
            )
            .semantics { contentDescription = "$label ${if (active) "selected" else ""}" }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = label,
            style = TunerType.label11,
            color = fg,
            maxLines = 1,
        )
    }
}
