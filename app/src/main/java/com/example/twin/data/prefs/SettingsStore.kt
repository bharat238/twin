package com.example.twin.data.prefs

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudScale
import com.example.twin.domain.model.HudStyle
import com.example.twin.domain.model.OrbTrailStyle
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.Config
import com.example.twin.engine.InputMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.twinSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "twin_settings")

class SettingsStore(private val context: Context) : SettingsRepository {

    private object Keys {
        val MASTER_MUTE = booleanPreferencesKey("master_mute")
        val MUSIC_VOL = floatPreferencesKey("music_vol")
        val SFX_VOL = floatPreferencesKey("sfx_vol")
        val HAPTIC = stringPreferencesKey("haptic")
        val INPUT_MODE = stringPreferencesKey("input_mode")
        val SENSITIVITY = floatPreferencesKey("sensitivity")
        val DEAD_ZONE = floatPreferencesKey("dead_zone")
        val LEFT_HANDED = booleanPreferencesKey("left_handed")
        val THEME = stringPreferencesKey("theme")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val HUD_STYLE = stringPreferencesKey("hud_style")
        val HUD_SCALE = stringPreferencesKey("hud_scale")
        val HUD_OPACITY = floatPreferencesKey("hud_opacity")
        val COLORBLIND = booleanPreferencesKey("colorblind")
        val LANE_TEXTURES = booleanPreferencesKey("lane_textures")
        val NEAR_MISS_FX = booleanPreferencesKey("near_miss_fx")
        val HAS_SEEN_HOW_TO = booleanPreferencesKey("has_seen_how_to")
        val FIRST_DEATH_HINT_SHOWN = booleanPreferencesKey("first_death_hint_shown")
        val COMPLETED_RUNS = intPreferencesKey("completed_runs")
        val SESSIONS = intPreferencesKey("sessions")
        val RUNS_SINCE_AD = intPreferencesKey("runs_since_ad")
        val LAST_AD_MS = longPreferencesKey("last_ad_ms")
        val LAST_AD_RUN_TOTAL = intPreferencesKey("last_ad_run_total")
        val TOTAL_ADS_SHOWN = intPreferencesKey("total_ads_shown")
        val PENDING_LB_SCORE = intPreferencesKey("pending_lb_score")
        val PENDING_LB_DURATION_MS = longPreferencesKey("pending_lb_duration_ms")
        val LAST_SUBMITTED_BEST = intPreferencesKey("last_submitted_best")
        val CACHED_WORLD_RANK = longPreferencesKey("cached_world_rank")
        val CACHED_WORLD_RANK_SCORE = longPreferencesKey("cached_world_rank_score")
        val CACHED_WORLD_RANK_TOTAL = longPreferencesKey("cached_world_rank_total")
        val CACHED_WORLD_RANK_UPDATED_MS = longPreferencesKey("cached_world_rank_updated_ms")
        val LAST_PLAY_DAY_EPOCH = longPreferencesKey("last_play_day_epoch")
        val STREAK_COUNT = intPreferencesKey("streak_count")
        val BEST_STREAK = intPreferencesKey("best_streak")
        val PLAYED_DAYS_MASK = intPreferencesKey("played_days_mask")
        val PGS_DECLINED = booleanPreferencesKey("pgs_declined")
        val AD_FREE_SOURCE = stringPreferencesKey("ad_free_source")
        val AD_FREE_VERIFIED_MS = longPreferencesKey("ad_free_verified_ms")
        val LAST_AD_FREE_UPSELL_MS = longPreferencesKey("last_ad_free_upsell_ms")
        val CUSTOM_SKIN_ENABLED = booleanPreferencesKey("custom_skin_enabled")
        val CUSTOM_ORB_A_HEX = longPreferencesKey("custom_orb_a_hex")
        val CUSTOM_ORB_B_HEX = longPreferencesKey("custom_orb_b_hex")
        val CUSTOM_RAINBOW_MODE = booleanPreferencesKey("custom_rainbow_mode")
        val CUSTOM_TRAIL_STYLE = stringPreferencesKey("custom_trail_style")
    }

    override val settings: Flow<GameSettings> = context.twinSettingsDataStore.data.map { prefs ->
        readSettings(prefs)
    }

    private fun readSettings(prefs: Preferences): GameSettings = GameSettings(
        masterMute = prefs[Keys.MASTER_MUTE] ?: false,
        musicVolume = prefs[Keys.MUSIC_VOL] ?: 0.45f,
        sfxVolume = prefs[Keys.SFX_VOL] ?: 0.85f,
        hapticIntensity = parseEnum(prefs[Keys.HAPTIC], HapticIntensity.STANDARD),
        inputMode = parseEnum(prefs[Keys.INPUT_MODE], InputMode.ABSOLUTE),
        sensitivity = prefs[Keys.SENSITIVITY] ?: 1.0f,
        deadZone = prefs[Keys.DEAD_ZONE] ?: 0.0f,
        leftHanded = prefs[Keys.LEFT_HANDED] ?: false,
        themeChoice = parseEnum(prefs[Keys.THEME], ThemeChoice.SYSTEM),
        reducedMotion = prefs[Keys.REDUCED_MOTION] ?: false,
        hudStyle = parseEnum(prefs[Keys.HUD_STYLE], HudStyle.DIVIDER),
        hudScale = parseEnum(prefs[Keys.HUD_SCALE], HudScale.NORMAL),
        hudOpacity = prefs[Keys.HUD_OPACITY] ?: 0.92f,
        colorBlindPalette = prefs[Keys.COLORBLIND] ?: false,
        laneTexturesEnabled = prefs[Keys.LANE_TEXTURES] ?: true,
        nearMissEffects = prefs[Keys.NEAR_MISS_FX] ?: true,
        hasSeenHowTo = prefs[Keys.HAS_SEEN_HOW_TO] ?: false,
        firstDeathHintShown = prefs[Keys.FIRST_DEATH_HINT_SHOWN] ?: false,
        completedRunsCount = prefs[Keys.COMPLETED_RUNS] ?: 0,
        sessionCount = prefs[Keys.SESSIONS] ?: 0,
        runsSinceLastInterstitial = prefs[Keys.RUNS_SINCE_AD] ?: 0,
        lastInterstitialMs = prefs[Keys.LAST_AD_MS] ?: 0L,
        lastInterstitialRunTotal = prefs[Keys.LAST_AD_RUN_TOTAL] ?: 0,
        totalInterstitialsShown = prefs[Keys.TOTAL_ADS_SHOWN] ?: 0,
        pendingLeaderboardScore = clampScore(prefs[Keys.PENDING_LB_SCORE] ?: 0, "pendingLeaderboardScore"),
        pendingLeaderboardDurationMs = prefs[Keys.PENDING_LB_DURATION_MS] ?: 0L,
        lastSubmittedBestScore = clampScore(prefs[Keys.LAST_SUBMITTED_BEST] ?: 0, "lastSubmittedBestScore"),
        cachedWorldRank = prefs[Keys.CACHED_WORLD_RANK] ?: 0L,
        cachedWorldRankScore = clampScoreLong(prefs[Keys.CACHED_WORLD_RANK_SCORE] ?: 0L, "cachedWorldRankScore"),
        cachedWorldRankTotal = prefs[Keys.CACHED_WORLD_RANK_TOTAL] ?: 0L,
        cachedWorldRankUpdatedAtMs = prefs[Keys.CACHED_WORLD_RANK_UPDATED_MS] ?: 0L,
        lastPlayDayEpoch = prefs[Keys.LAST_PLAY_DAY_EPOCH] ?: -1L,
        streakCount = prefs[Keys.STREAK_COUNT] ?: 0,
        bestStreak = prefs[Keys.BEST_STREAK] ?: 0,
        playedDaysMask = prefs[Keys.PLAYED_DAYS_MASK] ?: 0,
        playGamesAutoSignInDeclined = prefs[Keys.PGS_DECLINED] ?: false,
        adFreeSource = prefs[Keys.AD_FREE_SOURCE] ?: "NONE",
        adFreeLastVerifiedAtMs = prefs[Keys.AD_FREE_VERIFIED_MS] ?: 0L,
        lastAdFreeUpsellMs = prefs[Keys.LAST_AD_FREE_UPSELL_MS] ?: 0L,
        customSkinEnabled = prefs[Keys.CUSTOM_SKIN_ENABLED] ?: false,
        customOrbAHex = prefs[Keys.CUSTOM_ORB_A_HEX] ?: 0xFFFF5A2E,
        customOrbBHex = prefs[Keys.CUSTOM_ORB_B_HEX] ?: 0xFF2740FF,
        customRainbowMode = prefs[Keys.CUSTOM_RAINBOW_MODE] ?: false,
        customTrailStyle = parseEnum(prefs[Keys.CUSTOM_TRAIL_STYLE], OrbTrailStyle.RIBBON)
    )

    override suspend fun update(transform: (GameSettings) -> GameSettings) {
        withContext(Dispatchers.IO) {
            context.twinSettingsDataStore.edit { prefs ->
            val current = readSettings(prefs)
            val next = transform(current)
            prefs[Keys.MASTER_MUTE] = next.masterMute
            prefs[Keys.MUSIC_VOL] = next.musicVolume
            prefs[Keys.SFX_VOL] = next.sfxVolume
            prefs[Keys.HAPTIC] = next.hapticIntensity.name
            prefs[Keys.INPUT_MODE] = next.inputMode.name
            prefs[Keys.SENSITIVITY] = next.sensitivity
            prefs[Keys.DEAD_ZONE] = next.deadZone
            prefs[Keys.LEFT_HANDED] = next.leftHanded
            prefs[Keys.THEME] = next.themeChoice.name
            prefs[Keys.REDUCED_MOTION] = next.reducedMotion
            prefs[Keys.HUD_STYLE] = next.hudStyle.name
            prefs[Keys.HUD_SCALE] = next.hudScale.name
            prefs[Keys.HUD_OPACITY] = next.hudOpacity
            prefs[Keys.COLORBLIND] = next.colorBlindPalette
            prefs[Keys.LANE_TEXTURES] = next.laneTexturesEnabled
            prefs[Keys.NEAR_MISS_FX] = next.nearMissEffects
            prefs[Keys.HAS_SEEN_HOW_TO] = next.hasSeenHowTo
            prefs[Keys.FIRST_DEATH_HINT_SHOWN] = next.firstDeathHintShown
            prefs[Keys.COMPLETED_RUNS] = next.completedRunsCount
            prefs[Keys.SESSIONS] = next.sessionCount
            prefs[Keys.RUNS_SINCE_AD] = next.runsSinceLastInterstitial
            prefs[Keys.LAST_AD_MS] = next.lastInterstitialMs
            prefs[Keys.LAST_AD_RUN_TOTAL] = next.lastInterstitialRunTotal
            prefs[Keys.TOTAL_ADS_SHOWN] = next.totalInterstitialsShown
            prefs[Keys.PENDING_LB_SCORE] = next.pendingLeaderboardScore.coerceIn(0, Config.SCORE_CAP)
            prefs[Keys.PENDING_LB_DURATION_MS] = next.pendingLeaderboardDurationMs.coerceAtLeast(0L)
            prefs[Keys.LAST_SUBMITTED_BEST] = next.lastSubmittedBestScore.coerceIn(0, Config.SCORE_CAP)
            prefs[Keys.CACHED_WORLD_RANK] = next.cachedWorldRank
            prefs[Keys.CACHED_WORLD_RANK_SCORE] = next.cachedWorldRankScore.coerceIn(0L, Config.SCORE_CAP.toLong())
            prefs[Keys.CACHED_WORLD_RANK_TOTAL] = next.cachedWorldRankTotal
            prefs[Keys.CACHED_WORLD_RANK_UPDATED_MS] = next.cachedWorldRankUpdatedAtMs
            prefs[Keys.LAST_PLAY_DAY_EPOCH] = next.lastPlayDayEpoch
            prefs[Keys.STREAK_COUNT] = next.streakCount
            prefs[Keys.BEST_STREAK] = next.bestStreak
            prefs[Keys.PLAYED_DAYS_MASK] = next.playedDaysMask
            prefs[Keys.PGS_DECLINED] = next.playGamesAutoSignInDeclined
            prefs[Keys.AD_FREE_SOURCE] = next.adFreeSource
            prefs[Keys.AD_FREE_VERIFIED_MS] = next.adFreeLastVerifiedAtMs
            prefs[Keys.LAST_AD_FREE_UPSELL_MS] = next.lastAdFreeUpsellMs
            prefs[Keys.CUSTOM_SKIN_ENABLED] = next.customSkinEnabled
            prefs[Keys.CUSTOM_ORB_A_HEX] = next.customOrbAHex
            prefs[Keys.CUSTOM_ORB_B_HEX] = next.customOrbBHex
            prefs[Keys.CUSTOM_RAINBOW_MODE] = next.customRainbowMode
            prefs[Keys.CUSTOM_TRAIL_STYLE] = next.customTrailStyle.name
            }
        }
    }

    override suspend fun setInputMode(mode: InputMode) {
        update { it.copy(inputMode = mode) }
    }

    override suspend fun markHowToSeen() {
        update { it.copy(hasSeenHowTo = true) }
    }

    override suspend fun incrementSessionCount() {
        update { it.copy(sessionCount = it.sessionCount + 1) }
    }

    override suspend fun resetAll() {
        withContext(Dispatchers.IO) {
            context.twinSettingsDataStore.edit { it.clear() }
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T =
        if (raw == null) fallback else runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)

    private fun clampScore(raw: Int, key: String): Int {
        if (raw > Config.SCORE_CAP) {
            runCatching { Log.w("SettingsStore", "Clamped stored score exceeding SCORE_CAP for $key") }
            return Config.SCORE_CAP
        }
        return raw.coerceAtLeast(0)
    }

    private fun clampScoreLong(raw: Long, key: String): Long {
        if (raw > Config.SCORE_CAP.toLong()) {
            runCatching { Log.w("SettingsStore", "Clamped stored score exceeding SCORE_CAP for $key") }
            return Config.SCORE_CAP.toLong()
        }
        return raw.coerceAtLeast(0L)
    }
}
