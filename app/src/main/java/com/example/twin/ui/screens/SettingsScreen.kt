package com.example.twin.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.twin.data.prefs.SocialLocalState
import com.example.twin.di.AppContainer
import com.example.twin.domain.model.GameSettings
import com.example.twin.domain.model.HapticIntensity
import com.example.twin.domain.model.HudScale
import com.example.twin.domain.model.HudStyle
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.engine.InputMode
import com.example.twin.platform.billing.AdFreeSource
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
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
    onOpenPremium: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTwinColors.current
    val scope = rememberCoroutineScope()

    var resetConfirmStep by remember { mutableIntStateOf(0) }
    var showPrivacyPolicy by remember { mutableStateOf(false) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? android.app.Activity
    val cardWidthMod = Modifier.widthIn(max = TwinTokens.MaxContentWidth).fillMaxWidth()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("settings_list"),
        contentPadding = PaddingValues(TwinTokens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "settings_topbar", contentType = "topbar") {
            Box(modifier = cardWidthMod) {
                TwinTopBar(title = stringResource(R.string.settings_title), onBack = onBack)
            }
        }

        item(key = "settings_audio", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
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
        }

        item(key = "settings_haptics", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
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
        }

        item(key = "settings_controls", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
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
        }

        item(key = "settings_display", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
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
                    title = stringResource(R.string.settings_near_miss_fx),
                    checked = settings.nearMissEffects,
                    onCheckedChange = { v -> scope.launch { container.settingsRepository.update { it.copy(nearMissEffects = v) } } }
                )
            }
        }

        item(key = "settings_play_games", contentType = "settings_card") {
            val pgsSignedIn by container.playGamesManager.signedIn.collectAsStateWithLifecycle()
            val pgsName by container.playGamesManager.displayName.collectAsStateWithLifecycle()
            TwinCard(modifier = cardWidthMod) {
                Text(stringResource(R.string.settings_play_games).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (pgsSignedIn) {
                        stringResource(R.string.pgs_connected_as, pgsName ?: "Player")
                    } else {
                        stringResource(R.string.pgs_not_signed_in)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                if (!pgsSignedIn) {
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.lb_sign_in),
                        onClick = { scope.launch { container.playGamesManager.signInInteractive(activity) } },
                        style = TwinButtonStyle.SECONDARY,
                        testTag = "settings_play_games_signin_button"
                    )
                }
            }
        }

        item(key = "settings_notifications", contentType = "settings_card") {
            val socialLocal by container.socialBackend.localState
                .collectAsStateWithLifecycle(initialValue = SocialLocalState())
            var osNotificationsAllowed by remember {
                mutableStateOf(
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                )
            }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                osNotificationsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            }
            val notifPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                osNotificationsAllowed = granted
                scope.launch {
                    container.socialStore.update {
                        it.copy(
                            notificationsEnabled = granted,
                            notificationDeniedCount = if (granted) 0 else it.notificationDeniedCount + 1
                        )
                    }
                    container.syncReminderSchedule(granted)
                    if (granted) {
                        runCatching { container.socialBackend.syncFcmToken() }
                    }
                }
            }

            TwinCard(modifier = cardWidthMod.testTag("settings_notifications_card")) {
                Text(stringResource(R.string.settings_notifications).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                if (container.socialBackend.isAvailable) {
                    TwinToggleRow(
                        title = stringResource(R.string.profile_discoverable_toggle),
                        checked = socialLocal.discoverable,
                        onCheckedChange = { enabled ->
                            scope.launch { container.socialBackend.setDiscoverable(enabled) }
                        },
                        testTag = "settings_discoverable_toggle"
                    )
                    TwinToggleRow(
                        title = stringResource(R.string.profile_show_on_world_board_toggle),
                        checked = socialLocal.showOnWorldBoard,
                        onCheckedChange = { enabled ->
                            scope.launch { container.socialBackend.setShowOnWorldBoard(enabled) }
                        },
                        testTag = "settings_world_board_toggle"
                    )
                }
                TwinToggleRow(
                    title = stringResource(R.string.settings_notif_master),
                    checked = socialLocal.notificationsEnabled,
                    onCheckedChange = { enabled ->
                        val canPrompt = com.example.twin.platform.notifications.TwinNotificationHelper
                            .shouldShowSystemPermissionPrompt(
                                deniedCount = socialLocal.notificationDeniedCount,
                                hasPermission = osNotificationsAllowed
                            )
                        if (enabled && canPrompt) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else if (enabled && !osNotificationsAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            com.example.twin.platform.notifications.TwinNotificationHelper
                                .openAppNotificationSettings(context)
                        } else {
                            scope.launch {
                                container.socialStore.update { it.copy(notificationsEnabled = enabled) }
                                container.syncReminderSchedule(enabled)
                                runCatching { container.socialBackend.syncFcmToken() }
                            }
                        }
                    },
                    testTag = "settings_notif_master_toggle"
                )
                if (socialLocal.notificationsEnabled) {
                    TwinToggleRow(
                        title = stringResource(R.string.settings_notif_friends),
                        checked = socialLocal.notifyFriendsSquads,
                        onCheckedChange = { v ->
                            scope.launch {
                                container.socialStore.update { it.copy(notifyFriendsSquads = v) }
                                runCatching { container.socialBackend.syncFcmToken() }
                            }
                        },
                        testTag = "settings_notif_friends_toggle"
                    )
                    TwinToggleRow(
                        title = stringResource(R.string.settings_notif_challenges),
                        checked = socialLocal.notifyChallenges,
                        onCheckedChange = { v ->
                            scope.launch {
                                container.socialStore.update { it.copy(notifyChallenges = v) }
                                runCatching { container.socialBackend.syncFcmToken() }
                            }
                        },
                        testTag = "settings_notif_challenges_toggle"
                    )
                    TwinToggleRow(
                        title = stringResource(R.string.settings_notif_world),
                        checked = socialLocal.notifyWorldRank,
                        onCheckedChange = { v ->
                            scope.launch {
                                container.socialStore.update { it.copy(notifyWorldRank = v) }
                                runCatching { container.socialBackend.syncFcmToken() }
                            }
                        },
                        testTag = "settings_notif_world_toggle"
                    )
                }
                Text(
                    text = stringResource(R.string.settings_notif_quiet_hours),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                if (!osNotificationsAllowed &&
                    (socialLocal.notificationsEnabled ||
                        socialLocal.notificationDeniedCount >= com.example.twin.platform.notifications.TwinNotificationHelper.MAX_DENIALS_BEFORE_SETTINGS_ONLY)
                ) {
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.settings_notif_open_system),
                        onClick = {
                            com.example.twin.platform.notifications.TwinNotificationHelper
                                .openAppNotificationSettings(context)
                        },
                        style = TwinButtonStyle.GHOST,
                        testTag = "settings_notif_system_button"
                    )
                }
                container.developerTools.NotificationTestSection(container = container)
            }
        }

        item(key = "settings_premium", contentType = "settings_card") {
            val adFreeState by container.billingManager.adFree.collectAsStateWithLifecycle()
            TwinCard(modifier = cardWidthMod.testTag("settings_premium_card")) {
                Text(stringResource(R.string.settings_premium).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(6.dp))
                val statusText = when (adFreeState.source) {
                    AdFreeSource.LIFETIME -> stringResource(R.string.settings_premium_lifetime)
                    AdFreeSource.MONTHLY -> stringResource(R.string.settings_premium_monthly)
                    AdFreeSource.NONE -> stringResource(R.string.settings_premium_free)
                }
                Text(text = statusText, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                if (adFreeState.source != AdFreeSource.LIFETIME) {
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = if (adFreeState.source == AdFreeSource.MONTHLY) {
                            stringResource(R.string.premium_upgrade_lifetime)
                        } else {
                            stringResource(R.string.settings_remove_ads)
                        },
                        onClick = {
                            container.audioEngine.playUiTap()
                            onOpenPremium()
                        },
                        style = TwinButtonStyle.PRIMARY,
                        testTag = "settings_adfree_button"
                    )
                }
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.premium_btn_restore),
                    onClick = {
                        container.audioEngine.playUiTap()
                        scope.launch { container.billingManager.restore() }
                    },
                    style = TwinButtonStyle.GHOST,
                    testTag = "settings_restore_purchases_button"
                )
            }
        }

        item(key = "settings_privacy", contentType = "settings_card") {
            val privacyOptionsRequired by container.consentController.privacyOptionsRequired
                .collectAsStateWithLifecycle()
            if (privacyOptionsRequired) {
                TwinCard(modifier = cardWidthMod) {
                    Text(stringResource(R.string.settings_privacy).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                    Spacer(Modifier.height(8.dp))
                    TwinButton(
                        text = stringResource(R.string.settings_privacy_options),
                        onClick = { scope.launch { container.consentController.showPrivacyOptions(activity) } },
                        style = TwinButtonStyle.GHOST,
                        testTag = "settings_privacy_options_button"
                    )
                }
            }
        }

        item(key = "settings_data", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
                Text(stringResource(R.string.settings_data).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.settings_reset_progress),
                    onClick = { resetConfirmStep = 1 },
                    style = TwinButtonStyle.SECONDARY
                )
            }
        }

        item(key = "settings_about", contentType = "settings_card") {
            TwinCard(modifier = cardWidthMod) {
                Text(stringResource(R.string.settings_about).uppercase(), style = MaterialTheme.typography.titleLarge, color = colors.ink)
                Spacer(Modifier.height(8.dp))
                TwinButton(
                    text = stringResource(R.string.settings_privacy_policy),
                    onClick = {
                        val policyUrl = BuildConfig.PRIVACY_POLICY_URL.trim()
                        if (policyUrl.startsWith("https://")) {
                            val opened = runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(policyUrl)))
                            }.isSuccess
                            if (!opened) {
                                showPrivacyPolicy = true
                            }
                        } else {
                            showPrivacyPolicy = true
                        }
                    },
                    style = TwinButtonStyle.GHOST,
                    testTag = "settings_privacy_policy_button"
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "• Jetpack Compose, Navigation, Room, DataStore (Apache 2.0)\n• Archivo & Archivo Black Fonts (SIL Open Font License 1.1)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.settings_age_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.testTag("settings_age_notice")
                )
                Spacer(Modifier.height(8.dp))
                val devUnlocked by container.developerTools.unlocked.collectAsStateWithLifecycle()
                var versionTapCount by remember { mutableIntStateOf(0) }
                Text(
                    text = stringResource(
                        R.string.settings_version_format,
                        BuildConfig.VERSION_NAME,
                        BuildConfig.VERSION_CODE
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (container.developerTools.isSupported && !devUnlocked) {
                                    versionTapCount += 1
                                    if (versionTapCount >= 7) {
                                        versionTapCount = 0
                                        container.developerTools.unlock()
                                    }
                                }
                            },
                            onLongClick = {
                                if (container.developerTools.isSupported && devUnlocked) {
                                    onToggleDebugOverlay()
                                }
                            }
                        )
                        .padding(vertical = 8.dp)
                        .testTag("settings_version_label")
                )
            }
        }

        item(key = "settings_dev", contentType = "settings_card") {
            Box(modifier = cardWidthMod) {
                container.developerTools.SettingsDeveloperCard(
                    container = container,
                    showDebugOverlay = showDebugOverlay,
                    onToggleDebugOverlay = onToggleDebugOverlay
                )
            }
        }
    }

    if (resetConfirmStep == 1) {
        TwinConfirmDialog(
            title = "Reset Local Progress?",
            body = "This clears your local best score, coins, and unlocked orb skins on this device.",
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
                    container.twinRepository.resetLocalProgress()
                    container.settingsRepository.update { prev ->
                        GameSettings(
                            adFreeSource = prev.adFreeSource,
                            adFreeLastVerifiedAtMs = prev.adFreeLastVerifiedAtMs
                        )
                    }
                    container.billingManager.refreshEntitlements(force = true)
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
                    stringResource(R.string.settings_privacy_summary_body),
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
