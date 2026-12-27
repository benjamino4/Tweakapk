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
import androidx.compose.runtime.LaunchedEffect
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
import dev.tuner.app.core.compat.ShizukuBootstrap
import dev.tuner.app.core.shell.ShellResult
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.core.shell.ShizukuStatus
import dev.tuner.app.core.shell.UnlockManager
import dev.tuner.app.di.AppGraph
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

@Composable
fun BootstrapScreen(
    shellRouter: ShellRouter,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by shellRouter.routerState.collectAsStateWithLifecycle()
    val unlockState by AppGraph.unlockManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var copied by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ShellResult?>(null) }
    var testing by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val universalCmd = ShizukuBootstrap.UNIVERSAL_PC_COMMAND

    // When unlocked via Shizuku, resolve and store exact pm path reference command
    LaunchedEffect(state.isUnlocked) {
        if (state.isUnlocked) {
            val res = shellRouter.exec("pm path moe.shizuku.privileged.api", 3_000L)
            val apkPath = res.stdout.lineSequence()
                .firstOrNull { it.startsWith("package:") }
                ?.removePrefix("package:")
                ?.trim()
            if (!apkPath.isNullOrBlank()) {
                val apkDir = apkPath.substringBeforeLast('/')
                val refCmd = "adb shell 'lib=\$(find \"$apkDir/lib\" -name libshizuku.so 2>/dev/null | head -1); [ -n \"\$lib\" ] && \"\$lib\"'"
                AppGraph.unlockManager.savePcCommand(refCmd)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Transparent)
            .testTag("screen_bootstrap"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + ADB live/offline badge
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = if (state.isUnlocked) TunerColors.accent.copy(alpha = 0.7f) else TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = "TUNER // ADB & SHIZUKU SETUP",
                        trailing = {
                            StatusBadge(
                                text = if (state.isUnlocked) "ADB ●" else "ADB ○",
                                on = state.isUnlocked,
                                onColor = TunerColors.accent,
                                modifier = Modifier.testTag(
                                    if (state.isUnlocked) "bootstrap_unlocked_badge" else "bootstrap_locked_badge",
                                ),
                            )
                        },
                    )
                    BootstrapKvRow("ACTIVE TIER", state.currentTier.name, accent = state.isUnlocked)
                    BootstrapKvRow("SHIZUKU", state.shizukuStatus.name, accent = state.shizukuStatus == ShizukuStatus.GRANTED)
                    BootstrapKvRow("ANDROID", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                }
            }

            // Universal PC ADB command block
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.warn.copy(alpha = 0.7f),
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "ONE-TIME PC COMMAND (AUTO-FIND LIB)")
                    MonoText(
                        text = "Android 10 (non-root): run this once on PC with USB debugging. After reboot, run it again (one command). Android 11+: Wireless Debugging pairing instead.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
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
                            text = universalCmd,
                            style = TunerType.monoSmall,
                            color = TunerColors.accent,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TunerButton(
                            label = if (copied) "COPIED" else "COPY PC COMMAND",
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("TUNER Shizuku Start", universalCmd))
                                copied = true
                                scope.launch {
                                    delay(1600)
                                    copied = false
                                }
                            },
                            accent = !state.isUnlocked,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("copy_adb_command_button"),
                        )
                        TunerButton(
                            label = if (state.probing) "PROBING..." else "RE-PROBE",
                            onClick = {
                                scope.launch {
                                    shellRouter.reprobe()
                                    AppGraph.unlockManager.probe()
                                }
                            },
                            enabled = !state.probing,
                            modifier = Modifier.testTag("bootstrap_reprobe_button"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TunerButton(
                            label = "OPEN SHIZUKU",
                            onClick = {
                                val opened = UnlockManager.openShizukuStartScreen(context)
                                statusMsg = if (opened) "OPENED SHIZUKU" else "SHIZUKU NOT INSTALLED"
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bootstrap_open_shizuku_button"),
                        )
                        if (state.shizukuStatus == ShizukuStatus.NEEDS_PERMISSION) {
                            TunerButton(
                                label = "GRANT PERM",
                                onClick = { shellRouter.requestShizukuPermission() },
                                accent = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("shizuku_request_button"),
                            )
                        }
                    }
                    statusMsg?.let {
                        MonoText(text = it, style = TunerType.monoSmall, color = TunerColors.warn)
                    }
                }
            }

            // Saved pm path reference (shown after Shizuku unlock resolves exact lib path)
            if (unlockState.savedPcCommand.isNotBlank()) {
                Panel(
                    backgroundColor = TunerColors.surface,
                    borderColor = TunerColors.accent.copy(alpha = 0.5f),
                    contentPadding = 12.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionHeader(title = "SAVED REFERENCE (FROM PM PATH)")
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TunerColors.bg, RoundedCornerShape(2.dp))
                                .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(8.dp),
                        ) {
                            MonoText(
                                text = unlockState.savedPcCommand,
                                style = TunerType.monoSmall,
                                color = TunerColors.textMuted,
                            )
                        }
                    }
                }
            }

            // Quick shell check
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.line,
                contentPadding = 12.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(title = "VERIFY SHELL CONNECTION")
                    TunerButton(
                        label = if (testing) "CHECKING..." else "TEST SHELL (id)",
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
                        BootstrapKvRow(
                            label = "STATUS",
                            value = if (res.isSuccess) "OK (${res.durationMs}ms)" else "EXIT ${res.exitCode}",
                            accent = res.isSuccess,
                            danger = !res.isSuccess,
                        )
                        if (res.stdout.isNotBlank()) {
                            MonoText(text = res.stdout.trim(), style = TunerType.monoSmall, color = TunerColors.textPrimary)
                        }
                        if (res.stderr.isNotBlank()) {
                            MonoText(
                                text = res.stderr.trim(),
                                style = TunerType.monoSmall,
                                color = if (state.currentTier == ShellTier.EXPORT) TunerColors.warn else TunerColors.danger,
                            )
                        }
                    }
                }
            }

            // Continue button
            TunerButton(
                label = if (state.isUnlocked) "CONTINUE TO SENSI" else "CONTINUE [OFFLINE MODE]",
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
private fun BootstrapKvRow(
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
        MonoText(text = label, style = TunerType.label11, color = TunerColors.textMuted)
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
