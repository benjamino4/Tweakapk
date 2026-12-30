package dev.tuner.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import dev.tuner.app.core.foreground.ForegroundWatcher
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.settings.AppSettingsRepository
import dev.tuner.app.core.shell.Safety
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.launch
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TierChip
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.SquareToggle
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

@Composable
fun SettingsScreen(
    appSettings: AppSettingsRepository,
    safety: Safety,
    foregroundWatcher: ForegroundWatcher,
    modifier: Modifier = Modifier,
    onOpenAuditLog: (() -> Unit)? = null,
) {
    val prefs by appSettings.settings.collectAsStateWithLifecycle()
    val expertMode by safety.expertMode.collectAsStateWithLifecycle()
    val fgPkg by foregroundWatcher.foregroundPackage.collectAsStateWithLifecycle()
    val fgSource by foregroundWatcher.activeSource.collectAsStateWithLifecycle()
    val a11yConnected by foregroundWatcher.accessibilityConnected.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val overlayGranted = Settings.canDrawOverlays(context)
    val usageGranted = foregroundWatcher.hasUsageStatsPermission()
    var showResetDataConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp)
            .testTag("screen_settings"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Behavior toggles
        Panel(
            contentPadding = 10.dp,
            glow = prefs.lowRamMode,
            glowColor = TunerColors.warn,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "PERFORMANCE & PREFERENCES")

                SettingToggleRow(
                    title = "LOW RAM MODE",
                    subtitle = "Disables glass gradients, dot-grid, glows, and pulse animations (best for 2GB RAM).",
                    checked = prefs.lowRamMode,
                    onToggle = appSettings::setLowRamMode,
                    testTag = "settings_low_ram_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "EXPERT MODE",
                    subtitle = "Unlock confirm-gated shell commands via Shizuku/ADB.",
                    checked = expertMode,
                    onToggle = safety::setExpertMode,
                    testTag = "settings_expert_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "AUTO-APPLY PER-GAME PROFILES",
                    subtitle = "Apply bound profile when foreground app changes, with Undo notification.",
                    checked = prefs.autoApplyProfiles,
                    onToggle = appSettings::setAutoApplyProfiles,
                    testTag = "settings_auto_apply_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "TELEMETRY AUTO-PAUSE",
                    subtitle = "Pause polling sources automatically when screen turns off.",
                    checked = prefs.telemetryAutoPause,
                    onToggle = appSettings::setTelemetryAutoPause,
                    testTag = "settings_auto_pause_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "NOTIFICATIONS",
                    subtitle = "Show dirty key count, auto-revert alerts, and auto-profile Undo notifications.",
                    checked = prefs.notificationsEnabled,
                    onToggle = appSettings::setNotificationsEnabled,
                    testTag = "settings_notif_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "KNOB DETENT HAPTICS",
                    subtitle = "Subtle tactile tick when stepping integer rotary knobs.",
                    checked = prefs.hapticsEnabled,
                    onToggle = appSettings::setHapticsEnabled,
                    testTag = "settings_haptics_toggle",
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                SettingToggleRow(
                    title = "AUTO-HIDE OVERLAY ON SCREEN OFF",
                    subtitle = "Hides rail/graph overlay when screen sleeps; saved rail position stays intact.",
                    checked = prefs.autoHideOverlayOnScreenOff,
                    onToggle = appSettings::setAutoHideOverlayOnScreenOff,
                    testTag = "settings_auto_hide_overlay_toggle",
                )
            }
        }

        // Permissions & System Shortcuts
        Panel(
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "FOREGROUND WATCHER & SHORTCUTS",
                    trailing = {
                        StatusBadge(
                            text = fgSource.label,
                            on = a11yConnected || usageGranted,
                        )
                    },
                )
                MonoText(
                    text = "ACTIVE PKG: $fgPkg",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(text = "ACCESSIBILITY SERVICE", style = TunerType.label11, color = TunerColors.textPrimary)
                        val a11yHint = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            "PRIMARY: OFF — Android 13+ may need App Info → ⋮ → Allow restricted settings"
                        } else {
                            "PRIMARY: OFF — open settings to enable"
                        }
                        MonoText(
                            text = if (a11yConnected) "CONNECTED (TYPE_WINDOW_STATE_CHANGED)" else a11yHint,
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    }
                    TunerButton(
                        label = "OPEN",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                        modifier = Modifier.testTag("settings_a11y_shortcut"),
                    )
                }

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(text = "USAGE STATS FALLBACK", style = TunerType.label11, color = TunerColors.textPrimary)
                        MonoText(
                            text = if (usageGranted) "GRANTED (polling fallback ready)" else "DENIED — optional fallback without Accessibility",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    }
                    TunerButton(
                        label = "OPEN",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        },
                        modifier = Modifier.testTag("settings_usage_shortcut"),
                    )
                }

                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(text = "OVERLAY PERMISSION", style = TunerType.label11, color = TunerColors.textPrimary)
                        MonoText(
                            text = if (overlayGranted) "GRANTED (floating mini-graph ready)" else "REQUIRED for OverlayGraphService",
                            style = TunerType.monoSmall,
                            color = TunerColors.textMuted,
                        )
                    }
                    TunerButton(
                        label = "OPEN",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
                                )
                            }
                        },
                        modifier = Modifier.testTag("settings_overlay_shortcut"),
                    )
                }
            }
        }

        // About, Tier Legend, Compliance, and Reset All Data
        Panel(
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "TIER LEGEND & COMPLIANCE")
                TierLegendRow(KeyTier.REAL, "Verified Android settings/system keys readable & writable via Shizuku.")
                TierLegendRow(KeyTier.EXPERIMENTAL, "device_config flags (Android 10+ / API 29+) and read-only getprop keys.")
                TierLegendRow(KeyTier.SCRIPTED, "Macro/curve playback via `input motionevent` injection.")
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                MonoText(
                    text = INPUT_SHAPER_COMPLIANCE_TEXT,
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                if (onOpenAuditLog != null) {
                    TunerButton(
                        label = "OPEN AUDIT LOG",
                        onClick = onOpenAuditLog,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_open_audit_log_button"),
                    )
                }
                TunerButton(
                    label = "RESET ALL DATA & RESTORE STOCK",
                    onClick = { showResetDataConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_reset_all_data_button"),
                )
            }
        }
    }

    if (showResetDataConfirm) {
        Dialog(onDismissRequest = { showResetDataConfirm = false }) {
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.danger,
                contentPadding = 14.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "RESET ALL DATA?")
                    MonoText(
                        text = "Restores all boosted/frozen packages, stock sensitivity keys, and clears audit log history.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(
                            label = "CANCEL",
                            onClick = { showResetDataConfirm = false },
                            modifier = Modifier.weight(1f),
                        )
                        TunerButton(
                            label = "RESET",
                            accent = true,
                            onClick = {
                                showResetDataConfirm = false
                                scope.launch {
                                    AppGraph.boostEngine.restoreAll()
                                    AppGraph.auditLogRepository.clear()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirm_settings_reset_data"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            MonoText(text = title, style = TunerType.label11, color = TunerColors.textPrimary)
            MonoText(text = subtitle, style = TunerType.monoSmall, color = TunerColors.textMuted)
        }
        SquareToggle(
            checked = checked,
            onCheckedChange = onToggle,
            contentDescriptionText = title,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun TierLegendRow(tier: KeyTier, desc: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TierChip(tier = tier)
        MonoText(text = desc, style = TunerType.monoSmall, color = TunerColors.textMuted, modifier = Modifier.weight(1f))
    }
}
