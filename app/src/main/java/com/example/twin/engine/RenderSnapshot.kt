package com.example.twin.engine

/**
 * Simulation lifecycle phases.
 */
enum class Phase {
    READY,
    COUNTDOWN,
    PLAYING,
    PAUSED,
    DEAD
}

/**
 * Preallocated snapshot read only inside the Compose Canvas draw phase (D07).
 * Zero allocations when updated each frame.
 */
class RenderSnapshot {
    var phase: Phase = Phase.READY
    var orbAX: Float = 25f
    var orbBX: Float = 75f
    var orbY: Float = Config.OY.toFloat()
    var orbR: Float = Config.R.toFloat()
    var u: Float = 0.5f

    var ghostActive: Boolean = false
    var ghostAX: Float = 25f
    var ghostBX: Float = 75f

    var score: Int = 0
    var passes: Int = 0
    var nearMisses: Int = 0
    var perfects: Int = 0
    var syncLevel: Int = 0
    var maxSyncLevel: Int = 0

    var currentZoneIndex: Int = 0
    var prevZoneIndex: Int = 0
    var zoneBlend: Float = 1f
    var zoneLoopCycle: Int = 0

    var lanesSwapped: Boolean = false
    var swapWarningActive: Boolean = false

    var invulnerableRemainingSec: Float = 0f
    var deathSlowMoProgress: Float = 0f // 0..1 during 1.2s beat
    var deathOrbLane: Int = 0
    var deathOrbX: Float = 25f
    var shakeOffsetX: Float = 0f
    var shakeOffsetY: Float = 0f

    var barAlpha: Float = 1f

    val bars: BarPool = BarPool(16)
    val barInterpolatedY: FloatArray = FloatArray(16)
    val trail: TrailBuffer = TrailBuffer(24)
    val particles: ParticlePool = ParticlePool(64)

    var tutorialStep: Int = 0
    var tutorialPasses: Int = 0
    var elapsedPlaySec: Double = 0.0
}

/**
 * Events emitted by [Engine] into a preallocated event ring buffer drained by ViewModel.
 */
sealed interface EngineEvent {
    data object Started : EngineEvent
    data class Passed(val score: Int, val syncLevel: Int) : EngineEvent
    data class NearMiss(val lane: Int, val x: Double) : EngineEvent
    data class Perfect(val syncLevel: Int) : EngineEvent
    data class ZoneChanged(val zone: ZoneId) : EngineEvent
    data class Died(
        val score: Int,
        val passes: Int,
        val nearMisses: Int,
        val perfects: Int,
        val maxSync: Int,
        val deathLane: Int,
        val deathX: Double,
        val requiredSlewAtDeath: Double,
        val durationMs: Long,
        val seed: Int,
        val mode: GameMode,
        val ghostBlob: ByteArray
    ) : EngineEvent
    data object Paused : EngineEvent
    data object Resumed : EngineEvent
    data object TutorialStepCompleted : EngineEvent
    data object TutorialFinished : EngineEvent
    data object ZenBounced : EngineEvent
}
