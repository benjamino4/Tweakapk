package dev.tuner.app.core.touch

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat as AndroidXNotificationCompat
import com.example.R
import dev.tuner.app.core.compat.ForegroundServiceCompat
import dev.tuner.app.core.compat.TunerNotifications
import dev.tuner.app.service.TunerAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

@Serializable
enum class GyroCurve(val label: String) {
    LINEAR("Linear"),
    EASE_OUT("Ease-Out"),
    S_CURVE("S-Curve"),
}

@Serializable
data class GyroAssistConfig(
    val enabled: Boolean = false,
    val sensitivity: Float = 1.0f,
    val deadzone: Float = 0.02f,
    val smoothing: Float = 0.4f,
    val curve: GyroCurve = GyroCurve.LINEAR,
    val maxStepPx: Int = 12,
    val biasX: Float = 0f,
    val biasY: Float = 0f,
)

data class GyroAssistRuntimeState(
    val hasGyro: Boolean = true,
    val running: Boolean = false,
    val calibrating: Boolean = false,
    val statusText: String = "OFF",
    val eventsInjected: Int = 0,
    val config: GyroAssistConfig = GyroAssistConfig(),
)

/**
 * Foreground service that reads TYPE_GYROSCOPE at SENSOR_DELAY_GAME, subtracts calibrated bias,
 * applies deadzone + smoothing + curve, converts to clamped px delta, and dispatches look swipes
 * via [TunerAccessibilityService.dispatchLookSwipe].
 *
 * Honesty note: scripted look swipes via Accessibility only — no memory hook, no enemy detection,
 * depends on device gyro quality. Stops when disabled or app is backgrounded.
 */
class GyroAssistService : Service(), SensorEventListener {

    companion object {
        const val ACTION_START = "dev.tuner.app.GYRO_START"
        const val ACTION_STOP = "dev.tuner.app.GYRO_STOP"
        const val ACTION_CALIBRATE = "dev.tuner.app.GYRO_CALIBRATE"
        private const val NOTIFICATION_ID = 2008
        private const val FILE_NAME = "gyro_assist_config.json"

        const val HONESTY_NOTE =
            "Scripted look swipes via AccessibilityService — not a memory hook, no enemy detection, depends on gyro sensor quality."

        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val _runtimeState = MutableStateFlow(GyroAssistRuntimeState())
        val runtimeState: StateFlow<GyroAssistRuntimeState> = _runtimeState.asStateFlow()

        fun hasGyroscope(context: Context): Boolean {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            return sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        }

        fun loadConfig(context: Context): GyroAssistConfig {
            val file = File(File(context.filesDir, "touch"), FILE_NAME)
            if (!file.exists()) return GyroAssistConfig()
            return runCatching {
                json.decodeFromString(GyroAssistConfig.serializer(), file.readText())
            }.getOrDefault(GyroAssistConfig())
        }

        fun saveConfig(context: Context, config: GyroAssistConfig) {
            runCatching {
                val dir = File(context.filesDir, "touch")
                if (!dir.exists()) dir.mkdirs()
                File(dir, FILE_NAME).writeText(json.encodeToString(GyroAssistConfig.serializer(), config))
            }
            _runtimeState.update { it.copy(config = config, hasGyro = hasGyroscope(context)) }
        }

        fun refreshHardwareAvailability(context: Context) {
            val available = hasGyroscope(context)
            val cfg = loadConfig(context)
            _runtimeState.update {
                it.copy(
                    hasGyro = available,
                    config = cfg,
                    statusText = if (!available) "NO_GYRO" else if (it.running) "ACTIVE" else "OFF",
                )
            }
        }

        fun start(context: Context) {
            if (!hasGyroscope(context)) {
                _runtimeState.update { it.copy(hasGyro = false, running = false, statusText = "NO_GYRO") }
                return
            }
            val intent = Intent(context, GyroAssistService::class.java).setAction(ACTION_START)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GyroAssistService::class.java).setAction(ACTION_STOP)
            runCatching { context.stopService(intent) }
            _runtimeState.update {
                it.copy(
                    running = false,
                    calibrating = false,
                    config = it.config.copy(enabled = false),
                    statusText = if (it.hasGyro) "OFF" else "NO_GYRO",
                )
            }
        }

        fun applyCurve(normMag: Float, curve: GyroCurve): Float {
            val u = normMag.coerceIn(0f, 1f)
            return when (curve) {
                GyroCurve.LINEAR -> u
                GyroCurve.EASE_OUT -> 1f - (1f - u).pow(2)
                GyroCurve.S_CURVE -> u * u * (3f - 2f * u)
            }
        }

        fun dispatchTestSwipe(maxStepPx: Int, onDone: (String) -> Unit) {
            val step = maxStepPx.coerceIn(1, 40).toFloat()
            val ok = TunerAccessibilityService.dispatchLookSwipe(dxPx = step, dyPx = 0f, durationMs = 45L) { completed ->
                onDone("Events: ${if (completed) 1 else 0} · Service: ${if (completed) "OK" else "FAILED"}")
            }
            if (!ok) {
                onDone("Events: 0 · Service: FAILED")
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var sensorManager: SensorManager? = null
    private var gyroSensor: Sensor? = null
    private var calibrateJob: Job? = null

    private var smoothX = 0f
    private var smoothY = 0f
    private var lastDispatchMs = 0L

    private var calibratingSamples = false
    private var biasSumX = 0f
    private var biasSumY = 0f
    private var biasCount = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TunerNotifications.ensureChannels(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val cfg = loadConfig(this)
        _runtimeState.update {
            it.copy(
                hasGyro = gyroSensor != null,
                config = cfg,
                statusText = if (gyroSensor == null) "NO_GYRO" else "OFF",
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ForegroundServiceCompat.startForegroundCompat(
            service = this,
            notificationId = NOTIFICATION_ID,
            notification = buildNotification("Gyro Assist ready"),
        )
        if (gyroSensor == null) {
            _runtimeState.update { it.copy(hasGyro = false, running = false, statusText = "NO_GYRO") }
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopListening()
                stopSelf()
            }
            ACTION_CALIBRATE -> startCalibration()
            else -> startListening()
        }
        return START_NOT_STICKY
    }

    private fun startListening() {
        val sensor = gyroSensor ?: return
        val sm = sensorManager ?: return
        val cfg = loadConfig(this).copy(enabled = true)
        saveConfig(this, cfg)
        runCatching {
            sm.unregisterListener(this)
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        _runtimeState.update {
            it.copy(
                running = true,
                config = cfg,
                statusText = if (TunerAccessibilityService.isConnected) "ACTIVE" else "WAITING_A11Y",
            )
        }
    }

    private fun stopListening() {
        runCatching { sensorManager?.unregisterListener(this) }
        calibrateJob?.cancel()
        calibratingSamples = false
        _runtimeState.update {
            it.copy(
                running = false,
                calibrating = false,
                statusText = if (it.hasGyro) "OFF" else "NO_GYRO",
            )
        }
    }

    private fun startCalibration() {
        val sensor = gyroSensor ?: return
        val sm = sensorManager ?: return
        calibrateJob?.cancel()
        biasSumX = 0f
        biasSumY = 0f
        biasCount = 0
        calibratingSamples = true
        runCatching {
            sm.unregisterListener(this)
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        _runtimeState.update { it.copy(calibrating = true, statusText = "CALIBRATING (2s)...") }
        calibrateJob = scope.launch {
            delay(2_000L)
            calibratingSamples = false
            val bx = if (biasCount > 0) biasSumX / biasCount else 0f
            val by = if (biasCount > 0) biasSumY / biasCount else 0f
            val updated = _runtimeState.value.config.copy(biasX = bx, biasY = by)
            saveConfig(this@GyroAssistService, updated)
            _runtimeState.update {
                it.copy(
                    calibrating = false,
                    config = updated,
                    statusText = "CALIBRATED (bias ${"%.3f".format(bx)}, ${"%.3f".format(by)})",
                )
            }
            if (!updated.enabled) {
                stopListening()
                stopSelf()
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_GYROSCOPE) return
        val rawYaw = event.values[1]
        val rawPitch = event.values[0]

        if (calibratingSamples) {
            biasSumX += rawYaw
            biasSumY += rawPitch
            biasCount++
            return
        }

        val cfg = _runtimeState.value.config
        if (!cfg.enabled) return

        val dz = cfg.deadzone.coerceIn(0f, 0.2f)
        val adjX = rawYaw - cfg.biasX
        val adjY = rawPitch - cfg.biasY

        val cleanX = if (abs(adjX) <= dz) 0f else (adjX - sign(adjX) * dz)
        val cleanY = if (abs(adjY) <= dz) 0f else (adjY - sign(adjY) * dz)

        val alpha = (1f - cfg.smoothing.coerceIn(0f, 0.95f)).coerceIn(0.05f, 1f)
        smoothX += (cleanX - smoothX) * alpha
        smoothY += (cleanY - smoothY) * alpha

        if (abs(smoothX) < 0.004f && abs(smoothY) < 0.004f) return

        val now = System.currentTimeMillis()
        if (now - lastDispatchMs < 36L) return
        lastDispatchMs = now

        val sens = cfg.sensitivity.coerceIn(0.1f, 5.0f)
        val maxStep = cfg.maxStepPx.coerceIn(1, 40).toFloat()

        val normX = (abs(smoothX) * sens).coerceIn(0f, 1f)
        val normY = (abs(smoothY) * sens).coerceIn(0f, 1f)
        val dxPx = (applyCurve(normX, cfg.curve) * maxStep * sign(smoothX)).coerceIn(-maxStep, maxStep)
        val dyPx = (applyCurve(normY, cfg.curve) * maxStep * sign(smoothY)).coerceIn(-maxStep, maxStep)

        if (abs(dxPx) < 0.5f && abs(dyPx) < 0.5f) return

        if (TunerAccessibilityService.dispatchLookSwipe(dxPx = dxPx, dyPx = dyPx, durationMs = 24L)) {
            _runtimeState.update { it.copy(eventsInjected = it.eventsInjected + 1, statusText = "ACTIVE") }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    private fun buildNotification(text: String): Notification =
        AndroidXNotificationCompat.Builder(this, TunerNotifications.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_tuner_mark)
            .setContentTitle("TUNER Gyro Assist")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(AndroidXNotificationCompat.PRIORITY_LOW)
            .build()

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }
}
