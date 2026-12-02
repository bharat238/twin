package com.example.twin.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.twin.domain.model.ConsentStatus
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudScale
import com.example.twin.domain.model.HudStyle
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.domain.repo.SettingsRepository
import com.example.twin.engine.InputMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
        val SHOW_GHOST = booleanPreferencesKey("show_ghost")
        val NEAR_MISS_FX = booleanPreferencesKey("near_miss_fx")
        val REMINDER = booleanPreferencesKey("reminder")
        val CONSENT = stringPreferencesKey("consent")
        val TUTORIAL_DONE = booleanPreferencesKey("tutorial_done")
        val COMPLETED_RUNS = intPreferencesKey("completed_runs")
        val RELATIVE_PROMPT_SHOWN = booleanPreferencesKey("relative_prompt_shown")
        val SESSIONS = intPreferencesKey("sessions")
        val RUNS_SINCE_AD = intPreferencesKey("runs_since_ad")
        val LAST_AD_MS = longPreferencesKey("last_ad_ms")
        val LAST_REVIEW_MS = longPreferencesKey("last_review_ms")
        val LAST_DAY_KEY = stringPreferencesKey("last_day_key")
    }

    override val settings: Flow<GameSettings> = context.twinSettingsDataStore.data.map { prefs ->
        GameSettings(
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
            showGhost = prefs[Keys.SHOW_GHOST] ?: true,
            nearMissEffects = prefs[Keys.NEAR_MISS_FX] ?: true,
            reminderEnabled = prefs[Keys.REMINDER] ?: false,
            consentStatus = parseEnum(prefs[Keys.CONSENT], ConsentStatus.UNKNOWN),
            tutorialCompleted = prefs[Keys.TUTORIAL_DONE] ?: false,
            completedRunsCount = prefs[Keys.COMPLETED_RUNS] ?: 0,
            relativePromptShown = prefs[Keys.RELATIVE_PROMPT_SHOWN] ?: false,
            sessionCount = prefs[Keys.SESSIONS] ?: 0,
            runsSinceLastInterstitial = prefs[Keys.RUNS_SINCE_AD] ?: 0,
            lastInterstitialMs = prefs[Keys.LAST_AD_MS] ?: 0L,
            lastReviewPromptMs = prefs[Keys.LAST_REVIEW_MS] ?: 0L,
            lastPlayedDayKey = prefs[Keys.LAST_DAY_KEY] ?: ""
        )
    }

    override suspend fun update(transform: (GameSettings) -> GameSettings) {
        context.twinSettingsDataStore.edit { prefs ->
            val current = GameSettings(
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
                showGhost = prefs[Keys.SHOW_GHOST] ?: true,
                nearMissEffects = prefs[Keys.NEAR_MISS_FX] ?: true,
                reminderEnabled = prefs[Keys.REMINDER] ?: false,
                consentStatus = parseEnum(prefs[Keys.CONSENT], ConsentStatus.UNKNOWN),
                tutorialCompleted = prefs[Keys.TUTORIAL_DONE] ?: false,
                completedRunsCount = prefs[Keys.COMPLETED_RUNS] ?: 0,
                relativePromptShown = prefs[Keys.RELATIVE_PROMPT_SHOWN] ?: false,
                sessionCount = prefs[Keys.SESSIONS] ?: 0,
                runsSinceLastInterstitial = prefs[Keys.RUNS_SINCE_AD] ?: 0,
                lastInterstitialMs = prefs[Keys.LAST_AD_MS] ?: 0L,
                lastReviewPromptMs = prefs[Keys.LAST_REVIEW_MS] ?: 0L,
                lastPlayedDayKey = prefs[Keys.LAST_DAY_KEY] ?: ""
            )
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
            prefs[Keys.SHOW_GHOST] = next.showGhost
            prefs[Keys.NEAR_MISS_FX] = next.nearMissEffects
            prefs[Keys.REMINDER] = next.reminderEnabled
            prefs[Keys.CONSENT] = next.consentStatus.name
            prefs[Keys.TUTORIAL_DONE] = next.tutorialCompleted
            prefs[Keys.COMPLETED_RUNS] = next.completedRunsCount
            prefs[Keys.RELATIVE_PROMPT_SHOWN] = next.relativePromptShown
            prefs[Keys.SESSIONS] = next.sessionCount
            prefs[Keys.RUNS_SINCE_AD] = next.runsSinceLastInterstitial
            prefs[Keys.LAST_AD_MS] = next.lastInterstitialMs
            prefs[Keys.LAST_REVIEW_MS] = next.lastReviewPromptMs
            prefs[Keys.LAST_DAY_KEY] = next.lastPlayedDayKey
        }
    }

    override suspend fun setInputMode(mode: InputMode) {
        update { it.copy(inputMode = mode) }
    }

    override suspend fun markTutorialCompleted() {
        update { it.copy(tutorialCompleted = true) }
    }

    override suspend fun incrementSessionCount() {
        update { it.copy(sessionCount = it.sessionCount + 1) }
    }

    override suspend fun resetAll() {
        context.twinSettingsDataStore.edit { it.clear() }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T =
        if (raw == null) fallback else runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
}
