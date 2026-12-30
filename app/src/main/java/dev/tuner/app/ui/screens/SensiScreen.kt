package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.boost.BoostEngine
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.registry.KeyDescriptor
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.registry.ValueType
import dev.tuner.app.core.registry.WriteResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.touch.GyroAssistService
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.ThermalBanner
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.glass.GlassTier
import dev.tuner.app.ui.glass.LiquidGlassButton
import dev.tuner.app.ui.glass.LiquidGlassCard
import dev.tuner.app.ui.glass.LiquidGlassCollapsibleCard
import dev.tuner.app.ui.glass.LiquidGlassKnob
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.glass.LiquidGlassSlider
import dev.tuner.app.ui.glass.LocalGlassTier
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
        effectLine = "Aim speed (-7..+12 probed)",
        min = -7f,
        max = 12f,
        defaultValue = 0f,
        unit = "",
        tier = KeyTier.REAL,
        namespace = "settings.system",
        key = "pointer_speed",
    ),
    SensiSliderSpec(
        id = "settings.secure.touch_slop",
        label = "Touch Slop",
        effectLine = "Drag start threshold (px)",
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
    val touchEngineState by AppGraph.touchEngineRepository.state.collectAsStateWithLifecycle()
    val gyroState by GyroAssistService.runtimeState.collectAsStateWithLifecycle()
    val glassTier = LocalGlassTier.current

    val keyMap = remember(keys) { keys.associateBy { it.id } }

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

    var expandMore by remember { mutableStateOf(false) }
    var expandTouchEngine by remember { mutableStateOf(false) }
    var expandGyro by remember { mutableStateOf(false) }
    var expandA11y by remember { mutableStateOf(false) }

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
            AppGraph.touchEngineRepository.probe()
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
            results[spec.id] = "SHIZUKU OFFLINE"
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
                    is WriteResult.ExportLogged -> results[spec.id] = "OFFLINE"
                }
            } finally {
                busyKeys[spec.id] = false
            }
        }
    }

    fun applyDpi(targetDpi: Int) {
        if (!isOnline) {
            dpiResult = "SHIZUKU OFFLINE"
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
                    dpiResult = "FAILED: ${writeRes.stderr.ifBlank { "exit ${writeRes.exitCode}" }.take(40)}"
                    return@launch
                }
                val readAfter = shellRouter.exec("wm density", 3_000L).stdout
                val after = Regex("""Override density:\s*(\d+)""").find(readAfter)?.groupValues?.get(1)
                    ?: targetDpi.toString()
                dpiResult = "OK ($before→$after) · 15s"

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
            animResult = "SHIZUKU OFFLINE"
            return
        }
        val target = if (half) "0.5" else "1.0"
        val animKeys = listOf(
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
                animKeys.forEachIndexed { idx, key ->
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

    val pointerSpec = remember { SENSI_SPECS[0] }
    val slopSpec = remember { SENSI_SPECS[1] }
    val longPressSpec = remember { SENSI_SPECS[2] }
    val a11y = boostState.a11y

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("sensi_screen"),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val thermalState by AppGraph.thermalGuard.state.collectAsStateWithLifecycle()
            ThermalBanner(snapshot = thermalState)

            // Quick pinned keys
            QuickPinnedKeysSection(
                repo = AppGraph.touchEngineRepository,
                isOnline = isOnline,
            )

            // 2-column primary rotary knobs grid (140dp Canvas dials)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SensiKnobGridCard(
                    spec = pointerSpec,
                    value = drafts[pointerSpec.id] ?: pointerSpec.defaultValue,
                    stockValue = stockSnapshot[pointerSpec.id]?.toFloatOrNull(),
                    isOnline = isOnline,
                    isBusy = busyKeys[pointerSpec.id] == true,
                    statusText = results[pointerSpec.id],
                    hapticsEnabled = hapticsEnabled,
                    onValueChange = { drafts[pointerSpec.id] = it },
                    onCommit = { applySingleSetting(pointerSpec, drafts[pointerSpec.id] ?: pointerSpec.defaultValue) },
                    modifier = Modifier.weight(1f),
                )
                SensiKnobGridCard(
                    spec = slopSpec,
                    value = drafts[slopSpec.id] ?: slopSpec.defaultValue,
                    stockValue = stockSnapshot[slopSpec.id]?.toFloatOrNull(),
                    isOnline = isOnline,
                    isBusy = busyKeys[slopSpec.id] == true,
                    statusText = results[slopSpec.id],
                    hapticsEnabled = hapticsEnabled,
                    onValueChange = { drafts[slopSpec.id] = it },
                    onCommit = { applySingleSetting(slopSpec, drafts[slopSpec.id] ?: slopSpec.defaultValue) },
                    modifier = Modifier.weight(1f),
                )
            }

            // 2-column row 2: Display DPI slider card + Touch Exploration toggle card
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // DPI glass card
                LiquidGlassCard(
                    glow = isOnline && !dpiBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sensi_card_dpi"),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = "DPI",
                                style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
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
                            text = "${dpiValue.roundToInt()}",
                            style = TunerType.value14.copy(fontWeight = FontWeight.Bold),
                            color = TunerColors.accent,
                        )
                        MonoText(
                            text = if (dpiStock != null) "STK ${dpiStock!!.roundToInt()} · 15s guard" else "420–560 · 15s guard",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LiquidGlassSlider(
                            value = dpiValue,
                            range = 420f..560f,
                            defaultValue = dpiStock ?: 480f,
                            enabled = isOnline && !dpiBusy,
                            isInteger = true,
                            onValueChange = { dpiValue = it },
                        )
                        LiquidGlassButton(
                            label = "APPLY DPI",
                            accent = true,
                            enabled = isOnline && !dpiBusy,
                            minHeight = 48.dp,
                            onClick = { applyDpi(dpiValue.roundToInt()) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apply_dpi_button"),
                        )
                        dpiResult?.let { msg ->
                            MonoText(
                                text = msg,
                                style = TunerType.monoSmall,
                                color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Touch Exploration glass card
                LiquidGlassCard(
                    glow = a11y.touchExplorationOn,
                    glowColor = TunerColors.warn,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sensi_card_touch_explore"),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = "EXPLORE",
                                style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                                color = TunerColors.textPrimary,
                            )
                            if (exploreBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.5.dp,
                                    color = TunerColors.accent,
                                )
                            } else {
                                LiquidGlassPill(
                                    active = a11y.touchExplorationOn,
                                    tint = if (a11y.touchExplorationOn) TunerColors.warn else TunerColors.accent,
                                    horizontalPadding = 6.dp,
                                    verticalPadding = 2.dp,
                                ) {
                                    MonoText(
                                        text = if (a11y.touchExplorationOn) "ON" else "OFF",
                                        style = TunerType.monoSmall,
                                        color = if (a11y.touchExplorationOn) TunerColors.warn else TunerColors.accent,
                                    )
                                }
                            }
                        }
                        MonoText(
                            text = "Touch Exploration",
                            style = TunerType.value13,
                            color = TunerColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MonoText(
                            text = "OFF avoids drag lag.",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                            maxLines = 2,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LiquidGlassButton(
                            label = if (a11y.touchExplorationOn) "TURN OFF" else "OFF (OK)",
                            accent = !a11y.touchExplorationOn,
                            filledAccent = a11y.touchExplorationOn,
                            enabled = isOnline && !exploreBusy,
                            minHeight = 52.dp,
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
                                .fillMaxWidth()
                                .testTag("disable_touch_explore_button"),
                        )
                        LiquidGlassButton(
                            label = "TURN ON",
                            enabled = isOnline && !exploreBusy,
                            minHeight = 48.dp,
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
                            modifier = Modifier.fillMaxWidth(),
                        )
                        exploreResult?.let { msg ->
                            MonoText(
                                text = msg,
                                style = TunerType.monoSmall,
                                color = if (msg.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Collapsible: Long Press & Animations
            LiquidGlassCollapsibleCard(
                title = "Long Press & Animations",
                badge = if (animScaleHalf) "0.5x" else "1.0x",
                expanded = expandMore,
                onToggle = { expandMore = !expandMore },
                modifier = Modifier.testTag("sensi_more_toggle"),
            ) {
                val currentVal = drafts[longPressSpec.id] ?: longPressSpec.defaultValue
                val stockVal = stockSnapshot[longPressSpec.id]?.toFloatOrNull()
                val isBusy = busyKeys[longPressSpec.id] == true
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(text = longPressSpec.label.uppercase(), style = TunerType.value13, color = TunerColors.textPrimary)
                        TierChip(tier = longPressSpec.tier)
                    }
                    MonoText(text = longPressSpec.effectLine, style = TunerType.monoSmall, color = TunerColors.textMuted)
                    LiquidGlassSlider(
                        value = currentVal,
                        range = longPressSpec.min..longPressSpec.max,
                        defaultValue = longPressSpec.defaultValue,
                        enabled = isOnline && !isBusy,
                        isInteger = true,
                        onValueChange = { drafts[longPressSpec.id] = it },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(
                            text = "NOW: ${currentVal.roundToInt()}ms" + if (stockVal != null) " · STK:${stockVal.roundToInt()}" else "",
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                        )
                        LiquidGlassButton(
                            label = if (isBusy) "..." else "SET",
                            accent = true,
                            enabled = isOnline && !isBusy,
                            minHeight = 48.dp,
                            onClick = { applySingleSetting(longPressSpec, currentVal) },
                        )
                    }
                    results[longPressSpec.id]?.let { feedback ->
                        MonoText(
                            text = feedback,
                            style = TunerType.monoSmall,
                            color = if (feedback.startsWith("OK")) TunerColors.accent else TunerColors.danger,
                        )
                    }
                }
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonoText(text = "UI ANIMATION SCALE", style = TunerType.value13, color = TunerColors.textPrimary)
                        if (animBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = TunerColors.accent)
                        } else {
                            TierChip(tier = KeyTier.REAL)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RectOptionButton(
                            label = "0.5x FAST",
                            active = animScaleHalf,
                            enabled = isOnline && !animBusy,
                            onClick = { applyAnimScale(true) },
                            modifier = Modifier.weight(1f).testTag("anim_half_button"),
                        )
                        RectOptionButton(
                            label = "1.0x STOCK",
                            active = !animScaleHalf,
                            enabled = isOnline && !animBusy,
                            onClick = { applyAnimScale(false) },
                            modifier = Modifier.weight(1f).testTag("anim_stock_button"),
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

            // Collapsible: TOUCH ENGINE (HIDDEN)
            LiquidGlassCollapsibleCard(
                title = "Touch Engine (Hidden)",
                badge = "${touchEngineState.presentKeys.size} LIVE",
                badgeColor = if (touchEngineState.presentKeys.isNotEmpty()) TunerColors.accent else TunerColors.warn,
                expanded = expandTouchEngine,
                onToggle = { expandTouchEngine = !expandTouchEngine },
                modifier = Modifier.testTag("touch_engine_collapsible"),
            ) {
                TouchEngineSection(
                    repo = AppGraph.touchEngineRepository,
                    presetStore = AppGraph.touchPresetStore,
                    isOnline = isOnline,
                )
            }

            // Collapsible: GYRO ASSIST
            LiquidGlassCollapsibleCard(
                title = "Gyro Assist",
                badge = if (!gyroState.hasGyro) "NO_GYRO" else if (gyroState.running) "ACTIVE" else "OFF",
                badgeColor = when {
                    !gyroState.hasGyro -> TunerColors.danger
                    gyroState.running -> TunerColors.accent
                    else -> TunerColors.textMuted
                },
                glow = gyroState.running,
                expanded = expandGyro,
                onToggle = { expandGyro = !expandGyro },
                modifier = Modifier.testTag("gyro_assist_collapsible"),
            ) {
                GyroAssistSection()
            }

            // Collapsible: ACCESSIBILITY
            LiquidGlassCollapsibleCard(
                title = "Accessibility Check",
                badge = "${a11y.activeServices.size} ACTIVE",
                badgeColor = if (a11y.activeServices.isEmpty()) TunerColors.accent else TunerColors.warn,
                expanded = expandA11y,
                onToggle = { expandA11y = !expandA11y },
                modifier = Modifier.testTag("sensi_card_accessibility"),
            ) {
                MonoText(
                    text = "Extra accessibility services can add drag delay. This app never clears your service list automatically.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                LiquidGlassButton(
                    label = "CHECK ACCESSIBILITY",
                    enabled = isOnline,
                    minHeight = 52.dp,
                    onClick = { scope.launch { boostEngine.checkAccessibility() } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("check_accessibility_button"),
                )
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

            // Verbatim compliance note
            LiquidGlassCard(modifier = Modifier.testTag("sensi_compliance_panel")) {
                MonoText(
                    text = INPUT_SHAPER_COMPLIANCE_TEXT,
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
            }
        }

        // Sticky glass bottom action bar: [APPLY ALL] [RESET STOCK] (never overlaps scroll content)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            LiquidGlassCard(
                cornerRadius = 18.dp,
                contentPadding = 10.dp,
                backgroundColor = if (glassTier == GlassTier.OFF) TunerColors.surfaceSolid else TunerColors.glassBottom.copy(alpha = 0.90f),
                glow = isOnline,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    batchStatus?.let { msg ->
                        MonoText(
                            text = msg,
                            style = TunerType.monoSmall,
                            color = if (msg.contains("FAILED")) TunerColors.danger else TunerColors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LiquidGlassButton(
                            label = if (batchBusy) "APPLYING..." else "APPLY ALL",
                            filledAccent = isOnline && !batchBusy,
                            enabled = isOnline && !batchBusy,
                            minHeight = 52.dp,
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
                        LiquidGlassButton(
                            label = "RESET STOCK",
                            enabled = isOnline && !batchBusy,
                            minHeight = 52.dp,
                            onClick = {
                                scope.launch {
                                    batchBusy = true
                                    try {
                                        val res = boostEngine.restoreAll()
                                        val okCount = res.count { it.ok }
                                        batchStatus = "RESET STOCK: $okCount/${res.size} OK"
                                        dpiResult = "OK (stock)"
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
                }
            }
        }
    }
}

@Composable
private fun SensiKnobGridCard(
    spec: SensiSliderSpec,
    value: Float,
    stockValue: Float?,
    isOnline: Boolean,
    isBusy: Boolean,
    statusText: String?,
    hapticsEnabled: Boolean,
    onValueChange: (Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = isOnline && !isBusy
    val accentCol = if (spec.tier == KeyTier.EXPERIMENTAL) TunerColors.warn else TunerColors.accent

    LiquidGlassCard(
        glow = enabled,
        glowColor = accentCol,
        modifier = modifier.testTag("sensi_card_${spec.key}"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = spec.label.uppercase(),
                    style = TunerType.label11.copy(fontWeight = FontWeight.Bold),
                    color = TunerColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.5.dp,
                        color = accentCol,
                    )
                } else {
                    TierChip(tier = spec.tier)
                }
            }

            LiquidGlassKnob(
                value = value,
                range = spec.min..spec.max,
                defaultValue = spec.defaultValue,
                unit = spec.unit,
                stockText = stockValue?.let { "STK ${it.roundToInt()}" },
                enabled = enabled,
                hapticsEnabled = hapticsEnabled,
                accentColor = accentCol,
                dialSize = 140.dp,
                contentDescriptionText = "${spec.label}: ${value.roundToInt()}${spec.unit}",
                onValueChange = onValueChange,
                onValueChangeFinished = onCommit,
                modifier = Modifier.testTag("sensi_dial_${spec.key}"),
            )

            MonoText(
                text = spec.effectLine,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val feedback = statusText ?: if (!isOnline) "OFFLINE" else "RANGE ${spec.min.roundToInt()}..${spec.max.roundToInt()}"
            MonoText(
                text = feedback,
                style = TunerType.monoSmall,
                color = when {
                    feedback.startsWith("OK") -> TunerColors.accent
                    feedback.startsWith("FAILED") -> TunerColors.danger
                    !isOnline -> TunerColors.warn
                    else -> TunerColors.textMuted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SensiOfflineBanner() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(TunerColors.warn.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .border(1.dp, TunerColors.warn, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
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
    LiquidGlassButton(
        label = label,
        onClick = onClick,
        enabled = enabled,
        accent = active,
        filledAccent = false,
        cornerRadius = 12.dp,
        minHeight = 52.dp,
        modifier = modifier,
    )
}
