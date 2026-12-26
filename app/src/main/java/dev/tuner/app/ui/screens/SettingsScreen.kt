package dev.tuner.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.foreground.ForegroundWatcher
import dev.tuner.app.core.registry.KeyTier
import dev.tuner.app.core.settings.AppSettingsRepository
import dev.tuner.app.core.shell.Safety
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
) {
    val prefs by appSettings.settings.collectAsStateWithLifecycle()
    val expertMode by safety.expertMode.collectAsStateWithLifecycle()
    val fgPkg by foregroundWatcher.foregroundPackage.collectAsStateWithLifecycle()
    val fgSource by foregroundWatcher.activeSource.collectAsStateWithLifecycle()
    val a11yConnected by foregroundWatcher.accessibilityConnected.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val overlayGranted = Settings.canDrawOverlays(context)
    val usageGranted = foregroundWatcher.hasUsageStatsPermission()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_settings"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Behavior toggles
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "PREFERENCES")

                SettingToggleRow(
                    title = "EXPERT MODE",
                    subtitle = "Unlock confirm-gated destructive shell commands (setprop ro.* still requires ROOT).",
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
            }
        }

        // Permissions & System Shortcuts
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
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
                        MonoText(
                            text = if (a11yConnected) "CONNECTED (TYPE_WINDOW_STATE_CHANGED)" else "PRIMARY: OFF — open settings to enable",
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

        // About & Tier Legend
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            contentPadding = 10.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "TIER LEGEND & ABOUT")
                TierLegendRow(KeyTier.REAL, "Verified Android settings/system keys readable & writable via Shizuku or Root.")
                TierLegendRow(KeyTier.EXPERIMENTAL, "device_config flags whose writability varies by OEM/Android version.")
                TierLegendRow(KeyTier.ROOT, "Sysfs nodes, getevent touch devices, and ro.* properties requiring Root.")
                TierLegendRow(KeyTier.SCRIPTED, "Macro/curve playback via `input motionevent` injection (no kernel hook).")
                TierLegendRow(KeyTier.HOOK, "Exact dispatch-layer remapping — requires optional external LSPosed module.")
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))
                MonoText(
                    text = "TUNER v1.0 · Device Input & Gaming Tuner. No game memory hacks, aim assist, or server modifications.",
                    style = TunerType.monoSmall,
                    color = TunerColors.textMuted,
                )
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
