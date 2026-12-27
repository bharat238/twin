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
import com.example.R
import com.example.twin.engine.Config
import com.example.twin.engine.EndReason
import com.example.twin.engine.Engine
import com.example.twin.engine.EngineEvent
import com.example.twin.engine.GameRules
import com.example.twin.engine.InputMapper
import com.example.twin.engine.Phase
import com.example.twin.engine.RenderSnapshot
import com.example.twin.domain.anticheat.RunRecord
import com.example.twin.domain.anticheat.RunRecorder
import com.example.twin.domain.social.ChallengeAttemptOutcome
import com.example.twin.domain.social.PassedRivalInfo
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
    val endReason: EndReason = EndReason.CRASHED,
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
    val milestoneBannerRes: Int? = null,
    val milestoneBannerArg: String? = null,
    val calloutText: String? = null,
    val passedBestThisRun: Boolean = false,
    val showFirstDeathTip: Boolean = false,
    val rewardedUnavailable: Boolean = false,
    val showGameOverUpsell: Boolean = false,
    val showMilestoneUpsellCard: Boolean = false,
    val fpsEstimate: Int = 60,
    val frameTimeMs: Float = 16.6f,
    val activeChallengeOpponentName: String? = null,
    val activeChallengeTargetScore: Int? = null,
    val challengeBeatenThisRun: Boolean = false,
    val challengeOutcome: ChallengeAttemptOutcome? = null,
    val challengeRecordFailed: Boolean = false,
    val pendingChallengeSyncScore: Int? = null,
    val challengeRetryInFlight: Boolean = false,
    val passedSquadRival: PassedRivalInfo? = null,
    val rivalTargetUid: String? = null,
    val rivalTargetName: String? = null,
    val rivalTargetScore: Int? = null,
    val rivalBeatenThisRun: Boolean = false
)

class GameViewModel(
    private val container: AppContainer,
    private val savedStateHandle: SavedStateHandle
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
    private var sessionInitialized: Boolean = false
    private var lastCountdownShown: Int = 0
    private var usedContinueThisRun: Boolean = false
    private var watchedRewardedThisRun: Boolean = false
    private var activeRunId: String = UUID.randomUUID().toString()
    private var firstDeathSummary: RunSummary? = null
    private var firstDeathPaidNewBestBonus: Boolean = false
    private var continueInFlight: Boolean = false
    private var lastBoardTouchMs: Long = 0L
    private var syncedRunId: String? = null
    private var lastSyncLevelObserved: Int = 0
    private var passedBestTriggeredThisRun: Boolean = false
    private var passedChallengeTriggeredThisRun: Boolean = false
    private var passedRivalTriggeredThisRun: Boolean = false
    private var calloutJob: Job? = null
    private var milestoneJob: Job? = null
    private var rivalLookupJob: Job? = null

    private var initSessionJob: Job? = null
    private var runRecorder: RunRecorder? = null
    private var lastRunRecord: RunRecord? = null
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
        restoreFromSavedStateIfNeeded()
    }

    private fun restoreFromSavedStateIfNeeded() {
        val savedPhaseName = savedStateHandle.get<String>(KEY_PHASE) ?: return
        val savedPhase = runCatching { Phase.valueOf(savedPhaseName) }.getOrNull() ?: return
        val savedRunId = savedStateHandle.get<String>(KEY_RUN_ID) ?: return
        val savedSeed = savedStateHandle.get<Int>(KEY_SEED) ?: 1
        val savedScore = (savedStateHandle.get<Int>(KEY_SCORE) ?: 0).coerceIn(0, Config.SCORE_CAP)
        val savedPasses = (savedStateHandle.get<Int>(KEY_PASSES) ?: savedScore).coerceAtLeast(0)
        val savedNearMisses = savedStateHandle.get<Int>(KEY_NEAR_MISSES) ?: 0
        val savedPerfects = savedStateHandle.get<Int>(KEY_PERFECTS) ?: 0
        val savedMaxSync = savedStateHandle.get<Int>(KEY_MAX_SYNC) ?: 0
        val savedDurationMs = savedStateHandle.get<Long>(KEY_DURATION_MS) ?: (savedPasses * 900L)
        val savedContinued = savedStateHandle.get<Boolean>(KEY_CONTINUED) ?: false
        val savedWatchedRewarded = savedStateHandle.get<Boolean>(KEY_WATCHED_REWARDED) ?: false
        val savedApplied = savedStateHandle.get<Boolean>(KEY_APPLIED_TO_DB) ?: false
        val savedMastered = (savedStateHandle.get<Boolean>(KEY_MASTERED) ?: false) || savedScore >= Config.SCORE_CAP
        val savedPriorScore = (savedStateHandle.get<Int>(KEY_PRIOR_SCORE) ?: 0).coerceIn(0, Config.SCORE_CAP)
        val savedPriorPasses = savedStateHandle.get<Int>(KEY_PRIOR_PASSES) ?: 0
        val savedPriorNearMisses = savedStateHandle.get<Int>(KEY_PRIOR_NEAR_MISSES) ?: 0
        val savedPriorPerfects = savedStateHandle.get<Int>(KEY_PRIOR_PERFECTS) ?: 0
        val savedPriorDurationMs = savedStateHandle.get<Long>(KEY_PRIOR_DURATION_MS) ?: 0L
        val savedPriorBonusPaid = savedStateHandle.get<Boolean>(KEY_PRIOR_BONUS_PAID) ?: false
        val savedIsChallenge = savedStateHandle.get<Boolean>(KEY_IS_CHALLENGE) ?: false

        // Only restore mid-run with progress or Game Over state; READY/0-score resets cleanly.
        val shouldSettleOrShowDead = savedPhase == Phase.DEAD ||
            ((savedPhase == Phase.PLAYING || savedPhase == Phase.PAUSED || savedPhase == Phase.COUNTDOWN) && savedScore > 0)
        if (!shouldSettleOrShowDead) return

        sessionInitialized = true
        activeRunId = savedRunId
        usedContinueThisRun = savedContinued
        watchedRewardedThisRun = savedWatchedRewarded
        firstDeathPaidNewBestBonus = savedPriorBonusPaid

        val s = settings.value
        engine.configure(GameRules(fairnessEnabled = true, reducedMotion = s.reducedMotion), savedSeed)

        val deathLane = savedStateHandle.get<Int>(KEY_DEATH_LANE) ?: 0
        val deathX = savedStateHandle.get<Double>(KEY_DEATH_X) ?: Config.orbAX(0.5)
        val reqSlew = savedStateHandle.get<Double>(KEY_REQ_SLEW) ?: 0.0
        val restoredSummary = RunSummary(
            runId = savedRunId,
            seed = savedSeed,
            score = savedScore,
            passes = savedPasses,
            nearMisses = savedNearMisses,
            perfects = savedPerfects,
            maxSync = savedMaxSync,
            durationMs = savedDurationMs,
            continued = savedContinued,
            deathLane = deathLane,
            deathX = deathX,
            requiredSlewAtDeath = reqSlew,
            timestampUtcMs = savedStateHandle.get<Long>(KEY_TIMESTAMP_MS) ?: System.currentTimeMillis(),
            mastered = savedMastered
        )
        val restoredHint = if (savedMastered) {
            ""
        } else {
            savedStateHandle.get<String>(KEY_DEATH_HINT)
                ?.takeIf { it.isNotBlank() }
                ?: DeathHintEngine.pickHint(restoredSummary)
        }
        val restoredApplyResult = if (savedApplied) {
            RunApplyResult(
                coinsAwarded = (savedStateHandle.get<Int>(KEY_COINS_AWARDED) ?: 0)
                    .coerceIn(0, com.example.twin.domain.usecase.EconomyConfig.MAX_COINS_PER_RUN),
                newBest = savedStateHandle.get<Boolean>(KEY_WAS_NEW_BEST) ?: false,
                previousBest = (savedStateHandle.get<Int>(KEY_PREV_BEST) ?: profile.value.bestScore).coerceIn(0, Config.SCORE_CAP)
            )
        } else null

        val continuePossible = savedPhase == Phase.DEAD &&
            !savedMastered &&
            !savedContinued &&
            !savedIsChallenge &&
            savedScore >= AdPolicy.MIN_SCORE_FOR_CONTINUE

        _uiState.value = GameUiState(
            phase = Phase.DEAD,
            endReason = if (savedMastered) EndReason.MASTERED else EndReason.CRASHED,
            score = savedScore,
            bestScore = maxOf(profile.value.bestScore.coerceIn(0, Config.SCORE_CAP), if (restoredApplyResult?.newBest == true) savedScore else 0),
            seed = savedSeed,
            showGameOverCard = true,
            buttonsUnlocked = true,
            runApplyResult = restoredApplyResult,
            lastDeathSummary = restoredSummary,
            deathHint = restoredHint,
            continueAvailable = continuePossible
        )

        viewModelScope.launch {
            val bestBefore = container.twinRepository.observeBestScore().first()
            if (!savedApplied) {
                val toApply = if (savedContinued) {
                    restoredSummary.copy(
                        passes = (restoredSummary.passes - savedPriorPasses).coerceAtLeast(0),
                        nearMisses = (restoredSummary.nearMisses - savedPriorNearMisses).coerceAtLeast(0),
                        perfects = (restoredSummary.perfects - savedPriorPerfects).coerceAtLeast(0),
                        durationMs = (restoredSummary.durationMs - savedPriorDurationMs).coerceAtLeast(0L),
                        isContinuation = true,
                        priorScoreBeforeContinue = savedPriorScore,
                        priorNewBestBonusPaid = savedPriorBonusPaid
                    )
                } else {
                    restoredSummary
                }
                val result = runCatching { container.twinRepository.applyRunSummary(toApply) }.getOrNull()
                if (result != null) {
                    container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                    persistAppliedResultToSavedState(result)
                    _uiState.update { cur ->
                        cur.copy(
                            bestScore = maxOf(bestBefore, if (result.newBest) savedScore else bestBefore),
                            runApplyResult = result
                        )
                    }
                } else {
                    _uiState.update { it.copy(bestScore = bestBefore) }
                }
            } else {
                _uiState.update { cur ->
                    cur.copy(bestScore = maxOf(bestBefore, cur.bestScore))
                }
            }
        }
    }

    private fun persistActiveStateToSavedState(phaseOverride: Phase? = null) {
        val snap = engine.snapshot()
        savedStateHandle[KEY_PHASE] = (phaseOverride ?: engine.phase).name
        savedStateHandle[KEY_RUN_ID] = activeRunId
        savedStateHandle[KEY_SEED] = engine.seed
        savedStateHandle[KEY_SCORE] = snap.score.coerceIn(0, Config.SCORE_CAP)
        savedStateHandle[KEY_PASSES] = snap.passes
        savedStateHandle[KEY_NEAR_MISSES] = snap.nearMisses
        savedStateHandle[KEY_PERFECTS] = snap.perfects
        savedStateHandle[KEY_MAX_SYNC] = snap.maxSyncLevel
        savedStateHandle[KEY_DURATION_MS] = (snap.elapsedPlaySec * 1000.0).roundToInt().toLong()
        savedStateHandle[KEY_CONTINUED] = usedContinueThisRun
        savedStateHandle[KEY_WATCHED_REWARDED] = watchedRewardedThisRun
        savedStateHandle[KEY_IS_CHALLENGE] = container.socialBackend.activeChallenge.value != null
        savedStateHandle[KEY_MASTERED] = snap.endReason == EndReason.MASTERED
        savedStateHandle[KEY_PRIOR_BONUS_PAID] = firstDeathPaidNewBestBonus
        firstDeathSummary?.let { prior ->
            savedStateHandle[KEY_PRIOR_SCORE] = prior.score
            savedStateHandle[KEY_PRIOR_PASSES] = prior.passes
            savedStateHandle[KEY_PRIOR_NEAR_MISSES] = prior.nearMisses
            savedStateHandle[KEY_PRIOR_PERFECTS] = prior.perfects
            savedStateHandle[KEY_PRIOR_DURATION_MS] = prior.durationMs
        }
    }

    private fun persistProgressToSavedState() {
        val snap = engine.snapshot()
        savedStateHandle[KEY_SCORE] = snap.score.coerceIn(0, Config.SCORE_CAP)
        savedStateHandle[KEY_PASSES] = snap.passes
        savedStateHandle[KEY_NEAR_MISSES] = snap.nearMisses
        savedStateHandle[KEY_PERFECTS] = snap.perfects
        savedStateHandle[KEY_MAX_SYNC] = snap.maxSyncLevel
        savedStateHandle[KEY_DURATION_MS] = (snap.elapsedPlaySec * 1000.0).roundToInt().toLong()
    }

    private fun persistAppliedResultToSavedState(result: RunApplyResult) {
        savedStateHandle[KEY_APPLIED_TO_DB] = true
        savedStateHandle[KEY_COINS_AWARDED] = result.coinsAwarded
        savedStateHandle[KEY_WAS_NEW_BEST] = result.newBest
        savedStateHandle[KEY_PREV_BEST] = result.previousBest
    }

    fun initSession() {
        if (sessionInitialized) return
        sessionInitialized = true
        val s = settings.value
        val freshSeed = Engine.freshSeed()
        val rules = GameRules(fairnessEnabled = true, reducedMotion = s.reducedMotion)

        engine.configure(rules, freshSeed)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        firstDeathSummary = null
        firstDeathPaidNewBestBonus = false
        runRecorder = null
        lastRunRecord = null
        savedStateHandle[KEY_APPLIED_TO_DB] = false
        persistActiveStateToSavedState(Phase.READY)

        val challenge = container.socialBackend.activeChallenge.value
        _uiState.value = GameUiState(
            phase = Phase.READY,
            score = 0,
            bestScore = profile.value.bestScore,
            seed = freshSeed,
            activeChallengeOpponentName = challenge?.opponentName,
            activeChallengeTargetScore = challenge?.targetScore
        )

        initSessionJob?.cancel()
        initSessionJob = viewModelScope.launch {
            val best = container.twinRepository.observeBestScore().first()
            _uiState.update { it.copy(bestScore = best) }
            if (challenge == null) {
                refreshRivalTarget(best)
            }
        }
    }

    fun startIfReady() {
        if (engine.phase == Phase.READY) {
            startRun(reuseSeed = true)
        }
    }

    fun restartRun() {
        val st = _uiState.value
        if (st.challengeOutcome != null || st.challengeRecordFailed) {
            container.socialBackend.clearActiveChallenge()
        }
        startRun(reuseSeed = false, overrideSeed = Engine.freshSeed())
    }

    fun retryChallengeRun(challengeId: String) {
        viewModelScope.launch {
            val rec = container.socialBackend.loadMyChallenges(forceRefresh = false)
                .getOrNull()?.firstOrNull { it.id == challengeId }
            if (rec != null) {
                container.socialBackend.startChallengeRun(rec)
            }
            startRun(reuseSeed = false, overrideSeed = Engine.freshSeed())
        }
    }

    fun clearChallengeOnExit() {
        container.socialBackend.clearActiveChallenge()
        container.socialBackend.clearLastChallengeOutcome()
        container.socialBackend.clearPassedRival()
    }

    private fun startRun(reuseSeed: Boolean, overrideSeed: Int = _uiState.value.seed) {
        sessionInitialized = true
        val s = settings.value
        val rules = engine.rules.copy(reducedMotion = s.reducedMotion)
        val seedToUse = if (reuseSeed) engine.seed else overrideSeed
        engine.configure(rules, seedToUse)
        engine.start(seedToUse)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        firstDeathSummary = null
        firstDeathPaidNewBestBonus = false
        runRecorder = RunRecorder(seed = seedToUse.toLong())
        lastRunRecord = null
        savedStateHandle[KEY_APPLIED_TO_DB] = false
        savedStateHandle[KEY_MASTERED] = false
        savedStateHandle[KEY_PRIOR_SCORE] = 0
        savedStateHandle[KEY_PRIOR_PASSES] = 0
        savedStateHandle[KEY_PRIOR_NEAR_MISSES] = 0
        savedStateHandle[KEY_PRIOR_PERFECTS] = 0
        savedStateHandle[KEY_PRIOR_DURATION_MS] = 0L
        persistActiveStateToSavedState(Phase.PLAYING)

        val challenge = container.socialBackend.activeChallenge.value
        _uiState.update {
            it.copy(
                phase = Phase.PLAYING,
                endReason = EndReason.CRASHED,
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
                milestoneBannerRes = null,
                milestoneBannerArg = null,
                calloutText = null,
                passedBestThisRun = false,
                showFirstDeathTip = false,
                rewardedUnavailable = false,
                showGameOverUpsell = false,
                showMilestoneUpsellCard = false,
                activeChallengeOpponentName = challenge?.opponentName,
                activeChallengeTargetScore = challenge?.targetScore,
                challengeBeatenThisRun = false,
                challengeOutcome = null,
                challengeRecordFailed = false,
                pendingChallengeSyncScore = null,
                challengeRetryInFlight = false,
                passedSquadRival = null,
                rivalTargetUid = if (challenge == null) it.rivalTargetUid else null,
                rivalTargetName = if (challenge == null) it.rivalTargetName else null,
                rivalTargetScore = if (challenge == null) it.rivalTargetScore else null,
                rivalBeatenThisRun = false
            )
        }
        syncedRunId = null
        lastSyncLevelObserved = 0
        passedBestTriggeredThisRun = false
        passedChallengeTriggeredThisRun = false
        passedRivalTriggeredThisRun = false
        if (challenge == null) {
            rivalLookupJob?.cancel()
            rivalLookupJob = viewModelScope.launch {
                val bestNow = maxOf(_uiState.value.bestScore, profile.value.bestScore)
                refreshRivalTarget(bestNow)
            }
        } else if (challenge.reservedAttemptDocId == null) {
            viewModelScope.launch {
                container.socialBackend.consumeChallengeAttemptStart()
            }
        }
        container.analytics.logEvent("run_start")
    }

    private suspend fun refreshRivalTarget(localBest: Int) {
        if (container.socialBackend.activeChallenge.value != null || !container.socialBackend.isAvailable) {
            _uiState.update {
                it.copy(rivalTargetUid = null, rivalTargetName = null, rivalTargetScore = null)
            }
            return
        }
        val effectiveBest = maxOf(localBest, container.socialBackend.profile.value?.best ?: 0)
        val rival = runCatching { container.socialBackend.bestFriendRival(effectiveBest) }.getOrNull()
        if (container.socialBackend.activeChallenge.value == null) {
            _uiState.update {
                it.copy(
                    rivalTargetUid = rival?.rivalUid,
                    rivalTargetName = rival?.rivalName,
                    rivalTargetScore = rival?.rivalScore
                )
            }
        }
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
            persistActiveStateToSavedState(Phase.PAUSED)
            _uiState.update { it.copy(phase = Phase.PAUSED, countdownNumber = 0) }
        }
    }

    fun resumeGame() {
        if (engine.phase == Phase.PAUSED) {
            engine.resume(withCountdown = true)
            lastCountdownShown = 3
            persistActiveStateToSavedState(Phase.COUNTDOWN)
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
        if (engine.phase == Phase.PLAYING) {
            runRecorder?.recordInputSample(engine.currentTick().toInt(), engine.currentTarget())
        }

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
                persistActiveStateToSavedState(Phase.PLAYING)
                _uiState.update { it.copy(phase = Phase.PLAYING, countdownNumber = 0) }
            }
            is EngineEvent.Paused -> {
                persistActiveStateToSavedState(Phase.PAUSED)
                _uiState.update { it.copy(phase = Phase.PAUSED) }
            }
            is EngineEvent.Passed -> {
                runRecorder?.recordPass(engine.currentTick().toInt())
                if (lastSyncLevelObserved >= 1 && event.syncLevel == 0) {
                    container.audioEngine.playSyncBreak()
                }
                lastSyncLevelObserved = event.syncLevel
                container.audioEngine.playPass(event.syncLevel)
                container.hapticsManager.onPass(s.hapticIntensity, event.syncLevel)

                val curState = _uiState.value
                val best = curState.bestScore
                val chTarget = curState.activeChallengeTargetScore
                val rivalTarget = curState.rivalTargetScore
                var justPassedBest = false
                var justBeatChallenge = false
                var justPassedRival = false
                if (!passedChallengeTriggeredThisRun && chTarget != null && event.score > chTarget) {
                    passedChallengeTriggeredThisRun = true
                    justBeatChallenge = true
                    container.audioEngine.playNewBest()
                    triggerMilestone(label = null, resId = R.string.challenge_milestone_beaten)
                } else if (!passedBestTriggeredThisRun && best > 0 && event.score > best) {
                    passedBestTriggeredThisRun = true
                    justPassedBest = true
                    container.audioEngine.playNewBest()
                    triggerMilestone(label = "NEW BEST!")
                } else if (!passedRivalTriggeredThisRun && chTarget == null && rivalTarget != null && event.score > rivalTarget) {
                    passedRivalTriggeredThisRun = true
                    justPassedRival = true
                    container.audioEngine.playNewBest()
                    val rivalArg = curState.rivalTargetName?.uppercase()
                    if (rivalArg != null) {
                        triggerMilestone(label = null, resId = R.string.rival_milestone_passed, resArg = rivalArg)
                    }
                } else when (event.score) {
                    Config.OVERDRIVE_START -> triggerMilestone(label = null, resId = R.string.milestone_overdrive)
                    500 -> triggerMilestone(label = null, resId = R.string.milestone_hyper)
                    750 -> triggerMilestone(label = null, resId = R.string.milestone_master_run)
                    in setOf(10, 25, 50, 100, 150, 200) -> triggerMilestone(label = "${event.score}!")
                }

                persistProgressToSavedState()
                _uiState.update {
                    it.copy(
                        score = event.score.coerceIn(0, Config.SCORE_CAP),
                        syncLevel = event.syncLevel,
                        passedBestThisRun = it.passedBestThisRun || justPassedBest,
                        challengeBeatenThisRun = it.challengeBeatenThisRun || justBeatChallenge,
                        rivalBeatenThisRun = it.rivalBeatenThisRun || justPassedRival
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
        val isMastered = event.endReason == EndReason.MASTERED
        val safeScore = event.score.coerceIn(0, Config.SCORE_CAP)
        if (isMastered) {
            container.audioEngine.playNewBest()
        } else {
            container.audioEngine.playDeath()
            container.hapticsManager.onDeath(s.hapticIntensity)
        }

        val summary = RunSummary(
            runId = activeRunId,
            seed = event.seed,
            score = safeScore,
            passes = event.passes,
            nearMisses = event.nearMisses,
            perfects = event.perfects,
            maxSync = event.maxSync,
            durationMs = event.durationMs,
            continued = usedContinueThisRun,
            deathLane = event.deathLane,
            deathX = event.deathX,
            requiredSlewAtDeath = event.requiredSlewAtDeath,
            timestampUtcMs = System.currentTimeMillis(),
            mastered = isMastered
        )
        val hint = if (isMastered) "" else DeathHintEngine.pickHint(summary)
        lastRunRecord = runRecorder?.finalize(
            finalScore = safeScore,
            durationMs = event.durationMs,
            recordedAtMs = summary.timestampUtcMs
        )
        val isActiveChallenge = container.socialBackend.activeChallenge.value != null
        val canContinue = !isMastered && !usedContinueThisRun && !isActiveChallenge &&
            safeScore >= AdPolicy.MIN_SCORE_FOR_CONTINUE

        savedStateHandle[KEY_PHASE] = Phase.DEAD.name
        savedStateHandle[KEY_IS_CHALLENGE] = isActiveChallenge
        savedStateHandle[KEY_RUN_ID] = summary.runId
        savedStateHandle[KEY_SEED] = summary.seed
        savedStateHandle[KEY_SCORE] = summary.score
        savedStateHandle[KEY_PASSES] = summary.passes
        savedStateHandle[KEY_NEAR_MISSES] = summary.nearMisses
        savedStateHandle[KEY_PERFECTS] = summary.perfects
        savedStateHandle[KEY_MAX_SYNC] = summary.maxSync
        savedStateHandle[KEY_DURATION_MS] = summary.durationMs
        savedStateHandle[KEY_CONTINUED] = summary.continued
        savedStateHandle[KEY_MASTERED] = isMastered
        savedStateHandle[KEY_DEATH_LANE] = summary.deathLane
        savedStateHandle[KEY_DEATH_X] = summary.deathX
        savedStateHandle[KEY_REQ_SLEW] = summary.requiredSlewAtDeath
        savedStateHandle[KEY_TIMESTAMP_MS] = summary.timestampUtcMs
        savedStateHandle[KEY_DEATH_HINT] = hint
        savedStateHandle[KEY_APPLIED_TO_DB] = false

        _uiState.update {
            it.copy(
                phase = Phase.DEAD,
                endReason = event.endReason,
                score = safeScore,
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
                priorScoreBeforeContinue = prior.score,
                priorNewBestBonusPaid = firstDeathPaidNewBestBonus
            )
        } else {
            firstDeathSummary = summary
            firstDeathPaidNewBestBonus = false
            savedStateHandle[KEY_PRIOR_SCORE] = summary.score
            savedStateHandle[KEY_PRIOR_PASSES] = summary.passes
            savedStateHandle[KEY_PRIOR_NEAR_MISSES] = summary.nearMisses
            savedStateHandle[KEY_PRIOR_PERFECTS] = summary.perfects
            savedStateHandle[KEY_PRIOR_DURATION_MS] = summary.durationMs
            savedStateHandle[KEY_PRIOR_BONUS_PAID] = false
            summary
        }

        viewModelScope.launch {
            val slowMoDelayMs = when {
                isMastered -> 0L
                s.reducedMotion -> 180L
                else -> (Config.DEATH_SLOWMO_SEC * 1000).toLong()
            }
            val slowMoJob = launch { if (slowMoDelayMs > 0L) delay(slowMoDelayMs) }
            var result: RunApplyResult? = null
            try {
                result = container.twinRepository.applyRunSummary(toApply)
                container.ioScope.launch { runCatching { container.socialBackend.syncWallet() } }
                persistAppliedResultToSavedState(result)
                if (!toApply.isContinuation && result.newBest && toApply.score >= com.example.twin.domain.usecase.EconomyConfig.NEW_BEST_MIN_SCORE) {
                    firstDeathPaidNewBestBonus = true
                    savedStateHandle[KEY_PRIOR_BONUS_PAID] = true
                }
                if (result.newBest && !isMastered) {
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
            } catch (t: Throwable) {
                runCatching { container.crashReporter.recordNonFatal(t) }
            }

            var challengeOutcome: ChallengeAttemptOutcome? = null
            var challengeFailed = false
            if (isActiveChallenge) {
                val res = runCatching { container.socialBackend.recordChallengeAttempt(safeScore) }.getOrNull()
                challengeOutcome = res?.getOrNull()
                if (res == null || res.isFailure) {
                    challengeFailed = true
                }
            }

            slowMoJob.join()
            if (engine.phase != Phase.DEAD || activeRunId != summary.runId) return@launch

            _uiState.update { cur ->
                cur.copy(
                    bestScore = if (result?.newBest == true) safeScore else cur.bestScore,
                    showGameOverCard = true,
                    runApplyResult = result,
                    lastDeathSummary = summary,
                    deathHint = hint,
                    continueAvailable = canContinue,
                    challengeOutcome = challengeOutcome ?: cur.challengeOutcome,
                    challengeRecordFailed = challengeFailed,
                    pendingChallengeSyncScore = if (challengeFailed) safeScore else null
                )
            }
            scheduleButtonUnlock()
        }
    }

    fun retryPendingChallengeRecord() {
        val st = _uiState.value
        val pendingScore = st.pendingChallengeSyncScore ?: return
        if (st.challengeRetryInFlight) return
        _uiState.update { it.copy(challengeRetryInFlight = true) }
        viewModelScope.launch {
            val res = runCatching { container.socialBackend.recordChallengeAttempt(pendingScore) }.getOrNull()
            val outcome = res?.getOrNull()
            if (res != null && res.isSuccess) {
                _uiState.update {
                    it.copy(
                        challengeRetryInFlight = false,
                        challengeRecordFailed = false,
                        pendingChallengeSyncScore = null,
                        challengeOutcome = outcome ?: it.challengeOutcome
                    )
                }
            } else {
                _uiState.update { it.copy(challengeRetryInFlight = false) }
            }
        }
    }

    private fun triggerMilestone(label: String? = null, resId: Int? = null, resArg: String? = null) {
        milestoneJob?.cancel()
        _uiState.update {
            it.copy(
                milestoneBannerText = label,
                milestoneBannerRes = resId,
                milestoneBannerArg = resArg
            )
        }
        milestoneJob = viewModelScope.launch {
            delay(1_150L)
            _uiState.update {
                it.copy(milestoneBannerText = null, milestoneBannerRes = null, milestoneBannerArg = null)
            }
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

        if (summary.score > 0 && com.example.twin.domain.anticheat.ScorePlausibility.isStrictlyPlausible(summary.score, summary.durationMs)) {
            val verifiedRecord = lastRunRecord?.takeIf {
                it.finalScore == summary.score && RunRecorder.verifyIntegrity(it)
            }
            val verifiedRunHash = verifiedRecord?.runHash
            if (summary.score > com.example.twin.domain.anticheat.ScorePlausibility.RUN_HASH_REQUIRED_ABOVE && verifiedRunHash == null) {
                return
            }
            viewModelScope.launch {
                val lifetimeRunsNow = profile.value.lifetimeRuns
                runCatching {
                    container.socialBackend.submitBest(
                        score = summary.score,
                        lifetimeRuns = lifetimeRunsNow,
                        durationMs = summary.durationMs,
                        runHash = verifiedRunHash
                    )
                }
                if (result.newBest || (container.socialBackend.profile.value != null && summary.score > 0)) {
                    val passed = runCatching {
                        container.socialBackend.checkAndRecordRankImprovement(summary.score, result.previousBest)
                    }.getOrNull()
                    if (passed != null) {
                        _uiState.update { it.copy(passedSquadRival = passed) }
                    }
                }
            }
        }

        if (!result.newBest || summary.score <= 0) return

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
        val st = _uiState.value
        if (continueInFlight || !st.continueAvailable || usedContinueThisRun ||
            st.endReason == EndReason.MASTERED || engine.endReason == EndReason.MASTERED
        ) return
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
                    savedStateHandle[KEY_APPLIED_TO_DB] = false
                    engine.continueAfterDeath()
                    persistActiveStateToSavedState(Phase.PLAYING)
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
        val adFreeState = container.billingManager.adFree.value
        val eligible = AdPolicy.shouldShowInterstitial(
            settings = s,
            isAdFree = adFreeState.isAdFree,
            runDurationMs = durationMs,
            watchedRewardedThisRun = watchedRewardedThisRun,
            lastBoardTouchMs = lastBoardTouchMs,
            nowMs = now,
            lastPremiumClosedMs = container.lastPremiumClosedMs,
            billingFirstCheckDone = adFreeState.firstCheckDone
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

    private companion object {
        const val KEY_PHASE = "twin_vm_phase"
        const val KEY_RUN_ID = "twin_vm_run_id"
        const val KEY_SEED = "twin_vm_seed"
        const val KEY_SCORE = "twin_vm_score"
        const val KEY_PASSES = "twin_vm_passes"
        const val KEY_NEAR_MISSES = "twin_vm_near_misses"
        const val KEY_PERFECTS = "twin_vm_perfects"
        const val KEY_MAX_SYNC = "twin_vm_max_sync"
        const val KEY_DURATION_MS = "twin_vm_duration_ms"
        const val KEY_CONTINUED = "twin_vm_continued"
        const val KEY_WATCHED_REWARDED = "twin_vm_watched_rewarded"
        const val KEY_MASTERED = "twin_vm_mastered"
        const val KEY_DEATH_LANE = "twin_vm_death_lane"
        const val KEY_DEATH_X = "twin_vm_death_x"
        const val KEY_REQ_SLEW = "twin_vm_req_slew"
        const val KEY_TIMESTAMP_MS = "twin_vm_timestamp_ms"
        const val KEY_DEATH_HINT = "twin_vm_death_hint"
        const val KEY_APPLIED_TO_DB = "twin_vm_applied_to_db"
        const val KEY_COINS_AWARDED = "twin_vm_coins_awarded"
        const val KEY_WAS_NEW_BEST = "twin_vm_was_new_best"
        const val KEY_PREV_BEST = "twin_vm_prev_best"
        const val KEY_PRIOR_SCORE = "twin_vm_prior_score"
        const val KEY_PRIOR_PASSES = "twin_vm_prior_passes"
        const val KEY_PRIOR_NEAR_MISSES = "twin_vm_prior_near_misses"
        const val KEY_PRIOR_PERFECTS = "twin_vm_prior_perfects"
        const val KEY_PRIOR_DURATION_MS = "twin_vm_prior_duration_ms"
        const val KEY_PRIOR_BONUS_PAID = "twin_vm_prior_bonus_paid"
        const val KEY_IS_CHALLENGE = "twin_vm_is_challenge"
    }
}
