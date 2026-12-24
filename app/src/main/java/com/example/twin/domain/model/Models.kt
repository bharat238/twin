package com.example.twin.domain.model

import com.example.twin.engine.InputMode

enum class ThemeChoice { SYSTEM, LIGHT, DARK }
enum class HudStyle { DIVIDER, TOP, MINIMAL }
enum class HapticIntensity { OFF, LIGHT, STANDARD }
enum class HudScale(val factor: Float, val label: String) {
    NORMAL(1.0f, "100%"),
    LARGE(1.25f, "125%"),
    EXTRA_LARGE(1.50f, "150%")
}

data class GameSettings(
    val masterMute: Boolean = false,
    val musicVolume: Float = 0.45f,
    val sfxVolume: Float = 0.85f,
    val hapticIntensity: HapticIntensity = HapticIntensity.STANDARD,
    val inputMode: InputMode = InputMode.ABSOLUTE,
    val sensitivity: Float = 1.0f,
    val deadZone: Float = 0.0f,
    val leftHanded: Boolean = false,
    val themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    val reducedMotion: Boolean = false,
    val hudStyle: HudStyle = HudStyle.DIVIDER,
    val hudScale: HudScale = HudScale.NORMAL,
    val hudOpacity: Float = 0.92f,
    val colorBlindPalette: Boolean = false,
    val laneTexturesEnabled: Boolean = true,
    val nearMissEffects: Boolean = true,
    val hasSeenHowTo: Boolean = false,
    val firstDeathHintShown: Boolean = false,
    val completedRunsCount: Int = 0,
    val sessionCount: Int = 0,
    val runsSinceLastInterstitial: Int = 0,
    val lastInterstitialMs: Long = 0L,
    val lastInterstitialRunTotal: Int = 0,
    val totalInterstitialsShown: Int = 0,
    val pendingLeaderboardScore: Int = 0,
    val pendingLeaderboardDurationMs: Long = 0L,
    val lastSubmittedBestScore: Int = 0,
    val cachedWorldRank: Long = 0L,
    val cachedWorldRankScore: Long = 0L,
    val cachedWorldRankTotal: Long = 0L,
    val cachedWorldRankUpdatedAtMs: Long = 0L,
    val lastPlayDayEpoch: Long = -1L,
    val streakCount: Int = 0,
    val bestStreak: Int = 0,
    val playedDaysMask: Int = 0,
    val playGamesAutoSignInDeclined: Boolean = false,
    val adFreeSource: String = "NONE",
    val adFreeLastVerifiedAtMs: Long = 0L,
    val lastAdFreeUpsellMs: Long = 0L,
    val customSkinEnabled: Boolean = false,
    val customOrbAHex: Long = 0xFFFF5A2E,
    val customOrbBHex: Long = 0xFF2740FF,
    val customRainbowMode: Boolean = false,
    val customTrailStyle: OrbTrailStyle = OrbTrailStyle.RIBBON,
    val accountOnboardingDone: Boolean = false,
    val isGuestMode: Boolean = false
)

data class RunSummary(
    val runId: String,
    val seed: Int,
    val score: Int,
    val passes: Int,
    val nearMisses: Int,
    val perfects: Int,
    val maxSync: Int,
    val durationMs: Long,
    val continued: Boolean,
    val deathLane: Int,
    val deathX: Double,
    val requiredSlewAtDeath: Double,
    val timestampUtcMs: Long,
    val isContinuation: Boolean = false,
    val priorScoreBeforeContinue: Int = 0,
    val priorNewBestBonusPaid: Boolean = false,
    val mastered: Boolean = false
)

data class PlayerProfile(
    val coins: Int = 0,
    val bestScore: Int = 0,
    val lifetimePasses: Long = 0L,
    val lifetimeRuns: Int = 0,
    val lifetimeNearMisses: Int = 0,
    val lifetimePerfects: Int = 0,
    val playTimeMs: Long = 0L,
    val equippedOrbId: String = "orb_classic"
)

enum class OrbTrailStyle { DOTS, RIBBON, RINGS }

data class OrbSkin(
    val id: String,
    val name: String,
    val costCoins: Int,
    val colorBlindSafe: Boolean,
    val primaryHex: Long,
    val secondaryHex: Long,
    val trailStyle: OrbTrailStyle = OrbTrailStyle.DOTS,
    val paletteColors: List<Long> = emptyList(),
    val isRainbow: Boolean = false
)
