package com.example.twin.ui.game

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.PlayerProfile
import com.example.twin.domain.model.RunSummary
import com.example.twin.domain.repo.RunApplyResult
import com.example.twin.domain.usecase.DeathHintEngine
import com.example.twin.engine.Config
import com.example.twin.engine.Engine
import com.example.twin.engine.EngineEvent
import com.example.twin.engine.GameRules
import com.example.twin.engine.InputMapper
import com.example.twin.engine.Phase
import com.example.twin.engine.RenderSnapshot
import com.example.twin.platform.ads.AdPolicy
import com.example.twin.platform.games.LeaderboardSpan
import com.example.twin.platform.games.MyRank
import com.example.twin.platform.games.SubmitResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

data class GameUiState(
    val phase: Phase = Phase.READY,
    val score: Int = 0,
    val bestScore: Int = 0,
    val countdownNumber: Int = 0,
    val syncLevel: Int = 0,
    val zoneName: String = "Dawn",
    val zoneBannerVisible: Boolean = false,
    val seed: Int = 1,
    val showGameOverCard: Boolean = false,
    val buttonsUnlocked: Boolean = false,
    val runApplyResult: RunApplyResult? = null,
    val lastDeathSummary: RunSummary? = null,
    val deathHint: String = "",
    val continueAvailable: Boolean = false,
    val worldRankAfterRun: MyRank? = null,
    val rankDeltaPlaces: Long? = null,
    val pointsToNextRank: Long? = null,
    val nextRankNumber: Long? = null,
    val savedOfflineForSync: Boolean = false,
    val milestoneBannerText: String? = null,
    val calloutText: String? = null,
    val passedBestThisRun: Boolean = false,
    val showFirstDeathTip: Boolean = false,
    val rewardedUnavailable: Boolean = false,
    val showGameOverUpsell: Boolean = false,
    val showMilestoneUpsellCard: Boolean = false,
    val fpsEstimate: Int = 60,
    val frameTimeMs: Float = 16.6f
)

class GameViewModel(
    private val container: AppContainer,
    @Suppress("UNUSED_PARAMETER") savedStateHandle: SavedStateHandle
) : ViewModel() {

    val engine: Engine = Engine()
    val inputMapper: InputMapper = InputMapper()

    val settings: StateFlow<GameSettings> = container.settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, GameSettings())

    val profile: StateFlow<PlayerProfile> = container.twinRepository.observeProfile()
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlayerProfile())

    private val _uiState = MutableStateFlow(GameUiState())
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    private val drainedEvents = ArrayList<EngineEvent>(16)
    private var lastCountdownShown: Int = 0
    private var usedContinueThisRun: Boolean = false
    private var watchedRewardedThisRun: Boolean = false
    private var activeRunId: String = UUID.randomUUID().toString()
    private var firstDeathSummary: RunSummary? = null
    private var continueInFlight: Boolean = false
    private var lastBoardTouchMs: Long = 0L
    private var syncedRunId: String? = null
    private var lastSyncLevelObserved: Int = 0
    private var passedBestTriggeredThisRun: Boolean = false
    private var calloutJob: Job? = null
    private var milestoneJob: Job? = null

    private var initSessionJob: Job? = null
    private var fpsCounter = 0
    private var fpsAccumSec = 0.0

    init {
        viewModelScope.launch {
            settings.collect { s ->
                inputMapper.mode = s.inputMode
                inputMapper.sensitivity = s.sensitivity.toDouble()
                inputMapper.deadZone = s.deadZone.toDouble()
                container.audioEngine.updateSettings(s)
            }
        }
    }

    fun initSession() {
        initSessionJob?.cancel()
        val s = settings.value
        val freshSeed = Engine.freshSeed()
        val rules = GameRules(fairnessEnabled = true, reducedMotion = s.reducedMotion)

        engine.configure(rules, freshSeed)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        firstDeathSummary = null

        _uiState.value = GameUiState(
            phase = Phase.READY,
            score = 0,
            bestScore = profile.value.bestScore,
            seed = freshSeed
        )

        initSessionJob = viewModelScope.launch {
            val best = container.twinRepository.observeBestScore().first()
            _uiState.update { it.copy(bestScore = best) }
        }
    }

    fun startIfReady() {
        if (engine.phase == Phase.READY) {
            startRun(reuseSeed = true)
        }
    }

    fun restartRun() {
        startRun(reuseSeed = false, overrideSeed = Engine.freshSeed())
    }

    private fun startRun(reuseSeed: Boolean, overrideSeed: Int = _uiState.value.seed) {
        val s = settings.value
        val rules = engine.rules.copy(reducedMotion = s.reducedMotion)
        val seedToUse = if (reuseSeed) engine.seed else overrideSeed
        engine.configure(rules, seedToUse)
        engine.start(seedToUse)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        firstDeathSummary = null

        _uiState.update {
            it.copy(
                phase = Phase.PLAYING,
                score = 0,
                seed = seedToUse,
                syncLevel = 0,
                zoneName = "Dawn",
                zoneBannerVisible = false,
                showGameOverCard = false,
                buttonsUnlocked = false,
                runApplyResult = null,
                lastDeathSummary = null,
                continueAvailable = false,
                worldRankAfterRun = null,
                rankDeltaPlaces = null,
                pointsToNextRank = null,
                nextRankNumber = null,
                savedOfflineForSync = false,
                milestoneBannerText = null,
                calloutText = null,
                passedBestThisRun = false,
                showFirstDeathTip = false,
                rewardedUnavailable = false,
                showGameOverUpsell = false,
                showMilestoneUpsellCard = false
            )
        }
        syncedRunId = null
        lastSyncLevelObserved = 0
        passedBestTriggeredThisRun = false
        container.analytics.logEvent("run_start")
    }

    fun onPointerDown(normX: Double) {
        lastBoardTouchMs = System.currentTimeMillis()
        if (engine.phase == Phase.READY) {
            startIfReady()
        }
        if (engine.phase == Phase.PLAYING || engine.phase == Phase.COUNTDOWN) {
            val uT = inputMapper.onPointerDown(normX, engine.currentU())
            engine.setTarget(uT)
        }
    }

    fun onPointerMove(normX: Double) {
        lastBoardTouchMs = System.currentTimeMillis()
        if (engine.phase == Phase.PLAYING || engine.phase == Phase.COUNTDOWN) {
            val uT = inputMapper.onPointerMove(normX)
            engine.setTarget(uT)
        }
    }

    fun onKeyNudge(direction: Int, dtSec: Double) {
        if (engine.phase == Phase.READY) startIfReady()
        if (engine.phase == Phase.PLAYING) {
            val next = inputMapper.stepKey(engine.currentTarget(), direction, dtSec)
            engine.setTarget(next)
        }
    }

    fun pauseGame() {
        if (engine.phase == Phase.PLAYING || engine.phase == Phase.COUNTDOWN) {
            engine.pause()
            _uiState.update { it.copy(phase = Phase.PAUSED, countdownNumber = 0) }
        }
    }

    fun resumeGame() {
        if (engine.phase == Phase.PAUSED) {
            engine.resume(withCountdown = true)
            lastCountdownShown = 3
            _uiState.update { it.copy(phase = Phase.COUNTDOWN, countdownNumber = 3) }
        }
    }

    fun skipSlowMoToCard() {
        if (engine.phase == Phase.DEAD && !_uiState.value.showGameOverCard) {
            _uiState.update { it.copy(showGameOverCard = true) }
            scheduleButtonUnlock()
        }
    }

    fun stepFrame(dtSec: Double, trackFps: Boolean = false) {
        engine.step(dtSec)

        if (trackFps) {
            fpsCounter++
            fpsAccumSec += dtSec
            if (fpsAccumSec >= 0.5) {
                val fps = (fpsCounter / fpsAccumSec).roundToInt()
                val ms = ((fpsAccumSec / fpsCounter) * 1000.0).toFloat()
                fpsCounter = 0
                fpsAccumSec = 0.0
                _uiState.update { it.copy(fpsEstimate = fps, frameTimeMs = ms) }
            }
        }

        if (engine.phase == Phase.COUNTDOWN) {
            val cd = engine.countdownNumber()
            if (cd != lastCountdownShown) {
                lastCountdownShown = cd
                _uiState.update { it.copy(countdownNumber = cd) }
            }
        }

        engine.drainEvents(drainedEvents)
        if (drainedEvents.isNotEmpty()) {
            val s = settings.value
            for (i in 0 until drainedEvents.size) {
                handleEvent(drainedEvents[i], s)
            }
        }
    }

    private fun handleEvent(event: EngineEvent, s: GameSettings) {
        when (event) {
            is EngineEvent.Started -> Unit
            is EngineEvent.Resumed -> {
                _uiState.update { it.copy(phase = Phase.PLAYING, countdownNumber = 0) }
            }
            is EngineEvent.Paused -> {
                _uiState.update { it.copy(phase = Phase.PAUSED) }
            }
            is EngineEvent.Passed -> {
                if (lastSyncLevelObserved >= 1 && event.syncLevel == 0) {
                    container.audioEngine.playSyncBreak()
                }
                lastSyncLevelObserved = event.syncLevel
                container.audioEngine.playPass(event.syncLevel)
                container.hapticsManager.onPass(s.hapticIntensity, event.syncLevel)

                val best = _uiState.value.bestScore
                var justPassedBest = false
                if (!passedBestTriggeredThisRun && best >= 10 && event.score > best) {
                    passedBestTriggeredThisRun = true
                    justPassedBest = true
                    container.audioEngine.playNewBest()
                    triggerMilestone("NEW BEST!")
                } else if (event.score in setOf(10, 25, 50, 100, 150, 200)) {
                    triggerMilestone("${event.score}!")
                }

                _uiState.update {
                    it.copy(
                        score = event.score,
                        syncLevel = event.syncLevel,
                        passedBestThisRun = it.passedBestThisRun || justPassedBest
                    )
                }
            }
            is EngineEvent.Perfect -> {
                container.audioEngine.playPerfect(event.syncLevel)
                container.hapticsManager.onPerfect(s.hapticIntensity, event.syncLevel)
                if (!s.reducedMotion) triggerCallout("PERFECT")
                _uiState.update { it.copy(syncLevel = event.syncLevel) }
            }
            is EngineEvent.NearMiss -> {
                if (s.nearMissEffects) {
                    container.audioEngine.playNearMiss()
                    if (!s.reducedMotion) triggerCallout("CLOSE")
                }
            }
            is EngineEvent.ZoneChanged -> {
                container.audioEngine.playZone()
                _uiState.update { it.copy(zoneName = event.zone.displayName, zoneBannerVisible = true) }
                viewModelScope.launch {
                    delay(1800)
                    _uiState.update { it.copy(zoneBannerVisible = false) }
                }
            }
            is EngineEvent.Died -> onDied(event, s)
        }
    }

    private fun onDied(event: EngineEvent.Died, s: GameSettings) {
        container.audioEngine.playDeath()
        container.hapticsManager.onDeath(s.hapticIntensity)

        val summary = RunSummary(
            runId = activeRunId,
            seed = event.seed,
            score = event.score,
            passes = event.passes,
            nearMisses = event.nearMisses,
            perfects = event.perfects,
            maxSync = event.maxSync,
            durationMs = event.durationMs,
            continued = usedContinueThisRun,
            deathLane = event.deathLane,
            deathX = event.deathX,
            requiredSlewAtDeath = event.requiredSlewAtDeath,
            timestampUtcMs = System.currentTimeMillis()
        )
        val hint = DeathHintEngine.pickHint(summary)
        val canContinue = !usedContinueThisRun && event.score >= AdPolicy.MIN_SCORE_FOR_CONTINUE

        _uiState.update {
            it.copy(
                phase = Phase.DEAD,
                score = event.score,
                lastDeathSummary = summary,
                deathHint = hint,
                continueAvailable = canContinue
            )
        }

        val prior = firstDeathSummary
        val toApply: RunSummary = if (usedContinueThisRun && prior != null) {
            summary.copy(
                passes = (summary.passes - prior.passes).coerceAtLeast(0),
                nearMisses = (summary.nearMisses - prior.nearMisses).coerceAtLeast(0),
                perfects = (summary.perfects - prior.perfects).coerceAtLeast(0),
                durationMs = (summary.durationMs - prior.durationMs).coerceAtLeast(0L),
                isContinuation = true,
                priorScoreBeforeContinue = prior.score
            )
        } else {
            firstDeathSummary = summary
            summary
        }

        viewModelScope.launch {
            val slowMoDelayMs = if (s.reducedMotion) 180L else (Config.DEATH_SLOWMO_SEC * 1000).toLong()
            val slowMoJob = launch { delay(slowMoDelayMs) }
            var result: RunApplyResult? = null
            try {
                result = container.twinRepository.applyRunSummary(toApply)
                if (result.newBest) {
                    container.audioEngine.playNewBest()
                }
                val isFirstDeathTip = !s.firstDeathHintShown && !toApply.isContinuation
                val nextCompletedRuns = if (toApply.isContinuation) s.completedRunsCount else s.completedRunsCount + 1
                val now = System.currentTimeMillis()
                val adFreeNow = container.billingManager.adFree.value.isAdFree
                val milestoneEligible = !adFreeNow && !toApply.isContinuation && !watchedRewardedThisRun &&
                    s.totalInterstitialsShown >= 10 &&
                    (now - s.lastAdFreeUpsellMs >= 7L * 24L * 60L * 60L * 1000L)
                val linkEligible = !adFreeNow && !toApply.isContinuation && !watchedRewardedThisRun &&
                    !milestoneEligible &&
                    (nextCompletedRuns > 0 && nextCompletedRuns % 5 == 0)

                container.settingsRepository.update { cur ->
                    cur.copy(
                        firstDeathHintShown = cur.firstDeathHintShown || isFirstDeathTip,
                        completedRunsCount = if (toApply.isContinuation) cur.completedRunsCount else cur.completedRunsCount + 1,
                        runsSinceLastInterstitial = if (toApply.isContinuation) cur.runsSinceLastInterstitial else cur.runsSinceLastInterstitial + 1,
                        lastAdFreeUpsellMs = if (milestoneEligible) now else cur.lastAdFreeUpsellMs
                    )
                }
                if (isFirstDeathTip || milestoneEligible || linkEligible) {
                    _uiState.update {
                        it.copy(
                            showFirstDeathTip = it.showFirstDeathTip || isFirstDeathTip,
                            showGameOverUpsell = linkEligible,
                            showMilestoneUpsellCard = milestoneEligible
                        )
                    }
                }
            } catch (_: Throwable) {
                // Ensure Game Over card unlocks even if persistence fails
            }

            slowMoJob.join()
            if (engine.phase != Phase.DEAD || activeRunId != summary.runId) return@launch

            _uiState.update { cur ->
                cur.copy(
                    bestScore = if (result?.newBest == true) event.score else cur.bestScore,
                    showGameOverCard = true,
                    runApplyResult = result,
                    lastDeathSummary = summary,
                    deathHint = hint,
                    continueAvailable = canContinue
                )
            }
            scheduleButtonUnlock()
        }
    }

    private fun triggerMilestone(label: String) {
        milestoneJob?.cancel()
        _uiState.update { it.copy(milestoneBannerText = label) }
        milestoneJob = viewModelScope.launch {
            delay(1_150L)
            _uiState.update { it.copy(milestoneBannerText = null) }
        }
    }

    private fun triggerCallout(label: String) {
        calloutJob?.cancel()
        _uiState.update { it.copy(calloutText = label) }
        calloutJob = viewModelScope.launch {
            delay(650L)
            _uiState.update { it.copy(calloutText = null) }
        }
    }

    fun syncLeaderboardAfterRun(activity: Activity?) {
        val state = _uiState.value
        val summary = state.lastDeathSummary ?: return
        val result = state.runApplyResult ?: return
        if (syncedRunId == summary.runId) return
        syncedRunId = summary.runId

        if (!result.newBest || summary.continued || summary.score <= 0) return

        viewModelScope.launch {
            val prevRank = container.playGamesManager.myRank.value?.rank
            val submitResult = container.playGamesManager.submitScore(
                activity = activity,
                score = summary.score,
                durationMs = summary.durationMs
            )
            if (submitResult == SubmitResult.SUBMITTED) {
                val updatedRank = container.playGamesManager.loadMyRank(
                    activity = activity,
                    span = LeaderboardSpan.ALL_TIME,
                    forceRefresh = true
                )
                val around = if (updatedRank != null) {
                    container.playGamesManager.loadAroundMe(
                        activity = activity,
                        span = LeaderboardSpan.ALL_TIME,
                        limit = 11,
                        forceRefresh = true
                    )
                } else emptyList()
                val above = if (updatedRank != null) {
                    around.filter { !it.isMe && it.rank < updatedRank.rank }.maxByOrNull { it.rank }
                } else null
                val delta = if (prevRank != null && updatedRank != null && prevRank > updatedRank.rank) {
                    prevRank - updatedRank.rank
                } else null
                val ptsToNext = if (above != null && above.score > summary.score) {
                    above.score - summary.score + 1L
                } else null
                _uiState.update {
                    it.copy(
                        worldRankAfterRun = updatedRank,
                        rankDeltaPlaces = delta,
                        pointsToNextRank = ptsToNext,
                        nextRankNumber = above?.rank,
                        savedOfflineForSync = false
                    )
                }
            } else if (
                submitResult == SubmitResult.SKIPPED_NOT_SIGNED_IN ||
                submitResult == SubmitResult.FAILED ||
                submitResult == SubmitResult.SKIPPED_RATE_LIMIT
            ) {
                _uiState.update { it.copy(savedOfflineForSync = true) }
            }
        }
    }

    private fun scheduleButtonUnlock() {
        val runIdAtSchedule = activeRunId
        viewModelScope.launch {
            delay(Config.GAMEOVER_INPUT_LOCK_MS)
            if (engine.phase == Phase.DEAD && activeRunId == runIdAtSchedule) {
                _uiState.update { it.copy(buttonsUnlocked = true) }
            }
        }
    }

    fun dismissMilestoneUpsell() {
        _uiState.update { it.copy(showMilestoneUpsellCard = false) }
    }

    fun requestContinueWithAd(activity: Activity?) {
        if (continueInFlight || !_uiState.value.continueAvailable || usedContinueThisRun) return
        continueInFlight = true
        _uiState.update { it.copy(rewardedUnavailable = false) }
        viewModelScope.launch {
            try {
                val ok = if (container.billingManager.adFree.value.isAdFree) {
                    true
                } else {
                    container.audioEngine.setAdMuted(true)
                    container.adsManager.showRewarded(activity, "Continue Run")
                }
                if (ok) {
                    usedContinueThisRun = true
                    watchedRewardedThisRun = true
                    activeRunId = UUID.randomUUID().toString()
                    engine.continueAfterDeath()
                    _uiState.update {
                        it.copy(
                            phase = Phase.PLAYING,
                            showGameOverCard = false,
                            continueAvailable = false,
                            rewardedUnavailable = false
                        )
                    }
                } else {
                    _uiState.update { it.copy(rewardedUnavailable = true) }
                }
            } finally {
                container.audioEngine.setAdMuted(false)
                continueInFlight = false
            }
        }
    }

    fun maybeShowInterstitialBeforeExitOrRetry(activity: Activity?, onDone: () -> Unit) {
        val state = _uiState.value
        val s = settings.value
        val now = System.currentTimeMillis()
        val durationMs = state.lastDeathSummary?.durationMs ?: 0L
        val eligible = AdPolicy.shouldShowInterstitial(
            settings = s,
            isAdFree = container.billingManager.adFree.value.isAdFree,
            runDurationMs = durationMs,
            watchedRewardedThisRun = watchedRewardedThisRun,
            lastBoardTouchMs = lastBoardTouchMs,
            nowMs = now,
            lastPremiumClosedMs = container.lastPremiumClosedMs
        )
        if (!eligible) {
            onDone()
            return
        }
        viewModelScope.launch {
            try {
                container.audioEngine.setAdMuted(true)
                val shown = container.adsManager.showInterstitial(activity)
                if (shown) {
                    container.settingsRepository.update {
                        it.copy(
                            runsSinceLastInterstitial = 0,
                            lastInterstitialMs = now,
                            totalInterstitialsShown = it.totalInterstitialsShown + 1
                        )
                    }
                }
            } finally {
                container.audioEngine.setAdMuted(false)
                onDone()
            }
        }
    }

    fun snapshot(): RenderSnapshot = engine.snapshot()
}
