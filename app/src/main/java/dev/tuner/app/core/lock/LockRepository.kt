package dev.tuner.app.core.lock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class LocksExportBundle(
    val lockPoints: List<LockPoint> = emptyList(),
    val headLevelLocks: List<HeadLevelLock> = emptyList(),
    val lockCircles: List<LockCircle> = emptyList(),
)

/**
 * Persisted JSON store for LockPoints, HeadLevelLocks, and LockCircles.
 */
class LockRepository(
    private val json: Json,
    private val storageDir: File? = null,
) {
    private val locksFile: File? get() = storageDir?.let { File(it, "locks.json") }
    private val headLocksFile: File? get() = storageDir?.let { File(it, "head_locks.json") }
    private val circlesFile: File? get() = storageDir?.let { File(it, "lock_circles.json") }
    private val mutex = Any()

    private val _locks = MutableStateFlow(loadList(locksFile, ListSerializer(LockPoint.serializer())))
    val locks: StateFlow<List<LockPoint>> = _locks.asStateFlow()

    private val _headLevelLocks = MutableStateFlow(loadList(headLocksFile, ListSerializer(HeadLevelLock.serializer())))
    val headLevelLocks: StateFlow<List<HeadLevelLock>> = _headLevelLocks.asStateFlow()

    private val _circles = MutableStateFlow(loadList(circlesFile, ListSerializer(LockCircle.serializer())))
    val circles: StateFlow<List<LockCircle>> = _circles.asStateFlow()

    fun save(lockPoint: LockPoint) {
        synchronized(mutex) {
            val next = upsert(_locks.value, lockPoint) { it.id }
            _locks.value = next
            persistList(locksFile, ListSerializer(LockPoint.serializer()), next)
        }
    }

    fun delete(id: String) {
        synchronized(mutex) {
            val next = _locks.value.filterNot { it.id == id }
            _locks.value = next
            persistList(locksFile, ListSerializer(LockPoint.serializer()), next)
        }
    }

    fun saveHeadLevelLock(headLock: HeadLevelLock) {
        synchronized(mutex) {
            val next = upsert(_headLevelLocks.value, headLock) { it.id }
            _headLevelLocks.value = next
            persistList(headLocksFile, ListSerializer(HeadLevelLock.serializer()), next)
        }
    }

    fun deleteHeadLevelLock(id: String) {
        synchronized(mutex) {
            val next = _headLevelLocks.value.filterNot { it.id == id }
            _headLevelLocks.value = next
            persistList(headLocksFile, ListSerializer(HeadLevelLock.serializer()), next)
        }
    }

    fun saveCircle(circle: LockCircle) {
        synchronized(mutex) {
            val next = upsert(_circles.value, circle) { it.id }
            _circles.value = next
            persistList(circlesFile, ListSerializer(LockCircle.serializer()), next)
        }
    }

    fun deleteCircle(id: String) {
        synchronized(mutex) {
            val next = _circles.value.filterNot { it.id == id }
            _circles.value = next
            persistList(circlesFile, ListSerializer(LockCircle.serializer()), next)
        }
    }

    fun exportJson(): String {
        val bundle = LocksExportBundle(
            lockPoints = _locks.value,
            headLevelLocks = _headLevelLocks.value,
            lockCircles = _circles.value,
        )
        return json.encodeToString(LocksExportBundle.serializer(), bundle)
    }

    fun importJson(raw: String): Result<Int> = runCatching {
        // Support both unified LocksExportBundle and legacy List<LockPoint>
        val bundle = runCatching {
            json.decodeFromString(LocksExportBundle.serializer(), raw)
        }.getOrElse {
            val legacy = json.decodeFromString(ListSerializer(LockPoint.serializer()), raw)
            LocksExportBundle(lockPoints = legacy)
        }
        synchronized(mutex) {
            val mergedLocks = (_locks.value + bundle.lockPoints).distinctBy { it.id }
            val mergedHeads = (_headLevelLocks.value + bundle.headLevelLocks).distinctBy { it.id }
            val mergedCircles = (_circles.value + bundle.lockCircles).distinctBy { it.id }
            _locks.value = mergedLocks
            _headLevelLocks.value = mergedHeads
            _circles.value = mergedCircles
            persistList(locksFile, ListSerializer(LockPoint.serializer()), mergedLocks)
            persistList(headLocksFile, ListSerializer(HeadLevelLock.serializer()), mergedHeads)
            persistList(circlesFile, ListSerializer(LockCircle.serializer()), mergedCircles)
        }
        bundle.lockPoints.size + bundle.headLevelLocks.size + bundle.lockCircles.size
    }

    private fun <T> upsert(list: List<T>, item: T, idOf: (T) -> String): List<T> {
        val idx = list.indexOfFirst { idOf(it) == idOf(item) }
        return if (idx >= 0) {
            list.toMutableList().apply { set(idx, item) }
        } else {
            list + item
        }
    }

    private fun <T> loadList(file: File?, serializer: kotlinx.serialization.KSerializer<List<T>>): List<T> {
        if (file == null || !file.exists()) return emptyList()
        return runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())
    }

    private fun <T> persistList(
        file: File?,
        serializer: kotlinx.serialization.KSerializer<List<T>>,
        list: List<T>,
    ) {
        if (file == null) return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(serializer, list))
        }
    }
}
