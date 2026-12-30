package dev.tuner.app.core.lock

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow

/**
 * Head-rail executor facade over [HeadLevelExecutor].
 * Guarantees UP event release in finally and via watchdog / panic release.
 */
class RailExecutor(
    private val headLevelExecutor: HeadLevelExecutor,
) {
    val isExecuting: StateFlow<Boolean> get() = headLevelExecutor.isExecuting
    val lastTrail: StateFlow<List<Pair<Float, Float>>> get() = headLevelExecutor.lastTrail
    val lastStatus: StateFlow<String?> get() = headLevelExecutor.lastStatus
    val lockedActive: StateFlow<Boolean> get() = headLevelExecutor.lockedActive

    fun buildScriptedSequence(
        rail: HeadRail,
        screenW: Int = 1080,
        screenH: Int = 2400,
    ): List<String> = headLevelExecutor.buildScriptedSequence(rail, screenW, screenH)

    suspend fun execute(
        rail: HeadRail,
        tier: String = "SCRIPTED",
        screenW: Int = 1080,
        screenH: Int = 2400,
    ): HeadLevelExecResult = headLevelExecutor.execute(rail, tier, screenW, screenH)

    suspend fun repeatX3(
        rail: HeadRail,
        screenW: Int,
        screenH: Int,
    ): RepeatX3Report = headLevelExecutor.repeatX3(rail, screenW, screenH)

    fun attachJob(job: Job) = headLevelExecutor.attachJob(job)

    fun panicRelease() = headLevelExecutor.panicRelease()
}
