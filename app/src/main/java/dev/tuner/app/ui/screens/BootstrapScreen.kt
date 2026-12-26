package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.shell.RootStatus
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.shell.ShizukuStatus
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LEGACY_ADB_CMD = "adb shell sh /sdcard/Android/data/dev.tuner.app/files/start.sh"

@Composable
fun BootstrapScreen(
    shellRouter: ShellRouter,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by shellRouter.routerState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var copied by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ShellResult?>(null) }
    var testing by remember { mutableStateOf(false) }

    val isLegacyAndroid = Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .testTag("screen_bootstrap"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row + Unlock status badge
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = if (state.isUnlocked) TunerColors.accent.copy(alpha = 0.65f) else TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = "BOOTSTRAP // SHELL BACKEND",
                        trailing = {
                            if (state.isUnlocked) {
                                StatusBadge(
                                    text = "UNLOCKED ✓",
                                    on = true,
                                    onColor = TunerColors.accent,
                                    modifier = Modifier.testTag("bootstrap_unlocked_badge"),
                                )
                            } else {
                                StatusBadge(
                                    text = "LOCKED",
                                    on = false,
                                    modifier = Modifier.testTag("bootstrap_locked_badge"),
                                )
                            }
                        },
                    )
                    KeyValueRow(label = "ACTIVE TIER", value = state.currentTier.name, accent = state.isUnlocked)
                    KeyValueRow(label = "PRIORITY", value = "ROOT > SHIZUKU > EXPORT")
                    KeyValueRow(label = "ANDROID SDK", value = "API ${Build.VERSION.SDK_INT}")
                }
            }

            // Shizuku Panel
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "SHIZUKU [ADB SHELL]",
                        trailing = {
                            StatusBadge(
                                text = state.shizukuStatus.name,
                                on = state.shizukuStatus == ShizukuStatus.GRANTED,
                            )
                        },
                    )
                    MonoText(
                        text = shizukuHint(state.shizukuStatus),
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TunerButton(
                            label = "REQUEST PERMISSION",
                            onClick = { shellRouter.requestShizukuPermission() },
                            enabled = state.shizukuStatus != ShizukuStatus.GRANTED &&
                                state.shizukuStatus != ShizukuStatus.NOT_INSTALLED &&
                                state.shizukuStatus != ShizukuStatus.UNSUPPORTED,
                            accent = state.shizukuStatus == ShizukuStatus.NEEDS_PERMISSION,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shizuku_request_button"),
                        )
                        TunerButton(
                            label = if (state.probing) "PROBING..." else "RE-PROBE",
                            onClick = {
                                scope.launch { shellRouter.reprobe() }
                            },
                            enabled = !state.probing,
                            modifier = Modifier.testTag("bootstrap_reprobe_button"),
                        )
                    }
                }
            }

            // Root Panel
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "ROOT [LIBSU OPTIONAL]",
                        trailing = {
                            StatusBadge(
                                text = state.rootStatus.name,
                                on = state.rootStatus == RootStatus.AVAILABLE,
                            )
                        },
                    )
                    MonoText(
                        text = rootHint(state.rootStatus),
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    TunerButton(
                        label = "CHECK ROOT ACCESS",
                        onClick = { shellRouter.requestRootProbe() },
                        enabled = !state.probing && state.rootStatus != RootStatus.AVAILABLE,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("root_probe_button"),
                    )
                }
            }

            // Android 7-10 PC bootstrap command block
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = if (isLegacyAndroid) TunerColors.warn.copy(alpha = 0.7f) else TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = if (isLegacyAndroid) {
                            "ANDROID 7-10 ADB START [ACTIVE]"
                        } else {
                            "ANDROID 7-10 ADB START [FALLBACK]"
                        },
                    )
                    MonoText(
                        text = "Run from PC over USB ADB to bootstrap Shizuku / start script (generated in Phase 3):",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        MonoText(
                            text = LEGACY_ADB_CMD,
                            style = TunerType.value13,
                            color = TunerColors.accent,
                            maxLines = 1,
                        )
                    }
                    TunerButton(
                        label = if (copied) "COPIED TO CLIPBOARD" else "COPY PC COMMAND",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("TUNER ADB Start", LEGACY_ADB_CMD))
                            copied = true
                            scope.launch {
                                delay(1600)
                                copied = false
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_adb_command_button"),
                    )
                }
            }

            // Diagnostic exec("id") verification block
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = "PROBE // EXEC(\"id\")")
                    TunerButton(
                        label = if (testing) "RUNNING..." else "RUN id",
                        onClick = {
                            testing = true
                            scope.launch {
                                testResult = shellRouter.exec("id")
                                testing = false
                            }
                        },
                        enabled = !testing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bootstrap_exec_id_button"),
                    )
                    testResult?.let { res ->
                        HairlineDivider(color = TunerColors.line)
                        KeyValueRow(
                            label = "EXIT",
                            value = "${res.exitCode} (${res.durationMs}ms)",
                            accent = res.isSuccess,
                            danger = !res.isSuccess,
                        )
                        if (res.stdout.isNotBlank()) {
                            MonoText(
                                text = "OUT: ${res.stdout}",
                                style = TunerType.monoSmall,
                                color = TunerColors.textPrimary,
                            )
                        }
                        if (res.stderr.isNotBlank()) {
                            MonoText(
                                text = "ERR: ${res.stderr}",
                                style = TunerType.monoSmall,
                                color = if (state.currentTier == ShellTier.EXPORT) TunerColors.warn else TunerColors.danger,
                            )
                        }
                    }
                }
            }

            // Continue button
            TunerButton(
                label = if (state.isUnlocked) "CONTINUE TO TUNER" else "CONTINUE [EXPORT MODE]",
                onClick = onContinue,
                accent = state.isUnlocked,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bootstrap_continue_button"),
            )
        }
    }
}

@Composable
private fun KeyValueRow(
    label: String,
    value: String,
    accent: Boolean = false,
    danger: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText(
            text = label,
            style = TunerType.label11,
            color = TunerColors.textMuted,
        )
        MonoText(
            text = value,
            style = TunerType.value13,
            color = when {
                danger -> TunerColors.danger
                accent -> TunerColors.accent
                else -> TunerColors.textPrimary
            },
        )
    }
}

private fun shizukuHint(status: ShizukuStatus): String = when (status) {
    ShizukuStatus.NOT_INSTALLED -> "SOURCE_UNAVAILABLE: moe.shizuku.privileged.api not installed."
    ShizukuStatus.NOT_RUNNING -> "Shizuku installed but binder is not running. Start via Wireless Debugging or ADB."
    ShizukuStatus.NEEDS_PERMISSION -> "Shizuku binder alive. Grant permission to unlock ADB-tier execution."
    ShizukuStatus.PERMISSION_DENIED -> "Permission denied. Request again or enable TUNER inside Shizuku app."
    ShizukuStatus.GRANTED -> "Shizuku binder active and authorized for shell execution."
    ShizukuStatus.UNSUPPORTED -> "SOURCE_UNAVAILABLE: Shizuku version below v11 is unsupported."
}

private fun rootHint(status: RootStatus): String = when (status) {
    RootStatus.UNCHECKED -> "Optional tier. Core tuning uses Shizuku without root."
    RootStatus.AVAILABLE -> "Root shell granted via libsu. Highest priority tier active."
    RootStatus.DENIED -> "Root access denied by superuser manager."
    RootStatus.UNAVAILABLE -> "No su binary detected or root not granted."
}
