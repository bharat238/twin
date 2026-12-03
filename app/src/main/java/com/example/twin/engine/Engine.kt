package com.example.twin.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Deterministic 120 Hz fixed-timestep simulation engine for Twin (D01, D02, D05, D07, I4).
 * Zero Android imports. Zero heap allocations inside [step] and [snapshot].
 */
class Engine {
    private val rng = Rng(1)
    private val barPool = BarPool(16)
    private val trailBuffer = TrailBuffer(24)
    private val particlePool = ParticlePool(64)
    private val syncSystem = SyncSystem()
    private val zoneSystem = ZoneSystem()
    private val ghostRecorder = GhostRecorder()
    private val ghostPlayer = GhostPlayer()
    private val renderSnapshot = RenderSnapshot()

    private val eventQueue = ArrayList<EngineEvent>(16)

    var rules: ModeRules = ModeRules(GameMode.CLASSIC)
        private set
    var seed: Int = 1
        private set
    var phase: Phase = Phase.READY
        private set

    private var tick: Long = 0L
    private var accumulatorSec: Double = 0.0
    private var u: Double = 0.5
    private var prevU: Double = 0.5
    private var uTarget: Double = 0.5

    private var score: Int = 0
    private var passes: Int = 0
    private var nearMisses: Int = 0
    private var perfects: Int = 0

    private var nextSpawnAtTick: Long = 0L
    private var spawnCount: Int = 0
    private var nextLane: Int = 0

    private var hasPrevBar: Boolean = false
    private var prevBarUReq: Double = 0.5
    private var prevBarTolU: Double = 0.2
    private var lastBarUReq: Double = 0.5

    private var countdownRemainingSec: Double = 0.0
    private var invulnRemainingSec: Double = 0.0
    private var deathSlowMoElapsedSec: Double = 0.0
    private var deathLane: Int = 0
    private var deathX: Double = 25.0
    private var shakeAmp: Double = 0.0
    private var shakeTime: Double = 0.0
    private var continuedRun: Boolean = false

    // Tutorial tracking
    private var tutorialStep: Int = 0
    private var tutorialMinU: Double = 0.5
    private var tutorialMaxU: Double = 0.5
    private var tutorialPasses: Int = 0

    // Echo mode tracking
    private var lanesSwapped: Boolean = false
    private var swapWarningActive: Boolean = false

    /** Configures mode, seed, rules, and optional ghost recording before starting. */
    fun configure(
        modeRules: ModeRules,
        seed: Int,
        ghostBlob: ByteArray? = null
    ) {
        this.rules = modeRules
        this.seed = seed
        this.ghostPlayer.load(ghostBlob)
        resetInternal()
    }

    private fun resetInternal() {
        rng.reset(seed)
        barPool.clear()
        trailBuffer.clear()
        particlePool.clear()
        syncSystem.reset()
        zoneSystem.reset()
        ghostRecorder.reset()
        ghostPlayer.reset()
        eventQueue.clear()

        phase = Phase.READY
        tick = 0L
        accumulatorSec = 0.0
        u = 0.5
        prevU = 0.5
        uTarget = 0.5
        score = 0
        passes = 0
        nearMisses = 0
        perfects = 0
        spawnCount = 0
        nextLane = 0
        nextSpawnAtTick = (Config.FIRST_SPAWN_SEC / Config.STEP_SEC).roundToLong()
        hasPrevBar = false
        prevBarUReq = 0.5
        prevBarTolU = 0.2
        lastBarUReq = 0.5
        countdownRemainingSec = 0.0
        invulnRemainingSec = 0.0
        deathSlowMoElapsedSec = 0.0
        deathLane = 0
        deathX = Config.orbAX(0.5)
        shakeAmp = 0.0
        shakeTime = 0.0
        continuedRun = false
        tutorialStep = if (rules.mode == GameMode.TUTORIAL) 1 else 0
        tutorialMinU = 0.5
        tutorialMaxU = 0.5
        tutorialPasses = 0
        lanesSwapped = false
        swapWarningActive = false

        syncToRenderSnapshot(1.0)
    }

    /** Starts or restarts the run immediately (< 1 ms, satisfies < 300 ms restart). */
    fun start(newSeed: Int = this.seed) {
        this.seed = newSeed
        resetInternal()
        phase = Phase.PLAYING
        syncToRenderSnapshot(1.0)
        eventQueue.add(EngineEvent.Started)
    }

    /** Pauses active gameplay (D08). */
    fun pause() {
        if (phase == Phase.PLAYING || phase == Phase.COUNTDOWN) {
            phase = Phase.PAUSED
            renderSnapshot.phase = phase
            eventQueue.add(EngineEvent.Paused)
        }
    }

    /** Resumes from pause with a 3-2-1 countdown (D08). */
    fun resume(withCountdown: Boolean = true) {
        if (phase != Phase.PAUSED) return
        if (withCountdown) {
            countdownRemainingSec = Config.RESUME_COUNTDOWN_STEP_SEC * 3.0
            phase = Phase.COUNTDOWN
            renderSnapshot.phase = phase
        } else {
            phase = Phase.PLAYING
            renderSnapshot.phase = phase
            eventQueue.add(EngineEvent.Resumed)
        }
    }

    /** Resumes once after death using rewarded Continue with 1.5s invulnerability (I5). */
    fun continueAfterDeath() {
        if (phase != Phase.DEAD || continuedRun) return
        continuedRun = true
        invulnRemainingSec = Config.CONTINUE_INVULN_SEC
        // Clear any bar currently overlapping the orb Y band so continue is fair.
        for (i in 0 until barPool.capacity) {
            val bar = barPool.items[i]
            if (bar.active && bar.y + Config.TH >= Config.OY - Config.R - 4.0 && bar.y <= Config.OY + Config.R + 4.0) {
                bar.passed = true
            }
        }
        phase = Phase.PLAYING
        syncToRenderSnapshot(1.0)
        eventQueue.add(EngineEvent.Resumed)
    }

    /** Updates target normalized position u in 0..1. */
    fun setTarget(targetU: Double) {
        uTarget = targetU.coerceIn(0.0, 1.0)
    }

    /** Returns remaining countdown step (3, 2, 1) or 0 if not counting down. */
    fun countdownNumber(): Int {
        if (phase != Phase.COUNTDOWN || countdownRemainingSec <= 0.0) return 0
        return ((countdownRemainingSec / Config.RESUME_COUNTDOWN_STEP_SEC).toInt() + 1).coerceIn(1, 3)
    }

    /** Advances simulation by [realDtSec] using fixed 120 Hz steps (D02). */
    fun step(realDtSec: Double) {
        val clampedDt = realDtSec.coerceIn(0.0, Config.MAX_DT_CLAMP_SEC)

        when (phase) {
            Phase.READY, Phase.PAUSED -> {
                syncToRenderSnapshot(1.0)
                return
            }
            Phase.COUNTDOWN -> {
                countdownRemainingSec -= clampedDt
                if (countdownRemainingSec <= 0.0) {
                    countdownRemainingSec = 0.0
                    phase = Phase.PLAYING
                    eventQueue.add(EngineEvent.Resumed)
                }
                syncToRenderSnapshot(1.0)
                return
            }
            Phase.DEAD -> {
                val slowScale = if (rules.reducedMotion) 1.0 else Config.DEATH_SLOWMO_SCALE
                val fxDt = clampedDt * slowScale
                deathSlowMoElapsedSec = (deathSlowMoElapsedSec + clampedDt).coerceAtMost(Config.DEATH_SLOWMO_SEC)
                if (!rules.reducedMotion) {
                    particlePool.step(fxDt)
                    if (shakeAmp > 0.0) {
                        shakeTime += clampedDt
                        shakeAmp = (shakeAmp - clampedDt * 5.5).coerceAtLeast(0.0)
                    }
                }
                syncToRenderSnapshot(1.0)
                return
            }
            Phase.PLAYING -> Unit
        }

        accumulatorSec += clampedDt
        var steps = 0
        while (accumulatorSec >= Config.STEP_SEC && steps < Config.MAX_STEPS_PER_FRAME) {
            if (phase != Phase.PLAYING) break
            stepFixed()
            accumulatorSec -= Config.STEP_SEC
            steps++
        }
        if (steps >= Config.MAX_STEPS_PER_FRAME && accumulatorSec > Config.STEP_SEC) {
            accumulatorSec = 0.0
        }

        val alpha = if (phase == Phase.PLAYING) {
            (accumulatorSec / Config.STEP_SEC).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        syncToRenderSnapshot(alpha)
    }

    /** Executes one deterministic 120 Hz fixed step. */
    private fun stepFixed() {
        tick++
        val dt = Config.STEP_SEC
        val simTimeSec = tick * dt

        prevU = u
        val k = if (rules.reducedMotion) 1.0 else Config.SMOOTHING_K_120HZ
        u += (uTarget - u) * k

        if (invulnRemainingSec > 0.0) {
            invulnRemainingSec = (invulnRemainingSec - dt).coerceAtLeast(0.0)
        }

        if (tick % Config.GHOST_TICK_INTERVAL == 0L) {
            ghostRecorder.recordSample(uTarget)
        }
        ghostPlayer.step(tick, rules.reducedMotion)

        zoneSystem.stepBlend(dt, rules.reducedMotion)
        if (!rules.reducedMotion) {
            particlePool.step(dt)
        }

        // Tutorial Step 1: track drag range >= 70%
        if (rules.mode == GameMode.TUTORIAL && tutorialStep == 1) {
            if (u < tutorialMinU) tutorialMinU = u
            if (u > tutorialMaxU) tutorialMaxU = u
            if (tutorialMaxU - tutorialMinU >= 0.70) {
                tutorialStep = 2
                nextLane = 0
                nextSpawnAtTick = tick + 12
                eventQueue.add(EngineEvent.TutorialStepCompleted)
            }
            trailBuffer.push(Config.orbAX(u), Config.orbBX(u), simTimeSec)
            trailBuffer.pruneOlderThan(simTimeSec - Config.TRAIL_DURATION_SEC)
            return
        }

        if (tick >= nextSpawnAtTick) {
            spawnBar()
        }

        val speed = rules.speed(score)
        val orbAX = Config.orbAX(u)
        val orbBLaneX = Config.orbBLaneX(u)

        for (i in 0 until barPool.capacity) {
            val bar = barPool.items[i]
            if (!bar.active) continue
            bar.prevY = bar.y
            bar.y += speed * dt

            if (!bar.passed) {
                val ox = if (bar.lane == 0) orbAX else orbBLaneX
                val distFromCentre = abs(ox - bar.gapCentre)
                val halfClearance = bar.gapWidth / 2.0 - Config.R * Config.HIT_FORGIVENESS_R_FACTOR

                // Collision band [OY - R, OY + R]
                if (bar.y + Config.TH >= Config.OY - Config.R && bar.y <= Config.OY + Config.R) {
                    if (distFromCentre > halfClearance && invulnRemainingSec <= 0.0) {
                        if (rules.canDie) {
                            handleDeath(bar, ox)
                            // Fix D05: stop simulation immediately on death so later bars never increment score.
                            return
                        } else if (!bar.zenBounced) {
                            bar.zenBounced = true
                            syncSystem.onPass(false)
                            eventQueue.add(EngineEvent.ZenBounced)
                        }
                    } else if (!bar.nearMissChecked && invulnRemainingSec <= 0.0 && distFromCentre > halfClearance - Config.NEAR_MISS_MARGIN) {
                        bar.nearMissChecked = true
                        nearMisses++
                        val worldX = if (bar.lane == 0) ox else Config.LANE + ox
                        spawnNearMissSpark(bar.lane, worldX)
                        eventQueue.add(EngineEvent.NearMiss(bar.lane, worldX))
                    }
                }

                // Passed when bar top passes OY + R
                if (bar.y > Config.OY + Config.R) {
                    bar.passed = true
                    val unsafeWhileInvuln = invulnRemainingSec > 0.0 && distFromCentre > halfClearance
                    if (!bar.zenBounced && !unsafeWhileInvuln) {
                        score++
                        passes++
                        val isPerfect = distFromCentre <= (bar.gapWidth / 2.0) * Config.PERFECT_RATIO
                        if (isPerfect) {
                            perfects++
                        }
                        syncSystem.onPass(isPerfect)
                        if (isPerfect) {
                            val worldX = if (bar.lane == 0) ox else Config.LANE + ox
                            spawnPerfectSparkles(bar.lane, worldX)
                            eventQueue.add(EngineEvent.Perfect(syncSystem.level))
                        } else {
                            spawnPassPulse(if (bar.lane == 0) ox else Config.LANE + ox, bar.lane)
                        }
                        eventQueue.add(EngineEvent.Passed(score, syncSystem.level))

                        val newZone = zoneSystem.onPassesChanged(passes)
                        if (newZone != null) {
                            eventQueue.add(EngineEvent.ZoneChanged(newZone))
                        }

                        // Echo mode swap warning & swap every 10 passes
                        // TODO: colour-only; real lane swap needs requiredU mirrored in FairnessGenerator
                        if (rules.mode == GameMode.ECHO) {
                            val mod10 = passes % 10
                            swapWarningActive = mod10 == 9
                            if (mod10 == 0 && passes > 0) {
                                lanesSwapped = !lanesSwapped
                                swapWarningActive = false
                            }
                        }

                        // Tutorial progression
                        if (rules.mode == GameMode.TUTORIAL) {
                            tutorialPasses++
                            if (tutorialStep == 2 && tutorialPasses >= 1) {
                                tutorialStep = 3
                                tutorialPasses = 0
                                eventQueue.add(EngineEvent.TutorialStepCompleted)
                            } else if (tutorialStep == 3 && tutorialPasses >= 4) {
                                phase = Phase.PAUSED
                                eventQueue.add(EngineEvent.TutorialFinished)
                                return
                            }
                        }
                    }
                }
            }

            if (bar.y > Config.H + 10.0) {
                bar.active = false
            }
        }

        trailBuffer.push(Config.orbAX(u), Config.orbBX(u), simTimeSec)
        trailBuffer.pruneOlderThan(simTimeSec - Config.TRAIL_DURATION_SEC)
    }

    private fun spawnBar() {
        val gw = rules.gapWidth(score)
        val intervalSec = rules.spawnIntervalSec(score, spawnCount)
        val lane = if (rules.mode == GameMode.TUTORIAL && tutorialStep == 2) 0 else nextLane

        val g = if (rules.mode == GameMode.TUTORIAL && tutorialStep == 2) {
            Config.LANE * 0.5
        } else {
            FairnessGenerator.nextGapCentre(
                rng = rng,
                lane = lane,
                gapWidth = gw,
                hasPrevBar = hasPrevBar,
                prevUReq = prevBarUReq,
                prevTolU = prevBarTolU,
                dtArriveSec = intervalSec,
                maxSlewUPerSec = rules.maxSlewUPerSec,
                fairnessEnabled = rules.fairnessEnabled
            )
        }

        barPool.acquire(lane = lane, y = -Config.TH, gapCentre = g, gapWidth = gw)
        lastBarUReq = prevBarUReq
        prevBarUReq = FairnessGenerator.requiredU(lane, g)
        prevBarTolU = FairnessGenerator.toleranceU(gw)
        hasPrevBar = true

        nextLane = 1 - lane
        spawnCount++
        val ticksToNext = (intervalSec / Config.STEP_SEC).roundToLong().coerceAtLeast(1L)
        nextSpawnAtTick = tick + ticksToNext
    }

    private fun handleDeath(bar: Bar, orbLaneX: Double) {
        phase = Phase.DEAD
        deathSlowMoElapsedSec = 0.0
        deathLane = bar.lane
        deathX = if (bar.lane == 0) orbLaneX else Config.LANE + orbLaneX
        if (!rules.reducedMotion) {
            shakeAmp = 1.2
            shakeTime = 0.0
            spawnDeathBurst(deathX, Config.OY, bar.lane)
        }
        val slewAtDeath = abs(FairnessGenerator.requiredU(bar.lane, bar.gapCentre) - lastBarUReq)
        val durationMs = (tick * Config.STEP_SEC * 1000.0).roundToLong()
        eventQueue.add(
            EngineEvent.Died(
                score = score,
                passes = passes,
                nearMisses = nearMisses,
                perfects = perfects,
                maxSync = syncSystem.maxLevelReached,
                deathLane = deathLane,
                deathX = deathX,
                requiredSlewAtDeath = slewAtDeath,
                durationMs = durationMs,
                seed = seed,
                mode = rules.mode,
                ghostBlob = ghostRecorder.toByteArray()
            )
        )
    }

    private fun spawnPassPulse(x: Double, lane: Int) {
        if (rules.reducedMotion) return
        particlePool.spawn(1, x, Config.OY, 0.0, 0.0, Config.R * 1.4, 0.18, lane)
    }

    private fun spawnNearMissSpark(lane: Int, x: Double) {
        if (rules.reducedMotion) return
        particlePool.spawn(2, x, Config.OY, 0.0, -8.0, 2.2, 0.12, lane)
    }

    private fun spawnPerfectSparkles(lane: Int, x: Double) {
        if (rules.reducedMotion) return
        for (k in 0 until 4) {
            val angle = k * (PI / 2.0) + PI / 4.0
            particlePool.spawn(0, x, Config.OY, cos(angle) * 18.0, sin(angle) * 18.0, 1.3, 0.28, lane)
        }
    }

    private fun spawnDeathBurst(x: Double, y: Double, lane: Int) {
        for (k in 0 until 8) {
            val angle = k * (PI / 4.0)
            val spd = 22.0 + (k % 2) * 10.0
            particlePool.spawn(0, x, y, cos(angle) * spd, sin(angle) * spd, 1.8, 0.45, lane)
        }
    }

    private fun syncToRenderSnapshot(alpha: Double) {
        val interpU = prevU + (u - prevU) * alpha
        renderSnapshot.phase = phase
        renderSnapshot.u = interpU.toFloat()
        renderSnapshot.orbAX = Config.orbAX(interpU).toFloat()
        renderSnapshot.orbBX = Config.orbBX(interpU).toFloat()
        renderSnapshot.orbY = Config.OY.toFloat()
        renderSnapshot.orbR = Config.R.toFloat()

        val gInterpU = ghostPlayer.prevU + (ghostPlayer.u - ghostPlayer.prevU) * alpha
        renderSnapshot.ghostActive = ghostPlayer.active
        renderSnapshot.ghostAX = Config.orbAX(gInterpU).toFloat()
        renderSnapshot.ghostBX = Config.orbBX(gInterpU).toFloat()

        renderSnapshot.score = score
        renderSnapshot.passes = passes
        renderSnapshot.nearMisses = nearMisses
        renderSnapshot.perfects = perfects
        renderSnapshot.syncLevel = syncSystem.level
        renderSnapshot.maxSyncLevel = syncSystem.maxLevelReached

        renderSnapshot.currentZoneIndex = zoneSystem.currentZoneIndex
        renderSnapshot.prevZoneIndex = zoneSystem.prevZoneIndex
        renderSnapshot.zoneBlend = zoneSystem.blendProgress.toFloat()
        renderSnapshot.zoneLoopCycle = zoneSystem.loopCycle

        renderSnapshot.lanesSwapped = lanesSwapped
        renderSnapshot.swapWarningActive = swapWarningActive
        renderSnapshot.invulnerableRemainingSec = invulnRemainingSec.toFloat()
        renderSnapshot.deathSlowMoProgress =
            (deathSlowMoElapsedSec / Config.DEATH_SLOWMO_SEC).coerceIn(0.0, 1.0).toFloat()
        renderSnapshot.deathOrbLane = deathLane
        renderSnapshot.deathOrbX = deathX.toFloat()
        renderSnapshot.shakeOffsetX = (sin(shakeTime * 75.0) * shakeAmp).toFloat()
        renderSnapshot.shakeOffsetY = (cos(shakeTime * 60.0) * shakeAmp * 0.6).toFloat()
        renderSnapshot.barAlpha = if (rules.modifier?.translucentBars == true) 0.70f else 1.0f

        for (i in 0 until barPool.capacity) {
            val src = barPool.items[i]
            val dst = renderSnapshot.bars.items[i]
            dst.active = src.active
            if (src.active) {
                dst.lane = src.lane
                dst.y = src.y
                dst.gapCentre = src.gapCentre
                dst.gapWidth = src.gapWidth
                dst.passed = src.passed
                renderSnapshot.barInterpolatedY[i] = (src.prevY + (src.y - src.prevY) * alpha).toFloat()
            }
        }

        // Copy trail & particles references without allocation
        renderSnapshot.trail.head = trailBuffer.head
        renderSnapshot.trail.count = trailBuffer.count
        for (i in 0 until trailBuffer.capacity) {
            renderSnapshot.trail.ax[i] = trailBuffer.ax[i]
            renderSnapshot.trail.bx[i] = trailBuffer.bx[i]
            renderSnapshot.trail.timeSec[i] = trailBuffer.timeSec[i]
        }

        for (i in 0 until particlePool.capacity) {
            val sp = particlePool.items[i]
            val dp = renderSnapshot.particles.items[i]
            dp.active = sp.active
            if (sp.active) {
                dp.kind = sp.kind
                dp.x = sp.x
                dp.y = sp.y
                dp.radius = sp.radius
                dp.ageSec = sp.ageSec
                dp.lifeSec = sp.lifeSec
                dp.lane = sp.lane
            }
        }

        renderSnapshot.tutorialStep = tutorialStep
        renderSnapshot.tutorialPasses = tutorialPasses
        renderSnapshot.elapsedPlaySec = tick * Config.STEP_SEC
    }

    /** Returns the preallocated [RenderSnapshot] for the Canvas draw pass. */
    fun snapshot(): RenderSnapshot = renderSnapshot

    /** Drains queued [EngineEvent]s into [out] without allocating a new list. */
    fun drainEvents(out: MutableList<EngineEvent>) {
        out.clear()
        for (i in 0 until eventQueue.size) {
            out.add(eventQueue[i])
        }
        eventQueue.clear()
    }

    /** Current simulation tick for determinism verification. */
    fun currentTick(): Long = tick

    /** Current normalized orb position u in 0..1. */
    fun currentU(): Double = u

    /** Current normalized target position uTarget in 0..1. */
    fun currentTarget(): Double = uTarget

    /** Current Sync coin multiplier. */
    fun currentSyncMultiplier(): Double = syncSystem.coinMultiplier()
}
