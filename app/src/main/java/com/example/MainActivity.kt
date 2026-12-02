package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.twin.domain.model.GameSettings
import com.example.twin.engine.GameMode
import com.example.twin.ui.nav.TwinNavHost
import com.example.twin.ui.theme.TwinTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as TwinApplication
        val shortcutMode = parseShortcutMode(intent)

        setContent {
            val settings by app.container.settingsRepository.settings
                .collectAsStateWithLifecycle(initialValue = GameSettings())
            TwinTheme(themeChoice = settings.themeChoice) {
                TwinNavHost(
                    container = app.container,
                    initialShortcutMode = shortcutMode,
                    onExitApp = { finish() }
                )
            }
        }
    }

    private fun parseShortcutMode(intent: Intent?): GameMode? = when (intent?.action) {
        "com.example.twin.PLAY_CLASSIC" -> GameMode.CLASSIC
        "com.example.twin.PLAY_DAILY" -> GameMode.DAILY
        else -> null
    }
}
