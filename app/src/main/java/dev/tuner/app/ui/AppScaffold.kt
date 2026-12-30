package dev.tuner.app.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.core.registry.PendingAutoRevert
import dev.tuner.app.core.shell.ShellTier
import dev.tuner.app.di.AppGraph
import dev.tuner.app.di.SystemStatusState
import dev.tuner.app.navigation.TunerDestination
import dev.tuner.app.navigation.TunerRoute
import dev.tuner.app.navigation.tunerDestinations
import dev.tuner.app.service.TunerService
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.glass.LiquidGlassPill
import dev.tuner.app.ui.screens.AuditLogScreen
import dev.tuner.app.ui.screens.BoostScreen
import dev.tuner.app.ui.screens.BootstrapScreen
import dev.tuner.app.ui.screens.CircleWizardScreen
import dev.tuner.app.ui.screens.CurveScreen
import dev.tuner.app.ui.screens.CurveViewModel
import dev.tuner.app.ui.screens.ExplorerScreen
import dev.tuner.app.ui.screens.ExplorerViewModel
import dev.tuner.app.ui.screens.LocksScreen
import dev.tuner.app.ui.screens.ProScreen
import dev.tuner.app.ui.screens.ProfilesScreen
import dev.tuner.app.ui.screens.ProfilesViewModel
import dev.tuner.app.ui.screens.SensiScreen
import dev.tuner.app.ui.screens.SettingsScreen
import dev.tuner.app.ui.screens.ShaperScreen
import dev.tuner.app.ui.screens.ShellScreen
import dev.tuner.app.ui.screens.ShellViewModel
import dev.tuner.app.ui.screens.SplashScreen
import dev.tuner.app.ui.screens.TelemetryScreen
import dev.tuner.app.ui.screens.WizardScreen
import dev.tuner.app.ui.theme.LocalLowRamMode
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import dev.tuner.app.ui.theme.tunerDotGridBackground
import kotlinx.coroutines.launch

@Composable
fun AppScaffold(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentNavDestination = backStackEntry?.destination
    val systemStatus by AppGraph.systemStatus.collectAsStateWithLifecycle()
    val pendingRevert by AppGraph.autoRevertGuard.pending.collectAsStateWithLifecycle()
    val appPrefs by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
    val unlockState by AppGraph.unlockManager.state.collectAsStateWithLifecycle()
    val boostState by AppGraph.boostEngine.state.collectAsStateWithLifecycle()
    val activeShellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val shellRouter = AppGraph.shellRouter
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lowRam = LocalLowRamMode.current

    var showResetConfirm by remember { mutableStateOf(false) }
    val warmResumeSplash = remember { AppGraph.coldStartSplashShown }
    var showSplash by remember { mutableStateOf(true) }

    // Register Shizuku binder/permission listeners once
    DisposableEffect(shellRouter) {
        shellRouter.bindLifecycle()
        onDispose { shellRouter.unbindLifecycle() }
    }

    // Re-probe Shizuku live state, capabilities, boost states, thermal, and foreground watcher on every resume
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            shellRouter.reprobe()
            AppGraph.unlockManager.probe()
            AppGraph.boostEngine.refreshAllStates()
            AppGraph.thermalGuard.refresh()
        }
        AppGraph.refreshCapabilities()
        AppGraph.foregroundWatcher.syncFallbackPolling()
    }

    // Auto-enumerate Explorer keys the instant Shizuku transitions online
    LaunchedEffect(activeShellTier) {
        if (activeShellTier == ShellTier.SHIZUKU) {
            AppGraph.registryRepository.enumerate()
        }
    }

    LaunchedEffect(Unit) {
        AppGraph.unlockManager.probe()
    }

    val startDestination: TunerRoute = remember {
        when {
            shellRouter.routerState.value.isUnlocked -> TunerRoute.Tuner
            unlockState.wizardDone -> TunerRoute.Tuner
            else -> TunerRoute.Tuner
        }
    }

    val isOnline = activeShellTier != ShellTier.EXPORT
    val onBootstrap = currentNavDestination?.hasRoute(TunerRoute.Bootstrap::class) == true
    val activeDestination = remember(currentNavDestination) {
        tunerDestinations.firstOrNull { dest ->
            currentNavDestination?.hasRoute(dest.route::class) == true
        } ?: tunerDestinations.first()
    }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = dev.tuner.app.core.compat.EdgeToEdgeCompat.applyInsets(
            Modifier
                .fillMaxSize()
                .background(TunerColors.bg)
                .tunerDotGridBackground(),
        ),
    ) {
        // 1. Compact terminal header: TUNER://v5.1 | ADB ●/○ | tier | FF:freefireth | dirty
        TerminalHeader(
            status = systemStatus,
            isOnline = isOnline,
            activeTier = activeShellTier,
            ffLabel = boostState.shortFfLabel,
            onOpenBootstrap = {
                if (!onBootstrap) {
                    navController.navigate(TunerRoute.Bootstrap) { launchSingleTop = true }
                }
            },
            onResetClick = { showResetConfirm = true },
        )

        // 2. Top scrollable tab bar: [ SENSI ] [ BOOST ] [ CURVE ] [ PRO ]
        if (!onBootstrap) {
            TopTabBar(
                destinations = tunerDestinations,
                activeDestination = activeDestination,
                onSelect = { dest ->
                    navController.navigate(dest.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
        }

        // 3. Inline Auto-Revert Guard countdown strip
        pendingRevert?.let { pending ->
            AutoRevertBanner(
                pending = pending,
                onKeep = { AppGraph.autoRevertGuard.keep() },
                onRevertNow = { AppGraph.autoRevertGuard.cancelAndRevert() },
            )
        }

        // 4. Slim amber Shizuku offline banner on ALL tabs when offline
        if (!onBootstrap && !isOnline) {
            ShizukuOfflineBanner(
                onTapUnlock = {
                    navController.navigate(TunerRoute.Bootstrap) { launchSingleTop = true }
                },
            )
        }

        HairlineDivider(color = TunerColors.line)

        // 5. Screen content
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Transparent),
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = if (lowRam) 0 else 100, easing = LinearEasing))
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = if (lowRam) 0 else 100, easing = LinearEasing))
            },
        ) {
            composable<TunerRoute.Bootstrap> {
                BootstrapScreen(
                    shellRouter = shellRouter,
                    onContinue = {
                        navController.navigate(TunerRoute.Tuner) {
                            popUpTo(TunerRoute.Bootstrap) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable<TunerRoute.Tuner> {
                SensiScreen(
                    registry = AppGraph.registryRepository,
                    shellRouter = AppGraph.shellRouter,
                    boostEngine = AppGraph.boostEngine,
                    hapticsEnabled = appPrefs.hapticsEnabled,
                )
            }
            composable<TunerRoute.Boost> {
                BoostScreen(
                    boostEngine = AppGraph.boostEngine,
                    shellRouter = AppGraph.shellRouter,
                )
            }
            composable<TunerRoute.Curve> {
                val curveVm: CurveViewModel = viewModel(
                    factory = object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T {
                            return CurveViewModel(
                                registry = AppGraph.registryRepository,
                                shellRouter = AppGraph.shellRouter,
                                impactTimeline = AppGraph.impactTimeline,
                                telemetryCollector = AppGraph.telemetryCollector,
                                curvePlayer = AppGraph.curvePlayer,
                                profileRepository = AppGraph.profileRepository,
                                graphTuneStore = AppGraph.graphTuneStore,
                                auditLogRepository = AppGraph.auditLogRepository,
                                shaperParamsProvider = { AppGraph.shaperParams.value },
                                onShaperParamsChanged = { AppGraph.updateShaperParams(it) },
                                autoRevertGuard = AppGraph.autoRevertGuard,
                                onTerminalLog = { cmd, out ->
                                    AppGraph.updateSystemStatus {
                                        it.copy(
                                            lastCommand = cmd,
                                            lastCommandOutput = out,
                                            lastCommandStatus = out,
                                        )
                                    }
                                },
                                curveRepository = AppGraph.curveRepository,
                            ) as T
                        }
                    },
                )
                CurveScreen(
                    viewModel = curveVm,
                    onPlayCurve = { curve, cfg -> startCurvePlaybackSafe(context, curve, cfg) },
                    onStopCurve = { stopCurvePlaybackSafe(context) },
                )
            }
            composable<TunerRoute.Pro> {
                ProScreen(
                    onOpenBootstrap = {
                        navController.navigate(TunerRoute.Bootstrap) { launchSingleTop = true }
                    },
                )
            }
            composable<TunerRoute.Explorer> {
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
                ExplorerScreen(viewModel = explorerVm)
            }
            composable<TunerRoute.Shaper> { ShaperScreen() }
            composable<TunerRoute.Locks> {
                LocksScreen(
                    onOpenCircleWizard = {
                        navController.navigate(TunerRoute.CircleWizard) { launchSingleTop = true }
                    },
                    onOpenSetupWizard = {
                        navController.navigate(TunerRoute.Wizard) { launchSingleTop = true }
                    },
                )
            }
            composable<TunerRoute.CircleWizard> {
                CircleWizardScreen(onFinished = { navController.popBackStack() })
            }
            composable<TunerRoute.Wizard> {
                WizardScreen(
                    onDone = {
                        scope.launch { AppGraph.unlockManager.markWizardDone(true) }
                        navController.popBackStack()
                    },
                )
            }
            composable<TunerRoute.Shell> {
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
            composable<TunerRoute.Telemetry> {
                TelemetryScreen(
                    collector = AppGraph.telemetryCollector,
                    impactTimeline = AppGraph.impactTimeline,
                )
            }
            composable<TunerRoute.Profiles> {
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
            composable<TunerRoute.AuditLog> {
                AuditLogScreen(
                    auditLog = AppGraph.auditLogRepository,
                    onBack = { navController.popBackStack() },
                )
            }
            composable<TunerRoute.Settings> {
                SettingsScreen(
                    appSettings = AppGraph.appSettings,
                    safety = AppGraph.safety,
                    foregroundWatcher = AppGraph.foregroundWatcher,
                )
            }
        }

        HairlineDivider(color = TunerColors.line)

        // 6. Compact 2-line terminal log strip at bottom of tabs
        TerminalLogStrip(status = systemStatus, isOnline = isOnline)
    }

    if (showResetConfirm) {
        ResetAllConfirmDialog(
            dirtyCount = systemStatus.dirtyKeyCount,
            onConfirm = {
                showResetConfirm = false
                AppGraph.triggerResetAll()
            },
            onDismiss = { showResetConfirm = false },
        )
    }

    AnimatedVisibility(
        visible = showSplash,
        enter = fadeIn(animationSpec = tween(durationMillis = 0)),
        exit = fadeOut(animationSpec = tween(durationMillis = if (lowRam) 0 else 220)),
    ) {
        SplashScreen(
            shizukuOnline = isOnline,
            warmResumeOnly = warmResumeSplash,
            onFinished = {
                val wasColdStart = !AppGraph.coldStartSplashShown
                AppGraph.coldStartSplashShown = true
                showSplash = false
                if (wasColdStart && !isOnline && !shellRouter.routerState.value.isUnlocked) {
                    navController.navigate(TunerRoute.Bootstrap) { launchSingleTop = true }
                }
            },
        )
    }
    }
}

private fun startCurvePlaybackSafe(context: Context, curve: CurveModel, config: CurvePlayConfig) {
    AppGraph.pendingCurvePlay = curve to config
    runCatching {
        val intent = Intent(context, TunerService::class.java).apply {
            action = TunerService.ACTION_PLAY_CURVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }
}

private fun stopCurvePlaybackSafe(context: Context) {
    AppGraph.curvePlayer.stop()
    runCatching {
        val intent = Intent(context, TunerService::class.java).apply {
            action = TunerService.ACTION_STOP_CURVE
        }
        context.startService(intent)
    }
}

@Composable
private fun TerminalHeader(
    status: SystemStatusState,
    isOnline: Boolean,
    activeTier: ShellTier,
    ffLabel: String,
    onOpenBootstrap: () -> Unit,
    onResetClick: () -> Unit,
) {
    val lowRam = LocalLowRamMode.current
    val bgModifier = if (lowRam) {
        Modifier.background(TunerColors.surfaceSolid)
    } else {
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    TunerColors.glassTop.copy(alpha = 0.72f),
                    TunerColors.glassBottom.copy(alpha = 0.56f),
                ),
            ),
        )
    }

    val cleanFf = remember(ffLabel) {
        ffLabel
            .removePrefix("FF:")
            .removePrefix("FF ")
            .trim()
            .ifBlank { "freefireth" }
            .take(10)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .then(bgModifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        MonoText(
            text = "TUNER://v6",
            style = TunerType.label11.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.03.sp,
            ),
            color = TunerColors.accent,
            maxLines = 1,
        )

        // [ADB ●/○] compact dot + label button
        Box(
            modifier = Modifier
                .height(44.dp)
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onOpenBootstrap,
                )
                .semantics { contentDescription = if (isOnline) "ADB online" else "ADB offline, tap to unlock" }
                .testTag("badge_adb"),
            contentAlignment = Alignment.Center,
        ) {
            StatusBadge(
                text = "ADB",
                on = isOnline,
                pulse = isOnline,
            )
        }

        // [tier] compact shell tier badge
        val tierShort = when (activeTier) {
            ShellTier.SHIZUKU -> "SHIZ"
            ShellTier.EXPORT -> "EXP"
        }
        LiquidGlassPill(
            active = isOnline,
            tint = if (isOnline) TunerColors.accent else TunerColors.warn,
            horizontalPadding = 5.dp,
            verticalPadding = 3.dp,
            modifier = Modifier.testTag("topbar_tier_badge"),
        ) {
            MonoText(
                text = tierShort,
                style = TunerType.monoSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = if (isOnline) TunerColors.accent else TunerColors.warn,
                maxLines = 1,
            )
        }

        // [FF:freefireth] compact pill
        LiquidGlassPill(
            active = isOnline,
            tint = if (isOnline) TunerColors.accent else TunerColors.line,
            horizontalPadding = 6.dp,
            verticalPadding = 3.dp,
            modifier = Modifier
                .weight(1f, fill = false)
                .testTag("topbar_ff_badge"),
        ) {
            MonoText(
                text = "FF:$cleanFf",
                style = TunerType.monoSmall.copy(fontSize = 9.5.sp),
                color = TunerColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // [dirty: N] tap to restore when dirty > 0
        val hasDirty = status.dirtyKeyCount > 0
        Box(
            modifier = Modifier
                .height(44.dp)
                .clickable(
                    enabled = hasDirty,
                    role = Role.Button,
                    onClick = onResetClick,
                )
                .testTag("topbar_reset_button"),
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassPill(
                active = hasDirty,
                tint = if (hasDirty) TunerColors.warn else TunerColors.line,
                horizontalPadding = 7.dp,
                verticalPadding = 3.dp,
            ) {
                MonoText(
                    text = "d:${status.dirtyKeyCount}",
                    style = TunerType.monoSmall.copy(fontSize = 10.sp),
                    color = if (hasDirty) TunerColors.warn else TunerColors.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TopTabBar(
    destinations: List<TunerDestination>,
    activeDestination: TunerDestination,
    onSelect: (TunerDestination) -> Unit,
) {
    val lowRam = LocalLowRamMode.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (lowRam) TunerColors.surfaceSolid else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("top_tab_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        destinations.forEach { dest ->
            val selected = dest.route == activeDestination.route
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(
                        role = Role.Tab,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                        onClick = { onSelect(dest) },
                    )
                    .testTag(dest.testTag)
                    .semantics { contentDescription = dest.title },
                contentAlignment = Alignment.Center,
            ) {
                LiquidGlassPill(
                    active = selected,
                    tint = TunerColors.accent,
                    cornerRadius = 12.dp,
                    horizontalPadding = 6.dp,
                    verticalPadding = 9.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MonoText(
                            text = dest.shortLabel,
                            style = TunerType.label11.copy(
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                letterSpacing = 0.04.sp,
                            ),
                            color = if (selected) TunerColors.accent else TunerColors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .width(28.dp)
                            .height(2.5.dp)
                            .background(TunerColors.accent, RoundedCornerShape(50)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShizukuOfflineBanner(
    onTapUnlock: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .background(TunerColors.warn.copy(alpha = 0.14f))
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.warn.copy(alpha = 0.25f)),
                onClick = onTapUnlock,
            )
            .padding(horizontal = 12.dp)
            .testTag("backend_offline_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        MonoText(
            text = "SHIZUKU OFFLINE — tap to unlock",
            style = TunerType.monoSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = TunerColors.warn,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AutoRevertBanner(
    pending: PendingAutoRevert,
    onKeep: () -> Unit,
    onRevertNow: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(TunerColors.danger.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .border(1.dp, TunerColors.danger.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("auto_revert_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(
            text = "REVERT ${pending.descriptor.key} IN ${pending.secondsRemaining}s",
            style = TunerType.monoSmall,
            color = TunerColors.danger,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TunerButton(label = "KEEP", onClick = onKeep, accent = true)
        TunerButton(label = "REVERT", onClick = onRevertNow)
    }
}

@Composable
private fun ResetAllConfirmDialog(
    dirtyCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Panel(
            borderColor = TunerColors.warn,
            contentPadding = 14.dp,
            glow = true,
            glowColor = TunerColors.warn,
            modifier = Modifier.testTag("reset_all_dialog"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "RESET ALL TWEAKS")
                MonoText(
                    text = "Restore stock snapshot for $dirtyCount dirty key${if (dirtyCount == 1) "" else "s"} and clear the dirty set?",
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TunerButton(label = "CANCEL", onClick = onDismiss, modifier = Modifier.weight(1f))
                    TunerButton(
                        label = "RESET ALL",
                        onClick = onConfirm,
                        accent = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_reset_all_button"),
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalLogStrip(
    status: SystemStatusState,
    isOnline: Boolean,
) {
    val lowRam = LocalLowRamMode.current
    val outColor = when {
        status.lastCommandOutput.startsWith("OK") -> TunerColors.accent
        status.lastCommandOutput.startsWith("FAILED") -> TunerColors.danger
        !isOnline -> TunerColors.warn
        else -> TunerColors.textMuted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (lowRam) TunerColors.surfaceSolid else TunerColors.glassBottom.copy(alpha = 0.90f),
            )
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("bottom_status_strip"),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        MonoText(
            text = "$ ${status.lastCommand}",
            style = TunerType.monoSmall,
            color = TunerColors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MonoText(
            text = "> ${status.lastCommandOutput}",
            style = TunerType.monoSmall,
            color = outColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
