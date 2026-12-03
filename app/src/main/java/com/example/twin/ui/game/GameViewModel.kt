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
import com.example.twin.domain.usecase.AchievementEvaluator
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.domain.usecase.DeathHintEngine
import com.example.twin.engine.Config
import com.example.twin.engine.DailyModifier
import com.example.twin.engine.Engine
import com.example.twin.engine.EngineEvent
import com.example.twin.engine.GameMode
import com.example.twin.engine.InputMapper
import com.example.twin.engine.InputMode
import com.example.twin.engine.ModeRules
import com.example.twin.engine.Phase
import com.example.twin.engine.RenderSnapshot
import com.example.twin.platform.ads.AdPolicy
import com.example.twin.platform.review.ReviewPolicy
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
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToInt

data class GameUiState(
    val mode: GameMode = GameMode.CLASSIC,
    val phase: Phase = Phase.READY,
    val score: Int = 0,
    val bestScore: Int = 0,
    val countdownNumber: Int = 0,
    val syncLevel: Int = 0,
    val zoneName: String = "Dawn",
    val zoneBannerVisible: Boolean = false,
    val ghostActive: Boolean = false,
    val isDailyScoredAttempt: Boolean = false,
    val dailyModifier: DailyModifier? = null,
    val seed: Int = 1,
    val showGameOverCard: Boolean = false,
    val buttonsUnlocked: Boolean = false,
    val runApplyResult: RunApplyResult? = null,
    val lastDeathSummary: RunSummary? = null,
    val deathHint: String = "",
    val continueAvailable: Boolean = false,
    val doubleCoinsAvailable: Boolean = false,
    val doubleCoinsClaimed: Boolean = false,
    val showRelativeModeOffer: Boolean = false,
    val achievementToast: String? = null,
    val tutorialStep: Int = 1,
    val tutorialBounceHint: Boolean = false,
    val tutorialFinished: Boolean = false,
    val tutorialCompletedNow: Boolean = false,
    val zenElapsedSec: Int = 0,
    val fpsEstimate: Int = 60,
    val frameTimeMs: Float = 16.6f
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
    private var lastCountdownShown: Int = 0
    private var usedContinueThisRun: Boolean = false
    private var watchedRewardedThisRun: Boolean = false
    private var activeRunId: String = UUID.randomUUID().toString()
    private var currentBestGhostBlob: ByteArray? = null
    private var zenSavedMs: Long = 0L
    private var firstDeathSummary: RunSummary? = null
    private var runDayKey: String = ""
    private var doubleCoinsInFlight: Boolean = false
    private var continueInFlight: Boolean = false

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

    fun initSession(mode: GameMode, explicitSeed: Int?, isDailyScored: Boolean) {
        initSessionJob?.cancel()
        val s = settings.value
        val todayKey = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
        val effectiveSeed = when (mode) {
            GameMode.DAILY -> DailySchedule.seedForDay(todayKey)
            GameMode.PRACTICE_SEED -> explicitSeed ?: 424242
            else -> explicitSeed ?: ((System.nanoTime() and 0x3FFFFFFFL).toInt().coerceAtLeast(1))
        }
        val modifier = if (mode == GameMode.DAILY) DailySchedule.modifierForDay(todayKey) else null
        val rules = ModeRules(
            mode = mode,
            modifier = modifier,
            fairnessEnabled = true,
            reducedMotion = s.reducedMotion
        )

        // Configure engine & UI state synchronously so entering a mode has zero frame lag
        currentBestGhostBlob = null
        engine.configure(rules, effectiveSeed, null)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        zenSavedMs = 0L
        firstDeathSummary = null

        _uiState.value = GameUiState(
            mode = mode,
            phase = Phase.READY,
            score = 0,
            bestScore = 0,
            ghostActive = false,
            isDailyScoredAttempt = isDailyScored,
            dailyModifier = modifier,
            seed = effectiveSeed,
            tutorialStep = 1,
            tutorialFinished = false
        )

        initSessionJob = viewModelScope.launch {
            val ghostBlob = if (s.showGhost && mode != GameMode.TUTORIAL && mode != GameMode.ZEN) {
                when (mode) {
                    GameMode.DAILY -> container.twinRepository.getDailyBestPracticeGhostBlob(todayKey)
                    else -> container.twinRepository.getBestGhostBlobForSeed(mode, effectiveSeed)
                }
            } else null

            val best = if (mode == GameMode.TUTORIAL || mode == GameMode.ZEN) 0
            else container.twinRepository.observeBestScore(mode).first()

            currentBestGhostBlob = ghostBlob
            if (engine.phase == Phase.READY && ghostBlob != null) {
                engine.configure(rules, effectiveSeed, ghostBlob)
            }

            _uiState.update { cur ->
                cur.copy(
                    bestScore = best,
                    ghostActive = ghostBlob != null && s.showGhost
                )
            }
        }
    }

    fun startIfReady() {
        if (engine.phase == Phase.READY) {
            startRun(reuseSeed = true)
        }
    }

    fun restartRun() {
        val state = _uiState.value
        val newSeed = when (state.mode) {
            GameMode.DAILY, GameMode.PRACTICE_SEED -> state.seed
            else -> ((System.nanoTime() and 0x3FFFFFFFL).toInt().coerceAtLeast(1))
        }
        // A retry is never the scored Daily attempt. Only the first run launched from the Daily "scored" button counts.
        _uiState.update { it.copy(isDailyScoredAttempt = false) }
        startRun(reuseSeed = false, overrideSeed = newSeed)
    }

    fun retrySameSeed() {
        val state = _uiState.value
        _uiState.update { it.copy(isDailyScoredAttempt = false) }
        viewModelScope.launch {
            val s = settings.value
            val todayKey = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
            val ghostBlob = if (s.showGhost && state.mode != GameMode.TUTORIAL && state.mode != GameMode.ZEN) {
                when (state.mode) {
                    GameMode.DAILY -> container.twinRepository.getDailyBestPracticeGhostBlob(todayKey)
                    else -> container.twinRepository.getBestGhostBlobForSeed(state.mode, state.seed)
                }
            } else null
            currentBestGhostBlob = ghostBlob
            _uiState.update { it.copy(ghostActive = ghostBlob != null && s.showGhost) }
            startRun(reuseSeed = false, overrideSeed = state.seed)
        }
    }

    private fun startRun(reuseSeed: Boolean, overrideSeed: Int = _uiState.value.seed) {
        val s = settings.value
        val rules = engine.rules.copy(reducedMotion = s.reducedMotion)
        val seedToUse = if (reuseSeed) engine.seed else overrideSeed
        engine.configure(rules, seedToUse, currentBestGhostBlob)
        engine.start(seedToUse)
        activeRunId = UUID.randomUUID().toString()
        usedContinueThisRun = false
        watchedRewardedThisRun = false
        zenSavedMs = 0L
        firstDeathSummary = null
        runDayKey = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())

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
                doubleCoinsAvailable = false,
                doubleCoinsClaimed = false,
                tutorialStep = if (rules.mode == GameMode.TUTORIAL) 1 else 0,
                tutorialBounceHint = false,
                tutorialFinished = false,
                tutorialCompletedNow = false
            )
        }
        container.analytics.logEvent("run_start", mapOf("mode" to rules.mode.name))
    }

    fun onPointerDown(normX: Double) {
        if (engine.phase == Phase.READY) {
            startIfReady()
        }
        if (engine.phase == Phase.PLAYING || engine.phase == Phase.COUNTDOWN) {
            val uT = inputMapper.onPointerDown(normX, engine.currentU())
            engine.setTarget(uT)
        }
    }

    fun onPointerMove(normX: Double) {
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
            flushZenTime()
        }
    }

    fun flushZenTime() {
        if (engine.rules.mode != GameMode.ZEN) return
        val totalMs = (engine.snapshot().elapsedPlaySec * 1000.0).toLong()
        val delta = totalMs - zenSavedMs
        if (delta < 1000L) return
        zenSavedMs = totalMs
        viewModelScope.launch {
            val ids = runCatching { container.twinRepository.addZenTime(delta) }.getOrDefault(emptyList())
            for (id in ids) {
                container.playGamesManager.unlockAchievement(id)
                val def = AchievementEvaluator.definitions.firstOrNull { it.id == id }
                if (def != null) {
                    container.audioEngine.playUnlock()
                    _uiState.update { it.copy(achievementToast = "Achievement: ${def.title}") }
                    delay(2600L)
                    _uiState.update { it.copy(achievementToast = null) }
                }
            }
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
        val snap = engine.snapshot()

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

        if (engine.rules.mode == GameMode.ZEN && engine.phase == Phase.PLAYING) {
            val sec = snap.elapsedPlaySec.toInt()
            if (sec != _uiState.value.zenElapsedSec) {
                _uiState.update { it.copy(zenElapsedSec = sec) }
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
                container.audioEngine.playPass(event.syncLevel)
                container.hapticsManager.onPass(s.hapticIntensity, event.syncLevel)
                _uiState.update { it.copy(score = event.score, syncLevel = event.syncLevel) }
            }
            is EngineEvent.Perfect -> {
                container.audioEngine.playPerfect(event.syncLevel)
                container.hapticsManager.onPerfect(s.hapticIntensity, event.syncLevel)
                _uiState.update { it.copy(syncLevel = event.syncLevel) }
            }
            is EngineEvent.NearMiss -> {
                if (s.nearMissEffects) {
                    container.audioEngine.playNearMiss()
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
            is EngineEvent.ZenBounced -> {
                container.audioEngine.playNearMiss()
                if (engine.rules.mode == GameMode.TUTORIAL) {
                    _uiState.update { it.copy(tutorialBounceHint = true) }
                    viewModelScope.launch {
                        delay(1800)
                        _uiState.update { it.copy(tutorialBounceHint = false) }
                    }
                }
            }
            is EngineEvent.TutorialStepCompleted -> {
                container.audioEngine.playZone()
                _uiState.update { it.copy(tutorialStep = engine.snapshot().tutorialStep) }
            }
            is EngineEvent.TutorialFinished -> {
                container.audioEngine.playNewBest()
                _uiState.update { it.copy(phase = Phase.PAUSED, tutorialFinished = true) }
                viewModelScope.launch {
                    container.settingsRepository.markTutorialCompleted()
                    _uiState.update { it.copy(tutorialCompletedNow = true) }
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
            mode = event.mode,
            seed = event.seed,
            score = event.score,
            passes = event.passes,
            nearMisses = event.nearMisses,
            perfects = event.perfects,
            maxSync = event.maxSync,
            durationMs = event.durationMs,
            continued = usedContinueThisRun,
            modifier = engine.rules.modifier,
            deathLane = event.deathLane,
            deathX = event.deathX,
            requiredSlewAtDeath = event.requiredSlewAtDeath,
            timestampUtcMs = container.trustedClock.nowUtcMs(),
            ghostBlob = event.ghostBlob,
            isDailyScoredAttempt = _uiState.value.isDailyScoredAttempt && !usedContinueThisRun
        )
        val hint = DeathHintEngine.pickHint(summary)
        val canContinue = !usedContinueThisRun &&
            event.score >= AdPolicy.MIN_SCORE_FOR_CONTINUE &&
            !_uiState.value.isDailyScoredAttempt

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
                isContinuation = true
            )
        } else {
            firstDeathSummary = summary
            summary
        }

        viewModelScope.launch {
            val slowMoDelayMs = if (s.reducedMotion) 180L else (Config.DEATH_SLOWMO_SEC * 1000).toLong()
            val slowMoJob = launch { delay(slowMoDelayMs) }
            var result: RunApplyResult? = null
            var offerRelative = false
            try {
                val todayKey = if (event.mode == GameMode.DAILY && runDayKey.isNotEmpty()) {
                    runDayKey
                } else {
                    DailySchedule.utcDayKey(toApply.timestampUtcMs)
                }
                val daysAway = if (s.lastPlayedDayKey.isNotBlank()) {
                    runCatching {
                        ChronoUnit.DAYS.between(LocalDate.parse(s.lastPlayedDayKey), LocalDate.parse(todayKey))
                    }.getOrDefault(0L)
                } else 0L

                result = container.twinRepository.applyRunSummary(toApply, todayKey, daysAway)
                if (result.newBest) {
                    container.audioEngine.playNewBest()
                    if (event.mode.leaderboardEligible && !toApply.continued) {
                        container.playGamesManager.submitScore(event.mode, event.score)
                    }
                }

                if (result.newlyUnlockedAchievements.isNotEmpty()) {
                    result.newlyUnlockedAchievements.forEach { container.playGamesManager.unlockAchievement(it) }
                }

                val nextRunsCount = s.completedRunsCount + 1
                offerRelative = !s.relativePromptShown &&
                    s.inputMode == InputMode.ABSOLUTE &&
                    nextRunsCount >= 3 &&
                    !toApply.isContinuation

                container.settingsRepository.update { cur ->
                    cur.copy(
                        completedRunsCount = if (toApply.isContinuation) cur.completedRunsCount else cur.completedRunsCount + 1,
                        runsSinceLastInterstitial = if (toApply.isContinuation) cur.runsSinceLastInterstitial else cur.runsSinceLastInterstitial + 1,
                        lastPlayedDayKey = todayKey,
                        relativePromptShown = cur.relativePromptShown || offerRelative
                    )
                }
            } catch (_: Throwable) {
                // Ensure Game Over UI still unlocks even if persistence fails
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
                    continueAvailable = canContinue,
                    doubleCoinsAvailable = (result?.coinBreakdown?.totalAwarded ?: 0) > 0,
                    showRelativeModeOffer = offerRelative
                )
            }
            scheduleButtonUnlock()

            // Queue achievement toast notifications (D11 / Section 10)
            val newAch = result?.newlyUnlockedAchievements.orEmpty()
            if (newAch.isNotEmpty()) {
                for (achId in newAch) {
                    val def = AchievementEvaluator.definitions.firstOrNull { it.id == achId }
                    if (def != null) {
                        container.audioEngine.playUnlock()
                        _uiState.update { it.copy(achievementToast = "Achievement: ${def.title}") }
                        delay(2600L)
                    }
                }
                _uiState.update { it.copy(achievementToast = null) }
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

    fun requestContinueWithAd() {
        if (continueInFlight || !_uiState.value.continueAvailable || usedContinueThisRun) return
        continueInFlight = true
        viewModelScope.launch {
            try {
                container.audioEngine.setAdMuted(true)
                val ok = container.adsManager.showRewarded("Continue Run")
                if (ok) {
                    usedContinueThisRun = true
                    watchedRewardedThisRun = true
                    activeRunId = UUID.randomUUID().toString()
                    engine.continueAfterDeath()
                    _uiState.update {
                        it.copy(
                            phase = Phase.PLAYING,
                            showGameOverCard = false,
                            continueAvailable = false
                        )
                    }
                }
            } finally {
                container.audioEngine.setAdMuted(false)
                continueInFlight = false
            }
        }
    }

    fun requestDoubleCoinsWithAd() {
        val apply = _uiState.value.runApplyResult ?: return
        if (doubleCoinsInFlight || _uiState.value.doubleCoinsClaimed || apply.coinBreakdown.totalAwarded <= 0) return
        doubleCoinsInFlight = true
        viewModelScope.launch {
            try {
                container.audioEngine.setAdMuted(true)
                val ok = container.adsManager.showRewarded("Double Coins")
                if (ok) {
                    watchedRewardedThisRun = true
                    val todayKey = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
                    container.twinRepository.grantDoubleCoins(apply.coinBreakdown.totalAwarded, todayKey)
                    _uiState.update { it.copy(doubleCoinsClaimed = true, doubleCoinsAvailable = false) }
                }
            } finally {
                container.audioEngine.setAdMuted(false)
                doubleCoinsInFlight = false
            }
        }
    }

    fun maybeShowInterstitialBeforeExitOrRetry(activity: Activity?, onDone: () -> Unit) {
        val state = _uiState.value
        val s = settings.value
        val p = profile.value
        val now = container.trustedClock.nowUtcMs()
        val durationMs = state.lastDeathSummary?.durationMs ?: 0L
        val eligible = AdPolicy.shouldShowInterstitial(
            settings = s,
            removeAdsOwned = p.removeAdsOwned,
            mode = state.mode,
            runDurationMs = durationMs,
            watchedRewardedThisRun = watchedRewardedThisRun,
            nowMs = now
        )
        if (!eligible) {
            // Check review eligibility on clean new best
            if (ReviewPolicy.isEligible(s, state.runApplyResult?.newBest == true, now)) {
                viewModelScope.launch {
                    container.reviewManager.requestReviewIfEligible(activity)
                    container.settingsRepository.update { it.copy(lastReviewPromptMs = now) }
                }
            }
            onDone()
            return
        }
        viewModelScope.launch {
            try {
                container.audioEngine.setAdMuted(true)
                val shown = container.adsManager.showInterstitial()
                if (shown) {
                    container.settingsRepository.update {
                        it.copy(runsSinceLastInterstitial = 0, lastInterstitialMs = now)
                    }
                }
            } finally {
                container.audioEngine.setAdMuted(false)
                onDone()
            }
        }
    }

    fun acceptRelativeModeOffer(useRelative: Boolean) {
        viewModelScope.launch {
            if (useRelative) {
                container.settingsRepository.setInputMode(InputMode.RELATIVE)
            }
            _uiState.update { it.copy(showRelativeModeOffer = false) }
        }
    }

    fun shareLastRun() {
        val death = _uiState.value.lastDeathSummary ?: return
        container.shareManager.shareResult(
            mode = death.mode,
            score = death.score,
            seed = death.seed,
            deathLane = death.deathLane,
            deathX = death.deathX
        )
    }

    fun snapshot(): RenderSnapshot = engine.snapshot()
}
