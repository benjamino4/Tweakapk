package dev.tuner.app.core.lock

import kotlinx.coroutines.flow.StateFlow

/**
 * Head-rail repository facade over [LockRepository] providing clean rail CRUD
 * for CLAMP / SNAP / SNAP_HOLD rails with free horizontal X movement.
 */
typealias HeadRail = HeadLevelLock

class RailRepository(
    private val lockRepository: LockRepository,
) {
    val rails: StateFlow<List<HeadRail>> get() = lockRepository.headLevelLocks

    fun activeRail(): HeadRail? = lockRepository.headLevelLocks.value.firstOrNull()

    fun saveRail(rail: HeadRail) = lockRepository.saveHeadLevelLock(rail)

    fun deleteRail(id: String) = lockRepository.deleteHeadLevelLock(id)

    fun exportJson(): String = lockRepository.exportJson()

    fun importJson(raw: String): Result<Int> = lockRepository.importJson(raw)
}
