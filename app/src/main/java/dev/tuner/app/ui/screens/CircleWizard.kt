package dev.tuner.app.ui.screens

import android.content.Intent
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
import dev.tuner.app.core.compat.OverlayCompat
import dev.tuner.app.core.lock.INPUT_SHAPER_COMPLIANCE_TEXT
import dev.tuner.app.core.lock.LockCircle
import dev.tuner.app.core.lock.fingerprint
import dev.tuner.app.core.lock.toHeadLevelLock
import dev.tuner.app.core.telemetry.ImpactSource
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.controls.HairSlider
import dev.tuner.app.ui.overlay.LockCircleOverlay
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

/**
 * First-time 3-step Lock Circle setup wizard:
 * 1. Move circle over head level in training ground
 * 2. Tap Test -> inject drag to circle center, inspect result
 * 3. Adjust + Lock -> save to active profile & set circle_wizard_done
 */
@Composable
fun CircleWizardScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val caps by AppGraph.capabilities.collectAsStateWithLifecycle()

    val dm = context.resources.displayMetrics
    val screenW = dm.widthPixels.coerceAtLeast(1)
    val screenH = dm.heightPixels.coerceAtLeast(1)
    val dpi = dm.densityDpi.coerceAtLeast(1)

    var step by remember { mutableIntStateOf(1) }
    var draft by remember {
        mutableStateOf(
            LockCircle(
                name = "HEAD_CIRCLE",
                centerX = 0.5f,
                centerY = 0.42f,
                radius = 0.06f,
                deviceFingerprint = fingerprint(screenW, screenH, dpi),
            ),
        )
    }
    var statusText by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp)
            .testTag("screen_circle_wizard"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.warn.copy(alpha = 0.5f),
            contentPadding = 8.dp,
            modifier = Modifier.testTag("circle_wizard_compliance_note"),
        ) {
            MonoText(
                text = INPUT_SHAPER_COMPLIANCE_TEXT,
                style = TunerType.monoSmall,
                color = TunerColors.textMuted,
            )
        }

        SectionHeader(title = "CIRCLE WIZARD // STEP $step OF 3")

        when (step) {
            1 -> Panel(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoText(
                        text = "1. MOVE CIRCLE OVER HEAD LEVEL IN TRAINING GROUND",
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = "Y=${"%.2f".format(draft.centerY)}  X=${"%.2f".format(draft.centerX)}  R=${"%.2f".format(draft.radius)}",
                        style = TunerType.monoSmall,
                        color = TunerColors.textPrimary,
                    )
                    MonoText(text = "HEAD Y", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    HairSlider(
                        value = draft.centerY,
                        range = 0.1f..0.85f,
                        defaultValue = 0.42f,
                        onValueChange = { draft = draft.copy(centerY = it) },
                    )
                    MonoText(text = "RADIUS", style = TunerType.monoSmall, color = TunerColors.textMuted)
                    HairSlider(
                        value = draft.radius,
                        range = 0.02f..0.25f,
                        defaultValue = 0.06f,
                        onValueChange = { draft = draft.copy(radius = it) },
                    )
                    TunerButton(
                        label = if (caps.hasOverlay) "OPEN FLOATING OVERLAY" else "GRANT OVERLAY PERMISSION",
                        onClick = {
                            if (!OverlayCompat.canDraw(context)) {
                                OverlayCompat.requestPermission(context)
                            } else {
                                LockCircleOverlay.editingCircle = draft
                                runCatching {
                                    context.startService(Intent(context, LockCircleOverlay::class.java))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            2 -> Panel(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoText(
                        text = "2. TEST DRAG TO CIRCLE CENTER",
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = "Injects a downward drag of 2×radius and returns per bandMode (${draft.bandMode.label}).",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    TunerButton(
                        label = "TAP TEST (2×R DRAG)",
                        accent = true,
                        onClick = {
                            scope.launch {
                                val res = AppGraph.headLevelExecutor.execute(
                                    lock = toHeadLevelLock(draft, screenW, screenH),
                                    tier = "SCRIPTED",
                                    screenW = screenW,
                                    screenH = screenH,
                                )
                                statusText = res.note ?: "TEST_OK: ${res.commandsSent} cmds"
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("circle_wizard_test_btn"),
                    )
                    statusText?.let {
                        MonoText(text = it, style = TunerType.monoSmall, color = TunerColors.accent)
                    }
                }
            }

            else -> Panel(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoText(
                        text = "3. ADJUST + LOCK TO ACTIVE PROFILE",
                        style = TunerType.value14,
                        color = TunerColors.accent,
                    )
                    MonoText(
                        text = "Saves circle with device fingerprint ${fingerprint(screenW, screenH, dpi)} and marks circle_wizard_done=true.",
                        style = TunerType.monoSmall,
                        color = TunerColors.textMuted,
                    )
                    TunerButton(
                        label = "LOCK & SAVE CIRCLE",
                        accent = true,
                        onClick = {
                            val activeProfileId = AppGraph.profileRepository.activeProfileId.value
                            val finalCircle = draft.copy(
                                boundProfileId = activeProfileId,
                                deviceFingerprint = fingerprint(screenW, screenH, dpi),
                            )
                            AppGraph.lockRepository.saveCircle(finalCircle)
                            AppGraph.appSettings.setCircleWizardDone(true)
                            scope.launch { AppGraph.unlockManager.markCircleWizardDone(true) }
                            AppGraph.impactTimeline.record(
                                keyId = "circle.wizard.save",
                                before = null,
                                after = "Y=${"%.2f".format(finalCircle.centerY)} R=${"%.2f".format(finalCircle.radius)}",
                                source = ImpactSource.CURVE,
                            )
                            onFinished()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("circle_wizard_save_btn"),
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (step > 1) {
                TunerButton(label = "BACK", onClick = { step-- }, modifier = Modifier.weight(1f))
            } else {
                TunerButton(label = "CANCEL", onClick = onFinished, modifier = Modifier.weight(1f))
            }
            if (step < 3) {
                TunerButton(label = "NEXT", onClick = { step++ }, accent = true, modifier = Modifier.weight(1f))
            }
        }
    }
}
