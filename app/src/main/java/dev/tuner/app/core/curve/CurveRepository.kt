package dev.tuner.app.core.curve

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DragPhysicsBundle(
    val swipe: DragPhysics = DragPhysics(distancePx = 320f, durationMs = 120L, samples = 24, velocityProfile = VelocityProfile.FLICK_BRAKE),
    val drag: DragPhysics = DragPhysics(distancePx = 240f, durationMs = 220L, samples = 30, velocityProfile = VelocityProfile.EASE_OUT),
)

/**
 * Unified repository for curve tuning state and physical drag constraints.
 * Wraps [GraphTuneStore] and persists [DragPhysics] in app storage.
 */
class CurveRepository(
    private val json: Json,
    private val graphTuneStore: GraphTuneStore,
    private val storageDir: File? = null,
) {
    private val physicsFile: File? get() = storageDir?.let { File(it, "drag_physics.json") }

    private val _physics = MutableStateFlow(loadPhysics())
    val physics: StateFlow<DragPhysicsBundle> = _physics.asStateFlow()

    fun physicsFor(gesture: GestureClass): DragPhysics = when (gesture) {
        GestureClass.SWIPE -> _physics.value.swipe
        GestureClass.DRAG -> _physics.value.drag
    }

    fun savePhysics(gesture: GestureClass, value: DragPhysics) {
        val clamped = value.clamped()
        val next = when (gesture) {
            GestureClass.SWIPE -> _physics.value.copy(swipe = clamped)
            GestureClass.DRAG -> _physics.value.copy(drag = clamped)
        }
        _physics.value = next
        persistPhysics(next)
    }

    suspend fun loadCurves(): GraphTuneBundle = graphTuneStore.load()

    suspend fun saveCurves(bundle: GraphTuneBundle) = graphTuneStore.save(bundle)

    private fun loadPhysics(): DragPhysicsBundle {
        val f = physicsFile ?: return DragPhysicsBundle()
        if (!f.exists()) return DragPhysicsBundle()
        return runCatching {
            json.decodeFromString(DragPhysicsBundle.serializer(), f.readText())
        }.getOrDefault(DragPhysicsBundle())
    }

    private fun persistPhysics(bundle: DragPhysicsBundle) {
        val f = physicsFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(json.encodeToString(DragPhysicsBundle.serializer(), bundle))
        }
    }
}
