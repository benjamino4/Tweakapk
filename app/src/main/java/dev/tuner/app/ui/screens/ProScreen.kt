package dev.tuner.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

enum class ProSubTab(val label: String, val testTag: String) {
    EXPLORER("EXPLORER", "pro_tab_explorer"),
    SHELL("SHELL", "pro_tab_shell"),
    PROFILES("PRESETS", "pro_tab_profiles"),
    SETTINGS("SETTINGS", "pro_tab_settings"),
    AUDIT("AUDIT", "pro_tab_audit"),
}

@Composable
fun ProScreen(
    modifier: Modifier = Modifier,
    onOpenBootstrap: () -> Unit = {},
) {
    val context = LocalContext.current
    val lowRam = LocalLowRamMode.current
    var selectedTab by rememberSaveable { mutableStateOf(ProSubTab.EXPLORER) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }

    if (showAuditLog) {
        BackHandler { showAuditLog = false }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("screen_pro"),
    ) {
        // Frosted glass sub-tab pill row: [EXPLORER] [SHELL] [PROFILES] [SETTINGS] [AUDIT]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (lowRam) TunerColors.surfaceSolid else Color.Transparent)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProSubTab.entries.forEach { tab ->
                val active = !showAuditLog && tab == selectedTab
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(
                            role = Role.Tab,
                            onClick = {
                                showAuditLog = false
                                selectedTab = tab
                            },
                        )
                        .testTag(tab.testTag),
                    contentAlignment = Alignment.Center,
                ) {
                    LiquidGlassPill(
                        active = active,
                        tint = TunerColors.accent,
                        cornerRadius = 14.dp,
                        horizontalPadding = 12.dp,
                        verticalPadding = 10.dp,
                    ) {
                        MonoText(
                            text = tab.label,
                            style = TunerType.label11,
                            color = if (active) TunerColors.accent else TunerColors.textMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        HairlineDivider(color = TunerColors.line.copy(alpha = 0.6f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (showAuditLog) {
                AuditLogScreen(
                    auditLog = AppGraph.auditLogRepository,
                    onBack = { showAuditLog = false },
                )
            } else when (selectedTab) {
                ProSubTab.EXPLORER -> {
                    val explorerVm: ExplorerViewModel = viewModel(
                        factory = object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                return ExplorerViewModel(
                                    repository = AppGraph.registryRepository,
                                    shellRouter = AppGraph.shellRouter,
                                ) as T
                            }
                        },
                    )
                    ExplorerScreen(
                        viewModel = explorerVm,
                        onOpenBootstrap = onOpenBootstrap,
                    )
                }
                ProSubTab.SHELL -> {
                    val shellVm: ShellViewModel = viewModel(
                        factory = object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                return ShellViewModel(
                                    shellRouter = AppGraph.shellRouter,
                                    registryRepository = AppGraph.registryRepository,
                                    safety = AppGraph.safety,
                                    scriptRepository = AppGraph.scriptRepository,
                                    exportDir = context.getExternalFilesDir("logs") ?: context.filesDir,
                                ) as T
                            }
                        },
                    )
                    ShellScreen(viewModel = shellVm)
                }
                ProSubTab.PROFILES -> {
                    val profilesVm: ProfilesViewModel = viewModel(
                        factory = object : ViewModelProvider.Factory {
                            @Suppress("UNCHECKED_CAST")
                            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                                return ProfilesViewModel(
                                    profileRepository = AppGraph.profileRepository,
                                    registryRepository = AppGraph.registryRepository,
                                    packageManager = context.packageManager,
                                ) as T
                            }
                        },
                    )
                    ProfilesScreen(viewModel = profilesVm)
                }
                ProSubTab.AUDIT -> {
                    AuditLogScreen(
                        auditLog = AppGraph.auditLogRepository,
                        onBack = { selectedTab = ProSubTab.SETTINGS },
                    )
                }
                ProSubTab.SETTINGS -> {
                    SettingsScreen(
                        appSettings = AppGraph.appSettings,
                        safety = AppGraph.safety,
                        foregroundWatcher = AppGraph.foregroundWatcher,
                        onOpenAuditLog = { showAuditLog = true },
                    )
                }
            }
        }
    }
}
