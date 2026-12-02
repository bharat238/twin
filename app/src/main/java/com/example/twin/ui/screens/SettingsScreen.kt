package com.example.twin.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.ConsentStatus
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudScale
import com.example.twin.domain.model.HudStyle
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.domain.usecase.DailySchedule
import com.example.twin.engine.InputMode
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinChip
import com.example.twin.ui.theme.TwinConfirmDialog
import com.example.twin.ui.theme.TwinSegmentedControl
import com.example.twin.ui.theme.TwinSliderRow
import com.example.twin.ui.theme.TwinToggleRow
import com.example.twin.ui.theme.TwinTokens
import com.example.twin.ui.theme.TwinTopBar
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    settings: GameSettings,
    showDebugOverlay: Boolean,
    onToggleDebugOverlay: () -> Unit,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var resetConfirmStep by remember { mutableIntStateOf(0) }
    var exportedCode by remember { mutableStateOf<String?>(null) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            container.settingsRepository.update { it.copy(reminderEnabled = granted) }
            container.reminderScheduler.scheduleDaily(granted)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TwinTopBar(title = stringResource(R.string.settings_title), onBack = onBack)

            // Audio
            TwinCard {
                Text(stringResource(R.string.settings_audio).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                TwinToggleRow(
                    title = stringResource(R.string.settings_mute),
                    checked = settings.masterMute,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(masterMute = v) } } },
                    testTag = "settings_mute_toggle"
                )
                TwinSliderRow(
                    title = stringResource(R.string.settings_music_vol),
                    valueLabel = { v -> "${(v * 100).toInt()}%" },
                    value = settings.musicVolume,
                    valueRange = 0f..1f,
                    onValueChange = { v ->
                        container.audioEngine.updateSettings(settings.copy(musicVolume = v))
                    },
                    onValueChangeFinished = { v ->
                        scope.launch { container.settingsRepository.update { it.copy(musicVolume = v) } }
                    }
                )
                TwinSliderRow(
                    title = stringResource(R.string.settings_sfx_vol),
                    valueLabel = { v -> "${(v * 100).toInt()}%" },
                    value = settings.sfxVolume,
                    valueRange = 0f..1f,
                    onValueChangeFinished = { v ->
                        scope.launch {
                            container.settingsRepository.update { it.copy(sfxVolume = v) }
                            container.audioEngine.playUiTap()
                        }
                    }
                )
            }

            // Haptics
            TwinCard {
                Text(stringResource(R.string.settings_haptics).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                TwinSegmentedControl(
                    options = listOf(
                        HapticIntensity.OFF to "Off",
                        HapticIntensity.LIGHT to "Light",
                        HapticIntensity.STANDARD to "Standard"
                    ),
                    selected = settings.hapticIntensity,
                    onSelect = { h -> scope.launch { container.settingsRepository.update { it.copy(hapticIntensity = h) } } }
                )
            }

            // Controls
            TwinCard {
                Text(stringResource(R.string.settings_controls).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.settings_input_mode), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                TwinSegmentedControl(
                    options = listOf(
                        InputMode.ABSOLUTE to "Absolute",
                        InputMode.RELATIVE to "Relative"
                    ),
                    selected = settings.inputMode,
                    onSelect = { m -> scope.launch { container.settingsRepository.setInputMode(m) } }
                )
                Spacer(Modifier.height(6.dp))
                TwinSliderRow(
                    title = stringResource(R.string.settings_sensitivity),
                    valueLabel = { v -> "%.2fx".format(v) },
                    value = settings.sensitivity,
                    valueRange = 0.6f..2.0f,
                    onValueChangeFinished = { v ->
                        scope.launch { container.settingsRepository.update { it.copy(sensitivity = v) } }
                    }
                )
                TwinSliderRow(
                    title = stringResource(R.string.settings_deadzone),
                    valueLabel = { v -> "%.0f%%".format(v * 100f) },
                    value = settings.deadZone,
                    valueRange = 0f..0.06f,
                    onValueChangeFinished = { v ->
                        scope.launch { container.settingsRepository.update { it.copy(deadZone = v) } }
                    }
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_left_handed),
                    checked = settings.leftHanded,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(leftHanded = v) } } }
                )
            }

            // Display & Accessibility
            TwinCard {
                Text(stringResource(R.string.settings_display).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                TwinSegmentedControl(
                    options = listOf(
                        ThemeChoice.SYSTEM to "System",
                        ThemeChoice.LIGHT to "Light",
                        ThemeChoice.DARK to "Dark"
                    ),
                    selected = settings.themeChoice,
                    onSelect = { t -> scope.launch { container.settingsRepository.update { it.copy(themeChoice = t) } } }
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.settings_hud_style), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                TwinSegmentedControl(
                    options = listOf(
                        HudStyle.DIVIDER to "Divider",
                        HudStyle.TOP to "Top",
                        HudStyle.MINIMAL to "Minimal"
                    ),
                    selected = settings.hudStyle,
                    onSelect = { h -> scope.launch { container.settingsRepository.update { it.copy(hudStyle = h) } } }
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.settings_hud_scale), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                TwinSegmentedControl(
                    options = HudScale.entries.map { it to it.label },
                    selected = settings.hudScale,
                    onSelect = { hs -> scope.launch { container.settingsRepository.update { it.copy(hudScale = hs) } } }
                )
                TwinSliderRow(
                    title = stringResource(R.string.settings_hud_opacity),
                    valueLabel = { v -> "${(v * 100).toInt()}%" },
                    value = settings.hudOpacity,
                    valueRange = 0.4f..1.0f,
                    onValueChangeFinished = { v ->
                        scope.launch { container.settingsRepository.update { it.copy(hudOpacity = v) } }
                    }
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_reduced_motion),
                    checked = settings.reducedMotion,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(reducedMotion = v) } } },
                    testTag = "settings_reduced_motion_toggle"
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_colorblind),
                    checked = settings.colorBlindPalette,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(colorBlindPalette = v) } } },
                    testTag = "settings_colorblind_toggle"
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_lane_texture),
                    checked = settings.laneTexturesEnabled,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(laneTexturesEnabled = v) } } }
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_show_ghost),
                    checked = settings.showGhost,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(showGhost = v) } } }
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_near_miss_fx),
                    checked = settings.nearMissEffects,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(nearMissEffects = v) } } }
                )
                TwinToggleRow(
                    title = stringResource(R.string.settings_reminders),
                    subtitle = "18:00 local · never during 22:00–08:00",
                    checked = settings.reminderEnabled,
                    onCheckedChange = { enable ->
                        if (!enable) {
                            scope.launch {
                                container.settingsRepository.update { it.copy(reminderEnabled = false) }
                                container.reminderScheduler.scheduleDaily(false)
                            }
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            scope.launch {
                                container.settingsRepository.update { it.copy(reminderEnabled = true) }
                                container.reminderScheduler.scheduleDaily(true)
                            }
                        }
                    }
                )
            }

            // Account & Privacy
            TwinCard {
                Text(stringResource(R.string.settings_account).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                TwinToggleRow(
                    title = stringResource(R.string.settings_privacy_options),
                    subtitle = "Personalised ads: ${settings.consentStatus.name}",
                    checked = settings.consentStatus == ConsentStatus.PERSONALISED,
                    onCheckedChange = { pers ->
                        scope.launch {
                            val next = container.consentManager.resolveConsent(pers)
                            container.latestConsentStatus = next
                            container.settingsRepository.update { it.copy(consentStatus = next) }
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.shop_restore),
                    onClick = { scope.launch { container.billingManager.restorePurchases() } },
                    style = TwinButtonStyle.GHOST
                )
            }

            // Data
            TwinCard {
                Text(stringResource(R.string.settings_data).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.settings_export_code),
                    onClick = { scope.launch { exportedCode = container.twinRepository.exportSummaryCode() } },
                    style = TwinButtonStyle.GHOST
                )
                if (exportedCode != null) {
                    Spacer(Modifier.height(8.dp))
                    TwinChip(text = exportedCode.orEmpty(), containerColor = colors.laneB)
                }
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.settings_reset_progress),
                    onClick = { resetConfirmStep = 1 },
                    style = TwinButtonStyle.SECONDARY
                )
            }

            // About & hidden debug toggle (long-press version)
            TwinCard {
                TwinButton(
                    text = stringResource(R.string.settings_privacy_policy),
                    onClick = { showPrivacyPolicy = true },
                    style = TwinButtonStyle.GHOST
                )
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.about_title),
                    onClick = onOpenAbout,
                    style = TwinButtonStyle.GHOST
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Version 1.0.0 (Build 1)" + if (showDebugOverlay) " · DEBUG HUD ON" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {},
                            onLongClick = onToggleDebugOverlay
                        )
                        .padding(vertical = 8.dp)
                        .testTag("settings_version_label")
                )
            }
        }
    }

    if (resetConfirmStep == 1) {
        TwinConfirmDialog(
            title = "Reset Local Progress?",
            body = "This clears all best scores, coins, unlocked skins, missions, and stats on this device.",
            confirmText = "Continue",
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = { resetConfirmStep = 2 },
            onDismiss = { resetConfirmStep = 0 }
        )
    } else if (resetConfirmStep == 2) {
        TwinConfirmDialog(
            title = "Confirm Permanent Reset",
            body = "Are you sure? Local data cannot be recovered once wiped.",
            confirmText = "Erase All",
            dismissText = stringResource(R.string.btn_cancel),
            onConfirm = {
                resetConfirmStep = 0
                scope.launch {
                    val today = DailySchedule.utcDayKey(container.trustedClock.nowUtcMs())
                    container.twinRepository.resetAllProgress(today)
                    container.settingsRepository.resetAll()
                }
            },
            onDismiss = { resetConfirmStep = 0 }
        )
    }

    if (showPrivacyPolicy) {
        AlertDialog(
            onDismissRequest = { showPrivacyPolicy = false },
            containerColor = colors.card,
            title = { Text(stringResource(R.string.settings_privacy_policy).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink) },
            text = {
                Text(
                    "Twin stores your scores, cosmetics, and settings locally on your device. No location, contacts, microphone, or camera permissions are requested. Optional ads, Play Games leaderboards, and Play Billing are consent-gated and disabled until configured.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyPolicy = false }) {
                    Text(stringResource(R.string.btn_close), color = colors.orbA)
                }
            }
        )
    }
}
