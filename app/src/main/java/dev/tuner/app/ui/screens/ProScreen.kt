package dev.tuner.app.ui.screens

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
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

enum class ProSubTab(val label: String, val testTag: String) {
    EXPLORER("EXPLORER", "pro_tab_explorer"),
    SHELL("SHELL", "pro_tab_shell"),
    PROFILES("PROFILES", "pro_tab_profiles"),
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .testTag("screen_pro"),
    ) {
        // Bracketed glass sub-tab strip: [EXPLORER] [SHELL] [PROFILES] [SETTINGS] [AUDIT]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (lowRam) TunerColors.surfaceSolid else TunerColors.bg.copy(alpha = 0.65f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProSubTab.entries.forEach { tab ->
                val active = tab == selectedTab
                val shape = RoundedCornerShape(2.dp)
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .background(
                            if (active) TunerColors.accent.copy(alpha = 0.14f)
                            else if (lowRam) TunerColors.surfaceSolid else TunerColors.surface,
                            shape,
                        )
                        .border(
                            1.dp,
                            if (active) TunerColors.accent else TunerColors.line,
                            shape,
                        )
                        .clickable(
                            role = Role.Tab,
                            onClick = { selectedTab = tab },
                        )
                        .padding(horizontal = 10.dp)
                        .testTag(tab.testTag),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "[${tab.label}]",
                        style = TunerType.label11,
                        color = if (active) TunerColors.accent else TunerColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
        }
        HairlineDivider(color = TunerColors.line)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedTab) {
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
                ProSubTab.SETTINGS -> {
                    SettingsScreen(
                        appSettings = AppGraph.appSettings,
                        safety = AppGraph.safety,
                        foregroundWatcher = AppGraph.foregroundWatcher,
                    )
                }
                ProSubTab.AUDIT -> {
                    AuditLogScreen(
                        auditLog = AppGraph.auditLogRepository,
                        onBack = { selectedTab = ProSubTab.EXPLORER },
                    )
                }
            }
        }
    }
}
