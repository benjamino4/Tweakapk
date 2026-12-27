package dev.tuner.app.di

import android.content.Context
import dev.tuner.app.core.profile.ProfileRepository
import dev.tuner.app.core.registry.AuditLogRepository
import dev.tuner.app.core.registry.AutoRevertGuard
import dev.tuner.app.core.registry.ExplainerAssetLoader
import dev.tuner.app.core.registry.PendingAutoRevert
import dev.tuner.app.core.registry.RegistryRepository
import dev.tuner.app.core.shell.ExportBackend
import dev.tuner.app.core.shell.ShellRouter
import dev.tuner.app.core.shell.ShizukuBackend
import dev.tuner.app.service.TunerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

data class SystemStatusState(
    val adbConnected: Boolean = false,
    val telemetryActive: Boolean = false,
    val foregroundPackage: String = "--",
    val activeProfile: String = "NONE",
    val dirtyKeyCount: Int = 0,
    val lastCommandStatus: String = "IDLE",
    val lastCommand: String = "shizuku probe",
    val lastCommandOutput: String = "IDLE",
)

/**
 * Lightweight manual DI graph. Holds lazy singletons without Hilt.
 */
object AppGraph {
    private lateinit var appContext: Context

    @Volatile
    private var crashHandlerInstalled = false

    fun init(context: Context) {
        appContext = context.applicationContext
        dev.tuner.app.core.registry.ExplainerStore.init(appContext)
        refreshCapabilities()
        autoProfileEngine.load()
        if (!crashHandlerInstalled) {
            crashHandlerInstalled = true
            dev.tuner.app.core.lock.LockCrashHandler.install(
                backendProvider = { shellRouter.activeBackend },
                lastTargetProvider = {
                    val c = lockRepository.circles.value.firstOrNull()
                    val dm = appContext.resources.displayMetrics
                    if (c != null) {
                        (c.centerX * dm.widthPixels).toInt() to (c.centerY * dm.heightPixels).toInt()
                    } else {
                        0 to 0
                    }
                },
            )
        }
    }

    val context: Context
        get() = checkInitialized()

    val ioScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    val json: Json by lazy {
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    val shizukuBackend: ShizukuBackend by lazy {
        ShizukuBackend(
            context = context,
            onStateChanged = {
                ioScope.launch { shellRouter.reprobe() }
            },
        )
    }

    val exportBackend: ExportBackend by lazy {
        ExportBackend()
    }

    val shellRouter: ShellRouter by lazy {
        ShellRouter(
            shizukuBackend = shizukuBackend,
            exportBackend = exportBackend,
            scope = ioScope,
            onStatusSynced = { _, adbConnected, lastCmd ->
                updateSystemStatus { current ->
                    current.copy(
                        adbConnected = adbConnected,
                        lastCommandStatus = lastCmd ?: current.lastCommandStatus,
                    )
                }
                refreshCapabilities(hasShizuku = adbConnected)
            },
            onCommandLogged = { cmd, output ->
                val cleanCmd = cmd.replace('\n', ' ').trim().take(72)
                updateSystemStatus { current ->
                    current.copy(
                        lastCommand = cleanCmd,
                        lastCommandOutput = output.take(72),
                    )
                }
            },
        )
    }

    private val _capabilities = MutableStateFlow(dev.tuner.app.core.compat.Capabilities())
    val capabilities: StateFlow<dev.tuner.app.core.compat.Capabilities> = _capabilities.asStateFlow()

    val unlockStore: dev.tuner.app.core.shell.UnlockFlagStore by lazy {
        dev.tuner.app.core.shell.DataStoreUnlockStore(context = context)
    }

    val unlockManager: dev.tuner.app.core.shell.UnlockManager by lazy {
        dev.tuner.app.core.shell.UnlockManager(
            store = unlockStore,
            shizukuProbe = { shizukuBackend.isAvailable() },
            shizukuInstalledCheck = { dev.tuner.app.core.shell.UnlockManager.isShizukuInstalled(context) },
            shizukuStartOnBootCheck = { dev.tuner.app.core.shell.UnlockManager.detectShizukuStartOnBoot(context) },
            requestShizukuPermission = { shizukuBackend.requestPermission() },
            postOfflineNotification = { dev.tuner.app.core.shell.UnlockManager.postShizukuRestartNotification(context) },
        )
    }

    fun refreshCapabilities(
        hasShizuku: Boolean = systemStatus.value.adbConnected,
    ) {
        if (!::appContext.isInitialized) return
        _capabilities.value = dev.tuner.app.core.compat.AndroidCompat.probe(
            context = appContext,
            hasShizuku = hasShizuku,
        )
    }

    val explainerLoader: ExplainerAssetLoader by lazy {
        ExplainerAssetLoader(context = context, json = json)
    }

    val auditLogRepository: AuditLogRepository by lazy {
        AuditLogRepository(
            json = json,
            storageDir = File(context.filesDir, "registry"),
        )
    }

    val autoRevertGuard: AutoRevertGuard by lazy {
        AutoRevertGuard(
            scope = ioScope,
            onRevert = { descriptor, previousValue ->
                if (descriptor.id == "wm.density") {
                    val cmd = if (previousValue == "reset" || previousValue.isBlank()) {
                        "wm density reset"
                    } else {
                        "wm density $previousValue"
                    }
                    shellRouter.exec(cmd, 4_000L)
                } else {
                    registryRepository.write(descriptor, previousValue, triggerAutoRevert = false)
                }
            },
            onStateChanged = { pending: PendingAutoRevert? ->
                runCatching { TunerService.syncAutoRevertNotification(context, pending) }
            },
        )
    }

    val impactTimeline: dev.tuner.app.core.telemetry.ImpactTimeline by lazy {
        dev.tuner.app.core.telemetry.ImpactTimeline()
    }

    val appSettings: dev.tuner.app.core.settings.AppSettingsRepository by lazy {
        dev.tuner.app.core.settings.AppSettingsRepository(
            json = json,
            storageDir = File(context.filesDir, "settings"),
        )
    }

    val powerToggleStore: dev.tuner.app.core.boost.PowerToggleStore by lazy {
        dev.tuner.app.core.boost.DataStorePowerToggleStore(context = context)
    }

    val powerToggleExecutor: dev.tuner.app.core.boost.PowerToggleExecutor by lazy {
        dev.tuner.app.core.boost.PowerToggleExecutor(
            router = shellRouter,
            store = powerToggleStore,
        )
    }

    val freeFireDetector: dev.tuner.app.core.boost.FreeFireDetector by lazy {
        dev.tuner.app.core.boost.FreeFireDetector(
            initialPackage = dev.tuner.app.core.boost.FreeFireDetector.DEFAULT_PACKAGE,
        )
    }

    val boostOrchestrator: dev.tuner.app.core.boost.BoostOrchestrator by lazy {
        dev.tuner.app.core.boost.BoostOrchestrator(
            router = shellRouter,
            registry = registryRepository,
        )
    }

    val accessibilityTuner: dev.tuner.app.core.boost.AccessibilityTuner by lazy {
        dev.tuner.app.core.boost.AccessibilityTuner()
    }

    val boostEngine: dev.tuner.app.core.boost.BoostEngine by lazy {
        dev.tuner.app.core.boost.BoostEngine(
            shellRouter = shellRouter,
            registry = registryRepository,
            auditLog = auditLogRepository,
            json = json,
            storageDir = File(context.filesDir, "boost"),
            onStatusUpdate = { status ->
                updateSystemStatus { it.copy(lastCommandStatus = status) }
            },
            powerToggleExecutor = powerToggleExecutor,
            freeFireDetector = freeFireDetector,
            boostOrchestrator = boostOrchestrator,
            accessibilityTuner = accessibilityTuner,
        )
    }

    @Volatile
    private var lastAutoProfileSnapshot: Map<String, String> = emptyMap()

    val foregroundWatcher: dev.tuner.app.core.foreground.ForegroundWatcher by lazy {
        dev.tuner.app.core.foreground.ForegroundWatcher(
            context = context,
            scope = ioScope,
            onPackageChanged = { pkg ->
                updateSystemStatus { it.copy(foregroundPackage = pkg) }
                handleForegroundAppChange(pkg)
            },
        )
    }

    val telemetryCollector: dev.tuner.app.core.telemetry.TelemetryCollector by lazy {
        dev.tuner.app.core.telemetry.TelemetryCollector(
            context = context,
            scope = ioScope,
            backendProvider = { shellRouter.activeBackend },
            tierProvider = { shellRouter.currentTier.value },
            foregroundPkgProvider = { systemStatus.value.foregroundPackage },
            onActiveChanged = { active ->
                updateSystemStatus { it.copy(telemetryActive = active) }
            },
            autoPauseEnabledProvider = { appSettings.settings.value.telemetryAutoPause },
        )
    }

    val curvePlayer: dev.tuner.app.core.curve.CurvePlayer by lazy {
        dev.tuner.app.core.curve.CurvePlayer(
            backendProvider = { shellRouter.activeBackend },
            tierProvider = { shellRouter.currentTier.value },
            onPlayStarted = { curve, cfg ->
                impactTimeline.record(
                    keyId = "curve.play.${curve.preset.name.lowercase()}",
                    before = null,
                    after = "${cfg.sampleCount}pts/${cfg.totalDurationMs}ms",
                    source = dev.tuner.app.core.telemetry.ImpactSource.CURVE,
                )
            },
            onPlayFinished = { _, msg ->
                updateSystemStatus { it.copy(lastCommandStatus = if (msg.startsWith("PLAYED")) "CURVE_OK" else "CURVE_END") }
            },
        )
    }

    @Volatile
    var pendingCurvePlay: Pair<dev.tuner.app.core.curve.CurveModel, dev.tuner.app.core.curve.CurvePlayConfig>? = null

    private val _shaperParams = MutableStateFlow(dev.tuner.app.core.curve.ShaperParams())
    val shaperParams: StateFlow<dev.tuner.app.core.curve.ShaperParams> = _shaperParams.asStateFlow()

    fun updateShaperParams(params: dev.tuner.app.core.curve.ShaperParams) {
        _shaperParams.value = params
    }

    val lockRepository: dev.tuner.app.core.lock.LockRepository by lazy {
        dev.tuner.app.core.lock.LockRepository(
            json = json,
            storageDir = File(context.filesDir, "locks"),
        )
    }

    val lockExecutor: dev.tuner.app.core.lock.LockExecutor by lazy {
        dev.tuner.app.core.lock.LockExecutor(
            backendProvider = { shellRouter.activeBackend },
            tierProvider = { shellRouter.currentTier.value },
            scope = ioScope,
            onEvent = { lock, tag ->
                impactTimeline.record(
                    keyId = "lock.${lock.name}.$tag",
                    before = null,
                    after = "${lock.mode.label}(${lock.trigger.label})",
                    source = dev.tuner.app.core.telemetry.ImpactSource.CURVE,
                )
            },
        )
    }

    @Volatile
    var pendingLockExecution: Triple<dev.tuner.app.core.lock.LockPoint, Pair<Float, Float>, Pair<Int, Int>>? = null

    val activeLock: MutableStateFlow<dev.tuner.app.core.lock.HeadLevelLock?> = MutableStateFlow(null)

    val holdCoords: MutableStateFlow<Pair<Float, Float>> = MutableStateFlow(0f to 0f)

    val autoProfileEngine: dev.tuner.app.core.profile.AutoProfileEngine by lazy {
        dev.tuner.app.core.profile.AutoProfileEngine(
            context = context,
            registry = registryRepository,
        )
    }

    val headLevelExecutor: dev.tuner.app.core.lock.HeadLevelExecutor by lazy {
        dev.tuner.app.core.lock.HeadLevelExecutor(
            backendProvider = { shellRouter.activeBackend },
            tierProvider = { shellRouter.currentTier.value },
            json = json,
            scope = ioScope,
            onEvent = { lock, tag, detail ->
                impactTimeline.record(
                    keyId = "headlock.${lock.name}.$tag",
                    before = null,
                    after = detail,
                    source = dev.tuner.app.core.telemetry.ImpactSource.CURVE,
                )
            },
        )
    }

    val registryRepository: RegistryRepository by lazy {
        RegistryRepository(
            backendProvider = { shellRouter.activeBackend },
            tierProvider = { shellRouter.currentTier.value },
            explainersProvider = { explainerLoader.load() },
            json = json,
            storageDir = File(context.filesDir, "registry"),
            onDirtyCountChanged = { count ->
                updateSystemStatus { it.copy(dirtyKeyCount = count) }
                runCatching { TunerService.syncDirtyNotification(context, count) }
            },
            onWriteAudit = { keyId, oldVal, newVal, result, detail ->
                auditLogRepository.append(
                    keyId = keyId,
                    oldValue = oldVal,
                    newValue = newVal,
                    result = result,
                    detail = detail,
                )
                if (result == "OK") {
                    impactTimeline.record(
                        keyId = keyId,
                        before = oldVal,
                        after = newVal,
                        source = dev.tuner.app.core.telemetry.ImpactSource.TWEAK,
                    )
                }
            },
            onDangerousWriteApplied = { descriptor, previousValue, writtenValue ->
                autoRevertGuard.arm(descriptor, previousValue, writtenValue)
            },
        )
    }

    val profileRepository: ProfileRepository by lazy {
        ProfileRepository(
            json = json,
            storageDir = File(context.filesDir, "profiles"),
            onActiveProfileChanged = { name ->
                updateSystemStatus { it.copy(activeProfile = name) }
                if (name != "NONE") {
                    impactTimeline.record(
                        keyId = "profile.$name",
                        before = null,
                        after = "APPLIED",
                        source = dev.tuner.app.core.telemetry.ImpactSource.PROFILE,
                    )
                }
            },
        )
    }

    val safety: dev.tuner.app.core.shell.Safety by lazy {
        dev.tuner.app.core.shell.Safety(
            json = json,
            storageDir = File(context.filesDir, "shell"),
        )
    }

    val scriptRepository: dev.tuner.app.core.shell.ScriptRepository by lazy {
        dev.tuner.app.core.shell.ScriptRepository(
            json = json,
            storageDir = File(context.filesDir, "shell"),
        )
    }

    private val _systemStatus = MutableStateFlow(SystemStatusState())
    val systemStatus: StateFlow<SystemStatusState> = _systemStatus.asStateFlow()

    fun updateSystemStatus(transform: (SystemStatusState) -> SystemStatusState) {
        _systemStatus.value = transform(_systemStatus.value)
    }

    fun triggerResetAll() {
        ioScope.launch {
            boostEngine.restoreAll()
            updateSystemStatus {
                it.copy(
                    activeProfile = "NONE",
                    lastCommandStatus = "RESTORE_ALL",
                )
            }
        }
    }

    private fun handleForegroundAppChange(pkg: String) {
        if (!appSettings.settings.value.autoApplyProfiles) return
        val match = profileRepository.profiles.value.firstOrNull {
            it.perGamePackage != null && it.perGamePackage.equals(pkg, ignoreCase = true)
        } ?: return
        if (profileRepository.activeProfileId.value == match.id) return
        if (shellRouter.currentTier.value == dev.tuner.app.core.shell.ShellTier.EXPORT) return

        ioScope.launch {
            val snapshot = LinkedHashMap<String, String>()
            val keyMap = registryRepository.keys.value.associateBy { it.id }
            match.values.keys.forEach { keyId ->
                keyMap[keyId]?.currentValue?.let { snapshot[keyId] = it }
            }
            lastAutoProfileSnapshot = snapshot
            val summary = profileRepository.applyProfile(match, registryRepository)
            if (summary.succeeded > 0) {
                updateSystemStatus { it.copy(lastCommandStatus = "AUTO:${match.name.take(8).uppercase()}") }
                runCatching { TunerService.notifyAutoProfileApplied(context, match.name, pkg) }
            }
        }
    }

    suspend fun undoLastAutoProfile() {
        val snap = lastAutoProfileSnapshot
        if (snap.isEmpty()) return
        val keyMap = registryRepository.keys.value.associateBy { it.id }
        snap.forEach { (id, prevVal) ->
            keyMap[id]?.let { desc ->
                registryRepository.write(desc, prevVal, triggerAutoRevert = false)
            }
        }
        lastAutoProfileSnapshot = emptyMap()
        updateSystemStatus { it.copy(activeProfile = "NONE", lastCommandStatus = "AUTO_UNDO") }
    }

    private fun checkInitialized(): Context {
        check(::appContext.isInitialized) {
            "AppGraph.init(context) must be called before accessing AppGraph.context"
        }
        return appContext
    }
}
