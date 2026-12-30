package dev.tuner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.core.shell.SafetyVerdict
import dev.tuner.app.core.shell.ShellScript
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.SquareToggle
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

@Composable
fun ShellScreen(
    viewModel: ShellViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val tier by viewModel.currentTier.collectAsStateWithLifecycle()
    val expertMode by viewModel.expertMode.collectAsStateWithLifecycle()
    val scripts by viewModel.scripts.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current

    LaunchedEffect(ui.lines.size) {
        if (ui.lines.isNotEmpty()) {
            listState.scrollToItem(ui.lines.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("screen_shell"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Control bar: tier, expert mode toggle, scripts/export/clear/stop
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TunerColors.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusBadge(
                text = tier.name,
                on = tier != ShellTier.EXPORT,
                onColor = TunerColors.accent,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MonoText(
                    text = "EXPERT",
                    style = TunerType.monoSmall,
                    color = if (expertMode) TunerColors.danger else TunerColors.textMuted,
                )
                SquareToggle(
                    checked = expertMode,
                    onCheckedChange = viewModel::setExpertMode,
                    contentDescriptionText = "Expert mode safety toggle",
                    modifier = Modifier.testTag("shell_expert_toggle"),
                )
            }
            TunerButton(
                label = "SCRIPTS (${scripts.size})",
                onClick = viewModel::openScriptsDialog,
                modifier = Modifier.testTag("shell_scripts_button"),
            )
            TunerButton(
                label = "EXPORT",
                onClick = viewModel::openExportDialog,
                modifier = Modifier.testTag("shell_export_button"),
            )
            TunerButton(
                label = "CLEAR",
                onClick = viewModel::clearOutput,
            )
            if (ui.running) {
                TunerButton(
                    label = "STOP",
                    onClick = viewModel::stopRunning,
                    accent = true,
                    modifier = Modifier.testTag("shell_stop_button"),
                )
            }
        }

        HairlineDivider(color = TunerColors.line)

        // Scrollback terminal output stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(TunerColors.glassBottom.copy(alpha = 0.72f), RoundedCornerShape(16.dp))
                .border(1.dp, TunerColors.line.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("shell_output_list"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(ui.lines, key = { it.id }) { line ->
                val color = when (line.kind) {
                    TermLineKind.STDOUT -> TunerColors.textPrimary
                    TermLineKind.STDERR -> TunerColors.danger
                    TermLineKind.SYSTEM -> TunerColors.accent
                    TermLineKind.CMD -> TunerColors.warn
                }
                MonoText(
                    text = line.text,
                    style = TunerType.monoSmall,
                    color = color,
                )
            }
        }

        HairlineDivider(color = TunerColors.line)

        // Autocomplete suggestion strip
        if (ui.suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TunerColors.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ui.suggestions.forEach { sug ->
                    Box(
                        modifier = Modifier
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .clickable(role = Role.Button) { viewModel.applySuggestion(sug) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Column {
                            MonoText(text = sug.label, style = TunerType.monoSmall, color = TunerColors.accent)
                            MonoText(text = sug.hint, style = TunerType.monoSmall, color = TunerColors.textMuted)
                        }
                    }
                }
            }
            HairlineDivider(color = TunerColors.line)
        }

        // Input line with history up/down and RUN
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TunerColors.surface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val prompt = when (tier) {
                ShellTier.SHIZUKU -> "$"
                ShellTier.EXPORT -> "E>"
            }
            MonoText(
                text = prompt,
                style = TunerType.value13,
                color = when (tier) {
                    ShellTier.SHIZUKU -> TunerColors.accent
                    ShellTier.EXPORT -> TunerColors.warn
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .background(TunerColors.bg, RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (ui.input.isEmpty()) {
                    MonoText(
                        text = "settings get secure touch_slop",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = ui.input,
                    onValueChange = viewModel::onInputChanged,
                    singleLine = true,
                    textStyle = TunerType.value13.copy(color = TunerColors.textPrimary),
                    cursorBrush = SolidColor(TunerColors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.submitInput() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shell_input"),
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                    .clickable(role = Role.Button, onClick = viewModel::historyUp)
                    .testTag("shell_hist_up"),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(text = "↑", style = TunerType.value13, color = TunerColors.textPrimary)
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                    .clickable(role = Role.Button, onClick = viewModel::historyDown)
                    .testTag("shell_hist_down"),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(text = "↓", style = TunerType.value13, color = TunerColors.textPrimary)
            }
            TunerButton(
                label = "RUN",
                onClick = viewModel::submitInput,
                accent = true,
                modifier = Modifier.testTag("shell_run_button"),
            )
        }
    }

    // Expert safety confirmation dialog
    ui.pendingConfirm?.let { verdict ->
        Dialog(onDismissRequest = viewModel::cancelPendingCommand) {
            Panel(
                backgroundColor = TunerColors.surface,
                borderColor = TunerColors.danger,
                contentPadding = 14.dp,
                modifier = Modifier.testTag("shell_safety_confirm_dialog"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "EXPERT CONFIRM // ${verdict.ruleId}")
                    MonoText(text = verdict.reason, style = TunerType.monoSmall, color = TunerColors.warn)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.danger, RoundedCornerShape(2.dp))
                            .padding(8.dp),
                    ) {
                        MonoText(text = verdict.command, style = TunerType.value13, color = TunerColors.danger)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TunerButton(
                            label = "CANCEL",
                            onClick = viewModel::cancelPendingCommand,
                            modifier = Modifier.weight(1f),
                        )
                        TunerButton(
                            label = "EXECUTE",
                            onClick = viewModel::confirmPendingCommand,
                            accent = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shell_safety_execute_button"),
                        )
                    }
                }
            }
        }
    }

    // Scripts modal
    if (ui.showScriptsDialog) {
        ScriptsDialog(
            scripts = scripts,
            historyCount = ui.history.size,
            onSaveManual = viewModel::saveScript,
            onSaveHistory = viewModel::saveHistoryAsScript,
            onRun = viewModel::runScript,
            onDelete = viewModel::deleteScript,
            onDismiss = viewModel::closeScriptsDialog,
        )
    }

    // Output export dialog
    if (ui.showExportDialog) {
        Dialog(onDismissRequest = viewModel::closeExportDialog) {
            var copied by remember { mutableStateOf(false) }
            Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "EXPORT SHELL OUTPUT")
                    MonoText(
                        text = "${ui.lines.size} lines in scrollback buffer.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    ui.lastExportPath?.let { path ->
                        MonoText(text = "SAVED: $path", style = TunerType.monoSmall, color = TunerColors.accent)
                    }
                    TunerButton(
                        label = if (copied) "COPIED" else "COPY LOG",
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("TUNER shell log", viewModel.buildFullLogText()))
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TunerButton(
                        label = "SAVE TO FILE",
                        onClick = viewModel::exportLogToFile,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TunerButton(
                        label = "SHARE LOG",
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "TUNER Shell Log")
                                putExtra(Intent.EXTRA_TEXT, viewModel.buildFullLogText())
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, "Share TUNER shell log"))
                            }
                        },
                        accent = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TunerButton(label = "CLOSE", onClick = viewModel::closeExportDialog, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun ScriptsDialog(
    scripts: List<ShellScript>,
    historyCount: Int,
    onSaveManual: (name: String, rawCmds: String, delayMs: Long) -> Unit,
    onSaveHistory: (name: String, delayMs: Long) -> Unit,
    onRun: (ShellScript) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var commandsText by remember { mutableStateOf("") }
    var delayText by remember { mutableStateOf("250") }

    Dialog(onDismissRequest = onDismiss) {
        Panel(backgroundColor = TunerColors.surface, borderColor = TunerColors.line, contentPadding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title = "SCRIPTS // JSON RUNNER")
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) MonoText(text = "SCRIPT NAME", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TunerType.monoSmall.copy(color = TunerColors.textPrimary),
                        cursorBrush = SolidColor(TunerColors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .background(TunerColors.bg, RoundedCornerShape(2.dp))
                        .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                        .padding(8.dp),
                ) {
                    if (commandsText.isEmpty()) {
                        MonoText(text = "One command per line...", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    }
                    BasicTextField(
                        value = commandsText,
                        onValueChange = { commandsText = it },
                        textStyle = TunerType.monoSmall.copy(color = TunerColors.textPrimary),
                        cursorBrush = SolidColor(TunerColors.accent),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MonoText(text = "STEP DELAY (ms):", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    Box(
                        modifier = Modifier
                            .width(76.dp)
                            .height(34.dp)
                            .background(TunerColors.bg, RoundedCornerShape(2.dp))
                            .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = delayText,
                            onValueChange = { delayText = it.filter(Char::isDigit) },
                            singleLine = true,
                            textStyle = TunerType.monoSmall.copy(color = TunerColors.accent),
                            cursorBrush = SolidColor(TunerColors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TunerButton(
                        label = "SAVE",
                        onClick = {
                            onSaveManual(name, commandsText, delayText.toLongOrNull() ?: 250L)
                            name = ""
                            commandsText = ""
                        },
                        enabled = commandsText.isNotBlank(),
                        accent = true,
                        modifier = Modifier.weight(1f),
                    )
                    TunerButton(
                        label = "SAVE HIST ($historyCount)",
                        onClick = {
                            onSaveHistory(name, delayText.toLongOrNull() ?: 250L)
                            name = ""
                        },
                        enabled = historyCount > 0,
                        modifier = Modifier.weight(1f),
                    )
                }
                HairlineDivider(color = TunerColors.line)
                if (scripts.isEmpty()) {
                    MonoText(text = "NO_SCRIPTS_SAVED", style = TunerType.monoSmall, color = TunerColors.textMuted)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                        items(scripts, key = { it.id }) { script ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    MonoText(text = script.name, style = TunerType.value13, color = TunerColors.textPrimary, maxLines = 1)
                                    MonoText(
                                        text = "${script.commands.size} cmds | ${script.stepDelayMs}ms",
                                        style = TunerType.monoSmall,
                                        color = TunerColors.textMuted,
                                    )
                                }
                                TunerButton(label = "RUN", onClick = { onRun(script) }, accent = true)
                                TunerButton(label = "DEL", onClick = { onDelete(script.id) })
                            }
                            HairlineDivider(color = TunerColors.line.copy(alpha = 0.5f))
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                TunerButton(label = "CLOSE", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
