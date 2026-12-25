package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.twin.domain.model.ThemeChoice
import com.example.twin.platform.notifications.TwinFirebaseMessagingService
import com.example.twin.platform.notifications.TwinNotificationHelper
import com.example.twin.ui.nav.TwinNavHost
import com.example.twin.ui.theme.TwinTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        val app = application as TwinApplication
        handleIncomingIntent(app, intent)

        setContent {
            val themeChoiceFlow = remember(app.container) {
                app.container.settingsRepository.settings
                    .map { it.themeChoice }
                    .distinctUntilChanged()
            }
            val themeChoice by themeChoiceFlow.collectAsStateWithLifecycle(initialValue = ThemeChoice.SYSTEM)
            TwinTheme(themeChoice = themeChoice) {
                TwinNavHost(
                    container = app.container,
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as TwinApplication
        handleIncomingIntent(app, intent)
    }

    private fun handleIncomingIntent(app: TwinApplication, intent: Intent?) {
        if (intent == null) return
        val fromNotification = intent.getBooleanExtra(TwinNotificationHelper.EXTRA_FROM_NOTIFICATION, false)
        val pushType = intent.getStringExtra("type")?.trim().orEmpty()
        val rawChannelTag = intent.getStringExtra(TwinNotificationHelper.EXTRA_CHANNEL_TAG)
        val channelTag = when {
            !rawChannelTag.isNullOrBlank() -> rawChannelTag
            pushType.isNotEmpty() -> TwinFirebaseMessagingService.channelForType(pushType).name
            else -> null
        }
        val rawDeepLink = intent.getStringExtra(TwinNotificationHelper.EXTRA_DEEP_LINK)
        val openedFromPush = fromNotification || pushType.isNotEmpty() || !rawDeepLink.isNullOrBlank()
        val sanitizedPushUri = if (pushType.isNotEmpty() || !rawDeepLink.isNullOrBlank()) {
            android.net.Uri.parse(TwinFirebaseMessagingService.sanitizeDeepLink(rawDeepLink, pushType))
        } else {
            null
        }
        val data = intent.data ?: sanitizedPushUri
        app.container.ioScope.launch {
            if (openedFromPush) {
                app.container.recordOpenedFromNotification()
                when (channelTag) {
                    "CHALLENGES" -> TwinNotificationHelper.cancelChallengeNotification(app)
                    "FRIENDS" -> TwinNotificationHelper.cancelFriendNotification(app)
                    "REMINDERS" -> TwinNotificationHelper.cancelRemindersNotification(app)
                }
            }
            if (data != null) {
                val scheme = data.scheme?.lowercase()
                val host = data.host?.lowercase()
                if (scheme == "twin" && host == "compete") {
                    val tab = data.getQueryParameter("tab")?.lowercase()
                    if (tab in TwinFirebaseMessagingService.ALLOWED_COMPETE_TABS) {
                        app.container.setPendingCompeteTab(tab!!)
                    }
                } else {
                    app.container.socialBackend.queuePendingInvite(data.toString())
                }
            }
        }
    }
}
