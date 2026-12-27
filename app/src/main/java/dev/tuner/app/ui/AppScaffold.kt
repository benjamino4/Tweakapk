package dev.tuner.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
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
import com.example.R
import dev.tuner.app.core.registry.PendingAutoRevert
import dev.tuner.app.di.AppGraph
import dev.tuner.app.di.SystemStatusState
import dev.tuner.app.navigation.TunerDestination
import dev.tuner.app.navigation.TunerRoute
import dev.tuner.app.navigation.tunerDestinations
import dev.tuner.app.service.OverlayGraphService
import dev.tuner.app.service.TunerService
import dev.tuner.app.ui.components.HairlineDivider
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.components.StatusBadge
import dev.tuner.app.ui.components.TunerButton
import dev.tuner.app.ui.components.TunerGeometricIcon
import dev.tuner.app.ui.components.TunerGlyphMark
import dev.tuner.app.ui.components.TunerIconKind
import dev.tuner.app.core.curve.CurveModel
import dev.tuner.app.core.curve.CurvePlayConfig
import dev.tuner.app.ui.screens.AuditLogScreen
import dev.tuner.app.ui.screens.BoostScreen
import dev.tuner.app.ui.screens.BootstrapScreen
import dev.tuner.app.ui.screens.CurveScreen
import dev.tuner.app.ui.screens.CurveViewModel
import dev.tuner.app.ui.screens.CircleWizardScreen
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
import dev.tuner.app.ui.screens.TelemetryScreen
import dev.tuner.app.ui.screens.TunerScreen
import dev.tuner.app.ui.screens.TunerViewModel
import dev.tuner.app.ui.screens.WizardScreen
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType
import kotlinx.coroutines.launch

@Composable
fun AppScaffold(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentNavDestination = backStackEntry?.destination
    val systemStatus by AppGraph.systemStatus.collectAsStateWithLifecycle()
    val pendingRevert by AppGraph.autoRevertGuard.pending.collectAsStateWithLifecycle()
    val overlayRunning by OverlayGraphService.runningFlow.collectAsStateWithLifecycle()
    val appPrefs by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
    val unlockState by AppGraph.unlockManager.state.collectAsStateWithLifecycle()
    val boostState by AppGraph.boostEngine.state.collectAsStateWithLifecycle()
    val activeShellTier by AppGraph.shellRouter.currentTier.collectAsStateWithLifecycle()
    val shellRouter = AppGraph.shellRouter
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showResetConfirm by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startTunerServiceSafe(context)
    }

    val startServiceWithPermissionCheck = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startTunerServiceSafe(context)
        }
    }

    // Register Shizuku binder/permission listeners once and clean up on dispose
    DisposableEffect(shellRouter) {
        shellRouter.bindLifecycle()
        onDispose { shellRouter.unbindLifecycle() }
    }

    // Re-probe active shell tier, unlock persistence, capabilities, boost states, and foreground watcher on resume
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            shellRouter.reprobe()
            AppGraph.unlockManager.probe()
            AppGraph.boostEngine.refreshAllStates()
        }
        AppGraph.refreshCapabilities()
        AppGraph.foregroundWatcher.syncFallbackPolling()
    }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        AppGraph.unlockManager.probe()
    }

    val startDestination: TunerRoute = remember {
        when {
            shellRouter.routerState.value.isUnlocked -> TunerRoute.Tuner
            unlockState.wizardDone -> TunerRoute.Tuner
            else -> TunerRoute.Bootstrap
        }
    }

    var railExpanded by rememberSaveable { mutableStateOf(true) }

    val onBootstrap = currentNavDestination?.hasRoute(TunerRoute.Bootstrap::class) == true
    val onAuditLog = currentNavDestination?.hasRoute(TunerRoute.AuditLog::class) == true
    val activeDestination = remember(currentNavDestination) {
        tunerDestinations.firstOrNull { dest ->
            currentNavDestination?.hasRoute(dest.route::class) == true
        } ?: tunerDestinations.first()
    }
    val topTitle = when {
        onBootstrap -> "BOOTSTRAP"
        onAuditLog -> "AUDIT LOG"
        else -> activeDestination.title
    }

    Column(
        modifier = dev.tuner.app.core.compat.EdgeToEdgeCompat.applyInsets(
            modifier
                .fillMaxSize()
                .background(TunerColors.bg),
        ),
    ) {
        TopInstrumentBar(
            title = topTitle,
            status = systemStatus,
            tierLabel = activeShellTier.name,
            ffLabel = boostState.shortFfLabel,
            showRailExpandButton = !onBootstrap && !railExpanded,
            showResetButton = !onBootstrap,
            onExpandRail = { railExpanded = true },
            onResetClick = { showResetConfirm = true },
            onOpenBootstrap = {
                if (!onBootstrap) {
                    navController.navigate(TunerRoute.Bootstrap) {
                        launchSingleTop = true
                    }
                }
            },
        )

        // Inline Auto-Revert Guard countdown strip
        pendingRevert?.let { pending ->
            AutoRevertBanner(
                pending = pending,
                onKeep = { AppGraph.autoRevertGuard.keep() },
                onRevertNow = { AppGraph.autoRevertGuard.cancelAndRevert() },
            )
        }

        // Single non-blocking backend-offline banner (when wizard_done && live probe failed)
        val offlineMsg = unlockState.offlineBannerMessage
        if (!onBootstrap && !unlockState.granted && offlineMsg != null) {
            BackendOfflineBanner(
                message = offlineMsg,
                onRestart = {
                    scope.launch {
                        AppGraph.unlockManager.requestGrant(
                            context = context,
                            onOpenWizard = {
                                navController.navigate(TunerRoute.Wizard) { launchSingleTop = true }
                            },
                        )
                    }
                },
                onOpenWizard = {
                    navController.navigate(TunerRoute.Wizard) { launchSingleTop = true }
                },
            )
        }

        HairlineDivider(color = TunerColors.line)

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            AnimatedVisibility(
                visible = !onBootstrap && railExpanded,
                enter = expandHorizontally(
                    animationSpec = tween(durationMillis = 120, easing = LinearEasing),
                    expandFrom = Alignment.Start,
                ),
                exit = shrinkHorizontally(
                    animationSpec = tween(durationMillis = 120, easing = LinearEasing),
                    shrinkTowards = Alignment.Start,
                ),
            ) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    LeftRailNav(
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
                        onCollapse = { railExpanded = false },
                    )
                    HairlineDivider(vertical = true, color = TunerColors.line)
                }
            }

            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(TunerColors.bg),
                enterTransition = {
                    androidx.compose.animation.fadeIn(
                        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
                    )
                },
                exitTransition = {
                    androidx.compose.animation.fadeOut(
                        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
                    )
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
                composable<TunerRoute.Pro> {
                    ProScreen()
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
                                    shaperParamsProvider = { AppGraph.shaperParams.value },
                                    onShaperParamsChanged = { AppGraph.updateShaperParams(it) },
                                    autoRevertGuard = AppGraph.autoRevertGuard,
                                ) as T
                            }
                        },
                    )
                    CurveScreen(
                        viewModel = curveVm,
                        onPlayCurve = { curve, cfg ->
                            startCurvePlaybackSafe(context, curve, cfg)
                        },
                        onStopCurve = {
                            stopCurvePlaybackSafe(context)
                        },
                    )
                }
                composable<TunerRoute.Shaper> {
                    ShaperScreen()
                }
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
                    CircleWizardScreen(
                        onFinished = { navController.popBackStack() },
                    )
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
        }

        HairlineDivider(color = TunerColors.line)

        BottomStatusStrip(status = systemStatus)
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
}

private fun startTunerServiceSafe(context: Context) {
    runCatching {
        val intent = Intent(context, TunerService::class.java).apply {
            action = TunerService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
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

private fun toggleOverlayServiceSafe(context: Context) {
    if (OverlayGraphService.isRunning) {
        runCatching {
            val stopIntent = Intent(context, OverlayGraphService::class.java).apply {
                action = OverlayGraphService.ACTION_STOP
            }
            context.startService(stopIntent)
        }
        return
    }
    if (!Settings.canDrawOverlays(context)) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        return
    }
    runCatching {
        val intent = Intent(context, OverlayGraphService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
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
            .background(TunerColors.danger.copy(alpha = 0.14f))
            .border(1.dp, TunerColors.danger)
            .padding(horizontal = 10.dp, vertical = 6.dp)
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
private fun BackendOfflineBanner(
    message: String,
    onRestart: () -> Unit,
    onOpenWizard: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TunerColors.warn.copy(alpha = 0.14f))
            .border(1.dp, TunerColors.warn)
            .clickable(role = Role.Button, onClick = onRestart)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("backend_offline_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(
            text = message,
            style = TunerType.monoSmall,
            color = TunerColors.warn,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TunerButton(label = "RESTART", onClick = onRestart, accent = true)
        TunerButton(label = "WIZ", onClick = onOpenWizard)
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
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.warn,
            contentPadding = 14.dp,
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
private fun TopInstrumentBar(
    title: String,
    status: SystemStatusState,
    tierLabel: String,
    ffLabel: String,
    showRailExpandButton: Boolean,
    showResetButton: Boolean,
    onExpandRail: () -> Unit,
    onResetClick: () -> Unit,
    onOpenBootstrap: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(TunerColors.surface)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showRailExpandButton) {
            val expandCd = stringResource(R.string.rail_expand_cd)
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(48.dp)
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                        onClick = onExpandRail,
                    )
                    .testTag("rail_expand_button")
                    .semantics { contentDescription = expandCd },
                contentAlignment = Alignment.Center,
            ) {
                TunerGeometricIcon(
                    kind = TunerIconKind.EXPAND,
                    selected = false,
                    size = 18.dp,
                )
            }
        } else {
            TunerGlyphMark(
                active = status.adbConnected,
                size = 20.dp,
            )
        }

        MonoText(
            text = title.uppercase(),
            style = TunerType.value14,
            color = TunerColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showResetButton) {
                val hasDirty = status.dirtyKeyCount > 0
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .background(
                            if (hasDirty) TunerColors.warn.copy(alpha = 0.14f) else TunerColors.surfaceRaised,
                            RoundedCornerShape(2.dp),
                        )
                        .border(
                            1.dp,
                            if (hasDirty) TunerColors.warn else TunerColors.line,
                            RoundedCornerShape(2.dp),
                        )
                        .clickable(role = Role.Button, onClick = onResetClick)
                        .padding(horizontal = 6.dp)
                        .testTag("topbar_reset_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "RESET",
                        style = TunerType.monoSmall,
                        color = if (hasDirty) TunerColors.warn else TunerColors.textMuted,
                        maxLines = 1,
                    )
                }
            }
            StatusBadge(
                text = if (status.adbConnected) "ADB ●" else "ADB ○",
                on = status.adbConnected,
                modifier = Modifier
                    .clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                        onClick = onOpenBootstrap,
                    )
                    .testTag("badge_adb"),
            )
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .background(TunerColors.bg, RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.line, RoundedCornerShape(2.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = tierLabel,
                    style = TunerType.monoSmall,
                    color = if (status.adbConnected) TunerColors.accent else TunerColors.textMuted,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .background(TunerColors.bg, RoundedCornerShape(2.dp))
                    .border(1.dp, TunerColors.accent.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                    .padding(horizontal = 6.dp)
                    .testTag("topbar_ff_badge"),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = ffLabel,
                    style = TunerType.monoSmall,
                    color = TunerColors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LeftRailNav(
    destinations: List<TunerDestination>,
    activeDestination: TunerDestination,
    onSelect: (TunerDestination) -> Unit,
    onCollapse: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight()
            .background(TunerColors.surface),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            destinations.forEach { dest ->
                val selected = dest.route == activeDestination.route
                RailNavItem(
                    destination = dest,
                    selected = selected,
                    onClick = { onSelect(dest) },
                )
                HairlineDivider(color = TunerColors.line.copy(alpha = 0.55f))
            }
        }

        HairlineDivider(color = TunerColors.line)

        val collapseCd = stringResource(R.string.rail_collapse_cd)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                    onClick = onCollapse,
                )
                .testTag("rail_collapse_button")
                .semantics { contentDescription = collapseCd },
            contentAlignment = Alignment.Center,
        ) {
            TunerGeometricIcon(
                kind = TunerIconKind.COLLAPSE,
                selected = false,
                size = 18.dp,
            )
        }
    }
}

@Composable
private fun RailNavItem(
    destination: TunerDestination,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .background(if (selected) TunerColors.surfaceRaised else TunerColors.surface)
            .clickable(
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = TunerColors.accent.copy(alpha = 0.2f)),
                onClick = onClick,
            )
            .testTag(destination.testTag)
            .semantics { contentDescription = destination.title },
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(TunerColors.accent),
            )
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            TunerGeometricIcon(
                kind = destination.icon,
                selected = selected,
                size = 20.dp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            MonoText(
                text = destination.shortLabel,
                style = TunerType.monoSmall.copy(
                    fontSize = 9.sp,
                    letterSpacing = 0.08.sp,
                ),
                color = if (selected) TunerColors.accent else TunerColors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BottomStatusStrip(status: SystemStatusState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .background(TunerColors.surface)
            .padding(horizontal = 8.dp)
            .testTag("bottom_status_strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(
            text = "PKG:${status.foregroundPackage}",
            style = TunerType.monoSmall,
            color = TunerColors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.2f),
        )
        HairlineDivider(
            vertical = true,
            color = TunerColors.line,
            modifier = Modifier.height(12.dp),
        )
        MonoText(
            text = "PRF:${status.activeProfile}",
            style = TunerType.monoSmall,
            color = TunerColors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.9f),
        )
        HairlineDivider(
            vertical = true,
            color = TunerColors.line,
            modifier = Modifier.height(12.dp),
        )
        MonoText(
            text = "DIRTY:${status.dirtyKeyCount}",
            style = TunerType.monoSmall,
            color = if (status.dirtyKeyCount > 0) TunerColors.warn else TunerColors.textMuted,
            maxLines = 1,
        )
        HairlineDivider(
            vertical = true,
            color = TunerColors.line,
            modifier = Modifier.height(12.dp),
        )
        MonoText(
            text = status.lastCommandStatus,
            style = TunerType.monoSmall,
            color = TunerColors.textPrimary,
            maxLines = 1,
        )
    }
}
