package com.example.twin.ui.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.twin.di.AppContainer
import com.example.twin.domain.social.BackendSelfTestStatus
import com.example.twin.domain.social.BackendSelfTestStep
import com.example.twin.platform.notifications.DebugNotificationHelper
import com.example.twin.ui.theme.LocalTwinColors
import com.example.twin.ui.theme.TwinButton
import com.example.twin.ui.theme.TwinButtonStyle
import com.example.twin.ui.theme.TwinCard
import com.example.twin.ui.theme.TwinToggleRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Debug-only implementation of [DeveloperTools].
 *
 * Stays locked in memory on every app start so even a debug APK shown to a
 * friend looks identical to a release build until the owner taps the app
 * version line 7 times in Settings.
 */
object DebugDeveloperTools : DeveloperTools {
    override val isSupported: Boolean = true

    private val _unlocked = MutableStateFlow(false)
    override val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    override fun unlock() {
        _unlocked.value = true
    }

    override fun lock() {
        _unlocked.value = false
    }

    @Composable
    override fun CompeteBanner(container: AppContainer) {
        val isUnlocked by unlocked.collectAsStateWithLifecycle()
        if (!isUnlocked) return
        if (!container.socialBackend.isRealBackend && container.socialBackend.isAvailable) {
            val colors = LocalTwinColors.current
            TwinCard(
                containerColor = colors.laneA,
                modifier = Modifier.testTag("local_test_mode_banner")
            ) {
                Text(
                    text = stringResource(R.string.local_test_mode_banner),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.ink
                )
            }
        }
    }

    @Composable
    override fun NotificationTestSection(container: AppContainer) {
        val isUnlocked by unlocked.collectAsStateWithLifecycle()
        if (!isUnlocked) return
        val context = LocalContext.current
        val colors = LocalTwinColors.current
        var testNotifFeedback by remember { mutableStateOf<String?>(null) }

        Spacer(Modifier.height(8.dp))
        TwinButton(
            text = stringResource(R.string.settings_notif_test_btn),
            onClick = {
                val sent = DebugNotificationHelper.postTestNotification(context)
                testNotifFeedback = context.getString(
                    if (sent) R.string.settings_notif_test_sent else R.string.settings_notif_test_blocked
                )
            },
            style = TwinButtonStyle.SECONDARY,
            testTag = "settings_notif_test_button"
        )
        testNotifFeedback?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("settings_notif_test_feedback")
            )
        }
    }

    @Composable
    override fun SettingsDeveloperCard(
        container: AppContainer,
        showDebugOverlay: Boolean,
        onToggleDebugOverlay: () -> Unit
    ) {
        val isUnlocked by unlocked.collectAsStateWithLifecycle()
        if (!isUnlocked) return
        val colors = LocalTwinColors.current
        val scope = rememberCoroutineScope()
        val backendStatus by container.socialBackend.backendStatus.collectAsStateWithLifecycle()

        TwinCard(modifier = Modifier.testTag("settings_developer_options_card")) {
            Text(
                text = stringResource(R.string.settings_dev_options_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_dev_unlocked_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
            Spacer(Modifier.height(8.dp))
            TwinToggleRow(
                title = stringResource(R.string.settings_dev_hud_toggle),
                checked = showDebugOverlay,
                onCheckedChange = { if (it != showDebugOverlay) onToggleDebugOverlay() },
                testTag = "settings_dev_hud_toggle"
            )
            Spacer(Modifier.height(8.dp))
            TwinButton(
                text = stringResource(R.string.settings_dev_hide_btn),
                onClick = { lock() },
                style = TwinButtonStyle.GHOST,
                modifier = Modifier.fillMaxWidth(),
                testTag = "settings_dev_hide_button"
            )
        }

        TwinCard(modifier = Modifier.testTag("settings_backend_status_card")) {
            Text(
                text = stringResource(R.string.settings_backend_status_title).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink
            )
            Spacer(Modifier.height(8.dp))
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_label),
                value = stringResource(
                    R.string.settings_backend_value_format,
                    backendStatus.backendLabel,
                    if (backendStatus.isRealBackend) "true" else "false"
                ),
                valueTag = "settings_backend_backend_value",
                ink = colors.ink,
                muted = colors.muted
            )
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_project_label),
                value = backendStatus.firebaseProjectId ?: stringResource(R.string.settings_backend_none),
                valueTag = "settings_backend_project_value",
                ink = colors.ink,
                muted = colors.muted
            )
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_uid_label),
                value = backendStatus.uidPrefix ?: stringResource(R.string.settings_backend_none),
                valueTag = "settings_backend_uid_value",
                ink = colors.ink,
                muted = colors.muted
            )
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_appcheck_label),
                value = backendStatus.appCheckStatus,
                valueTag = "settings_backend_appcheck_value",
                ink = colors.ink,
                muted = colors.muted
            )
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_error_label),
                value = backendStatus.lastError ?: stringResource(R.string.settings_backend_none),
                valueTag = "settings_backend_error_value",
                ink = colors.ink,
                muted = colors.muted
            )
            BackendStatusRow(
                label = stringResource(R.string.settings_backend_last_read_label),
                value = formatLastSuccessfulRead(backendStatus.lastSuccessfulReadAtMs),
                valueTag = "settings_backend_last_read_value",
                ink = colors.ink,
                muted = colors.muted
            )
            var selfTestRunning by remember { mutableStateOf(false) }
            var selfTestSteps by remember { mutableStateOf<List<BackendSelfTestStep>>(emptyList()) }
            Spacer(Modifier.height(10.dp))
            TwinButton(
                text = if (selfTestRunning) {
                    stringResource(R.string.settings_backend_selftest_running)
                } else {
                    stringResource(R.string.settings_backend_selftest_btn)
                },
                enabled = !selfTestRunning,
                onClick = {
                    if (selfTestRunning) return@TwinButton
                    selfTestRunning = true
                    scope.launch {
                        try {
                            selfTestSteps = container.socialBackend.runBackendSelfTest()
                        } finally {
                            selfTestRunning = false
                        }
                    }
                },
                style = TwinButtonStyle.GHOST,
                modifier = Modifier.fillMaxWidth(),
                testTag = "settings_backend_selftest_button"
            )
            if (selfTestSteps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_backend_selftest_results"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    selfTestSteps.forEach { step ->
                        val statusColor = when (step.status) {
                            BackendSelfTestStatus.PASS -> colors.orbB
                            BackendSelfTestStatus.FAIL -> colors.orbA
                            BackendSelfTestStatus.SKIP -> colors.muted
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = step.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink
                                )
                                Text(
                                    text = step.status.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = statusColor
                                )
                            }
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }
                    }
                }
            }
        }
    }
}

val DefaultDeveloperTools: DeveloperTools = DebugDeveloperTools

@Composable
private fun BackendStatusRow(
    label: String,
    value: String,
    valueTag: String,
    ink: Color,
    muted: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = ink,
            modifier = Modifier.testTag(valueTag)
        )
    }
}

@Composable
private fun formatLastSuccessfulRead(atMs: Long?): String {
    if (atMs == null || atMs <= 0L) return stringResource(R.string.settings_backend_none)
    val elapsedSec = ((System.currentTimeMillis() - atMs).coerceAtLeast(0L) / 1_000L).toInt()
    return when {
        elapsedSec < 5 -> stringResource(R.string.settings_backend_last_read_just_now)
        elapsedSec < 60 -> stringResource(R.string.settings_backend_last_read_seconds, elapsedSec)
        elapsedSec < 3_600 -> stringResource(R.string.settings_backend_last_read_minutes, elapsedSec / 60)
        else -> stringResource(R.string.settings_backend_last_read_hours, elapsedSec / 3_600)
    }
}
