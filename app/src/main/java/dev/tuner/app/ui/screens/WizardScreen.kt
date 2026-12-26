package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.compat.AccessibilityCompat
import dev.tuner.app.core.compat.BootstrapStep
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.compat.ShizukuBootstrap
import dev.tuner.app.core.shell.UnlockManager
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

/**
 * First-run Android version compatibility setup wizard (route "wizard").
 * Walks through ShizukuBootstrap.bootstrapPlan(caps) one step at a time with copy buttons and deep links.
 */
@Composable
fun WizardScreen(
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val caps by AppGraph.capabilities.collectAsStateWithLifecycle()
    val unlockState by AppGraph.unlockManager.state.collectAsStateWithLifecycle()
    val plan = remember(caps) { ShizukuBootstrap.bootstrapPlan(caps) }
    var stepIndex by remember(plan) { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    val safeIdx = stepIndex.coerceIn(0, (plan.lastIndex).coerceAtLeast(0))
    val current = plan.getOrNull(safeIdx)
    val oemHint = remember { OverlayCompat.oemHintFor() }
    val restrictedHint = remember(caps.apiLevel) { AccessibilityCompat.restrictedSettingsHint(caps.apiLevel) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_wizard"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SectionHeader(
            title = "SETUP WIZARD // API ${caps.apiLevel}",
            trailing = {
                MonoText(
                    text = "STEP ${safeIdx + 1}/${plan.size}",
                    style = TunerType.monoSmall,
                    color = TunerColors.accent,
                )
            },
        )

        // Live capability status matrix
        Panel(contentPadding = 10.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(title = "CAPABILITIES")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(text = "ROOT", on = caps.hasRoot)
                    StatusBadge(text = "SHIZUKU", on = caps.hasShizuku)
                    StatusBadge(text = "OVERLAY", on = caps.hasOverlay)
                    StatusBadge(text = "A11Y", on = caps.hasAccessibility)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(text = "NOTIF", on = caps.hasNotifications)
                    StatusBadge(text = "DEV_CFG", on = caps.deviceConfigAvailable)
                    StatusBadge(text = "DND", on = caps.draganddropAvailable)
                }
            }
        }

        // Active BootstrapStep card
        if (current != null) {
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.accent.copy(alpha = 0.6f),
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoText(
                        text = current.title,
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = current.description,
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    current.copyCommand?.let { cmd ->
                        Panel(backgroundColor = TunerColors.bg, borderColor = TunerColors.line, contentPadding = 8.dp) {
                            MonoText(text = cmd, style = TunerType.monoSmall, color = TunerColors.warn)
                        }
                        TunerButton(
                            label = "COPY COMMAND",
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("TUNER Command", cmd))
                                message = "COPIED: ${cmd.take(40)}"
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (current is BootstrapStep.PcCommand) {
                        TunerButton(
                            label = "EXPORT start.sh",
                            onClick = {
                                ShizukuBootstrap.generateStartShAsset(context)
                                    .onSuccess { message = "WROTE ${it.absolutePath}" }
                                    .onFailure { message = "ERR: ${it.message}" }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Deep links for Overlay & Accessibility
        Panel(contentPadding = 10.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeader(title = "PERMISSIONS & OEM NOTES")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TunerButton(
                        label = if (caps.hasOverlay) "OVERLAY OK" else "OPEN OVERLAY",
                        onClick = { OverlayCompat.requestPermission(context) },
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = if (caps.hasAccessibility) "A11Y OK" else "OPEN A11Y",
                        onClick = { AccessibilityCompat.openAccessibilitySettings(context) },
                        modifier = Modifier.weight(1f),
                    )
                }
                oemHint?.let { hint ->
                    MonoText(text = "OEM: $hint", style = TunerType.monoSmall, color = TunerColors.warn)
                }
                restrictedHint?.let { hint ->
                    MonoText(text = hint, style = TunerType.monoSmall, color = TunerColors.textMuted)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !caps.hasNotifications) {
                    MonoText(
                        text = "API 33+: Notification permission needed for Panic Release (UP) alerts.",
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                    )
                }
                if (unlockState.shizukuStartOnBootDetected != true) {
                    MonoText(
                        text = UnlockManager.START_ON_BOOT_HINT,
                        style = TunerType.monoSmall,
                        color = TunerColors.warn,
                        modifier = Modifier.testTag("wizard_boot_hint"),
                    )
                } else {
                    MonoText(
                        text = "Shizuku start-on-boot detected: ENABLED",
                        style = TunerType.monoSmall,
                        color = TunerColors.accent,
                    )
                }
                TunerButton(
                    label = if (unlockState.granted) "UNLOCK ACTIVE (${unlockState.tier.name})" else "REQUEST GRANT / RESTART",
                    accent = !unlockState.granted,
                    onClick = {
                        scope.launch {
                            val res = AppGraph.unlockManager.requestGrant(context = context)
                            message = if (res.granted) "GRANTED: ${res.tier.name}" else "OPENED_BACKEND_FLOW"
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("wizard_grant_button"),
                )
            }
        }

        message?.let { msg ->
            MonoText(text = msg, style = TunerType.monoSmall, color = TunerColors.accent)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (safeIdx > 0) {
                TunerButton(label = "PREV", onClick = { stepIndex-- }, modifier = Modifier.weight(1f))
            }
            if (safeIdx < plan.lastIndex) {
                TunerButton(
                    label = "NEXT STEP",
                    accent = true,
                    onClick = { stepIndex++ },
                    modifier = Modifier.weight(1f),
                )
            } else {
                TunerButton(
                    label = "DONE",
                    accent = true,
                    onClick = onDone,
                    modifier = Modifier.weight(1f).testTag("wizard_done_button"),
                )
            }
        }
    }
}
